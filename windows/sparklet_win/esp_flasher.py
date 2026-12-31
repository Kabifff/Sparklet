# SPDX-License-Identifier: GPL-3.0-or-later
"""Pure-Python Espressif SLIP ROM bootloader flasher for Windows 11 COM ports."""

from __future__ import annotations

import hashlib
import json
import struct
import time
import zlib
from dataclasses import dataclass
from typing import Callable, Protocol

try:
    import serial
    from serial.tools import list_ports
except ImportError:  # pragma: no cover - allows headless unit tests without pyserial
    serial = None
    list_ports = None


SLIP_END = 0xC0
SLIP_ESC = 0xDB
SLIP_ESC_END = 0xDC
SLIP_ESC_ESC = 0xDD

DIR_REQUEST = 0x00
DIR_RESPONSE = 0x01

CMD_FLASH_BEGIN = 0x02
CMD_FLASH_DATA = 0x03
CMD_FLASH_END = 0x04
CMD_MEM_BEGIN = 0x05
CMD_MEM_END = 0x06
CMD_MEM_DATA = 0x07
CMD_SYNC = 0x08
CMD_READ_REG = 0x0A
CMD_SPI_ATTACH = 0x0D
CMD_READ_FLASH_SLOW = 0x0E
CMD_CHANGE_BAUDRATE = 0x0F
CMD_FLASH_DEFL_BEGIN = 0x10
CMD_FLASH_DEFL_DATA = 0x11
CMD_FLASH_DEFL_END = 0x12
CMD_SPI_FLASH_MD5 = 0x13

CHIP_DETECT_MAGIC_REG = 0x40001000
FLASH_WRITE_SIZE = 0x4000
RAM_BLOCK_SIZE = 0x1800
NVS_DEFAULT_OFFSET = 0x9000
NVS_DEFAULT_SIZE = 0x5000
CHECKSUM_MAGIC = 0xEF

SYNC_PAYLOAD = bytes([0x07, 0x07, 0x12, 0x20]) + bytes([0x55] * 32)

CHIP_MAGICS: dict[int, str] = {
    0x00F01D83: "ESP32",
    0x000007C6: "ESP32-S2",
    0x00000009: "ESP32-S3",
    0x6F51306F: "ESP32-C2",
    0x7C41A06F: "ESP32-C2",
    0x6921506F: "ESP32-C3",
    0x1B31506F: "ESP32-C3",
    0x4881606F: "ESP32-C3",
    0x4361606F: "ESP32-C3",
    0x1101406F: "ESP32-C5",
    0x2CE0806F: "ESP32-C6",
    0x33F0206F: "ESP32-C61",
    0xD7B73E80: "ESP32-H2",
    0x0ADDBAD0: "ESP32-P4",
    0xFFF0C101: "ESP8266",
}

EFUSE_MAC_REGS: dict[str, tuple[int, int]] = {
    "ESP32": (0x3FF5A004, 0x3FF5A008),
    "ESP32-S2": (0x3F41A044, 0x3F41A048),
    "ESP32-S3": (0x60007044, 0x60007048),
    "ESP32-C2": (0x60008840, 0x60008844),
    "ESP32-C3": (0x60008844, 0x60008848),
    "ESP32-C5": (0x600B4844, 0x600B4848),
    "ESP32-C6": (0x600B0844, 0x600B0848),
    "ESP32-C61": (0x600B4844, 0x600B4848),
    "ESP32-H2": (0x600B0844, 0x600B4848),
    "ESP32-P4": (0x5012D044, 0x5012D048),
    "ESP8266": (0x3FF00050, 0x3FF00054),
}

KNOWN_ESP_VIDS: dict[int, str] = {
    0x303A: "Espressif USB-JTAG/CDC",
    0x10C4: "Silicon Labs CP210x",
    0x1A86: "WCH CH340/CH9102",
    0x0403: "FTDI USB-UART",
}


class EspFlashError(RuntimeError):
    """Raised on Espressif ROM protocol or serial link failures."""


