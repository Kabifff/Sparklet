# SPDX-License-Identifier: GPL-3.0-or-later
"""Storage manager with Portable / Installed detection and persistent custom Data Dir support."""

from __future__ import annotations

import json
import os
import shutil
import sys
from pathlib import Path
from typing import Any

_OVERRIDE_FILENAME = "data_dir_override.json"


def detect_portable_mode(argv: list[str] | None = None) -> bool:
    """Returns True when launched as the portable edition or with --portable / portable.marker."""
    args = argv if argv is not None else sys.argv
    if "--portable" in args:
        return True
    exe_path = Path(sys.executable if getattr(sys, "frozen", False) else args[0]).resolve()
    if "portable" in exe_path.stem.lower():
        return True
    if (exe_path.parent / "portable.marker").exists():
        return True
    return False


def default_data_dir(portable: bool | None = None) -> Path:
    """Returns the default Sparklet data directory (ignoring any custom override)."""
    is_portable = detect_portable_mode() if portable is None else portable
    if is_portable:
        base = Path(sys.executable if getattr(sys, "frozen", False) else sys.argv[0]).resolve().parent
        data_dir = base / "SparkletData"
    elif os.name == "nt":
        local_app = os.environ.get("LOCALAPPDATA") or str(Path.home() / "AppData" / "Local")
        data_dir = Path(local_app) / "Sparklet"
    else:
        data_dir = Path.home() / ".sparklet"
    data_dir.mkdir(parents=True, exist_ok=True)
    return data_dir


def _override_pointer_path(portable: bool | None = None) -> Path:
    return default_data_dir(portable) / _OVERRIDE_FILENAME


def load_custom_data_dir(portable: bool | None = None) -> Path | None:
    """Loads a user-selected custom data directory persisted in data_dir_override.json."""
    pointer = _override_pointer_path(portable)
    if not pointer.exists():
        return None
    try:
        doc = json.loads(pointer.read_text(encoding="utf-8"))
        raw = str(doc.get("custom_data_dir", "")).strip()
        if raw:
            return Path(raw).expanduser()
    except Exception:
        pass
    return None


def save_custom_data_dir(custom_dir: Path | None, portable: bool | None = None) -> None:
    """Persists (or clears when None) a user-selected custom data directory."""
    pointer = _override_pointer_path(portable)
    if custom_dir is None:
        try:
            if pointer.exists():
                pointer.unlink()
        except Exception:
            pass
        return
    pointer.parent.mkdir(parents=True, exist_ok=True)
    pointer.write_text(
        json.dumps({"custom_data_dir": str(Path(custom_dir).resolve())}, indent=2),
        encoding="utf-8",
    )


def resolve_data_dir(portable: bool | None = None, cli_data_dir: str | Path | None = None) -> Path:
    """Resolves the active Sparklet data directory.

    Priority:
      1. Explicit CLI --data-dir argument
      2. SPARKLET_DATA_DIR environment variable
      3. Saved user preference in data_dir_override.json
      4. Default Portable (SparkletData/) or Installed (%LOCALAPPDATA%\\Sparklet) folder
    """
    candidates: list[Path] = []
    if cli_data_dir:
        candidates.append(Path(cli_data_dir).expanduser())
    env_dir = os.environ.get("SPARKLET_DATA_DIR", "").strip()
    if env_dir:
        candidates.append(Path(env_dir).expanduser())
    saved = load_custom_data_dir(portable)
    if saved is not None:
        candidates.append(saved)

    for candidate in candidates:
        try:
            candidate.mkdir(parents=True, exist_ok=True)
            return candidate.resolve()
        except Exception:
            continue

    return default_data_dir(portable)


