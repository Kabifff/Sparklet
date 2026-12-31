# SPDX-License-Identifier: GPL-3.0-or-later
"""Sparklet Windows 11 Lab Engine: .bin Analyzer, Partition Table, SD Merger,
SPIFFS/LittleFS/NVS Inspector, Wi-Fi OTA, CRT Plotter Parser, KML/GeoJSON Exporter,
QR/Deep-Link Profile Codec, Redacted Support Bundle & Webhooks."""

from __future__ import annotations

import base64
import csv
import hashlib
import io
import json
import re
import socket
import struct
import urllib.request
import uuid
from dataclasses import dataclass, field
from typing import Callable

from .esp_flasher import BoardFlashSettings, ComPortInfo, EspChipInfo, EspFlashError, FlashSegmentImage, detect_segment_overlaps


# --- 1. Firmware .bin Binary Analyzer ---

IMAGE_CHIP_IDS: dict[int, str] = {
    0x0000: "ESP32",
    0x0002: "ESP32-S2",
    0x0005: "ESP32-C3",
    0x0009: "ESP32-S3",
    0x000C: "ESP32-C2",
    0x000D: "ESP32-C6",
    0x0010: "ESP32-H2",
    0x0012: "ESP32-P4",
    0x0014: "ESP32-C61",
    0x0017: "ESP32-C5",
}


@dataclass
class EspBinaryInfo:
    is_valid_esp_image: bool
    size_bytes: int
    spi_mode: str = "Unknown"
    flash_size_label: str = "Unknown"
    spi_freq_mhz: str = "Unknown"
    entry_point_hex: str = "0x0"
    chip_from_header: str | None = None
    project_name: str | None = None
    app_version: str | None = None
    compile_date: str | None = None
    compile_time: str | None = None
    idf_version: str | None = None
    is_merged_factory: bool = False

    def summary_line(self) -> str:
        parts = [p for p in (self.project_name, self.app_version, self.chip_from_header) if p]
        if self.is_valid_esp_image:
            parts.append(f"{self.spi_mode} {self.flash_size_label} {self.spi_freq_mhz}")
        if self.idf_version:
            parts.append(f"IDF {self.idf_version}")
        return " • ".join(parts) if parts else f"Raw binary ({self.size_bytes // 1024} KB)"


def _read_cstr(data: bytes, offset: int, max_len: int) -> str | None:
    chunk = data[offset : offset + max_len].split(b"\x00", 1)[0]
    if not chunk or any(b < 0x20 or b > 0x7E for b in chunk):
        return None
    val = chunk.decode("ascii").strip()
    return val or None


def analyze_esp_binary(data: bytes) -> EspBinaryInfo:
    if len(data) < 24:
        return EspBinaryInfo(is_valid_esp_image=False, size_bytes=len(data))
    header_off = 0 if data[0] == 0xE9 else (0x1000 if len(data) > 0x1018 and data[0x1000] == 0xE9 else -1)
    merged = len(data) > 0x8002 and data[0x8000] == 0xAA and data[0x8001] == 0x50

    info = EspBinaryInfo(is_valid_esp_image=header_off >= 0, size_bytes=len(data), is_merged_factory=merged)
    if header_off >= 0:
        mode = data[header_off + 2]
        sf = data[header_off + 3]
        info.spi_mode = {0: "QIO", 1: "QOUT", 2: "DIO", 3: "DOUT"}.get(mode, f"MODE({mode})")
        info.flash_size_label = {0: "1MB", 1: "2MB", 2: "4MB", 3: "8MB", 4: "16MB", 5: "32MB"}.get((sf >> 4) & 0xF, "Auto")
        info.spi_freq_mhz = {0: "40MHz", 1: "26MHz", 2: "20MHz", 0xF: "80MHz"}.get(sf & 0xF, "Auto")
        entry = struct.unpack_from("<I", data, header_off + 4)[0]
        info.entry_point_hex = f"0x{entry:X}"
        chip_id = struct.unpack_from("<H", data, header_off + 12)[0]
        info.chip_from_header = IMAGE_CHIP_IDS.get(chip_id)

    magic_idx = data.find(b"\x32\x54\xcd\xab", 0, min(len(data), 256 * 1024))
    if magic_idx >= 0 and magic_idx + 144 <= len(data):
        info.app_version = _read_cstr(data, magic_idx + 16, 32)
        info.project_name = _read_cstr(data, magic_idx + 48, 32)
        info.compile_time = _read_cstr(data, magic_idx + 80, 16)
        info.compile_date = _read_cstr(data, magic_idx + 96, 16)
        info.idf_version = _read_cstr(data, magic_idx + 112, 32)
    return info


