# SPDX-License-Identifier: GPL-3.0-or-later
"""Unit tests for Sparklet Windows 11 flasher, catalog, storage, and lab engine."""

from __future__ import annotations

import base64
import hashlib
import io
import json
import struct
import sys
import tempfile
import unittest
import zipfile
import zlib
from pathlib import Path

WIN_DIR = Path(__file__).resolve().parent.parent
if str(WIN_DIR) not in sys.path:
    sys.path.insert(0, str(WIN_DIR))

from sparklet_win.catalog import CatalogManager, extract_zip_entry, parse_offset_int, resolved_segments
from sparklet_win.esp_flasher import (
    CHIP_DETECT_MAGIC_REG,
    CMD_CHANGE_BAUDRATE,
    CMD_FLASH_BEGIN,
    CMD_FLASH_DEFL_BEGIN,
    CMD_FLASH_DEFL_DATA,
    CMD_FLASH_DEFL_END,
    CMD_MEM_BEGIN,
    CMD_MEM_DATA,
    CMD_MEM_END,
    CMD_READ_FLASH_SLOW,
    CMD_READ_REG,
    CMD_SPI_ATTACH,
    CMD_SPI_FLASH_MD5,
    CMD_SYNC,
    DIR_RESPONSE,
    BoardFlashSettings,
    ComPortInfo,
    EspChipInfo,
    EspFlashError,
    EspToolFlasher,
    FlashSegmentImage,
    SlipFrameReader,
    apply_board_header_overrides,
    decode_mac_address,
    detect_chip_from_magic,
    detect_segment_overlaps,
    esp_checksum,
    parse_ram_stub_json,
    slip_encode,
)
from sparklet_win.lab_tools import (
    analyze_esp_binary,
    build_support_bundle,
    compute_arduino_ota_auth,
    decode_profile_input,
    detect_webhook_format,
    encode_partition_entry,
    encode_profile_deeplink,
    export_geojson,
    export_kml,
    inspect_filesystem_dump,
    merge_segments_for_sd,
    parse_partition_table,
    parse_plotter_line,
    parse_telemetry_text,
    redact_sensitive,
)
from sparklet_win.storage import SparkletStore, detect_portable_mode