@dataclass
class ComPortInfo:
    port: str
    description: str
    bridge_label: str
    vid: int | None
    pid: int | None
    is_native_esp_usb: bool

    @property
    def vid_pid_hex(self) -> str:
        if self.vid is None or self.pid is None:
            return "COM Port"
        return f"VID:0x{self.vid:04X} PID:0x{self.pid:04X}"


@dataclass
class EspChipInfo:
    chip_family: str
    magic_hex: str
    mac_address: str = "Unknown"
    flash_size_mb: int | None = None

    def summary_line(self) -> str:
        flash = f"{self.flash_size_mb}MB Flash" if self.flash_size_mb else "Flash auto"
        return f"{self.chip_family} • MAC {self.mac_address} • {flash}"


@dataclass
class FlashSegmentImage:
    label: str
    flash_offset: int
    data: bytes


@dataclass
class BoardFlashSettings:
    flash_mode: str = "AUTO"       # AUTO, QIO, QOUT, DIO, DOUT
    flash_freq: str = "AUTO"       # AUTO, 80 MHz, 40 MHz, 26 MHz, 20 MHz
    flash_size: str = "AUTO"       # AUTO, 1 MB, 2 MB, 4 MB, 8 MB, 16 MB, 32 MB
    baud_rate: int = 460800
    request_full_erase: bool = False
    auto_reset_after_flash: bool = True
    auto_reset_delay_ms: int = 250

    @property
    def has_header_overrides(self) -> bool:
        return self.flash_mode != "AUTO" or self.flash_freq != "AUTO" or self.flash_size != "AUTO"

    def summary_line(self) -> str:
        parts = []
        if self.flash_mode != "AUTO":
            parts.append(self.flash_mode)
        if self.flash_freq != "AUTO":
            parts.append(self.flash_freq)
        if self.flash_size != "AUTO":
            parts.append(self.flash_size)
        parts.append(f"{self.baud_rate // 1000}k baud")
        if self.request_full_erase:
            parts.append("Full Erase")
        if not self.auto_reset_after_flash:
            parts.append("Hold Reset")
        return " • ".join(parts)


class SerialTransport(Protocol):
    @property
    def is_native_esp_usb(self) -> bool: ...
    def set_baud_rate(self, baud: int) -> None: ...
    def set_dtr(self, enabled: bool) -> None: ...
    def set_rts(self, enabled: bool) -> None: ...
    def purge_input(self) -> None: ...
    def write(self, data: bytes) -> None: ...
    def read(self, max_bytes: int, timeout_s: float) -> bytes: ...
    def close(self) -> None: ...


class PySerialTransport:
    """Windows / cross-platform serial transport backed by pyserial."""

    def __init__(self, port: str, baud_rate: int = 115200, is_native_esp_usb: bool = False) -> None:
        if serial is None:
            raise EspFlashError("pyserial is not installed.")
        self._is_native = is_native_esp_usb
        self._ser = serial.Serial()
        self._ser.port = port
        self._ser.baudrate = baud_rate
        self._ser.bytesize = serial.EIGHTBITS
        self._ser.parity = serial.PARITY_NONE
        self._ser.stopbits = serial.STOPBITS_1
        self._ser.timeout = 0.25
        self._ser.write_timeout = 3.0
        self._ser.dtr = False
        self._ser.rts = False
        self._ser.open()

    @property
    def is_native_esp_usb(self) -> bool:
        return self._is_native

    def set_baud_rate(self, baud: int) -> None:
        self._ser.baudrate = baud

    def set_dtr(self, enabled: bool) -> None:
        self._ser.dtr = enabled

    def set_rts(self, enabled: bool) -> None:
        self._ser.rts = enabled

    def purge_input(self) -> None:
        self._ser.reset_input_buffer()

    def write(self, data: bytes) -> None:
        self._ser.write(data)
        self._ser.flush()

    def read(self, max_bytes: int, timeout_s: float) -> bytes:
        self._ser.timeout = timeout_s
        return self._ser.read(max_bytes)

    def close(self) -> None:
        try:
            self._ser.close()
        except Exception:
            pass