# --- 2. Binary Partition Table Parser (0x8000) ---

@dataclass
class EspPartitionEntry:
    label: str
    type_code: int
    subtype_code: int
    type_name: str
    subtype_name: str
    offset: int
    size: int
    encrypted: bool

    @property
    def offset_hex(self) -> str:
        return f"0x{self.offset:X}"

    @property
    def size_label(self) -> str:
        if self.size >= 1024 * 1024:
            return f"{self.size / (1024 * 1024):.2f} MB"
        return f"{max(1, self.size // 1024)} KB"


@dataclass
class EspPartitionTable:
    entries: list[EspPartitionEntry]
    unallocated_bytes: int


def parse_partition_table(raw: bytes, assumed_flash_bytes: int = 4 * 1024 * 1024) -> EspPartitionTable:
    entries: list[EspPartitionEntry] = []
    pos = 0
    while pos + 32 <= len(raw):
        b0, b1 = raw[pos], raw[pos + 1]
        if (b0 == 0xEB and b1 == 0xEB) or (b0 != 0xAA or b1 != 0x50):
            break
        ptype, psub = raw[pos + 2], raw[pos + 3]
        offset, size = struct.unpack_from("<II", raw, pos + 4)
        label = raw[pos + 12 : pos + 28].split(b"\x00", 1)[0].decode("ascii", errors="ignore").strip() or f"part_{len(entries)}"
        flags = struct.unpack_from("<I", raw, pos + 28)[0]
        type_name = {0: "app", 1: "data"}.get(ptype, f"0x{ptype:X}")
        if ptype == 0:
            sub_name = "factory" if psub == 0 else (f"ota_{psub - 0x10}" if 0x10 <= psub <= 0x1F else f"app_{psub}")
        elif ptype == 1:
            sub_name = {0: "ota", 1: "phy", 2: "nvs", 3: "coredump", 4: "nvs_keys", 0x81: "fat", 0x82: "spiffs", 0x83: "littlefs"}.get(psub, f"data_0x{psub:X}")
        else:
            sub_name = f"0x{psub:X}"
        entries.append(EspPartitionEntry(label, ptype, psub, type_name, sub_name, offset, size, bool(flags & 1)))
        pos += 32

    highest = max((e.offset + e.size for e in entries), default=0)
    effective = max(assumed_flash_bytes, highest)
    used = sum(e.size for e in entries) + 0x9000
    return EspPartitionTable(entries=entries, unallocated_bytes=max(0, effective - used))


def encode_partition_entry(ptype: int, psub: int, offset: int, size: int, label: str, encrypted: bool = False) -> bytes:
    buf = bytearray(32)
    buf[0], buf[1], buf[2], buf[3] = 0xAA, 0x50, ptype & 0xFF, psub & 0xFF
    struct.pack_into("<II", buf, 4, offset, size)
    raw_lbl = label.encode("ascii")[:15]
    buf[12 : 12 + len(raw_lbl)] = raw_lbl
    struct.pack_into("<I", buf, 28, 1 if encrypted else 0)
    return bytes(buf)


# --- 3. Merged SD Binary Builder ---

def merge_segments_for_sd(segments: list[FlashSegmentImage]) -> bytes:
    if not segments:
        raise EspFlashError("No segments to merge.")
    overlaps = detect_segment_overlaps(segments)
    if overlaps:
        raise EspFlashError(overlaps[0])
    if len(segments) == 1:
        return segments[0].data
    max_end = max(s.flash_offset + len(s.data) for s in segments)
    if max_end <= 0 or max_end > 16 * 1024 * 1024:
        raise EspFlashError("Merged binary exceeds 16 MB limit.")
    merged = bytearray(b"\xff" * max_end)
    for seg in sorted(segments, key=lambda s: s.flash_offset):
        merged[seg.flash_offset : seg.flash_offset + len(seg.data)] = seg.data
    return bytes(merged)


# --- 4. SPIFFS / LittleFS / NVS Partition Extractor ---

@dataclass
class ExtractedFsEntry:
    name: str
    size_bytes: int
    offset_hex: str
    preview: str