def resolve_resource_path(relative: str) -> Path:
    """Finds bundled assets (fonts, icons, catalog, help) in PyInstaller MEIPASS or repo tree."""
    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        candidate = Path(meipass) / relative
        if candidate.exists():
            return candidate
    repo_root = Path(__file__).resolve().parent.parent.parent
    for base in (Path(__file__).resolve().parent.parent, repo_root):
        candidate = base / relative
        if candidate.exists():
            return candidate
    return repo_root / relative


def inspect_data_dir(path: Path) -> dict[str, Any]:
    """Inspects a directory and summarizes any Sparklet data or firmware files inside it."""
    info: dict[str, Any] = {
        "path": str(path),
        "exists": path.exists() and path.is_dir(),
        "has_config": False,
        "catalog_file": None,
        "catalog_entries": 0,
        "manual_count": 0,
        "history_count": 0,
        "field_kit_files": 0,
        "field_kit_kb": 0,
        "local_bins": [],
    }
    if not info["exists"]:
        return info

    info["has_config"] = (path / "config.json").is_file()

    for cat_candidate in (
        path / "cached_catalog.json",
        path / "firmware-catalog.json",
        path / "catalog" / "firmware-catalog.json",
    ):
        if cat_candidate.is_file():
            try:
                doc = json.loads(cat_candidate.read_text(encoding="utf-8"))
                entries = doc.get("entries", [])
                if isinstance(entries, list):
                    info["catalog_file"] = str(cat_candidate)
                    info["catalog_entries"] = len(entries)
                    break
            except Exception:
                pass

    manual_path = path / "manual_resources.json"
    if manual_path.is_file():
        try:
            data = json.loads(manual_path.read_text(encoding="utf-8"))
            if isinstance(data, list):
                info["manual_count"] = len(data)
        except Exception:
            pass

    history_path = path / "mission_log.json"
    if history_path.is_file():
        try:
            data = json.loads(history_path.read_text(encoding="utf-8"))
            if isinstance(data, list):
                info["history_count"] = len(data)
        except Exception:
            pass

    cache_dir = path / "field_kit_cache"
    if cache_dir.is_dir():
        bins = [p for p in cache_dir.glob("*.bin") if p.is_file()]
        info["field_kit_files"] = len(bins)
        info["field_kit_kb"] = sum(p.stat().st_size for p in bins) // 1024

    local_bins: list[Path] = []
    for search_dir in (path, path / "firmware", path / "bins"):
        if search_dir.is_dir():
            for p in sorted(search_dir.glob("*.bin")):
                if p.is_file():
                    local_bins.append(p)
    info["local_bins"] = [str(p) for p in local_bins]
    return info