def list_esp_com_ports() -> list[ComPortInfo]:
    """Enumerates Windows COM / USB serial ports, prioritizing known Espressif/UART bridges."""
    if list_ports is None:
        return []
    found: list[ComPortInfo] = []
    for info in list_ports.comports():
        bridge = KNOWN_ESP_VIDS.get(info.vid or -1, info.manufacturer or "USB Serial Port")
        found.append(
            ComPortInfo(
                port=info.device,
                description=info.description or info.device,
                bridge_label=bridge,
                vid=info.vid,
                pid=info.pid,
                is_native_esp_usb=(info.vid == 0x303A),
            )
        )
    found.sort(key=lambda p: (0 if (p.vid in KNOWN_ESP_VIDS) else 1, p.port))
    return found


def slip_encode(payload: bytes) -> bytes:
    out = bytearray([SLIP_END])
    for b in payload:
        if b == SLIP_END:
            out.extend((SLIP_ESC, SLIP_ESC_END))
        elif b == SLIP_ESC:
            out.extend((SLIP_ESC, SLIP_ESC_ESC))
        else:
            out.append(b)
    out.append(SLIP_END)
    return bytes(out)


class SlipFrameReader:
    def __init__(self) -> None:
        self._buf = bytearray()
        self._in_frame = False
        self._escaping = False

    def reset(self) -> None:
        self._buf.clear()
        self._in_frame = False
        self._escaping = False

    def feed(self, chunk: bytes) -> list[bytes]:
        frames: list[bytes] = []
        for b in chunk:
            if b == SLIP_END:
                if self._in_frame and self._buf:
                    frames.append(bytes(self._buf))
                    self._buf.clear()
                self._in_frame = True
                self._escaping = False
            elif self._in_frame:
                if self._escaping:
                    if b == SLIP_ESC_END:
                        self._buf.append(SLIP_END)
                    elif b == SLIP_ESC_ESC:
                        self._buf.append(SLIP_ESC)
                    self._escaping = False
                elif b == SLIP_ESC:
                    self._escaping = True
                else:
                    self._buf.append(b)
        return frames


def esp_checksum(data: bytes) -> int:
    acc = CHECKSUM_MAGIC
    for b in data:
        acc ^= b
    return acc & 0xFF


def detect_chip_from_magic(magic: int) -> str | None:
    return CHIP_MAGICS.get(magic & 0xFFFFFFFF)


def decode_mac_address(word0: int, word1: int) -> str:
    b = [
        (word1 >> 8) & 0xFF,
        word1 & 0xFF,
        (word0 >> 24) & 0xFF,
        (word0 >> 16) & 0xFF,
        (word0 >> 8) & 0xFF,
        word0 & 0xFF,
    ]
    return ":".join(f"{x:02X}" for x in b)


def apply_board_header_overrides(data: bytes, flash_offset: int, settings: BoardFlashSettings) -> bytes:
    """Patches 0xE9 SPI flash mode/size/freq bytes and recalculates appended ESP-IDF SHA-256."""
    if not settings.has_header_overrides or len(data) < 24:
        return data
    if data[0] == 0xE9:
        pos = 0
    elif flash_offset == 0 and len(data) > 0x1018 and data[0x1000] == 0xE9:
        pos = 0x1000
    else:
        return data

    mode_map = {"QIO": 0, "QOUT": 1, "DIO": 2, "DOUT": 3}
    size_map = {"1 MB": 0, "2 MB": 1, "4 MB": 2, "8 MB": 3, "16 MB": 4, "32 MB": 5}
    freq_map = {"40 MHz": 0x0, "26 MHz": 0x1, "20 MHz": 0x2, "80 MHz": 0xF}

    patched = bytearray(data)
    if settings.flash_mode in mode_map:
        patched[pos + 2] = mode_map[settings.flash_mode]

    cur = patched[pos + 3]
    size_nib = size_map.get(settings.flash_size, (cur >> 4) & 0xF)
    freq_nib = freq_map.get(settings.flash_freq, cur & 0xF)
    patched[pos + 3] = ((size_nib & 0xF) << 4) | (freq_nib & 0xF)

    if pos == 0 and patched[23] == 1 and len(patched) > 56:
        digest = hashlib.sha256(patched[:-32]).digest()
        patched[-32:] = digest
    return bytes(patched)