@dataclass
class FilesystemReport:
    fs_type: str
    total_bytes: int
    entries: list[ExtractedFsEntry]
    summary: str


def inspect_filesystem_dump(data: bytes) -> FilesystemReport:
    if not data:
        return FilesystemReport("Unknown", 0, [], "Empty partition dump (0 B).")
    if data[8:16] == b"littlefs" or data[0x1008:0x1010] == b"littlefs":
        text = data.decode("latin1")
        seen: set[str] = set()
        entries: list[ExtractedFsEntry] = []
        for m in re.finditer(r"([A-Za-z0-9_./-]{2,40}\.(?:json|txt|cfg|ini|html|js|css|csv|py|bin|pem|log))", text):
            fname = m.group(1)
            if fname in seen:
                continue
            seen.add(fname)
            snip = re.sub(r"[^\x20-\x7e]", ".", text[m.end() : m.end() + 72]).strip(".")
            entries.append(ExtractedFsEntry(fname, 0, f"0x{m.start():X}", snip or "(binary)"))
        return FilesystemReport("LittleFS", len(data), entries, f"LittleFS ({len(data)//1024} KB) • {len(entries)} file reference(s)")

    if len(data) >= 4096:
        state = struct.unpack_from("<I", data, 0)[0]
        if state in (0xFFFFFFFE, 0xFFFFFFFC) and data[8] in (0xFE, 0xFF):
            entries = []
            for page_off in range(0, len(data) - 4095, 4096):
                pstate = struct.unpack_from("<I", data, page_off)[0]
                if pstate not in (0xFFFFFFFE, 0xFFFFFFFC):
                    continue
                idx = 0
                while idx < 126:
                    bm = data[page_off + 32 + idx // 4]
                    st = (bm >> ((idx % 4) * 2)) & 0x3
                    pos = page_off + 64 + idx * 32
                    if st == 0x2 and pos + 32 <= len(data):
                        ns = data[pos]
                        etype = data[pos + 1]
                        span = max(1, data[pos + 2])
                        key = _read_cstr(data, pos + 8, 16) or ""
                        if key:
                            if ns == 0 and etype == 0x01:
                                preview = f"Namespace #{data[pos + 24]}"
                            elif etype == 0x21 and span > 1:
                                slen = struct.unpack_from("<H", data, pos + 24)[0]
                                preview = '"' + data[pos + 32 : pos + 32 + slen].decode("utf-8", errors="ignore").rstrip("\x00")[:64] + '"'
                            else:
                                preview = f"type=0x{etype:X} ({span * 32} B)"
                            entries.append(ExtractedFsEntry(f"[NS] {key}" if ns == 0 else f"ns{ns}/{key}", span * 32, f"0x{pos:X}", preview))
                        idx += span
                    else:
                        idx += 1
            return FilesystemReport("ESP-IDF NVS", len(data), entries, f"ESP-IDF NVS ({len(data)//1024} KB) • {len(entries)} entries")

    # SPIFFS scan
    spiffs_entries: list[ExtractedFsEntry] = []
    seen_spiffs: set[str] = set()
    for p in range(0, len(data) - 255, 256):
        obj_id, span_ix = struct.unpack_from("<HH", data, p)
        flags = data[p + 4]
        if (obj_id & 0x8000) and obj_id != 0xFFFF and span_ix == 0 and (flags & 0x80) == 0:
            fsize = struct.unpack_from("<I", data, p + 5)[0]
            ftype = data[p + 9]
            fname = _read_cstr(data, p + 10, 32) or ""
            if ftype == 1 and fname.startswith("/") and 0 <= fsize <= len(data) and fname not in seen_spiffs:
                seen_spiffs.add(fname)
                spiffs_entries.append(ExtractedFsEntry(fname, fsize, f"0x{p:X}", f"{fsize} bytes"))
    if spiffs_entries:
        return FilesystemReport("SPIFFS", len(data), spiffs_entries, f"SPIFFS ({len(data)//1024} KB) • {len(spiffs_entries)} file(s)")
    return FilesystemReport("Raw / Unknown", len(data), [], f"Raw / erased dump ({len(data)//1024} KB)")


# --- 5. Serial Plotter Parser ---

_LABELED_RE = re.compile(r"([A-Za-z][A-Za-z0-9_.-]{0,15})\s*[:=]\s*([-+]?\d+(?:\.\d+)?)")
_NUM_RE = re.compile(r"^[-+]?\d+(?:\.\d+)?$")


def parse_plotter_line(line: str) -> dict[str, float]:
    cleaned = re.sub(r"\x1b\[[0-9;]*[A-Za-z]", "", line).strip()
    if not cleaned or cleaned.startswith("[") or cleaned.startswith(">"):
        return {}
    labeled = _LABELED_RE.findall(cleaned)
    if labeled:
        return {k: float(v) for k, v in labeled[:6]}
    tokens = [t for t in re.split(r"[,\t ]+", cleaned) if t]
    if 1 <= len(tokens) <= 6 and all(_NUM_RE.match(t) for t in tokens):
        return {f"CH{i + 1}": float(t) for i, t in enumerate(tokens)}
    return {}


# --- 6. Telemetry / Wardrive KML & GeoJSON Exporter ---

@dataclass
class GeoPoint:
    label: str
    identifier: str
    lat: float
    lon: float
    alt: float = 0.0
    channel: int | None = None
    rssi: int | None = None
    security: str = ""


def parse_telemetry_text(text: str) -> list[GeoPoint]:
    points: list[GeoPoint] = []
    header_map: dict[str, int] | None = None
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.lower().startswith("wiglewifi-"):
            continue
        if line.upper().startswith(("$GPGGA", "$GNGGA")):
            parts = line.split("*")[0].split(",")
            if len(parts) >= 10 and (parts[6].isdigit() and int(parts[6]) > 0):
                try:
                    lat_v = float(parts[2])
                    lon_v = float(parts[4])
                    lat = int(lat_v / 100) + (lat_v % 100) / 60.0
                    lon = int(lon_v / 100) + (lon_v % 100) / 60.0
                    if parts[3].upper() == "S":
                        lat = -lat
                    if parts[5].upper() == "W":
                        lon = -lon
                    alt = float(parts[9] or 0)
                    points.append(GeoPoint(f"GPS {parts[1]}", f"NMEA-{parts[1]}", lat, lon, alt, security="GNSS"))
                except ValueError:
                    pass
            continue
        if "," not in line:
            continue
        row = next(csv.reader([line]))
        if header_map is None:
            lower = [c.strip().lower() for c in row]
            lat_i = next((i for i, c in enumerate(lower) if c in ("currentlatitude", "lat", "latitude")), -1)
            lon_i = next((i for i, c in enumerate(lower) if c in ("currentlongitude", "lon", "lng", "longitude")), -1)
            if lat_i >= 0 and lon_i >= 0:
                header_map = {
                    "lat": lat_i,
                    "lon": lon_i,
                    "alt": next((i for i, c in enumerate(lower) if c.startswith("alt")), -1),
                    "name": next((i for i, c in enumerate(lower) if c in ("ssid", "name", "label")), -1),
                    "id": next((i for i, c in enumerate(lower) if c in ("mac", "bssid", "id")), -1),
                    "ch": next((i for i, c in enumerate(lower) if c in ("channel", "ch")), -1),
                    "rssi": next((i for i, c in enumerate(lower) if c in ("rssi", "signal")), -1),
                    "auth": next((i for i, c in enumerate(lower) if c in ("authmode", "security", "type")), -1),
                }
            continue
        try:
            lat = float(row[header_map["lat"]])
            lon = float(row[header_map["lon"]])
            if not (-90 <= lat <= 90 and -180 <= lon <= 180) or (lat == 0 and lon == 0):
                continue
            alt = float(row[header_map["alt"]]) if 0 <= header_map["alt"] < len(row) and row[header_map["alt"]] else 0.0
            ident = row[header_map["id"]].strip() if 0 <= header_map["id"] < len(row) else ""
            name = row[header_map["name"]].strip() if 0 <= header_map["name"] < len(row) else ""
            ch = int(row[header_map["ch"]]) if 0 <= header_map["ch"] < len(row) and row[header_map["ch"]].lstrip("-").isdigit() else None
            rssi = int(row[header_map["rssi"]]) if 0 <= header_map["rssi"] < len(row) and row[header_map["rssi"]].lstrip("-").isdigit() else None
            sec = row[header_map["auth"]].strip() if 0 <= header_map["auth"] < len(row) else "TELEMETRY"
            points.append(GeoPoint(name or ident or f"Point #{len(points)+1}", ident or name, lat, lon, alt, ch, rssi, sec))
        except (ValueError, IndexError):
            continue
    return points


def export_kml(points: list[GeoPoint], doc_name: str = "Sparklet Telemetry Map") -> str:
    def esc(s: str) -> str:
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    out = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        '<kml xmlns="http://www.opengis.net/kml/2.2">',
        "  <Document>",
        f"    <name>{esc(doc_name)}</name>",
    ]
    for p in points:
        out.extend([
            "    <Placemark>",
            f"      <name>{esc(p.label)}</name>",
            f"      <description>{esc(p.security)} {esc(p.identifier)}</description>",
            f"      <Point><coordinates>{p.lon},{p.lat},{p.alt}</coordinates></Point>",
            "    </Placemark>",
        ])
    out.extend(["  </Document>", "</kml>"])
    return "\n".join(out) + "\n"