class SparkletStore:
    """Persists settings, manual firmware profiles, mission history, and Field Kit cache."""

    def __init__(
        self,
        data_dir: Path | None = None,
        portable: bool | None = None,
        cli_data_dir: str | Path | None = None,
    ) -> None:
        self.is_portable = detect_portable_mode() if portable is None else portable
        self.data_dir = (
            Path(data_dir).expanduser().resolve()
            if data_dir is not None
            else resolve_data_dir(self.is_portable, cli_data_dir=cli_data_dir)
        )
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self.cache_dir = self.data_dir / "field_kit_cache"
        self.cache_dir.mkdir(parents=True, exist_ok=True)
        self._config_path = self.data_dir / "config.json"
        self._catalog_path = self.data_dir / "cached_catalog.json"
        self._manual_path = self.data_dir / "manual_resources.json"
        self._history_path = self.data_dir / "mission_log.json"

    @property
    def is_custom_data_dir(self) -> bool:
        return self.data_dir.resolve() != default_data_dir(self.is_portable).resolve()

    def load_config(self) -> dict[str, Any]:
        if not self._config_path.exists():
            return {}
        try:
            return json.loads(self._config_path.read_text(encoding="utf-8"))
        except Exception:
            return {}

    def save_config(self, cfg: dict[str, Any]) -> None:
        self._config_path.write_text(json.dumps(cfg, indent=2), encoding="utf-8")

    def find_data_dir_catalog_path(self) -> Path | None:
        """Finds a cached or user-provided catalog JSON inside the active data directory."""
        for candidate in (
            self._catalog_path,
            self.data_dir / "firmware-catalog.json",
            self.data_dir / "catalog" / "firmware-catalog.json",
        ):
            if candidate.is_file():
                return candidate
        return None

    def load_cached_catalog(self) -> dict[str, Any] | None:
        cat_path = self.find_data_dir_catalog_path()
        if cat_path is None:
            return None
        try:
            return json.loads(cat_path.read_text(encoding="utf-8"))
        except Exception:
            return None

    def save_cached_catalog(self, doc: dict[str, Any]) -> None:
        self._catalog_path.write_text(json.dumps(doc, indent=2), encoding="utf-8")

    def clear_cached_catalog(self) -> None:
        if self._catalog_path.exists():
            self._catalog_path.unlink()

    def load_manual_resources(self) -> list[dict[str, Any]]:
        if not self._manual_path.exists():
            return []
        try:
            data = json.loads(self._manual_path.read_text(encoding="utf-8"))
            return data if isinstance(data, list) else []
        except Exception:
            return []

    def save_manual_resources(self, items: list[dict[str, Any]]) -> None:
        self._manual_path.write_text(json.dumps(items, indent=2), encoding="utf-8")

    def load_history(self) -> list[dict[str, Any]]:
        if not self._history_path.exists():
            return []
        try:
            data = json.loads(self._history_path.read_text(encoding="utf-8"))
            return data if isinstance(data, list) else []
        except Exception:
            return []

    def save_history(self, entries: list[dict[str, Any]]) -> None:
        self._history_path.write_text(json.dumps(entries[:80], indent=2), encoding="utf-8")

    def field_kit_segment_path(self, resource_id: str, part_index: int) -> Path:
        safe = "".join(c if c.isalnum() or c in "-_" else "_" for c in resource_id)
        return self.cache_dir / f"{safe}_part{part_index}.bin"

    def is_pinned(self, resource_id: str, part_count: int) -> bool:
        return all(self.field_kit_segment_path(resource_id, idx).exists() for idx in range(max(1, part_count)))

    def total_cache_bytes(self) -> int:
        return sum(p.stat().st_size for p in self.cache_dir.glob("*.bin") if p.is_file())

    def clear_field_kit_cache(self) -> int:
        removed = 0
        for p in self.cache_dir.glob("*.bin"):
            if p.is_file():
                p.unlink()
                removed += 1
        return removed

    def scan_local_bins(self) -> list[Path]:
        """Scans the active data directory (and firmware/ or bins/ subfolder) for local .bin images."""
        found: list[Path] = []
        for search_dir in (self.data_dir, self.data_dir / "firmware", self.data_dir / "bins"):
            if search_dir.is_dir():
                for p in sorted(search_dir.glob("*.bin")):
                    if p.is_file():
                        found.append(p)
        return found

    def copy_data_to(self, target_dir: Path, overwrite: bool = False) -> int:
        """Copies Sparklet JSON state and Field Kit cache to another directory."""
        target = Path(target_dir).expanduser().resolve()
        target.mkdir(parents=True, exist_ok=True)
        copied = 0
        for name in ("config.json", "cached_catalog.json", "manual_resources.json", "mission_log.json"):
            src = self.data_dir / name
            dst = target / name
            if src.is_file() and (overwrite or not dst.exists()):
                shutil.copy2(src, dst)
                copied += 1
        target_cache = target / "field_kit_cache"
        target_cache.mkdir(parents=True, exist_ok=True)
        for src_bin in self.cache_dir.glob("*.bin"):
            dst_bin = target_cache / src_bin.name
            if src_bin.is_file() and (overwrite or not dst_bin.exists()):
                shutil.copy2(src_bin, dst_bin)
                copied += 1
        return copied