def detect_segment_overlaps(segments: list[FlashSegmentImage]) -> list[str]:
    if len(segments) < 2:
        return []
    ordered = sorted(segments, key=lambda s: s.flash_offset)
    overlaps: list[str] = []
    for a, b in zip(ordered, ordered[1:]):
        a_end = a.flash_offset + len(a.data)
        if a_end > b.flash_offset:
            overlaps.append(
                f"Address overlap: '{a.label}' (0x{a.flash_offset:X}..0x{a_end:X}) "
                f"collides with '{b.label}' (0x{b.flash_offset:X}..0x{b.flash_offset + len(b.data):X})."
            )
    return overlaps


def parse_ram_stub_json(raw_json: str) -> dict[str, object]:
    import base64

    obj = json.loads(raw_json)
    return {
        "entry": int(obj["entry"]),
        "text_start": int(obj["text_start"]),
        "text_bytes": base64.b64decode(obj["text"]),
        "data_start": int(obj.get("data_start", 0)),
        "data_bytes": base64.b64decode(obj["data"]) if obj.get("data") else b"",
    }


class EspToolFlasher:
    """Pure-Python Espressif ROM bootloader flasher over any SerialTransport."""

    def __init__(
        self,
        transport: SerialTransport,
        on_log: Callable[[str], None] = lambda _: None,
    ) -> None:
        self.transport = transport
        self.on_log = on_log
        self._reader = SlipFrameReader()
        self._pending_frames: list[bytes] = []

    def _next_frame(self, timeout_s: float) -> bytes | None:
        if self._pending_frames:
            return self._pending_frames.pop(0)
        deadline = time.monotonic() + timeout_s
        while time.monotonic() < deadline:
            chunk = self.transport.read(2048, timeout_s=min(0.25, max(0.05, deadline - time.monotonic())))
            if not chunk:
                continue
            frames = self._reader.feed(chunk)
            if frames:
                self._pending_frames.extend(frames)
                return self._pending_frames.pop(0)
        return None

    def _send_command(self, cmd: int, payload: bytes = b"", checksum: int = 0, timeout_s: float = 3.0) -> tuple[int, bytes]:
        pkt = struct.pack("<BBHI", DIR_REQUEST, cmd, len(payload), checksum) + payload
        self.transport.write(slip_encode(pkt))
        deadline = time.monotonic() + timeout_s
        while time.monotonic() < deadline:
            frame = self._next_frame(max(0.05, deadline - time.monotonic()))
            if frame is None:
                continue
            if len(frame) < 8 or frame[0] != DIR_RESPONSE:
                continue
            resp_cmd = frame[1]
            data_size = struct.unpack_from("<H", frame, 2)[0]
            value = struct.unpack_from("<I", frame, 4)[0]
            body = frame[8 : 8 + data_size]
            if resp_cmd != cmd:
                continue
            status_idx = len(body) - 4 if len(body) >= 4 else (len(body) - 2 if len(body) >= 2 else -1)
            if status_idx >= 0 and body[status_idx] != 0:
                err_code = body[status_idx + 1]
                raise EspFlashError(f"ESP32 ROM error 0x{err_code:02X} on cmd 0x{cmd:02X}")
            return value, body
        raise EspFlashError(f"Timed out waiting for ESP32 response to cmd 0x{cmd:02X}")

    def enter_bootloader(self, manual_boot_mode: bool = False) -> None:
        self._reader.reset()
        self._pending_frames.clear()
        if manual_boot_mode:
            self.on_log("Manual Boot Mode active — skipping DTR/RTS pulse (hold BOOT + tap RESET).")
            self.transport.purge_input()
            return
        if self.transport.is_native_esp_usb:
            self.transport.set_rts(False)
            self.transport.set_dtr(False)
            time.sleep(0.08)
            self.transport.set_dtr(True)
            self.transport.set_rts(False)
            time.sleep(0.08)
            self.transport.set_rts(True)
            self.transport.set_dtr(False)
            self.transport.set_rts(True)
            time.sleep(0.10)
            self.transport.set_dtr(False)
            self.transport.set_rts(False)
        else:
            self.transport.set_dtr(False)
            self.transport.set_rts(True)
            time.sleep(0.10)
            self.transport.set_dtr(True)
            self.transport.set_rts(False)
            time.sleep(0.06)
            self.transport.set_dtr(False)
        time.sleep(0.05)
        self.transport.purge_input()

    def hard_reset(self) -> None:
        self.transport.set_dtr(False)
        self.transport.set_rts(True)
        time.sleep(0.10)
        self.transport.set_rts(False)

    def sync(self, max_attempts: int = 10) -> None:
        last_err: Exception | None = None
        for _ in range(max_attempts):
            try:
                self._send_command(CMD_SYNC, SYNC_PAYLOAD, timeout_s=0.45)
                # Drain any extra sync echoes
                self.transport.purge_input()
                return
            except Exception as exc:
                last_err = exc
                time.sleep(0.08)
        raise EspFlashError(f"Failed to SYNC with ESP32 bootloader: {last_err}")

    def read_reg(self, addr: int) -> int:
        val, _ = self._send_command(CMD_READ_REG, struct.pack("<I", addr), timeout_s=1.5)
        return val

    def probe_chip_info(self, manual_boot_mode: bool = False) -> EspChipInfo:
        self.enter_bootloader(manual_boot_mode)
        self.sync(max_attempts=25 if manual_boot_mode else 10)
        magic = self.read_reg(CHIP_DETECT_MAGIC_REG)
        family = detect_chip_from_magic(magic) or "ESP32"
        mac = "Unknown"
        if family in EFUSE_MAC_REGS:
            w0_addr, w1_addr = EFUSE_MAC_REGS[family]
            try:
                mac = decode_mac_address(self.read_reg(w0_addr), self.read_reg(w1_addr))
            except Exception:
                pass
        info = EspChipInfo(chip_family=family, magic_hex=f"0x{magic:08X}", mac_address=mac)
        self.on_log(f"Probed: {info.summary_line()} ★")
        return info

    def upload_ram_stub(self, stub: dict[str, object]) -> None:
        for name, start_key, data_key in (("text", "text_start", "text_bytes"), ("data", "data_start", "data_bytes")):
            raw = stub[data_key]
            assert isinstance(raw, bytes)
            if not raw:
                continue
            start_addr = int(stub[start_key])  # type: ignore[arg-type]
            num_blocks = (len(raw) + RAM_BLOCK_SIZE - 1) // RAM_BLOCK_SIZE
            self._send_command(
                CMD_MEM_BEGIN,
                struct.pack("<IIII", len(raw), num_blocks, RAM_BLOCK_SIZE, start_addr),
                timeout_s=3.0,
            )
            for seq in range(num_blocks):
                chunk = raw[seq * RAM_BLOCK_SIZE : (seq + 1) * RAM_BLOCK_SIZE]
                payload = struct.pack("<IIII", len(chunk), seq, 0, 0) + chunk
                self._send_command(CMD_MEM_DATA, payload, checksum=esp_checksum(chunk), timeout_s=3.0)
            self.on_log(f"Uploaded RAM stub {name} ({len(raw)} B)")

        self._send_command(CMD_MEM_END, struct.pack("<II", 0, int(stub["entry"])), timeout_s=2.0)  # type: ignore[arg-type]
        deadline = time.monotonic() + 3.0
        while time.monotonic() < deadline:
            frame = self._next_frame(max(0.05, deadline - time.monotonic()))
            if frame == b"OHAI":
                self.on_log("RAM flasher stub running (OHAI) ★")
                return
        raise EspFlashError("RAM stub did not emit OHAI greeting after MEM_END.")

    def read_flash_region(
        self,
        start_offset: int,
        size_bytes: int,
        manual_boot_mode: bool = False,
        on_progress: Callable[[float, str], None] = lambda *_: None,
    ) -> tuple[EspChipInfo, bytes]:
        info = self.probe_chip_info(manual_boot_mode)
        self._send_command(CMD_SPI_ATTACH, struct.pack("<II", 0, 0), timeout_s=3.0)
        out = bytearray()
        offset = 0
        while offset < size_bytes:
            chunk_len = min(64, size_bytes - offset)
            _, body = self._send_command(
                CMD_READ_FLASH_SLOW,
                struct.pack("<II", start_offset + offset, chunk_len),
                timeout_s=3.0,
            )
            data_len = min(chunk_len, max(0, len(body) - 4))
            if data_len <= 0:
                raise EspFlashError(f"READ_FLASH_SLOW returned empty data at 0x{start_offset + offset:X}")
            out.extend(body[:data_len])
            offset += data_len
            if offset % 1024 == 0 or offset >= size_bytes:
                on_progress(offset / float(max(1, size_bytes)), f"Reading flash {offset // 1024}/{size_bytes // 1024} KB...")
        self.hard_reset()
        return info, bytes(out)

    def erase_region(
        self,
        start_offset: int,
        size_bytes: int,
        label: str,
        manual_boot_mode: bool = False,
    ) -> EspChipInfo:
        info = self.probe_chip_info(manual_boot_mode)
        self._send_command(CMD_SPI_ATTACH, struct.pack("<II", 0, 0), timeout_s=3.0)
        self.on_log(f"Erasing {label} ({size_bytes // 1024} KB @ 0x{start_offset:X})...")
        self._send_command(
            CMD_FLASH_BEGIN,
            struct.pack("<IIII", size_bytes, 0, FLASH_WRITE_SIZE, start_offset),
            timeout_s=45.0,
        )
        self.hard_reset()
        self.on_log(f"Erased {label} ★")
        return info

    def flash_segments(
        self,
        segments: list[FlashSegmentImage],
        settings: BoardFlashSettings | None = None,
        erase_nvs_first: bool = False,
        verify_md5: bool = True,
        manual_boot_mode: bool = False,
        ram_stub: dict[str, object] | None = None,
        on_progress: Callable[[float, str], None] = lambda *_: None,
        is_cancelled: Callable[[], bool] = lambda: False,
    ) -> tuple[EspChipInfo, bool]:
        if not segments:
            raise EspFlashError("No firmware segments supplied.")
        overlaps = detect_segment_overlaps(segments)
        if overlaps:
            raise EspFlashError(overlaps[0])

        cfg = settings or BoardFlashSettings()
        prepared = [
            FlashSegmentImage(
                s.label,
                s.flash_offset,
                apply_board_header_overrides(s.data, s.flash_offset, cfg) if cfg.has_header_overrides else s.data,
            )
            for s in segments
        ]

        on_progress(0.05, "Connecting to ESP32 ROM bootloader...")
        info = self.probe_chip_info(manual_boot_mode)

        if ram_stub:
            self.upload_ram_stub(ram_stub)
        else:
            self._send_command(CMD_SPI_ATTACH, struct.pack("<II", 0, 0), timeout_s=3.0)

        if cfg.request_full_erase:
            erase_bytes = (info.flash_size_mb or 4) * 1024 * 1024
            self.on_log(f"Full SPI Flash Erase ({erase_bytes // (1024 * 1024)} MB)...")
            self._send_command(CMD_FLASH_BEGIN, struct.pack("<IIII", erase_bytes, 0, FLASH_WRITE_SIZE, 0), timeout_s=45.0)
        elif erase_nvs_first:
            self.on_log("Wiping NVS partition (0x9000, 20 KB)...")
            self._send_command(
                CMD_FLASH_BEGIN,
                struct.pack("<IIII", NVS_DEFAULT_SIZE, 0, FLASH_WRITE_SIZE, NVS_DEFAULT_OFFSET),
                timeout_s=12.0,
            )

        if not self.transport.is_native_esp_usb and cfg.baud_rate > 115200:
            try:
                self._send_command(CMD_CHANGE_BAUDRATE, struct.pack("<II", cfg.baud_rate, 0), timeout_s=2.0)
                self.transport.set_baud_rate(cfg.baud_rate)
                time.sleep(0.05)
                self.on_log(f"Switched flash baud to {cfg.baud_rate}")
            except Exception as exc:
                self.on_log(f"Baud step-up skipped ({exc}); staying at 115200")

        total_bytes = max(1, sum(len(s.data) for s in prepared))
        written_before = 0

        for idx, seg in enumerate(prepared):
            if is_cancelled():
                raise EspFlashError("Flashing canceled by user.")
            compressed = zlib.compress(seg.data, level=6)
            num_blocks = (len(compressed) + FLASH_WRITE_SIZE - 1) // FLASH_WRITE_SIZE
            self.on_log(f"[{idx + 1}/{len(prepared)}] Writing {seg.label} ({len(seg.data)} B) -> 0x{seg.flash_offset:X}")
            self._send_command(
                CMD_FLASH_DEFL_BEGIN,
                struct.pack("<IIII", len(seg.data), num_blocks, FLASH_WRITE_SIZE, seg.flash_offset),
                timeout_s=20.0,
            )
            for seq in range(num_blocks):
                if is_cancelled():
                    raise EspFlashError("Flashing canceled by user.")
                chunk = compressed[seq * FLASH_WRITE_SIZE : (seq + 1) * FLASH_WRITE_SIZE]
                payload = struct.pack("<IIII", len(chunk), seq, 0, 0) + chunk
                self._send_command(CMD_FLASH_DEFL_DATA, payload, checksum=esp_checksum(chunk), timeout_s=10.0)
                part_frac = (seq + 1) / float(max(1, num_blocks))
                overall = 0.12 + ((written_before + part_frac * len(seg.data)) / total_bytes) * 0.80
                on_progress(overall, f"Flashing {seg.label} ({int(part_frac * 100)}%)...")
            written_before += len(seg.data)

        md5_ok = False
        if verify_md5:
            on_progress(0.94, "Verifying SPI_FLASH_MD5...")
            verified = 0
            for seg in prepared:
                expected = hashlib.md5(seg.data).hexdigest()
                try:
                    _, body = self._send_command(
                        CMD_SPI_FLASH_MD5,
                        struct.pack("<IIII", seg.flash_offset, len(seg.data), 0, 0),
                        timeout_s=15.0,
                    )
                    actual = None
                    if len(body) >= 34:
                        cand = body[:32].decode("ascii", errors="ignore").lower()
                        if len(cand) == 32 and all(c in "0123456789abcdef" for c in cand):
                            actual = cand
                    if actual is None and len(body) >= 18:
                        actual = body[:16].hex()
                    if actual and actual != expected:
                        raise EspFlashError(f"MD5 mismatch on {seg.label}: expected {expected}, got {actual}")
                    if actual:
                        verified += 1
                except EspFlashError:
                    raise
                except Exception:
                    pass
            md5_ok = verified == len(prepared)

        self._send_command(CMD_FLASH_DEFL_END, struct.pack("<I", 1), timeout_s=3.0)

        if cfg.auto_reset_after_flash:
            if cfg.auto_reset_delay_ms > 0:
                time.sleep(min(5.0, cfg.auto_reset_delay_ms / 1000.0))
            self.hard_reset()

        on_progress(1.0, "Flash complete ★")
        return info, md5_ok