def export_geojson(points: list[GeoPoint]) -> str:
    features = [
        {
            "type": "Feature",
            "geometry": {"type": "Point", "coordinates": [p.lon, p.lat, p.alt]},
            "properties": {"label": p.label, "identifier": p.identifier, "channel": p.channel, "rssi": p.rssi, "security": p.security},
        }
        for p in points
    ]
    return json.dumps({"type": "FeatureCollection", "features": features}, indent=2)


# --- 7. Wireless Wi-Fi OTA (ArduinoOTA & WLED/Tasmota HTTP) ---

def compute_arduino_ota_auth(password: str, nonce: str, cnonce: str) -> str:
    pass_md5 = hashlib.md5(password.encode("utf-8")).hexdigest()
    return hashlib.md5(f"{pass_md5}:{nonce}:{cnonce}".encode("utf-8")).hexdigest()


def upload_arduino_ota(
    host_ip: str,
    port: int,
    firmware: bytes,
    password: str = "",
    on_progress: Callable[[float, str], None] = lambda *_: None,
) -> None:
    md5 = hashlib.md5(firmware).hexdigest()
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as srv:
        srv.bind(("", 0))
        srv.listen(1)
        srv.settimeout(15.0)
        local_port = srv.getsockname()[1]
        on_progress(0.05, f"Inviting {host_ip}:{port} via ArduinoOTA...")
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as udp:
            udp.settimeout(8.0)
            udp.sendto(f"0 {local_port} {len(firmware)} {md5}\n".encode("ascii"), (host_ip, port))
            reply = udp.recv(256).decode("ascii", errors="ignore").strip()
            if reply.startswith("AUTH "):
                if not password:
                    raise EspFlashError("Device requires an ArduinoOTA password.")
                nonce = reply[5:].strip()
                cnonce = hashlib.md5(uuid.uuid4().bytes).hexdigest()
                resp_hash = compute_arduino_ota_auth(password, nonce, cnonce)
                udp.sendto(f"200 {cnonce} {resp_hash}\n".encode("ascii"), (host_ip, port))
                reply = udp.recv(256).decode("ascii", errors="ignore").strip()
            if reply != "OK":
                raise EspFlashError(f"ArduinoOTA rejected invitation: {reply}")
        conn, _ = srv.accept()
        with conn:
            conn.settimeout(15.0)
            sent = 0
            while sent < len(firmware):
                chunk = firmware[sent : sent + 1460]
                conn.sendall(chunk)
                sent += len(chunk)
                on_progress(0.12 + 0.85 * (sent / float(len(firmware))), f"Wi-Fi OTA {sent // 1024}/{len(firmware) // 1024} KB...")
            on_progress(1.0, "ArduinoOTA complete & rebooting ★")


