# SPDX-License-Identifier: GPL-3.0-or-later
"""Live auto-updating ESP32 firmware catalog, ESP Web Tools manifest importer,
zip extractor, local catalog loader, and Field Kit offline cache for Sparklet Windows 11."""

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
    "LILYGO T-Beam",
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
        self.active_source_label: str = "Not loaded"
        self.active_source_path: str = ""
        self.generated_at: str = ""

    def _load_bundled_doc(self) -> tuple[dict[str, Any] | None, Path]:
        bundled = resolve_resource_path("catalog/firmware-catalog.json")
        if bundled.exists():
            try:
                return json.loads(bundled.read_text(encoding="utf-8")), bundled
            except Exception:
                return None, bundled
        return None, bundled

    def load_initial_entries(self) -> tuple[list[dict[str, Any]], str]:
        cached_path = self.store.find_data_dir_catalog_path()
        cached = self.store.load_cached_catalog()
        bundled, bundled_path = self._load_bundled_doc()

        # Prefer bundled catalog if it is strictly newer than a non-custom cached copy
        use_cached = bool(cached and cached.get("entries"))
        if use_cached and bundled and bundled.get("entries"):
            is_custom = bool(cached.get("customCatalog", False))
            cached_ts = str(cached.get("generatedAt", ""))
            bundled_ts = str(bundled.get("generatedAt", ""))
            if not is_custom and (
                (bundled_ts and cached_ts and bundled_ts > cached_ts)
                or len(bundled["entries"]) > len(cached["entries"])
            ):
                use_cached = False

        if use_cached and cached is not None:
            entries = cached["entries"]
            self.generated_at = str(cached.get("generatedAt", ""))
            self.active_source_path = str(cached_path or self.store.data_dir)
            kind = "Custom DB" if cached.get("customCatalog") else "Cached DB"
            self.active_source_label = f"{kind} ({len(entries)} builds)"
            return entries, self.active_source_label

        if bundled and bundled.get("entries"):
            entries = bundled["entries"]
            self.generated_at = str(bundled.get("generatedAt", ""))
            self.active_source_path = str(bundled_path)
            self.active_source_label = f"Bundled DB ({len(entries)} builds)"
            return entries, self.active_source_label

        self.generated_at = ""
        self.active_source_path = ""
        self.active_source_label = "No local catalog yet — click Sync DB"
        return [], self.active_source_label

    def sync_live_catalog(self) -> tuple[list[dict[str, Any]], str]:
        req = urllib.request.Request(LIVE_CATALOG_URL, headers={"User-Agent": "Sparklet-Windows/0.9"})
        with urllib.request.urlopen(req, timeout=20) as resp:
            doc = json.loads(resp.read().decode("utf-8"))
        entries = doc.get("entries", [])
        if entries:
            self.store.save_cached_catalog(doc)
        self.generated_at = str(doc.get("generatedAt", ""))
        self.active_source_path = LIVE_CATALOG_URL
        self.active_source_label = f"Live DB synced ({len(entries)} builds)"
        return entries, self.active_source_label

    def load_local_catalog_file(self, path: str | Path) -> tuple[list[dict[str, Any]], str]:
        """Loads a local Sparklet firmware-catalog.json or ESP Web Tools manifest.json file."""
        file_path = Path(path).expanduser().resolve()
        if not file_path.is_file():
            raise EspFlashError(f"Catalog file not found: {file_path}")
        raw_text = file_path.read_text(encoding="utf-8")
        doc = json.loads(raw_text)

        if isinstance(doc, dict) and isinstance(doc.get("entries"), list):
            entries = doc["entries"]
            if not entries:
                raise EspFlashError("Catalog JSON contains zero firmware entries.")
            doc_to_save = dict(doc)
            doc_to_save["customCatalog"] = True
            self.store.save_cached_catalog(doc_to_save)
            self.generated_at = str(doc.get("generatedAt", ""))
            self.active_source_path = str(file_path)
            self.active_source_label = f"Local DB ({len(entries)} builds)"
            return entries, self.active_source_label

        if isinstance(doc, dict) and isinstance(doc.get("builds"), list):
            entries = self._parse_esp_web_tools_doc(doc, base_ref=str(file_path.parent))
            saved = {
                "schemaVersion": 2,
                "catalogName": doc.get("name", file_path.stem),
                "generatedAt": "",
                "customCatalog": True,
                "entries": entries,
            }
            self.store.save_cached_catalog(saved)
            self.generated_at = ""
            self.active_source_path = str(file_path)
            self.active_source_label = f"Manifest DB ({len(entries)} builds)"
            return entries, self.active_source_label

        raise EspFlashError("Unrecognized JSON format. Expected a Sparklet firmware-catalog.json or ESP Web Tools manifest.json.")

    def reset_to_bundled_catalog(self) -> tuple[list[dict[str, Any]], str]:
        """Clears cached/custom catalog override in the data dir and reloads the bundled catalog."""
        self.store.clear_cached_catalog()
        bundled, bundled_path = self._load_bundled_doc()
        if bundled and bundled.get("entries"):
            entries = bundled["entries"]
            self.generated_at = str(bundled.get("generatedAt", ""))
            self.active_source_path = str(bundled_path)
            self.active_source_label = f"Bundled DB ({len(entries)} builds)"
            return entries, self.active_source_label
        return self.load_initial_entries()

    def _parse_esp_web_tools_doc(self, doc: dict[str, Any], base_ref: str) -> list[dict[str, Any]]:
        name = doc.get("name", "Imported ESP Web Tools Build")
        version = doc.get("version", "manifest")
        is_http = base_ref.lower().startswith(("http://", "https://"))
        imported: list[dict[str, Any]] = []
        for idx, build in enumerate(doc.get("builds", [])):
            chip = build.get("chipFamily", "ESP32")
            parts = []
            for p_idx, part in enumerate(build.get("parts", [])):
                raw_path = str(part.get("path", "")).strip()
                if not raw_path:
                    continue
                if raw_path.lower().startswith(("http://", "https://")):
                    full_loc = raw_path
                elif is_http:
                    full_loc = urllib.parse.urljoin(base_ref, raw_path)
                else:
                    full_loc = str((Path(base_ref) / raw_path).resolve())
                offset_val = part.get("offset", 0x10000)
                offset_hex = f"0x{int(offset_val):X}" if isinstance(offset_val, int) else str(offset_val)
                parts.append({"label": f"Part {p_idx + 1}", "flashOffset": offset_hex, "downloadUrl": full_loc})
            if not parts:
                continue
            imported.append(
                {
                    "id": f"manifest-{hashlib.md5(f'{base_ref}-{idx}'.encode()).hexdigest()[:10]}",
                    "name": f"{name} ({chip})",
                    "version": version,
                    "chip": chip,
                    "boardModel": "Generic DevKit",
                    "category": "Custom",
                    "summary": f"Imported from ESP Web Tools manifest ({base_ref})",
                    "flashOffset": parts[0]["flashOffset"],
                    "downloadUrl": parts[-1]["downloadUrl"],
                    "parts": parts,
                    "manual": True,
                }
            )
        if not imported:
            raise EspFlashError("No flashable builds found in manifest.json.")
        return imported

    def import_esp_web_tools_manifest(self, manifest_url: str) -> list[dict[str, Any]]:
        req = urllib.request.Request(manifest_url.strip(), headers={"User-Agent": "Sparklet-Windows/0.9"})
        with urllib.request.urlopen(req, timeout=20) as resp:
            doc = json.loads(resp.read().decode("utf-8"))
        if "entries" in doc and isinstance(doc["entries"], list):
            return doc["entries"]
        return self._parse_esp_web_tools_doc(doc, base_ref=manifest_url.strip())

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
            req = urllib.request.Request(location, headers={"User-Agent": "Sparklet-Windows/0.9"})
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
                raise EspFlashError(
                    f"SHA-256 mismatch on '{seg['label']}' (expected {expected_sha[:12]}..., got {actual_sha[:12]}...)"
                )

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
