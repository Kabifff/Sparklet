# SPDX-License-Identifier: GPL-3.0-or-later
"""Builds Sparklet Windows 11 Portable (.exe) and Installed stage for Inno Setup 6."""

from __future__ import annotations

import argparse
import os
import shutil
import subprocess
import sys
from pathlib import Path

from PIL import Image

REPO_ROOT = Path(__file__).resolve().parent.parent.parent
WIN_DIR = REPO_ROOT / "windows"
ASSETS_DIR = WIN_DIR / "assets"
DIST_OUT = WIN_DIR / "dist"
BUILD_WORK = WIN_DIR / "build"

UNUSED_QT_MODULES = [
    "PySide6.Qt3DAnimation",
    "PySide6.Qt3DCore",
    "PySide6.Qt3DExtras",
    "PySide6.Qt3DInput",
    "PySide6.Qt3DLogic",
    "PySide6.Qt3DRender",
    "PySide6.QtBluetooth",
    "PySide6.QtCharts",
    "PySide6.QtConcurrent",
    "PySide6.QtDataVisualization",
    "PySide6.QtDesigner",
    "PySide6.QtHelp",
    "PySide6.QtLocation",
    "PySide6.QtMultimedia",
    "PySide6.QtMultimediaWidgets",
    "PySide6.QtNfc",
    "PySide6.QtOpenGL",
    "PySide6.QtOpenGLWidgets",
    "PySide6.QtPdf",
    "PySide6.QtPdfWidgets",
    "PySide6.QtPositioning",
    "PySide6.QtPrintSupport",
    "PySide6.QtQml",
    "PySide6.QtQuick",
    "PySide6.QtQuick3D",
    "PySide6.QtQuickControls2",
    "PySide6.QtQuickWidgets",
    "PySide6.QtRemoteObjects",
    "PySide6.QtScxml",
    "PySide6.QtSensors",
    "PySide6.QtSerialBus",
    "PySide6.QtSerialPort",
    "PySide6.QtSql",
    "PySide6.QtStateMachine",
    "PySide6.QtSvg",
    "PySide6.QtSvgWidgets",
    "PySide6.QtTest",
    "PySide6.QtTextToSpeech",
    "PySide6.QtUiTools",
    "PySide6.QtWebChannel",
    "PySide6.QtWebEngineCore",
    "PySide6.QtWebEngineQuick",
    "PySide6.QtWebEngineWidgets",
    "PySide6.QtWebSockets",
    "PySide6.QtXml",
    "tkinter",
]


def generate_ico() -> Path:
    ASSETS_DIR.mkdir(parents=True, exist_ok=True)
    src_png = REPO_ROOT / "fastlane" / "metadata" / "android" / "en-US" / "images" / "icon.png"
    ico_path = ASSETS_DIR / "sparklet.ico"
    if not src_png.exists():
        raise FileNotFoundError(f"Source icon not found at {src_png}")
    img = Image.open(src_png).convert("RGBA")
    img.save(ico_path, format="ICO", sizes=[(256, 256), (128, 128), (64, 64), (48, 48), (32, 32), (16, 16)])
    print(f"Generated Windows icon: {ico_path}")
    return ico_path


def generate_build_info() -> Path:
    import datetime
    import json

    BUILD_WORK.mkdir(parents=True, exist_ok=True)
    sys.path.insert(0, str(WIN_DIR))
    from sparklet_win import __version__

    commit = (os.environ.get("GITHUB_SHA") or "").strip()
    if not commit:
        try:
            commit = subprocess.check_output(
                ["git", "rev-parse", "--short=7", "HEAD"],
                cwd=str(REPO_ROOT),
                stderr=subprocess.DEVNULL,
                text=True,
            ).strip()
        except Exception:
            commit = ""
    info = {
        "version": __version__,
        "commit": commit.lower()[:7],
        "built_at": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    }
    out_path = BUILD_WORK / "build_info.json"
    out_path.write_text(json.dumps(info, indent=2) + "\n", encoding="utf-8")
    print(f"Generated build stamp: {out_path} ({info['version']} @ {info['commit'] or 'local'})")
    return out_path


def _add_data_args(ico_path: Path, build_info_path: Path) -> list[str]:
    sep = ";" if os.name == "nt" else ":"
    pairs = [
        (REPO_ROOT / "catalog" / "firmware-catalog.json", "catalog"),
        (REPO_ROOT / "docs" / "SPARKLET_HELP.md", "docs"),
        (ico_path, "assets"),
        (REPO_ROOT / "app" / "src" / "main" / "res" / "font" / "righteous_regular.ttf", "assets/fonts"),
        (build_info_path, "."),
        (REPO_ROOT / "LICENSE", "."),
    ]
    args: list[str] = []
    for src, dst in pairs:
        if src.exists():
            args.extend(["--add-data", f"{src}{sep}{dst}"])
    return args


def _run_pyinstaller(name: str, onefile: bool, dist_dir: Path, ico_path: Path, build_info_path: Path) -> None:
    cmd = [
        sys.executable,
        "-m",
        "PyInstaller",
        "--noconfirm",
        "--clean",
        "--windowed",
        "--onefile" if onefile else "--onedir",
        "--name",
        name,
        "--icon",
        str(ico_path),
        "--distpath",
        str(dist_dir),
        "--workpath",
        str(BUILD_WORK / name),
        "--specpath",
        str(BUILD_WORK),
        "--paths",
        str(WIN_DIR),
        "--hidden-import",
        "serial.tools.list_ports",
        "--hidden-import",
        "serial.tools.list_ports_windows",
    ]
    for mod in UNUSED_QT_MODULES:
        cmd.extend(["--exclude-module", mod])
    cmd.extend(_add_data_args(ico_path, build_info_path))
    cmd.append(str(WIN_DIR / "main.py"))

    print("Running:", " ".join(cmd))
    subprocess.run(cmd, check=True)


def main() -> int:
    parser = argparse.ArgumentParser(description="Build Sparklet Windows 11 Portable and Installed payloads.")
    parser.add_argument("--ico-only", action="store_true", help="Only generate windows/assets/sparklet.ico")
    parser.add_argument("--portable-only", action="store_true", help="Only build Sparklet-Windows-Portable.exe")
    parser.add_argument("--installed-only", action="store_true", help="Only build onedir payload for Inno Setup")
    args = parser.parse_args()

    ico_path = generate_ico()
    if args.ico_only:
        return 0

    DIST_OUT.mkdir(parents=True, exist_ok=True)
    BUILD_WORK.mkdir(parents=True, exist_ok=True)
    build_info_path = generate_build_info()

    if not args.installed_only:
        _run_pyinstaller("Sparklet-Windows-Portable", onefile=True, dist_dir=DIST_OUT, ico_path=ico_path, build_info_path=build_info_path)
        portable_exe = DIST_OUT / ("Sparklet-Windows-Portable.exe" if os.name == "nt" else "Sparklet-Windows-Portable")
        print(f"Built Portable binary: {portable_exe} ({portable_exe.stat().st_size // 1024} KB)")

    if not args.portable_only:
        stage_root = DIST_OUT / "installed_stage"
        if stage_root.exists():
            shutil.rmtree(stage_root)
        _run_pyinstaller("Sparklet", onefile=False, dist_dir=stage_root, ico_path=ico_path, build_info_path=build_info_path)
        print(f"Built Installed payload stage: {stage_root / 'Sparklet'}")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
