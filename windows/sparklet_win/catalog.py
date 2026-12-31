# SPDX-License-Identifier: GPL-3.0-or-later
"""Live auto-updating ESP32 firmware catalog, ESP Web Tools manifest importer,
zip extractor, and Field Kit offline cache for Sparklet Windows 11."""

from __future__ import annotations

import hashlib
import io
import json
import re
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path
from typing import Any, Callable

from .esp_flasher import EspFlashError, FlashSegmentImage
from .storage import SparkletStore, resolve_resource_path

LIVE_CATALOG_URL = "https://raw.githubusercontent.com/Kabifff/Sparklet/main/catalog/firmware-catalog.json"

DEFAULT_BOARD_MODELS = [
    "All Boards",
    "Generic DevKit",
    'CYD 2.8"',
    "M5Cardputer",
    "M5StickC Plus 2",
    "M5Stack Core2",
    "Flipper Wi-Fi Devboard",
    "Heltec V3",
    "LILYGO T-Deck",
    "LILYGO T-Embed",
    "Xteink X3/X4",
]


def parse_offset_int(raw: str | int) -> int:
    if isinstance(raw, int):
        return raw
    txt = str(raw).strip()
    if txt.lower().startswith("0x"):
        return int(txt, 16)
    return int(txt, 16 if any(c in "abcdefABCDEF" for c in txt) else 10)


def resolved_segments(entry: dict[str, Any]) -> list[dict[str, Any]]:
    parts = entry.get("parts") or entry.get("segments") or []
    if parts:
        return [
            {
                "label": p.get("label", f"Part {i + 1}"),
                "flashOffset": p.get("flashOffset", p.get("offset", "0x10000")),
                "downloadUrl": p.get("downloadUrl", p.get("url", p.get("sourceLocation", ""))),
                "sha256": p.get("sha256", ""),
                "zipEntryRegex": p.get("zipEntryRegex", ""),
            }
            for i, p in enumerate(parts)
        ]
    return [
        {
            "label": "Factory Image" if parse_offset_int(entry.get("flashOffset", "0x10000")) == 0 else "Application",
            "flashOffset": entry.get("flashOffset", "0x10000"),
            "downloadUrl": entry.get("downloadUrl", entry.get("sourceLocation", "")),
            "sha256": entry.get("sha256", ""),
            "zipEntryRegex": entry.get("zipEntryRegex", ""),
        }
    ]


