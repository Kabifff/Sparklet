# SPDX-License-Identifier: GPL-3.0-or-later
"""Sparklet for Windows 11 — Installable & Portable ESP32 Flasher and Field Lab."""

from __future__ import annotations

import ctypes
import os
import sys

from sparklet_win import __version__
from sparklet_win.storage import detect_portable_mode, resolve_resource_path


def _set_windows_app_id() -> None:
    if os.name == "nt":
        try:
            ctypes.windll.shell32.SetCurrentProcessExplicitAppUserModelID("Kabifff.Sparklet.Windows.08")
        except Exception:
            pass


def main(argv: list[str] | None = None) -> int:
    args = argv if argv is not None else sys.argv
    is_portable = detect_portable_mode(args)
    initial_deeplink = next((a for a in args[1:] if a.lower().startswith("sparklet://")), None)

    _set_windows_app_id()

    from PySide6.QtGui import QIcon
    from PySide6.QtWidgets import QApplication

    from sparklet_win.gui import SparkletMainWindow

    app = QApplication(args)
    app.setApplicationName("Sparklet")
    app.setApplicationVersion(__version__)
    app.setOrganizationName("Kabifff")

    for rel in ("assets/sparklet.ico", "fastlane/metadata/android/en-US/images/icon.png"):
        icon_path = resolve_resource_path(rel)
        if icon_path.exists():
            app.setWindowIcon(QIcon(str(icon_path)))
            break

    win = SparkletMainWindow(is_portable=is_portable, initial_deeplink=initial_deeplink)
    win.show()
    return app.exec()


if __name__ == "__main__":
    raise SystemExit(main())