def upload_http_ota(host_ip: str, port: int, path: str, firmware: bytes, filename: str = "firmware.bin") -> int:
    boundary = f"----SparkletWinOta{uuid.uuid4().hex}"
    head = (
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="update"; filename="{filename}"\r\n'
        "Content-Type: application/octet-stream\r\n\r\n"
    ).encode("utf-8")
    tail = f"\r\n--{boundary}--\r\n".encode("utf-8")
    body = head + firmware + tail
    clean_path = path if path.startswith("/") else f"/{path}"
    req = urllib.request.Request(
        f"http://{host_ip.strip()}:{port}{clean_path}",
        data=body,
        method="POST",
        headers={"Content-Type": f"multipart/form-data; boundary={boundary}", "User-Agent": "Sparklet-Win-OTA/0.8"},
    )
    with urllib.request.urlopen(req, timeout=45) as resp:
        return int(resp.status)


# --- 8. Profile Sharing, Redacted Support Bundle & Webhooks ---

def encode_profile_deeplink(entry: dict[str, object]) -> str:
    compact = json.dumps(entry, separators=(",", ":")).encode("utf-8")
    b64 = base64.urlsafe_b64encode(compact).decode("ascii").rstrip("=")
    return f"sparklet://profile?data={b64}"


def decode_profile_input(raw: str) -> dict[str, object]:
    text = raw.strip()
    if text.lower().startswith("sparklet://profile?data="):
        b64 = text[len("sparklet://profile?data=") :].split("&", 1)[0]
        b64 += "=" * (-len(b64) % 4)
        text = base64.urlsafe_b64decode(b64).decode("utf-8")
    return json.loads(text)


