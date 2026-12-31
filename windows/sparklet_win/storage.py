# SPDX-License-Identifier: GPL-3.0-or-later
"""Storage manager with automatic Portable vs. Windows 11 Installed directory detection."""

from __future__ import annotations

import json
import os
import sys
from pathlib import Path
from typing import Any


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


def resolve_data_dir(portable: bool | None = None) -> Path:
    """Resolves the active Sparklet data directory for Portable or Installed Windows 11 mode."""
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


def resolve_resource_path(relative: str) -> Path:
    """Finds bundled assets (fonts, icons, catalog) in PyInstaller MEIPASS or repo tree."""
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


class SparkletStore:
    """Persists settings, manual firmware profiles, mission history, and Field Kit cache."""

    def __init__(self, data_dir: Path | None = None, portable: bool | None = None) -> None:
        self.is_portable = detect_portable_mode() if portable is None else portable
        self.data_dir = data_dir if data_dir is not None else resolve_data_dir(self.is_portable)
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self.cache_dir = self.data_dir / "field_kit_cache"
        self.cache_dir.mkdir(parents=True, exist_ok=True)
        self._config_path = self.data_dir / "config.json"
        self._catalog_path = self.data_dir / "cached_catalog.json"
        self._manual_path = self.data_dir / "manual_resources.json"
        self._history_path = self.data_dir / "mission_log.json"

    def load_config(self) -> dict[str, Any]:
        if not self._config_path.exists():
            return {}
        try:
            return json.loads(self._config_path.read_text(encoding="utf-8"))
        except Exception:
            return {}

    def save_config(self, cfg: dict[str, Any]) -> None:
        self._config_path.write_text(json.dumps(cfg, indent=2), encoding="utf-8")

    def load_cached_catalog(self) -> dict[str, Any] | None:
        if not self._catalog_path.exists():
            return None
        try:
            return json.loads(self._catalog_path.read_text(encoding="utf-8"))
        except Exception:
            return None

    def save_cached_catalog(self, doc: dict[str, Any]) -> None:
        self._catalog_path.write_text(json.dumps(doc, indent=2), encoding="utf-8")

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
