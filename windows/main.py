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
    cli_data_dir: str | None = None
    for idx, arg in enumerate(args[1:], start=1):
        if arg.startswith("--data-dir="):
            cli_data_dir = arg.split("=", 1)[1].strip() or None
        elif arg == "--data-dir" and idx + 1 < len(args):
            cli_data_dir = args[idx + 1].strip() or None

    _set_windows_app_id()

    from PySide6.QtCore import Qt
    from PySide6.QtGui import QFont, QGuiApplication, QIcon
    from PySide6.QtWidgets import QApplication

    # Prevent blurry/jagged integer-rounded scaling on 125% / 150% / 175% Windows 11 displays.
    QGuiApplication.setHighDpiScaleFactorRoundingPolicy(
        Qt.HighDpiScaleFactorRoundingPolicy.PassThrough
    )

    from sparklet_win.gui import SparkletMainWindow
    from sparklet_win.theme import preferred_ui_font_family

    app = QApplication(args)
    app.setApplicationName("Sparklet")
    app.setApplicationVersion(__version__)
    app.setOrganizationName("Kabifff")

    # Apply a smooth ClearType-friendly system UI font (avoiding jagged variable TTF rendering on Windows).
    base_font = QFont(preferred_ui_font_family())
    base_font.setPointSizeF(9.75)
    base_font.setStyleStrategy(
        QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality
    )
    base_font.setHintingPreference(QFont.HintingPreference.PreferDefaultHinting)
    app.setFont(base_font)

    for rel in ("assets/sparklet.ico", "fastlane/metadata/android/en-US/images/icon.png"):
        icon_path = resolve_resource_path(rel)
        if icon_path.exists():
            app.setWindowIcon(QIcon(str(icon_path)))
            break

    win = SparkletMainWindow(
        is_portable=is_portable,
        initial_deeplink=initial_deeplink,
        cli_data_dir=cli_data_dir,
    )
    win.show()
    return app.exec()


if __name__ == "__main__":
    raise SystemExit(main())