def redact_sensitive(text: str) -> str:
    text = re.sub(r"\b([0-9A-Fa-f]{2}:[0-9A-Fa-f]{2}:[0-9A-Fa-f]{2}):[0-9A-Fa-f]{2}:[0-9A-Fa-f]{2}:[0-9A-Fa-f]{2}\b", r"\1:**:**:**", text)
    text = re.sub(r"\b(\d{1,3}\.\d{1,3})\.\d{1,3}\.\d{1,3}\b", r"\1.***.***", text)
    text = re.sub(r"(https?://[^\s/]+/(?:api/webhooks|services|hooks)/)[^\s\"']+", r"\1[REDACTED]", text, flags=re.I)
    text = re.sub(r"((?:ssid|password|pass|token|secret)\s*[:=]\s*)([^\s,;]+)", r"\1[REDACTED]", text, flags=re.I)
    return text


def build_support_bundle(
    version: str,
    mode_label: str,
    ports: list[ComPortInfo],
    chip_info: EspChipInfo | None,
    settings: BoardFlashSettings,
    logs: list[str],
    redact: bool = True,
) -> str:
    lines = [
        "=== SPARKLET WINDOWS 11 SUPPORT BUNDLE ===",
        f"App: Sparklet v{version} ({mode_label})",
        "License: GPL-3.0-or-later",
        f"Flash Profile: {settings.summary_line()}",
        f"Probed Target: {chip_info.summary_line() if chip_info else 'None'}",
        "",
        "--- COM / USB SERIAL PORTS ---",
    ]
    if not ports:
        lines.append("No COM ports detected. Check USB-C data cable and CP210x/CH340 Windows driver.")
    else:
        for p in ports:
            lines.append(f"• {p.port} — {p.description} ({p.bridge_label}, {p.vid_pid_hex})")
    lines.append("")
    lines.append("--- RECENT TERMINAL LOGS ---")
    lines.extend(logs[-120:])
    raw = "\n".join(lines)
    return redact_sensitive(raw) if redact else raw


def detect_webhook_format(url: str) -> str:
    low = url.strip().lower()
    if "discord.com/api/webhooks" in low or "discordapp.com/api/webhooks" in low:
        return "Discord"
    if "hooks.slack.com" in low:
        return "Slack"
    if "ntfy.sh/" in low:
        return "ntfy.sh"
    return "Generic JSON"


def send_webhook(url: str, title: str, message: str, chip: str, success: bool) -> int:
    fmt = detect_webhook_format(url)
    icon = "✅" if success else "⚠️"
    headers = {"User-Agent": "Sparklet-Win-Webhook/0.8"}
    if fmt == "Discord":
        headers["Content-Type"] = "application/json; charset=utf-8"
        body = json.dumps({"content": f"{icon} **{title}** ({chip})\n{message}"}).encode("utf-8")
    elif fmt == "Slack":
        headers["Content-Type"] = "application/json; charset=utf-8"
        body = json.dumps({"text": f"{icon} *{title}* ({chip}) — {message}"}).encode("utf-8")
    elif fmt == "ntfy.sh":
        headers["Content-Type"] = "text/plain; charset=utf-8"
        headers["Title"] = title
        body = f"{title} ({chip}): {message}".encode("utf-8")
    else:
        headers["Content-Type"] = "application/json; charset=utf-8"
        body = json.dumps({"event": "sparklet_flash", "title": title, "message": message, "chip": chip, "success": success}).encode("utf-8")
    req = urllib.request.Request(url.strip(), data=body, method="POST", headers=headers)
    with urllib.request.urlopen(req, timeout=10) as resp:
        return int(resp.status)