class MockEspRomTransport:
    """In-memory Espressif ROM bootloader emulator for protocol round-trip tests."""

    def __init__(self, chip_magic: int = 0x00000009, flash_memory: bytes = b"") -> None:
        self.chip_magic = chip_magic
        self.flash_memory = bytearray(flash_memory)
        self.is_native_esp_usb = False
        self.baud = 115200
        self.dtr_history: list[bool] = []
        self.rts_history: list[bool] = []
        self.commands_seen: list[int] = []
        self._rx_queue = bytearray()
        self._reader = SlipFrameReader()
        self._defl_offset = 0
        self._defl_buf = bytearray()

    def set_baud_rate(self, baud: int) -> None:
        self.baud = baud

    def set_dtr(self, enabled: bool) -> None:
        self.dtr_history.append(enabled)

    def set_rts(self, enabled: bool) -> None:
        self.rts_history.append(enabled)

    def purge_input(self) -> None:
        pass

    def close(self) -> None:
        pass

    def _enqueue_response(self, cmd: int, value: int = 0, data: bytes = b"") -> None:
        body = data + bytes([0, 0, 0, 0])
        pkt = struct.pack("<BBHI", DIR_RESPONSE, cmd, len(body), value) + body
        self._rx_queue.extend(slip_encode(pkt))

    def write(self, data: bytes) -> None:
        for frame in self._reader.feed(data):
            if len(frame) < 8:
                continue
            cmd = frame[1]
            payload = frame[8:]
            self.commands_seen.append(cmd)
            if cmd == CMD_SYNC:
                self._enqueue_response(cmd, 0)
            elif cmd == CMD_READ_REG:
                addr = struct.unpack_from("<I", payload, 0)[0]
                if addr == CHIP_DETECT_MAGIC_REG:
                    self._enqueue_response(cmd, self.chip_magic)
                else:
                    self._enqueue_response(cmd, 0xAABBCCDD)
            elif cmd in (CMD_SPI_ATTACH, CMD_CHANGE_BAUDRATE, CMD_FLASH_BEGIN, CMD_MEM_BEGIN, CMD_MEM_DATA):
                self._enqueue_response(cmd, 0)
            elif cmd == CMD_MEM_END:
                self._enqueue_response(cmd, 0)
                self._rx_queue.extend(slip_encode(b"OHAI"))
            elif cmd == CMD_FLASH_DEFL_BEGIN:
                _, _, _, self._defl_offset = struct.unpack_from("<IIII", payload, 0)
                self._defl_buf.clear()
                self._enqueue_response(cmd, 0)
            elif cmd == CMD_FLASH_DEFL_DATA:
                self._defl_buf.extend(payload[16:])
                self._enqueue_response(cmd, 0)
            elif cmd == CMD_FLASH_DEFL_END:
                if self._defl_buf:
                    raw = zlib.decompress(bytes(self._defl_buf))
                    end = self._defl_offset + len(raw)
                    if len(self.flash_memory) < end:
                        self.flash_memory.extend(b"\xff" * (end - len(self.flash_memory)))
                    self.flash_memory[self._defl_offset : end] = raw
                    self._defl_buf.clear()
                self._enqueue_response(cmd, 0)
            elif cmd == CMD_SPI_FLASH_MD5:
                off, size = struct.unpack_from("<II", payload, 0)
                # Flush current compressed buffer before MD5 check (real ROM writes on each chunk)
                if self._defl_buf:
                    raw = zlib.decompress(bytes(self._defl_buf))
                    end = self._defl_offset + len(raw)
                    if len(self.flash_memory) < end:
                        self.flash_memory.extend(b"\xff" * (end - len(self.flash_memory)))
                    self.flash_memory[self._defl_offset : end] = raw
                    self._defl_buf.clear()
                digest = hashlib.md5(bytes(self.flash_memory[off : off + size])).hexdigest().encode("ascii")
                self._enqueue_response(cmd, 0, digest)
            elif cmd == CMD_READ_FLASH_SLOW:
                off, size = struct.unpack_from("<II", payload, 0)
                chunk = bytes(self.flash_memory[off : off + size]).ljust(size, b"\xff")
                self._enqueue_response(cmd, 0, chunk)

    def read(self, max_bytes: int, timeout_s: float) -> bytes:
        out = bytes(self._rx_queue[:max_bytes])
        del self._rx_queue[:max_bytes]
        return out