class CatalogManager:
    def __init__(self, store: SparkletStore) -> None:
        self.store = store

    def load_initial_entries(self) -> tuple[list[dict[str, Any]], str]:
        cached = self.store.load_cached_catalog()
        if cached and cached.get("entries"):
            return cached["entries"], f"Cached DB ({len(cached['entries'])} builds)"
        bundled = resolve_resource_path("catalog/firmware-catalog.json")
        if bundled.exists():
            doc = json.loads(bundled.read_text(encoding="utf-8"))
            entries = doc.get("entries", [])
            return entries, f"Bundled DB ({len(entries)} builds)"
        return [], "No local catalog yet — click Sync DB"

    def sync_live_catalog(self) -> tuple[list[dict[str, Any]], str]:
        req = urllib.request.Request(LIVE_CATALOG_URL, headers={"User-Agent": "Sparklet-Windows/0.8"})
        with urllib.request.urlopen(req, timeout=20) as resp:
            doc = json.loads(resp.read().decode("utf-8"))
        entries = doc.get("entries", [])
        if entries:
            self.store.save_cached_catalog(doc)
        return entries, f"Live DB synced ({len(entries)} builds)"

    def import_esp_web_tools_manifest(self, manifest_url: str) -> list[dict[str, Any]]:
        req = urllib.request.Request(manifest_url.strip(), headers={"User-Agent": "Sparklet-Windows/0.8"})
        with urllib.request.urlopen(req, timeout=20) as resp:
            doc = json.loads(resp.read().decode("utf-8"))
        if "entries" in doc and isinstance(doc["entries"], list):
            return doc["entries"]
        name = doc.get("name", "Imported ESP Web Tools Build")
        version = doc.get("version", "manifest")
        imported: list[dict[str, Any]] = []
        for idx, build in enumerate(doc.get("builds", [])):
            chip = build.get("chipFamily", "ESP32")
            parts = []
            for p_idx, part in enumerate(build.get("parts", [])):
                full_url = urllib.parse.urljoin(manifest_url, part["path"])
                offset_val = part.get("offset", 0x10000)
                offset_hex = f"0x{int(offset_val):X}" if isinstance(offset_val, int) else str(offset_val)
                parts.append({"label": f"Part {p_idx + 1}", "flashOffset": offset_hex, "downloadUrl": full_url})
            if not parts:
                continue
            imported.append(
                {
                    "id": f"manifest-{hashlib.md5(f'{manifest_url}-{idx}'.encode()).hexdigest()[:10]}",
                    "name": f"{name} ({chip})",
                    "version": version,
                    "chip": chip,
                    "boardModel": "Generic DevKit",
                    "category": "Custom",
                    "summary": f"Imported from ESP Web Tools manifest ({manifest_url})",
                    "flashOffset": parts[0]["flashOffset"],
                    "downloadUrl": parts[-1]["downloadUrl"],
                    "parts": parts,
                    "manual": True,
                }
            )
        if not imported:
            raise EspFlashError("No flashable builds found in manifest.json.")
        return imported

    def load_segment_bytes(
        self,
        entry: dict[str, Any],
        part_index: int,
        on_progress: Callable[[int, int], None] | None = None,
    ) -> bytes:
        res_id = str(entry.get("id", "custom"))
        cache_path = self.store.field_kit_segment_path(res_id, part_index)
        if cache_path.exists():
            return cache_path.read_bytes()

        seg = resolved_segments(entry)[part_index]
        location = str(seg.get("downloadUrl", "")).strip()
        if not location:
            raise EspFlashError(f"Segment '{seg['label']}' has no file path or URL.")

        if location.lower().startswith(("http://", "https://")):
            req = urllib.request.Request(location, headers={"User-Agent": "Sparklet-Windows/0.8"})
            with urllib.request.urlopen(req, timeout=45) as resp:
                total = int(resp.headers.get("Content-Length") or 0)
                buf = bytearray()
                while True:
                    chunk = resp.read(16384)
                    if not chunk:
                        break
                    buf.extend(chunk)
                    if on_progress:
                        on_progress(len(buf), total)
                raw = bytes(buf)
        else:
            raw = Path(location).read_bytes()

        expected_sha = str(seg.get("sha256", "")).strip().lower()
        if expected_sha:
            actual_sha = hashlib.sha256(raw).hexdigest().lower()
            if actual_sha != expected_sha:
                raise EspFlashError(f"SHA-256 mismatch on '{seg['label']}' (expected {expected_sha[:12]}..., got {actual_sha[:12]}...)")

        zip_regex = str(seg.get("zipEntryRegex", "")).strip()
        if zip_regex:
            raw = extract_zip_entry(raw, zip_regex)
        return raw

    def load_all_segments(
        self,
        entry: dict[str, Any],
        on_progress: Callable[[float, str], None] = lambda *_: None,
    ) -> list[FlashSegmentImage]:
        segs = resolved_segments(entry)
        images: list[FlashSegmentImage] = []
        for idx, seg in enumerate(segs):
            def _dl(done: int, total: int, i: int = idx, lbl: str = seg["label"]) -> None:
                frac = (done / float(total)) if total > 0 else 0.5
                on_progress(((i + frac) / len(segs)) * 0.15, f"Downloading {lbl} ({done // 1024} KB)...")

            data = self.load_segment_bytes(entry, idx, on_progress=_dl)
            images.append(FlashSegmentImage(seg["label"], parse_offset_int(seg["flashOffset"]), data))
        return images

    def pin_to_field_kit(self, entry: dict[str, Any]) -> int:
        res_id = str(entry.get("id", "custom"))
        segs = resolved_segments(entry)
        total = 0
        for idx in range(len(segs)):
            raw = self.load_segment_bytes(entry, idx)
            out_path = self.store.field_kit_segment_path(res_id, idx)
            out_path.write_bytes(raw)
            total += len(raw)
        return total


def extract_zip_entry(zip_bytes: bytes, entry_regex: str) -> bytes:
    pattern = re.compile(entry_regex)
    with zipfile.ZipFile(io.BytesIO(zip_bytes)) as zf:
        for name in zf.namelist():
            if pattern.search(name):
                return zf.read(name)
    raise EspFlashError(f"No zip entry matching '{entry_regex}' found in archive.")