class SparkletWindowsTests(unittest.TestCase):
    def test_slip_roundtrip_and_checksum(self) -> None:
        raw = bytes([0x00, 0xC0, 0xDB, 0x55, 0xC0, 0xDB, 0xFF])
        encoded = slip_encode(raw)
        reader = SlipFrameReader()
        frames = reader.feed(encoded[:4]) + reader.feed(encoded[4:])
        self.assertEqual(frames, [raw])
        self.assertEqual(esp_checksum(b"\x01\x02\x03"), 0xEF ^ 0x01 ^ 0x02 ^ 0x03)

    def test_chip_magics_and_mac_decode(self) -> None:
        self.assertEqual(detect_chip_from_magic(0x00F01D83), "ESP32")
        self.assertEqual(detect_chip_from_magic(0x00000009), "ESP32-S3")
        self.assertEqual(detect_chip_from_magic(0x2CE0806F), "ESP32-C6")
        self.assertEqual(detect_chip_from_magic(0x0ADDBAD0), "ESP32-P4")
        self.assertEqual(decode_mac_address(0x11223344, 0x0000AA55), "AA:55:11:22:33:44")

    def test_board_header_override_and_sha256(self) -> None:
        img = bytearray(128)
        img[0] = 0xE9
        img[2] = 2  # DIO
        img[3] = 0x20  # 4MB, 40MHz
        img[23] = 1  # SHA-256 appended
        img[-32:] = hashlib.sha256(img[:-32]).digest()
        settings = BoardFlashSettings(flash_mode="QIO", flash_freq="80 MHz", flash_size="16 MB")
        patched = apply_board_header_overrides(bytes(img), 0x10000, settings)
        self.assertEqual(patched[2], 0)  # QIO
        self.assertEqual(patched[3], 0x4F)  # 16MB (4) + 80MHz (F)
        self.assertEqual(patched[-32:], hashlib.sha256(patched[:-32]).digest())

    def test_overlap_detection_and_sd_merger(self) -> None:
        seg_a = FlashSegmentImage("boot", 0x1000, b"\xAA" * 0x1000)
        seg_b = FlashSegmentImage("part", 0x1800, b"\xBB" * 0x200)
        self.assertTrue(detect_segment_overlaps([seg_a, seg_b]))

        clean_b = FlashSegmentImage("part", 0x2000, b"\xBB" * 16)
        merged = merge_segments_for_sd([seg_a, clean_b])
        self.assertEqual(len(merged), 0x2010)
        self.assertEqual(merged[0x0], 0xFF)
        self.assertEqual(merged[0x1000], 0xAA)
        self.assertEqual(merged[0x2000], 0xBB)

    def test_mock_rom_flash_md5_manual_boot_and_ram_stub(self) -> None:
        transport = MockEspRomTransport(chip_magic=0x00000009)
        flasher = EspToolFlasher(transport)
        payload = bytes(range(256)) * 4
        stub = parse_ram_stub_json(
            json.dumps(
                {
                    "entry": 0x40080000,
                    "text_start": 0x40080000,
                    "text": base64.b64encode(b"\x01\x02\x03\x04").decode(),
                    "data_start": 0x3FFB0000,
                    "data": base64.b64encode(b"\x05\x06").decode(),
                }
            )
        )
        info, md5_ok = flasher.flash_segments(
            [FlashSegmentImage("app", 0x10000, payload)],
            settings=BoardFlashSettings(baud_rate=460800, auto_reset_after_flash=False),
            verify_md5=True,
            manual_boot_mode=True,
            ram_stub=stub,
        )
        self.assertEqual(info.chip_family, "ESP32-S3")
        self.assertTrue(md5_ok)
        self.assertEqual(transport.dtr_history, [])  # Manual boot skipped DTR/RTS pulse
        self.assertIn(CMD_MEM_END, transport.commands_seen)
        self.assertEqual(bytes(transport.flash_memory[0x10000 : 0x10000 + len(payload)]), payload)

    def test_partition_table_and_binary_analyzer(self) -> None:
        pt_bytes = (
            encode_partition_entry(1, 2, 0x9000, 0x5000, "nvs")
            + encode_partition_entry(0, 0x10, 0x10000, 0x1E0000, "ota_0")
            + b"\xEB\xEB" + b"\xFF" * 30
        )
        table = parse_partition_table(pt_bytes)
        self.assertEqual(len(table.entries), 2)
        self.assertEqual(table.entries[0].label, "nvs")
        self.assertEqual(table.entries[1].subtype_name, "ota_0")

        # Test reading partition table via mock ROM
        mem = bytearray(b"\xff" * 0x9000)
        mem[0x8000 : 0x8000 + len(pt_bytes)] = pt_bytes
        tr = MockEspRomTransport(flash_memory=bytes(mem))
        _, dumped = EspToolFlasher(tr).read_flash_region(0x8000, 0x80, manual_boot_mode=True)
        self.assertEqual(len(parse_partition_table(dumped).entries), 2)

        # Binary analyzer with ESP-IDF app desc
        img = bytearray(512)
        img[0] = 0xE9
        img[2] = 2
        img[3] = 0x2F
        struct.pack_into("<H", img, 12, 0x0009)  # ESP32-S3
        img[32:36] = b"\x32\x54\xcd\xab"
        img[48:54] = b"v1.2.3"
        img[80:88] = b"SparkApp"
        info = analyze_esp_binary(bytes(img))
        self.assertTrue(info.is_valid_esp_image)
        self.assertEqual(info.chip_from_header, "ESP32-S3")
        self.assertEqual(info.project_name, "SparkApp")
        self.assertEqual(info.app_version, "v1.2.3")

    def test_filesystem_inspector_nvs_spiffs_littlefs(self) -> None:
        # LittleFS
        lfs = bytearray(4096)
        lfs[8:16] = b"littlefs"
        lfs[128:139] = b"config.json"
        rep_lfs = inspect_filesystem_dump(bytes(lfs))
        self.assertEqual(rep_lfs.fs_type, "LittleFS")
        self.assertEqual(rep_lfs.entries[0].name, "config.json")

        # NVS
        nvs = bytearray(b"\xff" * 4096)
        struct.pack_into("<I", nvs, 0, 0xFFFFFFFE)
        nvs[32] = 0xFE  # entry 0 = written (0b10)
        nvs[64] = 0  # namespace record
        nvs[65] = 0x01
        nvs[66] = 1
        nvs[72:77] = b"wifi\x00"
        nvs[88] = 1
        rep_nvs = inspect_filesystem_dump(bytes(nvs))
        self.assertEqual(rep_nvs.fs_type, "ESP-IDF NVS")
        self.assertEqual(rep_nvs.entries[0].name, "[NS] wifi")

        # SPIFFS
        spiffs = bytearray(b"\xff" * 512)
        struct.pack_into("<HH", spiffs, 0, 0x8001, 0)
        spiffs[4] = 0x7F
        struct.pack_into("<I", spiffs, 5, 42)
        spiffs[9] = 1
        spiffs[10:21] = b"/index.html"
        spiffs[21] = 0
        rep_spiffs = inspect_filesystem_dump(bytes(spiffs))
        self.assertEqual(rep_spiffs.fs_type, "SPIFFS")
        self.assertEqual(rep_spiffs.entries[0].name, "/index.html")

    def test_plotter_telemetry_ota_deeplink_redaction_and_webhook(self) -> None:
        self.assertEqual(parse_plotter_line("temp:24.5 rssi=-61"), {"temp": 24.5, "rssi": -61.0})
        self.assertEqual(parse_plotter_line("1.5, 2.5, 3.0"), {"CH1": 1.5, "CH2": 2.5, "CH3": 3.0})

        sample = (
            "WigleWifi-1.4\n"
            "MAC,SSID,AuthMode,FirstSeen,Channel,RSSI,CurrentLatitude,CurrentLongitude,AltitudeMeters,AccuracyMeters,Type\n"
            "AA:BB:CC:DD:EE:FF,SparkLab,[WPA2],2026-01-01,6,-54,37.7749,-122.4194,15,5,WIFI\n"
            "$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47\n"
        )
        pts = parse_telemetry_text(sample)
        self.assertEqual(len(pts), 2)
        self.assertIn("<Placemark>", export_kml(pts))
        self.assertEqual(len(json.loads(export_geojson(pts))["features"]), 2)

        self.assertEqual(len(compute_arduino_ota_auth("secret", "nonce1", "cnonce2")), 32)

        link = encode_profile_deeplink({"name": "Test Build", "chip": "ESP32-S3"})
        self.assertTrue(link.startswith("sparklet://profile?data="))
        self.assertEqual(decode_profile_input(link)["name"], "Test Build")

        redacted = redact_sensitive("MAC AA:BB:CC:DD:EE:FF IP 192.168.1.42 password=topsecret https://discord.com/api/webhooks/123/abc")
        self.assertIn("AA:BB:CC:**:**:**", redacted)
        self.assertIn("192.168.***.***", redacted)
        self.assertNotIn("topsecret", redacted)
        self.assertIn("[REDACTED]", redacted)

        bundle = build_support_bundle(
            "0.8.0",
            "Portable Edition",
            [ComPortInfo("COM4", "USB-Enhanced-SERIAL", "WCH CH340", 0x1A86, 0x7523, False)],
            EspChipInfo("ESP32-S3", "0x00000009", "AA:BB:CC:11:22:33"),
            BoardFlashSettings(),
            ["IP 10.0.0.99 connected"],
            redact=True,
        )
        self.assertIn("COM4", bundle)
        self.assertIn("AA:BB:CC:**:**:**", bundle)
        self.assertEqual(detect_webhook_format("https://ntfy.sh/sparklet-alerts"), "ntfy.sh")

    def test_catalog_zip_and_portable_storage(self) -> None:
        self.assertTrue(detect_portable_mode(["Sparklet.exe", "--portable"]))
        self.assertTrue(detect_portable_mode(["C:/Tools/Sparklet-Windows-Portable.exe"]))

        with tempfile.TemporaryDirectory() as tmp:
            store = SparkletStore(data_dir=Path(tmp), portable=True)
            mgr = CatalogManager(store)
            entries, label = mgr.load_initial_entries()
            self.assertGreaterEqual(len(entries), 30, f"Expected bundled catalog entries, got: {label}")
            self.assertEqual(parse_offset_int("0x10000"), 0x10000)
            self.assertTrue(resolved_segments(entries[0]))

        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as zf:
            zf.writestr("nested/firmware-esp32s3.bin", b"HELLO_ESP32")
        self.assertEqual(extract_zip_entry(buf.getvalue(), r"esp32s3\.bin$"), b"HELLO_ESP32")


if __name__ == "__main__":
    unittest.main()
