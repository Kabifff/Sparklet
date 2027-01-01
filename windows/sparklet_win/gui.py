# SPDX-License-Identifier: GPL-3.0-or-later
"""Sparklet Windows 11 PySide6 Desktop GUI — 1950s Observatory Blueprint & Sputnik Avionics."""

from __future__ import annotations

import datetime
import json
import re
import threading
import time
from collections import deque
from pathlib import Path
from typing import Any, Callable

from PySide6.QtCore import QPointF, QRectF, Qt, QThread, QTimer, QUrl, Signal
from PySide6.QtGui import (
    QBrush,
    QColor,
    QDesktopServices,
    QFont,
    QKeySequence,
    QPainter,
    QPainterPath,
    QPen,
    QPolygonF,
    QShortcut,
)
from PySide6.QtWidgets import (
    QApplication,
    QCheckBox,
    QComboBox,
    QDialog,
    QDialogButtonBox,
    QFileDialog,
    QFormLayout,
    QFrame,
    QGridLayout,
    QHBoxLayout,
    QHeaderView,
    QInputDialog,
    QLabel,
    QLineEdit,
    QListWidget,
    QListWidgetItem,
    QMainWindow,
    QMessageBox,
    QPlainTextEdit,
    QProgressBar,
    QPushButton,
    QRadioButton,
    QScrollArea,
    QSpinBox,
    QSplitter,
    QStatusBar,
    QTableWidget,
    QTableWidgetItem,
    QTabWidget,
    QTextBrowser,
    QVBoxLayout,
    QWidget,
)

from . import __version__
from .catalog import DEFAULT_BOARD_MODELS, CatalogManager, parse_offset_int, resolved_segments
from .esp_flasher import (
    NVS_DEFAULT_OFFSET,
    NVS_DEFAULT_SIZE,
    BoardFlashSettings,
    ComPortInfo,
    EspChipInfo,
    EspFlashError,
    EspToolFlasher,
    FlashSegmentImage,
    PySerialTransport,
    list_esp_com_ports,
)
from .help_content import HELP_SECTIONS, render_help_html, write_help_markdown_file
from .lab_tools import (
    EspPartitionTable,
    analyze_esp_binary,
    build_support_bundle,
    decode_profile_input,
    detect_webhook_format,
    encode_profile_deeplink,
    export_geojson,
    export_kml,
    inspect_filesystem_dump,
    merge_segments_for_sd,
    parse_partition_table,
    parse_plotter_line,
    parse_telemetry_text,
    send_webhook,
    upload_arduino_ota,
    upload_http_ota,
)
from .storage import (
    SparkletStore,
    default_data_dir,
    inspect_data_dir,
    resolve_resource_path,
    save_custom_data_dir,
)
from .theme import (
    OBSERVATORY_LIGHT,
    SPUTNIK_DARK,
    SparkletPalette,
    build_stylesheet,
    load_sparklet_fonts,
    make_ui_font,
    preferred_mono_font_family,
    preferred_ui_font_family,
)
from .updater import (
    RELEASES_PAGE_URL,
    UPDATE_INTERVAL_24H,
    UPDATE_INTERVAL_LABELS,
    UPDATE_MODE_AUTO_CHECK,
    UPDATE_MODE_AUTO_INSTALL,
    UPDATE_MODE_LABELS,
    UPDATE_MODE_MANUAL,
    VALID_UPDATE_INTERVALS,
    UpdateCheckResult,
    check_for_updates,
    download_update_asset,
    launch_windows_update_install,
    load_local_build_info,
    normalize_update_interval,
    normalize_update_mode,
    should_run_scheduled_check,
)


# --- Background Workers ---


class TaskWorker(QThread):
    progress = Signal(float, str)
    log = Signal(str)
    finished_ok = Signal(object)
    failed = Signal(str)

    def __init__(self, fn: Callable[..., Any], parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self._fn = fn
        self._cancel_event = threading.Event()

    def request_cancel(self) -> None:
        self._cancel_event.set()

    def is_cancelled(self) -> bool:
        return self._cancel_event.is_set()

    def run(self) -> None:
        try:
            result = self._fn(
                on_progress=lambda frac, msg: self.progress.emit(float(frac), str(msg)),
                on_log=lambda line: self.log.emit(str(line)),
                is_cancelled=self.is_cancelled,
            )
            self.finished_ok.emit(result)
        except Exception as exc:
            self.failed.emit(str(exc))


class SerialMonitorThread(QThread):
    line_received = Signal(str)
    status_changed = Signal(str)
    error_occurred = Signal(str)

    def __init__(self, port: str, baud: int, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.port = port
        self.baud = baud
        self._stop = threading.Event()
        self._tx_lock = threading.Lock()
        self._ser: Any = None

    def stop(self) -> None:
        self._stop.set()

    def send_text(self, text: str) -> None:
        with self._tx_lock:
            if self._ser and self._ser.is_open:
                self._ser.write(text.encode("utf-8", errors="ignore"))
                self._ser.flush()

    def pulse_reset(self) -> None:
        with self._tx_lock:
            if self._ser and self._ser.is_open:
                self._ser.dtr = False
                self._ser.rts = True
                time.sleep(0.10)
                self._ser.rts = False

    def run(self) -> None:
        try:
            import serial

            ser = serial.Serial(port=self.port, baudrate=self.baud, timeout=0.15)
            ser.dtr = False
            ser.rts = False
            self._ser = ser
            self.status_changed.emit(f"Connected: {self.port} @ {self.baud} baud")
            buf = ""
            while not self._stop.is_set():
                chunk = ser.read(512)
                if not chunk:
                    continue
                text = chunk.decode("utf-8", errors="replace").replace("\r\n", "\n").replace("\r", "\n")
                buf += text
                while "\n" in buf:
                    line, buf = buf.split("\n", 1)
                    self.line_received.emit(line)
            if buf:
                self.line_received.emit(buf)
        except Exception as exc:
            self.error_occurred.emit(str(exc))
        finally:
            try:
                if self._ser:
                    self._ser.close()
            except Exception:
                pass
            self._ser = None
            self.status_changed.emit("Serial monitor disconnected")


# --- Custom 1950s Observatory Widgets ---


class ObservatoryHeaderWidget(QWidget):
    """Custom-painted 1950s Space-Age Observatory Blueprint header with radar arcs & rocket emblem."""

    def __init__(self, palette: SparkletPalette, display_font: str, mode_badge: str, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.palette_cfg = palette
        self.display_font = display_font
        self.mode_badge = mode_badge
        self.setFixedHeight(86)

    def set_palette_cfg(self, palette: SparkletPalette) -> None:
        self.palette_cfg = palette
        self.update()

    def paintEvent(self, _event: Any) -> None:
        p = self.palette_cfg
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        painter.setRenderHint(QPainter.RenderHint.TextAntialiasing, True)
        painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)

        w, h = self.width(), self.height()
        painter.fillRect(0, 0, w, h, QColor(p.panel))

        # Subtle Observatory Blueprint coordinate grid
        grid_color = QColor(p.cobalt)
        grid_color.setAlpha(28 if not p.is_dark else 36)
        painter.setPen(QPen(grid_color, 1))
        for x in range(0, w, 24):
            painter.drawLine(x, 0, x, h)
        for y in range(0, h, 24):
            painter.drawLine(0, y, w, y)

        # Radar sweep arcs on the right side
        arc_color = QColor(p.cobalt)
        arc_color.setAlpha(58 if not p.is_dark else 75)
        painter.setPen(QPen(arc_color, 1.3))
        cx, cy = w - 70, h + 16
        for r in (44, 72, 100, 128):
            painter.drawEllipse(QPointF(cx, cy), r, r)
        painter.drawLine(cx - 128, cy, cx + 40, cy)
        painter.drawLine(cx, cy - 128, cx, cy)

        # Corner rivets
        rivet_color = QColor(p.border)
        painter.setBrush(QBrush(rivet_color))
        painter.setPen(Qt.PenStyle.NoPen)
        for rx, ry in ((10, 10), (w - 10, 10), (10, h - 10), (w - 10, h - 10)):
            painter.drawEllipse(QPointF(rx, ry), 2.5, 2.5)

        # Rocket Observatory Emblem
        badge_rect = QRectF(20, 15, 54, 54)
        painter.setBrush(QBrush(QColor(p.cobalt)))
        painter.setPen(QPen(QColor(p.border), 1.5))
        painter.drawRoundedRect(badge_rect, 6, 6)

        # Orbital ellipse inside emblem
        painter.setBrush(Qt.BrushStyle.NoBrush)
        painter.setPen(QPen(QColor(p.citron), 1.6))
        painter.save()
        painter.translate(47, 42)
        painter.rotate(-24)
        painter.drawEllipse(QPointF(0, 0), 21, 9)
        painter.restore()

        # Stylized rocket body
        painter.setBrush(QBrush(QColor("#F8FAFD")))
        painter.setPen(Qt.PenStyle.NoPen)
        rocket = QPolygonF([
            QPointF(47, 22),
            QPointF(54, 36),
            QPointF(52, 54),
            QPointF(42, 54),
            QPointF(40, 36),
        ])
        painter.drawPolygon(rocket)
        painter.setBrush(QBrush(QColor(p.tangerine)))
        painter.drawEllipse(QPointF(47, 38), 3.6, 3.6)
        flame = QPolygonF([QPointF(43, 55), QPointF(51, 55), QPointF(47, 63)])
        painter.drawPolygon(flame)

        # Vector-antialiased wordmark (bypasses GDI gasp grid-fitting and synthetic faux-bold)
        title_font = make_ui_font(self.display_font, 22.0, QFont.Weight.Normal, no_hinting=True)
        title_path = QPainterPath()
        title_path.addText(88.0, 44.0, title_font, "SPARKLET")
        painter.setPen(Qt.PenStyle.NoPen)
        painter.fillPath(title_path, QBrush(QColor(p.ink)))

        sub_font = make_ui_font(preferred_ui_font_family(), 8.75, QFont.Weight.DemiBold)
        painter.setFont(sub_font)
        painter.setPen(QColor(p.cobalt))
        painter.drawText(
            89,
            64,
            f"WINDOWS 11 ESP32 OBSERVATORY FLASHER  •  v{__version__}  •  {self.mode_badge.upper()}  •  GPL-3.0",
        )

        # Bottom machined brass/cobalt rule
        painter.setPen(QPen(QColor(p.cobalt), 2.5))
        painter.drawLine(0, h - 1, w, h - 1)


class VacuumTubeFlashMeter(QWidget):
    """Graduated 0-100% 1950s laboratory flash progress meter."""

    def __init__(self, palette: SparkletPalette, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.palette_cfg = palette
        self._value = 0.0
        self._label = "READY — SELECT COM PORT & FIRMWARE"
        self.setFixedHeight(54)

    def set_palette_cfg(self, palette: SparkletPalette) -> None:
        self.palette_cfg = palette
        self.update()

    def set_progress(self, fraction: float, label: str) -> None:
        self._value = max(0.0, min(1.0, fraction))
        self._label = label
        self.update()

    def paintEvent(self, _event: Any) -> None:
        p = self.palette_cfg
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        painter.setRenderHint(QPainter.RenderHint.TextAntialiasing, True)
        w, h = self.width(), self.height()

        painter.setFont(make_ui_font(preferred_ui_font_family(), 9.0, QFont.Weight.DemiBold))
        painter.setPen(QColor(p.ink))
        painter.drawText(2, 15, f"{self._label} ({int(self._value * 100)}%)")

        bar_rect = QRectF(2, 23, w - 4, 18)
        painter.setBrush(QBrush(QColor(p.recessed)))
        painter.setPen(QPen(QColor(p.border), 1.2))
        painter.drawRoundedRect(bar_rect, 3, 3)

        fill_w = max(0.0, (bar_rect.width() - 4) * self._value)
        if fill_w > 1:
            fill_color = QColor(p.jade if self._value >= 0.999 else p.tangerine)
            painter.setBrush(QBrush(fill_color))
            painter.setPen(Qt.PenStyle.NoPen)
            painter.drawRoundedRect(QRectF(4, 25, fill_w, 14), 2, 2)

        # Ruler tick marks at 0%, 25%, 50%, 75%, 100%
        painter.setPen(QPen(QColor(p.ink_muted), 1))
        painter.setFont(make_ui_font(preferred_mono_font_family(), 7.75))
        for pct in (0, 25, 50, 75, 100):
            tx = 2 + (w - 4) * (pct / 100.0)
            painter.drawLine(QPointF(tx, 42), QPointF(tx, 46))
            align_x = tx - (24 if pct == 100 else (0 if pct == 0 else 10))
            painter.drawText(int(align_x), 53, f"{pct}%")


class CrtOscilloscopeWidget(QWidget):
    """Live 6-channel CRT phosphor oscilloscope for ESP32 serial plotter streams."""

    def __init__(self, palette: SparkletPalette, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.palette_cfg = palette
        self.channels: dict[str, deque[float]] = {}
        self.setMinimumHeight(165)

    def set_palette_cfg(self, palette: SparkletPalette) -> None:
        self.palette_cfg = palette
        self.update()

    def clear_traces(self) -> None:
        self.channels.clear()
        self.update()

    def push_samples(self, samples: dict[str, float]) -> None:
        if not samples:
            return
        for key, val in samples.items():
            if key not in self.channels and len(self.channels) >= 6:
                continue
            buf = self.channels.setdefault(key, deque(maxlen=120))
            buf.append(val)
        self.update()

    def paintEvent(self, _event: Any) -> None:
        p = self.palette_cfg
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        painter.setRenderHint(QPainter.RenderHint.TextAntialiasing, True)
        w, h = self.width(), self.height()

        painter.fillRect(0, 0, w, h, QColor(p.crt_bg))
        painter.setPen(QPen(QColor(p.crt_grid), 1))
        for i in range(1, 8):
            x = int(w * i / 8)
            painter.drawLine(x, 0, x, h)
        for j in range(1, 5):
            y = int(h * j / 5)
            painter.drawLine(0, y, w, y)

        painter.setPen(QPen(QColor(p.border), 1.2))
        painter.drawRect(0, 0, w - 1, h - 1)

        if not self.channels:
            painter.setPen(QColor(p.crt_ink))
            painter.setFont(make_ui_font(preferred_mono_font_family(), 9.25))
            painter.drawText(
                QRectF(0, 0, w, h),
                Qt.AlignmentFlag.AlignCenter,
                "CRT OSCILLOSCOPE READY  •  Stream 'temp:24.5 rssi:-58' or CSV numbers on COM port",
            )
            return

        all_vals = [v for dq in self.channels.values() for v in dq]
        lo = min(all_vals)
        hi = max(all_vals)
        if abs(hi - lo) < 1e-6:
            lo -= 1.0
            hi += 1.0
        pad = (hi - lo) * 0.12
        lo -= pad
        hi += pad

        trace_colors = [p.jade, p.tangerine, p.citron, p.cobalt, p.violet, p.berry]
        legend_x = 10
        painter.setFont(make_ui_font(preferred_mono_font_family(), 8.75, QFont.Weight.DemiBold))

        for idx, (name, dq) in enumerate(self.channels.items()):
            col = QColor(trace_colors[idx % len(trace_colors)])
            painter.setPen(QPen(col, 2.0))
            pts = list(dq)
            if len(pts) >= 2:
                path = QPainterPath()
                for i, v in enumerate(pts):
                    x = 8 + (w - 16) * (i / max(1, len(pts) - 1))
                    y = (h - 14) - (h - 36) * ((v - lo) / (hi - lo))
                    if i == 0:
                        path.moveTo(x, y)
                    else:
                        path.lineTo(x, y)
                painter.drawPath(path)

            last_txt = f"{name}:{pts[-1]:.2f}"
            painter.setPen(col)
            painter.drawText(legend_x, 16, last_txt)
            legend_x += max(92, len(last_txt) * 8 + 16)


def make_help_circle_button(on_click: Callable[[], None], tooltip: str = "Open Sparklet Help Manual (F1)") -> QPushButton:
    """Creates the circular question-mark (?) button accessible from every screen and dialog."""
    btn = QPushButton("?")
    btn.setObjectName("HelpCircleBtn")
    btn.setToolTip(tooltip)
    btn.setCursor(Qt.CursorShape.PointingHandCursor)
    btn.setFocusPolicy(Qt.FocusPolicy.NoFocus)
    btn.clicked.connect(on_click)
    return btn


# --- Dialogs ---


class HelpDialog(QDialog):
    """Complete searchable Sparklet Help Manual accessible via circled ? button or F1."""

    def __init__(
        self,
        palette: SparkletPalette,
        initial_section_id: str = "quick_start",
        data_dir: Path | None = None,
        parent: QWidget | None = None,
    ) -> None:
        super().__init__(parent)
        self.palette_cfg = palette
        self.data_dir = data_dir
        self._visible_sections = list(HELP_SECTIONS)
        self.setWindowTitle(f"Sparklet v{__version__} — Complete Help Manual (F1)")
        self.resize(960, 680)
        self.setMinimumSize(720, 500)

        root = QVBoxLayout(self)
        root.setSpacing(8)

        # Top search bar
        top = QHBoxLayout()
        hdr = QLabel("SPARKLET COMPLETE HELP MANUAL")
        hdr.setObjectName("SectionTitle")
        self.search_box = QLineEdit()
        self.search_box.setPlaceholderText("Search help topics (e.g. data dir, COM port, OTA, WLED, bootloop, F1)...")
        self.search_box.textChanged.connect(self._filter_sections)
        top.addWidget(hdr)
        top.addSpacing(12)
        top.addWidget(self.search_box, 1)
        root.addLayout(top)

        # Split TOC + Content viewer
        splitter = QSplitter(Qt.Orientation.Horizontal)
        self.toc_list = QListWidget()
        self.toc_list.setMinimumWidth(250)
        self.toc_list.currentRowChanged.connect(self._render_selected_section)

        self.viewer = QTextBrowser()
        self.viewer.setObjectName("HelpViewer")
        self.viewer.setOpenExternalLinks(True)

        splitter.addWidget(self.toc_list)
        splitter.addWidget(self.viewer)
        splitter.setSizes([270, 670])
        root.addWidget(splitter, 1)

        # Bottom action buttons
        bottom = QHBoxLayout()
        open_file_btn = QPushButton("Open Help File (SPARKLET_HELP.md)")
        open_file_btn.clicked.connect(self._open_help_file_externally)
        copy_btn = QPushButton("Copy Current Section")
        copy_btn.clicked.connect(self._copy_current_section)
        close_btn = QPushButton("Close")
        close_btn.setObjectName("CobaltButton")
        close_btn.clicked.connect(self.accept)
        bottom.addWidget(open_file_btn)
        bottom.addWidget(copy_btn)
        bottom.addStretch()
        bottom.addWidget(close_btn)
        root.addLayout(bottom)

        self._populate_toc(select_id=initial_section_id)

    def _populate_toc(self, select_id: str | None = None) -> None:
        self.toc_list.blockSignals(True)
        self.toc_list.clear()
        target_row = 0
        for idx, sec in enumerate(self._visible_sections):
            item = QListWidgetItem(sec.title)
            item.setToolTip(sec.summary)
            self.toc_list.addItem(item)
            if select_id and sec.id == select_id:
                target_row = idx
        self.toc_list.blockSignals(False)
        if self._visible_sections:
            self.toc_list.setCurrentRow(target_row)
            self._render_selected_section(target_row)
        else:
            p = self.palette_cfg
            self.viewer.setHtml(
                render_help_html(
                    "# No Matching Help Topics\n\nTry a shorter keyword such as `COM`, `data dir`, `catalog`, `OTA`, `NVS`, or `F1`.",
                    is_dark=p.is_dark,
                    accent=p.cobalt,
                    border=p.border,
                    recessed=p.recessed,
                    ink=p.ink,
                    ink_muted=p.ink_muted,
                )
            )

    def _filter_sections(self, text: str) -> None:
        q = text.strip().lower()
        if not q:
            self._visible_sections = list(HELP_SECTIONS)
        else:
            self._visible_sections = [
                sec
                for sec in HELP_SECTIONS
                if q in sec.title.lower() or q in sec.summary.lower() or q in sec.markdown.lower()
            ]
        self._populate_toc()

    def _render_selected_section(self, row: int) -> None:
        if row < 0 or row >= len(self._visible_sections):
            return
        sec = self._visible_sections[row]
        p = self.palette_cfg
        self.viewer.setHtml(
            render_help_html(
                sec.markdown,
                is_dark=p.is_dark,
                accent=p.cobalt,
                border=p.border,
                recessed=p.recessed,
                ink=p.ink,
                ink_muted=p.ink_muted,
            )
        )

    def select_section(self, section_id: str) -> None:
        self.search_box.clear()
        self._visible_sections = list(HELP_SECTIONS)
        self._populate_toc(select_id=section_id)

    def _copy_current_section(self) -> None:
        row = self.toc_list.currentRow()
        if 0 <= row < len(self._visible_sections):
            QApplication.clipboard().setText(self._visible_sections[row].markdown)

    def _open_help_file_externally(self) -> None:
        bundled = resolve_resource_path("docs/SPARKLET_HELP.md")
        if bundled.is_file():
            target = bundled
        else:
            base = self.data_dir if self.data_dir is not None else default_data_dir()
            target = write_help_markdown_file(base / "SPARKLET_HELP.md")
        QDesktopServices.openUrl(QUrl.fromLocalFile(str(target)))


class DataDirDialog(QDialog):
    """Interactive Data Directory Manager opened by clicking the DATA DIR pill."""

    def __init__(
        self,
        store: SparkletStore,
        on_switch_dir: Callable[[Path, bool], None],
        on_reset_default: Callable[[], None],
        on_scan_bins: Callable[[], int],
        on_open_help: Callable[[str], None],
        parent: QWidget | None = None,
    ) -> None:
        super().__init__(parent)
        self.store = store
        self._on_switch_dir = on_switch_dir
        self._on_reset_default = on_reset_default
        self._on_scan_bins = on_scan_bins
        self._on_open_help = on_open_help

        self.setWindowTitle("Sparklet Data Directory Manager")
        self.resize(650, 420)

        lay = QVBoxLayout(self)
        lay.setSpacing(10)

        hdr_row = QHBoxLayout()
        hdr = QLabel("ACTIVE DATA DIRECTORY & STORAGE")
        hdr.setObjectName("SectionTitle")
        hdr_row.addWidget(hdr)
        hdr_row.addStretch()
        hdr_row.addWidget(make_help_circle_button(lambda: self._on_open_help("data_dir"), "Data Directory Help (F1)"))
        lay.addLayout(hdr_row)

        self.path_edit = QLineEdit(str(self.store.data_dir))
        self.path_edit.setReadOnly(True)
        lay.addWidget(self.path_edit)

        self.mode_info = QLabel()
        self.mode_info.setObjectName("MutedLabel")
        self.mode_info.setWordWrap(True)
        lay.addWidget(self.mode_info)

        self.summary_box = QPlainTextEdit()
        self.summary_box.setReadOnly(True)
        self.summary_box.setMaximumHeight(165)
        lay.addWidget(self.summary_box)

        row1 = QHBoxLayout()
        choose_btn = QPushButton("Choose Data Folder...")
        choose_btn.setObjectName("PrimaryButton")
        choose_btn.clicked.connect(self._choose_folder)
        scan_btn = QPushButton("Scan Folder for .bin Files")
        scan_btn.setObjectName("CobaltButton")
        scan_btn.clicked.connect(self._scan_bins)
        row1.addWidget(choose_btn)
        row1.addWidget(scan_btn)
        lay.addLayout(row1)

        row2 = QHBoxLayout()
        open_btn = QPushButton("Open in File Explorer")
        open_btn.clicked.connect(self._open_explorer)
        self.reset_btn = QPushButton("Reset to Default Directory")
        self.reset_btn.clicked.connect(self._reset_default)
        close_btn = QPushButton("Close")
        close_btn.clicked.connect(self.accept)
        row2.addWidget(open_btn)
        row2.addWidget(self.reset_btn)
        row2.addStretch()
        row2.addWidget(close_btn)
        lay.addLayout(row2)

        f1 = QShortcut(QKeySequence(Qt.Key.Key_F1), self)
        f1.activated.connect(lambda: self._on_open_help("data_dir"))

        self._refresh_info()

    def _refresh_info(self) -> None:
        info = inspect_data_dir(self.store.data_dir)
        self.path_edit.setText(str(self.store.data_dir))
        default_dir = default_data_dir(self.store.is_portable)
        kind = "Custom Directory" if self.store.is_custom_data_dir else ("Default Portable" if self.store.is_portable else "Default Installed")
        self.mode_info.setText(f"Mode: {kind}  •  Default location: {default_dir}")
        self.reset_btn.setEnabled(self.store.is_custom_data_dir)

        cat_desc = (
            f"{Path(info['catalog_file']).name} ({info['catalog_entries']} builds)"
            if info["catalog_file"]
            else "None in this folder (using bundled Sparklet DB)"
        )
        lines = [
            f"Config file (config.json):           {'Found' if info['has_config'] else 'Not created yet'}",
            f"Catalog database in folder:          {cat_desc}",
            f"Manual firmware profiles:            {info['manual_count']}",
            f"Flash mission history entries:       {info['history_count']}",
            f"Offline Field Kit cache:             {info['field_kit_files']} file(s) ({info['field_kit_kb']} KB)",
            f"Local .bin images detected:          {len(info['local_bins'])}",
        ]
        if info["local_bins"]:
            lines.append("")
            lines.append("Detected .bin files (click 'Scan Folder for .bin Files' to import):")
            for p in info["local_bins"][:8]:
                lines.append(f"  • {Path(p).name}")
            if len(info["local_bins"]) > 8:
                lines.append(f"  … and {len(info['local_bins']) - 8} more")
        self.summary_box.setPlainText("\n".join(lines))

    def _choose_folder(self) -> None:
        chosen = QFileDialog.getExistingDirectory(
            self,
            "Select Sparklet Data Directory",
            str(self.store.data_dir),
        )
        if not chosen:
            return
        target = Path(chosen).resolve()
        if target == self.store.data_dir.resolve():
            return

        target_info = inspect_data_dir(target)
        copy_missing = False
        cur_info = inspect_data_dir(self.store.data_dir)
        cur_has_data = cur_info["has_config"] or cur_info["manual_count"] > 0 or cur_info["history_count"] > 0 or cur_info["field_kit_files"] > 0
        target_has_data = bool(
            target_info["has_config"]
            or target_info["catalog_file"]
            or target_info["manual_count"] > 0
            or target_info["history_count"] > 0
            or target_info["field_kit_files"] > 0
            or target_info["local_bins"]
        )

        if target_has_data:
            preview = (
                f"Target folder contains existing data:\n"
                f"• Catalog: {target_info['catalog_entries']} builds\n"
                f"• Manual profiles: {target_info['manual_count']}\n"
                f"• Mission history: {target_info['history_count']}\n"
                f"• Field Kit cache: {target_info['field_kit_files']} file(s)\n"
                f"• Local .bin files: {len(target_info['local_bins'])}\n\n"
                f"Switch Sparklet to use this folder directly?"
            )
            if QMessageBox.question(self, "Switch Data Directory", preview) != QMessageBox.StandardButton.Yes:
                return
        elif cur_has_data:
            ans = QMessageBox.question(
                self,
                "Migrate Existing Data?",
                "The selected folder does not contain Sparklet data yet.\n\n"
                "Copy your current settings, manual profiles, history, and Field Kit cache into the new folder?",
                QMessageBox.StandardButton.Yes | QMessageBox.StandardButton.No | QMessageBox.StandardButton.Cancel,
            )
            if ans == QMessageBox.StandardButton.Cancel:
                return
            copy_missing = ans == QMessageBox.StandardButton.Yes

        self._on_switch_dir(target, copy_missing)
        self.store = self.parent().store  # type: ignore[union-attr]
        self._refresh_info()

    def _scan_bins(self) -> None:
        added = self._on_scan_bins()
        self._refresh_info()
        if added > 0:
            QMessageBox.information(self, "Local .bin Scan", f"Imported {added} new .bin firmware file(s) from the Data Directory into your Catalog!")
        else:
            QMessageBox.information(
                self,
                "Local .bin Scan",
                "No new .bin files found (any existing .bin files are already in your catalog, or place .bin files in this folder or its 'firmware/' subfolder).",
            )

    def _open_explorer(self) -> None:
        QDesktopServices.openUrl(QUrl.fromLocalFile(str(self.store.data_dir)))

    def _reset_default(self) -> None:
        self._on_reset_default()
        self.store = self.parent().store  # type: ignore[union-attr]
        self._refresh_info()


class CatalogManagerDialog(QDialog):
    """Interactive Catalog Source & Status dialog opened by clicking the CATALOG pill."""

    def __init__(
        self,
        catalog_mgr: CatalogManager,
        total_catalog: int,
        total_manual: int,
        categories_summary: str,
        on_open_tab: Callable[[], None],
        on_sync_live: Callable[[], None],
        on_load_local_file: Callable[[], None],
        on_import_manifest_url: Callable[[], None],
        on_reset_bundled: Callable[[], None],
        on_open_help: Callable[[str], None],
        parent: QWidget | None = None,
    ) -> None:
        super().__init__(parent)
        self._on_open_help = on_open_help
        self.setWindowTitle("Sparklet Firmware Catalog Manager")
        self.resize(620, 390)

        lay = QVBoxLayout(self)
        lay.setSpacing(10)

        hdr_row = QHBoxLayout()
        hdr = QLabel("FIRMWARE CATALOG DATABASE & SOURCES")
        hdr.setObjectName("SectionTitle")
        hdr_row.addWidget(hdr)
        hdr_row.addStretch()
        hdr_row.addWidget(make_help_circle_button(lambda: self._on_open_help("catalog"), "Firmware Catalog Help (F1)"))
        lay.addLayout(hdr_row)

        info_box = QPlainTextEdit()
        info_box.setReadOnly(True)
        info_box.setMaximumHeight(155)
        info_box.setPlainText(
            f"Active Catalog:      {catalog_mgr.active_source_label}\n"
            f"Source Path / URL:   {catalog_mgr.active_source_path or 'Bundled database'}\n"
            f"Last Generated:      {catalog_mgr.generated_at or 'N/A'}\n"
            f"Curated Builds:      {total_catalog}\n"
            f"Manual / Local:      {total_manual}\n"
            f"Categories:          {categories_summary}"
        )
        lay.addWidget(info_box)

        row1 = QHBoxLayout()
        browse_btn = QPushButton("Open Firmware Catalog Tab →")
        browse_btn.setObjectName("PrimaryButton")
        browse_btn.clicked.connect(lambda: (self.accept(), on_open_tab()))
        sync_btn = QPushButton("↻ Sync Live DB from GitHub")
        sync_btn.setObjectName("CobaltButton")
        sync_btn.clicked.connect(lambda: (self.accept(), on_sync_live()))
        row1.addWidget(browse_btn)
        row1.addWidget(sync_btn)
        lay.addLayout(row1)

        row2 = QHBoxLayout()
        load_json_btn = QPushButton("Load Local Catalog JSON...")
        load_json_btn.clicked.connect(lambda: (self.accept(), on_load_local_file()))
        manifest_btn = QPushButton("Import manifest.json URL...")
        manifest_btn.clicked.connect(lambda: (self.accept(), on_import_manifest_url()))
        reset_btn = QPushButton("Reset to Bundled DB")
        reset_btn.clicked.connect(lambda: (self.accept(), on_reset_bundled()))
        row2.addWidget(load_json_btn)
        row2.addWidget(manifest_btn)
        row2.addWidget(reset_btn)
        lay.addLayout(row2)

        close_row = QHBoxLayout()
        close_row.addStretch()
        close_btn = QPushButton("Close")
        close_btn.clicked.connect(self.accept)
        close_row.addWidget(close_btn)
        lay.addLayout(close_row)

        f1 = QShortcut(QKeySequence(Qt.Key.Key_F1), self)
        f1.activated.connect(lambda: self._on_open_help("catalog"))


class UpdateDialog(QDialog):
    """In-app Software Update Manager supporting manual check, opt-in auto-check, and opt-in auto-install with schedule options."""

    def __init__(
        self,
        current_mode: str,
        check_on_startup: bool,
        check_interval: str,
        last_result: UpdateCheckResult | None,
        is_portable: bool,
        on_set_mode: Callable[[str], None],
        on_set_schedule: Callable[[bool, str], None],
        on_check_now: Callable[[], None],
        on_download_install: Callable[[], None],
        on_skip_build: Callable[[], None],
        on_open_help: Callable[[str], None],
        parent: QWidget | None = None,
    ) -> None:
        super().__init__(parent)
        self._on_set_mode = on_set_mode
        self._on_set_schedule = on_set_schedule
        self._on_check_now = on_check_now
        self._on_download_install = on_download_install
        self._on_skip_build = on_skip_build
        self._on_open_help = on_open_help
        self._is_portable = is_portable
        self._last_result: UpdateCheckResult | None = last_result

        self.setWindowTitle("Sparklet Software Updates")
        self.resize(670, 540)

        lay = QVBoxLayout(self)
        lay.setSpacing(10)

        hdr_row = QHBoxLayout()
        hdr = QLabel("SPARKLET APPLICATION UPDATES")
        hdr.setObjectName("SectionTitle")
        hdr_row.addWidget(hdr)
        hdr_row.addStretch()
        hdr_row.addWidget(make_help_circle_button(lambda: self._on_open_help("app_updates"), "Updates Help (F1)"))
        lay.addLayout(hdr_row)

        # Update Policy Radio Group + Automatic Schedule Options
        policy_card = QFrame()
        policy_card.setObjectName("PanelCard")
        policy_lay = QVBoxLayout(policy_card)
        policy_lay.setContentsMargins(12, 10, 12, 10)
        policy_lay.setSpacing(6)
        p_lbl = QLabel("UPDATE PREFERENCE (AUTOMATIC CHECKING IS OPT-IN)")
        p_lbl.setObjectName("SectionTitle")
        policy_lay.addWidget(p_lbl)

        self.rb_manual = QRadioButton(UPDATE_MODE_LABELS[UPDATE_MODE_MANUAL])
        self.rb_auto_check = QRadioButton(UPDATE_MODE_LABELS[UPDATE_MODE_AUTO_CHECK])
        self.rb_auto_install = QRadioButton(UPDATE_MODE_LABELS[UPDATE_MODE_AUTO_INSTALL])
        policy_lay.addWidget(self.rb_manual)
        policy_lay.addWidget(self.rb_auto_check)
        policy_lay.addWidget(self.rb_auto_install)

        sched_row = QHBoxLayout()
        sched_row.setContentsMargins(18, 4, 0, 0)
        self.chk_startup = QCheckBox("Check on startup")
        self.chk_startup.setChecked(bool(check_on_startup))
        sched_row.addWidget(self.chk_startup)
        sched_row.addSpacing(12)
        sched_lbl = QLabel("Check interval:")
        sched_lbl.setObjectName("MutedLabel")
        sched_row.addWidget(sched_lbl)
        self.interval_cb = QComboBox()
        for key in VALID_UPDATE_INTERVALS:
            self.interval_cb.addItem(UPDATE_INTERVAL_LABELS[key], key)
        sched_row.addWidget(self.interval_cb, 1)
        policy_lay.addLayout(sched_row)
        lay.addWidget(policy_card)

        norm_mode = normalize_update_mode(current_mode)
        self._select_mode_radio(norm_mode)
        self._sync_schedule_controls(norm_mode, check_on_startup, check_interval)
        self.rb_manual.toggled.connect(lambda on: on and self._on_set_mode(UPDATE_MODE_MANUAL))
        self.rb_auto_check.toggled.connect(lambda on: on and self._on_set_mode(UPDATE_MODE_AUTO_CHECK))
        self.rb_auto_install.toggled.connect(lambda on: on and self._on_set_mode(UPDATE_MODE_AUTO_INSTALL))
        self.chk_startup.toggled.connect(lambda _v: self._emit_schedule())
        self.interval_cb.currentIndexChanged.connect(lambda _i: self._emit_schedule())

        # Status & Release Details
        self.status_label = QLabel("Click 'Check for Updates Now' to query GitHub Releases.")
        self.status_label.setWordWrap(True)
        self.status_label.setStyleSheet("font-weight: 600;")
        lay.addWidget(self.status_label)

        self.progress_bar = QProgressBar()
        self.progress_bar.setRange(0, 100)
        self.progress_bar.setValue(0)
        self.progress_bar.setVisible(False)
        lay.addWidget(self.progress_bar)

        self.details_box = QPlainTextEdit()
        self.details_box.setReadOnly(True)
        lay.addWidget(self.details_box, 1)

        # Action Buttons
        row1 = QHBoxLayout()
        self.check_btn = QPushButton("↻ Check for Updates Now")
        self.check_btn.setObjectName("CobaltButton")
        self.check_btn.clicked.connect(self._on_check_now)
        self.install_btn = QPushButton("⬇ Download & Install Update")
        self.install_btn.setObjectName("PrimaryButton")
        self.install_btn.setEnabled(False)
        self.install_btn.clicked.connect(self._on_download_install)
        row1.addWidget(self.check_btn)
        row1.addWidget(self.install_btn)
        lay.addLayout(row1)

        row2 = QHBoxLayout()
        self.github_btn = QPushButton("View Release on GitHub ↗")
        self.github_btn.clicked.connect(self._open_release_page)
        self.skip_btn = QPushButton("Skip This Build")
        self.skip_btn.setEnabled(False)
        self.skip_btn.clicked.connect(self._on_skip_build)
        close_btn = QPushButton("Close")
        close_btn.clicked.connect(self.accept)
        row2.addWidget(self.github_btn)
        row2.addWidget(self.skip_btn)
        row2.addStretch()
        row2.addWidget(close_btn)
        lay.addLayout(row2)

        f1 = QShortcut(QKeySequence(Qt.Key.Key_F1), self)
        f1.activated.connect(lambda: self._on_open_help("app_updates"))

        self.update_view(last_result, current_mode=norm_mode, check_on_startup=check_on_startup, check_interval=check_interval)

    def _emit_schedule(self) -> None:
        self._on_set_schedule(self.chk_startup.isChecked(), str(self.interval_cb.currentData() or UPDATE_INTERVAL_24H))

    def _select_mode_radio(self, mode: str) -> None:
        self.rb_manual.blockSignals(True)
        self.rb_auto_check.blockSignals(True)
        self.rb_auto_install.blockSignals(True)
        self.rb_manual.setChecked(mode == UPDATE_MODE_MANUAL)
        self.rb_auto_check.setChecked(mode == UPDATE_MODE_AUTO_CHECK)
        self.rb_auto_install.setChecked(mode == UPDATE_MODE_AUTO_INSTALL)
        self.rb_manual.blockSignals(False)
        self.rb_auto_check.blockSignals(False)
        self.rb_auto_install.blockSignals(False)

    def _sync_schedule_controls(self, mode: str, check_on_startup: bool, check_interval: str) -> None:
        auto_enabled = normalize_update_mode(mode) != UPDATE_MODE_MANUAL
        self.chk_startup.blockSignals(True)
        self.chk_startup.setChecked(bool(check_on_startup))
        self.chk_startup.setEnabled(auto_enabled)
        self.chk_startup.blockSignals(False)

        norm_int = normalize_update_interval(check_interval)
        idx = self.interval_cb.findData(norm_int)
        self.interval_cb.blockSignals(True)
        if idx >= 0:
            self.interval_cb.setCurrentIndex(idx)
        self.interval_cb.setEnabled(auto_enabled)
        self.interval_cb.blockSignals(False)

    def set_busy(self, busy: bool, message: str = "", progress_pct: int | None = None) -> None:
        self.check_btn.setEnabled(not busy)
        if busy:
            self.install_btn.setEnabled(False)
            self.skip_btn.setEnabled(False)
        if message:
            self.status_label.setText(message)
        if progress_pct is None:
            self.progress_bar.setVisible(busy)
            if busy:
                self.progress_bar.setRange(0, 0)
        else:
            self.progress_bar.setVisible(True)
            self.progress_bar.setRange(0, 100)
            self.progress_bar.setValue(max(0, min(100, int(progress_pct))))

    def update_view(
        self,
        result: UpdateCheckResult | None,
        current_mode: str | None = None,
        check_on_startup: bool | None = None,
        check_interval: str | None = None,
    ) -> None:
        eff_mode = normalize_update_mode(current_mode) if current_mode is not None else (
            UPDATE_MODE_AUTO_INSTALL if self.rb_auto_install.isChecked()
            else UPDATE_MODE_AUTO_CHECK if self.rb_auto_check.isChecked()
            else UPDATE_MODE_MANUAL
        )
        if current_mode is not None:
            self._select_mode_radio(eff_mode)
        self._sync_schedule_controls(
            eff_mode,
            self.chk_startup.isChecked() if check_on_startup is None else check_on_startup,
            str(self.interval_cb.currentData() or UPDATE_INTERVAL_24H) if check_interval is None else check_interval,
        )
        self._last_result = result
        local = result.local_info if result else load_local_build_info(self._is_portable)
        edition = "Windows 11 Portable" if local.is_portable else "Windows 11 Installed"
        commit_txt = f" ({local.commit_sha})" if local.commit_sha else ""
        lines = [
            f"Current Edition:  {edition}",
            f"Current Build:    v{local.version}{commit_txt}",
        ]
        if local.built_at:
            lines.append(f"Built At (UTC):   {local.built_at}")

        if result is None:
            self.status_label.setText("No update check performed yet this session.")
            self.install_btn.setEnabled(False)
            self.skip_btn.setEnabled(False)
            self.progress_bar.setVisible(False)
            lines.append("")
            lines.append("Click 'Check for Updates Now' to check GitHub Releases for a newer Sparklet build.")
        else:
            self.status_label.setText(result.summary)
            self.progress_bar.setVisible(False)
            self.check_btn.setEnabled(True)
            self.install_btn.setEnabled(result.update_available and result.remote_info is not None)
            self.skip_btn.setEnabled(result.update_available and result.remote_info is not None)
            if result.remote_info:
                r = result.remote_info
                mb = r.size_bytes / (1024 * 1024) if r.size_bytes > 0 else 0.0
                lines.extend(
                    [
                        "",
                        f"Latest Release:   {r.release_name}",
                        f"Asset Package:    {r.asset_name} ({mb:.1f} MB)",
                        f"Updated (UTC):    {r.updated_at or 'N/A'}",
                        f"SHA-256 Digest:   {r.sha256[:24] + '…' if r.sha256 else 'Not published'}",
                    ]
                )
                if r.notes:
                    lines.extend(["", "Release Notes:", r.notes])
        self.details_box.setPlainText("\n".join(lines))

    def _open_release_page(self) -> None:
        url = (
            self._last_result.remote_info.html_url
            if self._last_result and self._last_result.remote_info
            else RELEASES_PAGE_URL
        )
        QDesktopServices.openUrl(QUrl(url))


class ManualProfileDialog(QDialog):
    """Add custom single-file or multi-part ESP32 firmware profile by hand."""

    def __init__(self, parent: QWidget | None = None, on_open_help: Callable[[str], None] | None = None) -> None:
        super().__init__(parent)
        self.setWindowTitle("Add Manual ESP32 Firmware Resource")
        self.resize(620, 460)
        layout = QVBoxLayout(self)

        if on_open_help:
            hdr_row = QHBoxLayout()
            lbl = QLabel("CUSTOM SINGLE OR MULTI-PART PROFILE")
            lbl.setObjectName("SectionTitle")
            hdr_row.addWidget(lbl)
            hdr_row.addStretch()
            hdr_row.addWidget(make_help_circle_button(lambda: on_open_help("catalog"), "Manual Profile Help (F1)"))
            layout.addLayout(hdr_row)
            f1 = QShortcut(QKeySequence(Qt.Key.Key_F1), self)
            f1.activated.connect(lambda: on_open_help("catalog"))

        form = QFormLayout()
        self.name_edit = QLineEdit()
        self.name_edit.setPlaceholderText("e.g. Custom ESP32-S3 Sensor Node")
        self.version_edit = QLineEdit("custom")
        self.chip_combo = QComboBox()
        self.chip_combo.addItems(["ESP32", "ESP32-S3", "ESP32-C3", "ESP32-C6", "ESP32-C5", "ESP32-S2", "ESP32-C2", "ESP32-H2", "ESP32-P4", "ESP8266"])
        self.board_combo = QComboBox()
        self.board_combo.addItems([b for b in DEFAULT_BOARD_MODELS if b != "All Boards"])
        self.summary_edit = QLineEdit()
        self.summary_edit.setPlaceholderText("Optional notes about this firmware build")
        form.addRow("Name:", self.name_edit)
        form.addRow("Version:", self.version_edit)
        form.addRow("Target Chip:", self.chip_combo)
        form.addRow("Board Model:", self.board_combo)
        form.addRow("Notes:", self.summary_edit)
        layout.addLayout(form)

        seg_hdr = QHBoxLayout()
        seg_hdr.addWidget(QLabel("Flash Segments (Offset + Local .bin or HTTPS URL):"))
        add_row_btn = QPushButton("+ Add Segment")
        add_row_btn.clicked.connect(self._add_segment_row)
        browse_btn = QPushButton("Browse .bin for Selected Row")
        browse_btn.clicked.connect(self._browse_for_row)
        seg_hdr.addStretch()
        seg_hdr.addWidget(browse_btn)
        seg_hdr.addWidget(add_row_btn)
        layout.addLayout(seg_hdr)

        self.seg_table = QTableWidget(0, 3)
        self.seg_table.setHorizontalHeaderLabels(["Label", "Offset (hex)", "Local File Path or HTTPS URL"])
        self.seg_table.horizontalHeader().setSectionResizeMode(0, QHeaderView.ResizeMode.ResizeToContents)
        self.seg_table.horizontalHeader().setSectionResizeMode(1, QHeaderView.ResizeMode.ResizeToContents)
        self.seg_table.horizontalHeader().setSectionResizeMode(2, QHeaderView.ResizeMode.Stretch)
        layout.addWidget(self.seg_table)
        self._add_segment_row("Application", "0x10000", "")

        buttons = QDialogButtonBox(QDialogButtonBox.StandardButton.Ok | QDialogButtonBox.StandardButton.Cancel)
        buttons.accepted.connect(self.accept)
        buttons.rejected.connect(self.reject)
        layout.addWidget(buttons)

    def _add_segment_row(self, label: str = "", offset: str = "0x10000", loc: str = "") -> None:
        r = self.seg_table.rowCount()
        self.seg_table.insertRow(r)
        self.seg_table.setItem(r, 0, QTableWidgetItem(label or f"Part {r + 1}"))
        self.seg_table.setItem(r, 1, QTableWidgetItem(offset))
        self.seg_table.setItem(r, 2, QTableWidgetItem(loc))

    def _browse_for_row(self) -> None:
        row = self.seg_table.currentRow()
        if row < 0:
            row = 0
        path, _ = QFileDialog.getOpenFileName(self, "Select ESP32 .bin Firmware", "", "Firmware Binaries (*.bin);;All Files (*.*)")
        if path:
            self.seg_table.setItem(row, 2, QTableWidgetItem(path))
            if not self.name_edit.text().strip():
                self.name_edit.setText(Path(path).stem)

    def build_entry(self) -> dict[str, Any] | None:
        name = self.name_edit.text().strip()
        if not name:
            return None
        parts = []
        for r in range(self.seg_table.rowCount()):
            lbl = (self.seg_table.item(r, 0).text() if self.seg_table.item(r, 0) else f"Part {r + 1}").strip()
            off = (self.seg_table.item(r, 1).text() if self.seg_table.item(r, 1) else "0x10000").strip()
            loc = (self.seg_table.item(r, 2).text() if self.seg_table.item(r, 2) else "").strip()
            if loc:
                parts.append({"label": lbl, "flashOffset": off, "downloadUrl": loc})
        if not parts:
            return None
        return {
            "id": f"manual-{int(time.time())}",
            "name": name,
            "version": self.version_edit.text().strip() or "custom",
            "chip": self.chip_combo.currentText(),
            "boardModel": self.board_combo.currentText(),
            "category": "Manual",
            "summary": self.summary_edit.text().strip() or "User-added manual firmware profile",
            "flashOffset": parts[0]["flashOffset"],
            "downloadUrl": parts[-1]["downloadUrl"],
            "parts": parts,
            "manual": True,
        }


# --- Main Application Window ---


class SparkletMainWindow(QMainWindow):
    def __init__(
        self,
        is_portable: bool = False,
        initial_deeplink: str | None = None,
        cli_data_dir: str | None = None,
    ) -> None:
        super().__init__()
        self.store = SparkletStore(portable=is_portable, cli_data_dir=cli_data_dir)
        self.catalog_mgr = CatalogManager(self.store)
        self.config = self.store.load_config()
        self.is_dark = bool(self.config.get("dark_mode", False))
        self.display_font, self.body_font = load_sparklet_fonts()
        self.palette_cfg = SPUTNIK_DARK if self.is_dark else OBSERVATORY_LIGHT

        self.ports: list[ComPortInfo] = []
        self.catalog_entries: list[dict[str, Any]] = []
        self.manual_entries: list[dict[str, Any]] = self.store.load_manual_resources()
        self.history_entries: list[dict[str, Any]] = self.store.load_history()
        self.selected_entry: dict[str, Any] | None = None
        self.last_chip_info: EspChipInfo | None = None
        self.last_partition_table: EspPartitionTable | None = None
        self.log_lines: list[str] = []
        self.batch_success_count = 0
        self.active_worker: TaskWorker | None = None
        self.update_worker: TaskWorker | None = None
        self.serial_thread: SerialMonitorThread | None = None
        self._help_dialog: HelpDialog | None = None
        self._update_dialog: UpdateDialog | None = None
        self.update_mode: str = normalize_update_mode(self.config.get("update_mode", UPDATE_MODE_MANUAL))
        self.update_check_on_startup: bool = bool(self.config.get("update_check_on_startup", True))
        self.update_check_interval: str = normalize_update_interval(self.config.get("update_check_interval", UPDATE_INTERVAL_24H))
        self.last_update_check_ts: float = float(self.config.get("last_update_check_ts", 0.0) or 0.0)
        self.last_update_result: UpdateCheckResult | None = None
        self._pending_auto_install: UpdateCheckResult | None = None

        mode_label = "Portable Edition" if self.store.is_portable else "Windows 11 Installed"
        self.setWindowTitle(f"Sparklet v{__version__} — {mode_label}")
        self.resize(1240, 820)
        self.setMinimumSize(980, 680)

        self._build_ui(mode_label)
        self._setup_shortcuts()
        self._apply_theme()
        self._load_initial_data()
        self._refresh_ports()

        if initial_deeplink:
            QTimer.singleShot(250, lambda: self._import_deeplink_text(initial_deeplink))

        # Non-blocking opt-in automatic update check on startup + 15-minute schedule heartbeat
        QTimer.singleShot(3500, lambda: self._maybe_run_auto_update_check(is_startup=True))
        self._auto_update_timer = QTimer(self)
        self._auto_update_timer.setInterval(15 * 60 * 1000)
        self._auto_update_timer.timeout.connect(lambda: self._maybe_run_auto_update_check(is_startup=False))
        self._auto_update_timer.start()

    # --- UI Construction ---

    def _build_ui(self, mode_label: str) -> None:
        central = QWidget()
        self.setCentralWidget(central)
        root = QVBoxLayout(central)
        root.setContentsMargins(10, 8, 10, 8)
        root.setSpacing(8)

        # Observatory Header + Controls Overlay Bar
        header_wrap = QFrame()
        header_lay = QVBoxLayout(header_wrap)
        header_lay.setContentsMargins(0, 0, 0, 0)
        header_lay.setSpacing(6)
        self.header_widget = ObservatoryHeaderWidget(self.palette_cfg, self.display_font, mode_label)
        header_lay.addWidget(self.header_widget)

        top_bar = QHBoxLayout()
        top_bar.setContentsMargins(2, 0, 2, 0)
        top_bar.setSpacing(6)

        self.mode_pill = QPushButton(f"DATA DIR: {self.store.data_dir}")
        self.mode_pill.setObjectName("BadgePillBtn")
        self.mode_pill.setCursor(Qt.CursorShape.PointingHandCursor)
        self.mode_pill.setToolTip("Click to change Data Directory, inspect stored data, scan .bin files, or open folder")
        self.mode_pill.clicked.connect(self._open_data_dir_dialog)

        self.db_status_pill = QPushButton("CATALOG: LOADING...")
        self.db_status_pill.setObjectName("BadgePillBtn")
        self.db_status_pill.setCursor(Qt.CursorShape.PointingHandCursor)
        self.db_status_pill.setToolTip("Click to manage firmware catalog source, load a local JSON catalog, or browse catalog")
        self.db_status_pill.clicked.connect(self._open_catalog_manager_dialog)

        top_bar.addWidget(self.mode_pill)
        top_bar.addWidget(self.db_status_pill)
        top_bar.addStretch()

        self.sync_btn = QPushButton("↻ Sync Live DB")
        self.sync_btn.setObjectName("CobaltButton")
        self.sync_btn.setToolTip("Fetch the latest ESP32 firmware catalog from GitHub (Ctrl+Shift+S)")
        self.sync_btn.clicked.connect(self._sync_catalog)
        self.update_btn = QPushButton("⬆ Updates")
        self.update_btn.setToolTip("Check for Sparklet app updates or configure automatic updates (Ctrl+U)")
        self.update_btn.clicked.connect(self._open_update_dialog)
        self.theme_btn = QPushButton("☀ Lab Day / ☾ Orbit Night")
        self.theme_btn.setToolTip("Toggle Light / Dark theme (Ctrl+D)")
        self.theme_btn.clicked.connect(self._toggle_theme)
        self.help_btn = make_help_circle_button(
            self._open_help_for_current_tab,
            "Open Sparklet Complete Help Manual (F1)",
        )
        top_bar.addWidget(self.sync_btn)
        top_bar.addWidget(self.update_btn)
        top_bar.addWidget(self.theme_btn)
        top_bar.addWidget(self.help_btn)
        header_lay.addLayout(top_bar)
        root.addWidget(header_wrap)

        # 3-Band Radio Tuning Tabs
        self.tabs = QTabWidget()
        self.tabs.addTab(self._build_flash_tab(), "01  FLASH DECK")
        self.tabs.addTab(self._build_catalog_tab(), "02  FIRMWARE CATALOG")
        self.tabs.addTab(self._build_serial_lab_tab(), "03  SERIAL & LAB")
        root.addWidget(self.tabs, 1)

        self.status_bar = QStatusBar()
        self.setStatusBar(self.status_bar)
        self.status_bar.showMessage("Sparklet Observatory ready — plug in an ESP32/ESP8266 over USB-C. Press F1 or click (?) for Help.")

    def _setup_shortcuts(self) -> None:
        f1 = QShortcut(QKeySequence(Qt.Key.Key_F1), self)
        f1.setContext(Qt.ShortcutContext.ApplicationShortcut)
        f1.activated.connect(self._open_help_for_current_tab)

        QShortcut(QKeySequence("Ctrl+1"), self).activated.connect(lambda: self.tabs.setCurrentIndex(0))
        QShortcut(QKeySequence("Ctrl+2"), self).activated.connect(lambda: self.tabs.setCurrentIndex(1))
        QShortcut(QKeySequence("Ctrl+3"), self).activated.connect(lambda: self.tabs.setCurrentIndex(2))
        QShortcut(QKeySequence("Ctrl+F"), self).activated.connect(self._jump_to_catalog_search)
        QShortcut(QKeySequence("Ctrl+R"), self).activated.connect(self._refresh_ports)
        QShortcut(QKeySequence("Ctrl+Shift+S"), self).activated.connect(self._sync_catalog)
        QShortcut(QKeySequence("Ctrl+U"), self).activated.connect(self._open_update_dialog)
        QShortcut(QKeySequence("Ctrl+D"), self).activated.connect(self._toggle_theme)

    def _card(self, title: str, object_name: str = "PanelCard") -> tuple[QFrame, QVBoxLayout]:
        frame = QFrame()
        frame.setObjectName(object_name)
        lay = QVBoxLayout(frame)
        lay.setContentsMargins(12, 10, 12, 10)
        lay.setSpacing(8)
        lbl = QLabel(title.upper())
        lbl.setObjectName("SectionTitle")
        lay.addWidget(lbl)
        return frame, lay

    def _build_flash_tab(self) -> QWidget:
        splitter = QSplitter(Qt.Orientation.Horizontal)

        # Left column: Hardware COM Port + Board Settings + Launch Controls
        left_scroll = QScrollArea()
        left_scroll.setWidgetResizable(True)
        left_inner = QWidget()
        left_lay = QVBoxLayout(left_inner)
        left_lay.setSpacing(10)

        # COM Port Card
        com_card, com_lay = self._card("USB-C / COM Target Station", "PanelCard")
        port_row = QHBoxLayout()
        self.port_combo = QComboBox()
        refresh_ports_btn = QPushButton("↻ Scan COM")
        refresh_ports_btn.clicked.connect(self._refresh_ports)
        probe_btn = QPushButton("Probe Chip & MAC")
        probe_btn.setObjectName("CobaltButton")
        probe_btn.clicked.connect(self._probe_chip)
        port_row.addWidget(self.port_combo, 1)
        port_row.addWidget(refresh_ports_btn)
        port_row.addWidget(probe_btn)
        com_lay.addLayout(port_row)

        self.chip_status_label = QLabel("No chip probed yet — connect ESP32 via USB-C and click Probe.")
        self.chip_status_label.setObjectName("MutedLabel")
        self.chip_status_label.setWordWrap(True)
        com_lay.addWidget(self.chip_status_label)
        left_lay.addWidget(com_card)

        # Board Flash Settings Card
        cfg_card, cfg_lay = self._card("Board Flash Parameters & Safety", "PanelCardViolet")
        grid = QGridLayout()
        self.flash_mode_cb = QComboBox()
        self.flash_mode_cb.addItems(["AUTO", "DIO", "QIO", "DOUT", "QOUT"])
        self.flash_freq_cb = QComboBox()
        self.flash_freq_cb.addItems(["AUTO", "80 MHz", "40 MHz", "26 MHz", "20 MHz"])
        self.flash_size_cb = QComboBox()
        self.flash_size_cb.addItems(["AUTO", "4 MB", "8 MB", "16 MB", "32 MB", "2 MB", "1 MB"])
        self.baud_cb = QComboBox()
        self.baud_cb.addItems(["460800", "921600", "230400", "115200"])

        grid.addWidget(QLabel("SPI Mode:"), 0, 0)
        grid.addWidget(self.flash_mode_cb, 0, 1)
        grid.addWidget(QLabel("SPI Freq:"), 0, 2)
        grid.addWidget(self.flash_freq_cb, 0, 3)
        grid.addWidget(QLabel("Flash Size:"), 1, 0)
        grid.addWidget(self.flash_size_cb, 1, 1)
        grid.addWidget(QLabel("Baud Rate:"), 1, 2)
        grid.addWidget(self.baud_cb, 1, 3)
        cfg_lay.addLayout(grid)

        checks_grid = QGridLayout()
        self.chk_verify_md5 = QCheckBox("Verify SPI_FLASH_MD5")
        self.chk_verify_md5.setChecked(True)
        self.chk_auto_reset = QCheckBox("Auto-Reset After Flash")
        self.chk_auto_reset.setChecked(True)
        self.chk_erase_nvs = QCheckBox("Wipe NVS First (0x9000)")
        self.chk_full_erase = QCheckBox("Full Chip Erase")
        self.chk_manual_boot = QCheckBox("Manual Boot Mode (Hold BOOT)")
        self.chk_batch_mode = QCheckBox("Batch Queue Counter")
        checks_grid.addWidget(self.chk_verify_md5, 0, 0)
        checks_grid.addWidget(self.chk_auto_reset, 0, 1)
        checks_grid.addWidget(self.chk_erase_nvs, 1, 0)
        checks_grid.addWidget(self.chk_full_erase, 1, 1)
        checks_grid.addWidget(self.chk_manual_boot, 2, 0)
        checks_grid.addWidget(self.chk_batch_mode, 2, 1)
        cfg_lay.addLayout(checks_grid)
        left_lay.addWidget(cfg_card)

        # Launch Deck Card
        launch_card, launch_lay = self._card("Launch Deck & Operations", "PanelCardAccent")
        self.flash_meter = VacuumTubeFlashMeter(self.palette_cfg)
        launch_lay.addWidget(self.flash_meter)

        btn_row1 = QHBoxLayout()
        self.flash_btn = QPushButton("★ LAUNCH FLASH TO ESP32")
        self.flash_btn.setObjectName("PrimaryButton")
        self.flash_btn.clicked.connect(self._launch_flash)
        self.cancel_btn = QPushButton("Cancel")
        self.cancel_btn.setObjectName("DangerButton")
        self.cancel_btn.setEnabled(False)
        self.cancel_btn.clicked.connect(self._cancel_active_worker)
        btn_row1.addWidget(self.flash_btn, 1)
        btn_row1.addWidget(self.cancel_btn)
        launch_lay.addLayout(btn_row1)

        btn_row2 = QHBoxLayout()
        sd_btn = QPushButton("Export Merged SD .bin")
        sd_btn.clicked.connect(self._export_merged_sd)
        ota_btn = QPushButton("Wi-Fi OTA Upload")
        ota_btn.setObjectName("JadeButton")
        ota_btn.clicked.connect(self._open_wifi_ota_dialog)
        backup_btn = QPushButton("Backup Flash")
        backup_btn.clicked.connect(self._backup_flash_region)
        wipe_nvs_btn = QPushButton("Wipe NVS")
        wipe_nvs_btn.clicked.connect(self._erase_nvs_only)
        btn_row2.addWidget(sd_btn)
        btn_row2.addWidget(ota_btn)
        btn_row2.addWidget(backup_btn)
        btn_row2.addWidget(wipe_nvs_btn)
        launch_lay.addLayout(btn_row2)

        self.batch_label = QLabel("Batch Queue: 0 boards flashed this session")
        self.batch_label.setObjectName("MutedLabel")
        launch_lay.addWidget(self.batch_label)
        left_lay.addWidget(launch_card)
        left_lay.addStretch()

        left_scroll.setWidget(left_inner)

        # Right column: Selected Profile + Partition Table + Live Log
        right_widget = QWidget()
        right_lay = QVBoxLayout(right_widget)
        right_lay.setSpacing(10)

        prof_card, prof_lay = self._card("Active Firmware Profile & Segments", "PanelCard")
        self.selected_title = QLabel("No firmware selected — pick a build from tab 02 or load a local .bin")
        self.selected_title.setStyleSheet("font-weight: 600; font-size: 11pt;")
        self.selected_title.setWordWrap(True)
        self.selected_meta = QLabel("")
        self.selected_meta.setObjectName("MutedLabel")
        self.selected_meta.setWordWrap(True)
        prof_lay.addWidget(self.selected_title)
        prof_lay.addWidget(self.selected_meta)

        self.segments_table = QTableWidget(0, 3)
        self.segments_table.setHorizontalHeaderLabels(["Segment", "Offset", "Source / URL"])
        self.segments_table.horizontalHeader().setSectionResizeMode(0, QHeaderView.ResizeMode.ResizeToContents)
        self.segments_table.horizontalHeader().setSectionResizeMode(1, QHeaderView.ResizeMode.ResizeToContents)
        self.segments_table.horizontalHeader().setSectionResizeMode(2, QHeaderView.ResizeMode.Stretch)
        self.segments_table.setMaximumHeight(125)
        prof_lay.addWidget(self.segments_table)

        prof_btns = QHBoxLayout()
        quick_bin_btn = QPushButton("Quick Local .bin...")
        quick_bin_btn.clicked.connect(self._quick_load_local_bin)
        analyze_btn = QPushButton("Inspect .bin Header")
        analyze_btn.clicked.connect(self._inspect_local_bin)
        share_link_btn = QPushButton("Copy sparklet:// Link")
        share_link_btn.clicked.connect(self._copy_profile_deeplink)
        import_link_btn = QPushButton("Import sparklet:// Link")
        import_link_btn.clicked.connect(self._prompt_import_deeplink)
        prof_btns.addWidget(quick_bin_btn)
        prof_btns.addWidget(analyze_btn)
        prof_btns.addWidget(share_link_btn)
        prof_btns.addWidget(import_link_btn)
        prof_lay.addLayout(prof_btns)
        right_lay.addWidget(prof_card)

        part_card, part_lay = self._card("Partition Table Inspector (0x8000)", "PanelCardJade")
        part_btns = QHBoxLayout()
        read_pt_btn = QPushButton("Read Board Partition Table")
        read_pt_btn.clicked.connect(self._read_board_partition_table)
        open_pt_btn = QPushButton("Inspect Partition .bin")
        open_pt_btn.clicked.connect(self._inspect_partition_bin)
        part_btns.addWidget(read_pt_btn)
        part_btns.addWidget(open_pt_btn)
        part_btns.addStretch()
        part_lay.addLayout(part_btns)

        self.part_table = QTableWidget(0, 5)
        self.part_table.setHorizontalHeaderLabels(["Label", "Type", "Subtype", "Offset", "Size"])
        self.part_table.horizontalHeader().setSectionResizeMode(QHeaderView.ResizeMode.Stretch)
        self.part_table.setMaximumHeight(140)
        part_lay.addWidget(self.part_table)
        right_lay.addWidget(part_card)

        log_card, log_lay = self._card("Observatory Telemetry Log", "PanelCard")
        self.flash_log = QPlainTextEdit()
        self.flash_log.setObjectName("CrtConsole")
        self.flash_log.setReadOnly(True)
        log_lay.addWidget(self.flash_log)
        right_lay.addWidget(log_card, 1)

        splitter.addWidget(left_scroll)
        splitter.addWidget(right_widget)
        splitter.setSizes([520, 680])
        return splitter

    def _build_catalog_tab(self) -> QWidget:
        root = QWidget()
        lay = QVBoxLayout(root)
        lay.setSpacing(8)

        filter_bar = QHBoxLayout()
        self.search_edit = QLineEdit()
        self.search_edit.setPlaceholderText(
            "Search 90+ ESP32 builds (WLED, CircuitPython, MicroPython, Meshtastic, MeshCore, ESPHome, Tasmota, ESPresense, FluidNC, BlueRetro, XiaoZhi, Bruce)..."
        )
        self.search_edit.textChanged.connect(self._render_catalog_table)

        self.chip_filter = QComboBox()
        self.chip_filter.addItems(["All Chips", "ESP32", "ESP32-S3", "ESP32-C3", "ESP32-C6", "ESP32-C5", "ESP32-S2", "ESP8266"])
        self.chip_filter.currentIndexChanged.connect(self._render_catalog_table)

        self.board_filter = QComboBox()
        self.board_filter.addItems(DEFAULT_BOARD_MODELS)
        self.board_filter.currentIndexChanged.connect(self._render_catalog_table)

        self.category_filter = QComboBox()
        self.category_filter.addItem("All Categories")
        self.category_filter.currentIndexChanged.connect(self._render_catalog_table)

        filter_bar.addWidget(self.search_edit, 2)
        filter_bar.addWidget(self.chip_filter)
        filter_bar.addWidget(self.board_filter)
        filter_bar.addWidget(self.category_filter)
        lay.addLayout(filter_bar)

        action_bar = QHBoxLayout()
        add_manual_btn = QPushButton("+ Add Manual Firmware")
        add_manual_btn.setObjectName("PrimaryButton")
        add_manual_btn.clicked.connect(self._add_manual_firmware)
        import_manifest_btn = QPushButton("Import manifest.json")
        import_manifest_btn.clicked.connect(self._import_manifest_url)
        pin_btn = QPushButton("Pin to Field Kit")
        pin_btn.setObjectName("JadeButton")
        pin_btn.clicked.connect(self._pin_selected_catalog)
        visit_btn = QPushButton("Project Website ↗")
        visit_btn.clicked.connect(self._open_selected_project_url)
        select_flash_btn = QPushButton("Load into Flash Deck →")
        select_flash_btn.setObjectName("CobaltButton")
        select_flash_btn.clicked.connect(self._load_catalog_selection_to_deck)
        self.cache_badge = QPushButton("Field Kit Cache: 0 KB")
        self.cache_badge.setObjectName("BadgePillBtn")
        self.cache_badge.setCursor(Qt.CursorShape.PointingHandCursor)
        self.cache_badge.setToolTip("Click to open Field Kit offline cache folder or clear cached binaries")
        self.cache_badge.clicked.connect(self._manage_field_kit_cache)
        action_bar.addWidget(add_manual_btn)
        action_bar.addWidget(import_manifest_btn)
        action_bar.addWidget(pin_btn)
        action_bar.addWidget(visit_btn)
        action_bar.addWidget(select_flash_btn)
        action_bar.addStretch()
        action_bar.addWidget(self.cache_badge)
        lay.addLayout(action_bar)

        self.catalog_table = QTableWidget(0, 7)
        self.catalog_table.setHorizontalHeaderLabels(["Name", "Version", "Chip", "Board Model", "Category", "Parts", "Field Kit"])
        self.catalog_table.setAlternatingRowColors(True)
        self.catalog_table.setSelectionBehavior(QTableWidget.SelectionBehavior.SelectRows)
        self.catalog_table.setEditTriggers(QTableWidget.EditTrigger.NoEditTriggers)
        self.catalog_table.horizontalHeader().setSectionResizeMode(0, QHeaderView.ResizeMode.Stretch)
        for col in range(1, 7):
            self.catalog_table.horizontalHeader().setSectionResizeMode(col, QHeaderView.ResizeMode.ResizeToContents)
        self.catalog_table.cellDoubleClicked.connect(lambda _r, _c: self._load_catalog_selection_to_deck())
        lay.addWidget(self.catalog_table, 1)
        return root

    def _build_serial_lab_tab(self) -> QWidget:
        splitter = QSplitter(Qt.Orientation.Horizontal)

        # Left: Live Serial Monitor + 6-Channel CRT Oscilloscope
        serial_panel = QWidget()
        ser_lay = QVBoxLayout(serial_panel)
        ser_lay.setSpacing(8)

        ctrl_row = QHBoxLayout()
        self.ser_baud_cb = QComboBox()
        self.ser_baud_cb.addItems(["115200", "9600", "57600", "230400", "460800", "921600"])
        self.ser_connect_btn = QPushButton("Open Serial Console")
        self.ser_connect_btn.setObjectName("JadeButton")
        self.ser_connect_btn.clicked.connect(self._toggle_serial_monitor)
        self.ser_reset_btn = QPushButton("Reset Board")
        self.ser_reset_btn.clicked.connect(self._pulse_serial_reset)
        clear_btn = QPushButton("Clear")
        clear_btn.clicked.connect(self._clear_serial_and_plot)
        ctrl_row.addWidget(QLabel("Baud:"))
        ctrl_row.addWidget(self.ser_baud_cb)
        ctrl_row.addWidget(self.ser_connect_btn)
        ctrl_row.addWidget(self.ser_reset_btn)
        ctrl_row.addWidget(clear_btn)
        ctrl_row.addStretch()
        ser_lay.addLayout(ctrl_row)

        self.oscilloscope = CrtOscilloscopeWidget(self.palette_cfg)
        ser_lay.addWidget(self.oscilloscope)

        self.serial_console = QPlainTextEdit()
        self.serial_console.setObjectName("CrtConsole")
        self.serial_console.setReadOnly(True)
        ser_lay.addWidget(self.serial_console, 1)

        tx_row = QHBoxLayout()
        self.tx_input = QLineEdit()
        self.tx_input.setPlaceholderText("Send serial command (e.g. help, AT+GMR, reboot)...")
        self.tx_input.returnPressed.connect(self._send_serial_input)
        send_btn = QPushButton("Send")
        send_btn.setObjectName("CobaltButton")
        send_btn.clicked.connect(self._send_serial_input)
        tx_row.addWidget(self.tx_input, 1)
        tx_row.addWidget(send_btn)
        ser_lay.addLayout(tx_row)

        macro_row = QHBoxLayout()
        for label, payload in (("AT+GMR", "AT+GMR\r\n"), ("help", "help\r\n"), ("Ctrl+C", "\x03"), ("Ctrl+D (Soft Reboot)", "\x04")):
            b = QPushButton(label)
            b.clicked.connect(lambda _=False, p=payload: self._send_serial_raw(p))
            macro_row.addWidget(b)
        macro_row.addStretch()
        ser_lay.addLayout(macro_row)

        # Right: Lab Tools (FS Inspector, Telemetry Converter, Support Bundle, Webhooks, Mission Log)
        lab_scroll = QScrollArea()
        lab_scroll.setWidgetResizable(True)
        lab_inner = QWidget()
        lab_lay = QVBoxLayout(lab_inner)
        lab_lay.setSpacing(10)

        fs_card, fs_lay = self._card("SPIFFS / LittleFS / NVS Dump Inspector", "PanelCardJade")
        fs_btn = QPushButton("Open Partition Dump (.bin)...")
        fs_btn.clicked.connect(self._inspect_fs_dump_file)
        self.fs_result = QPlainTextEdit()
        self.fs_result.setReadOnly(True)
        self.fs_result.setMaximumHeight(110)
        self.fs_result.setPlaceholderText("Load a dumped NVS, SPIFFS, or LittleFS .bin partition to inspect keys & files.")
        fs_lay.addWidget(fs_btn)
        fs_lay.addWidget(self.fs_result)
        lab_lay.addWidget(fs_card)

        geo_card, geo_lay = self._card("Wardrive / Telemetry Map Converter", "PanelCardViolet")
        geo_btns = QHBoxLayout()
        kml_btn = QPushButton("WiGLE / NMEA → KML")
        kml_btn.clicked.connect(lambda: self._convert_telemetry("kml"))
        geojson_btn = QPushButton("WiGLE / NMEA → GeoJSON")
        geojson_btn.clicked.connect(lambda: self._convert_telemetry("geojson"))
        geo_btns.addWidget(kml_btn)
        geo_btns.addWidget(geojson_btn)
        geo_lay.addLayout(geo_btns)
        lab_lay.addWidget(geo_card)

        hook_card, hook_lay = self._card("Flash Completion Webhook (Discord / Slack / ntfy.sh)", "PanelCard")
        self.webhook_edit = QLineEdit(str(self.config.get("webhook_url", "")))
        self.webhook_edit.setPlaceholderText("https://ntfy.sh/your-topic or Discord/Slack webhook URL")
        hook_row = QHBoxLayout()
        save_hook_btn = QPushButton("Save Webhook")
        save_hook_btn.clicked.connect(self._save_webhook)
        test_hook_btn = QPushButton("Test Webhook")
        test_hook_btn.clicked.connect(self._test_webhook)
        hook_row.addWidget(save_hook_btn)
        hook_row.addWidget(test_hook_btn)
        hook_lay.addWidget(self.webhook_edit)
        hook_lay.addLayout(hook_row)
        lab_lay.addWidget(hook_card)

        diag_card, diag_lay = self._card("Redacted Support Bundle", "PanelCardAccent")
        self.chk_redact = QCheckBox("Redact MACs, IPs, passwords & webhook tokens")
        self.chk_redact.setChecked(True)
        diag_row = QHBoxLayout()
        copy_diag_btn = QPushButton("Copy Support Bundle")
        copy_diag_btn.clicked.connect(self._copy_support_bundle)
        save_diag_btn = QPushButton("Save Bundle .txt")
        save_diag_btn.clicked.connect(self._save_support_bundle)
        diag_row.addWidget(copy_diag_btn)
        diag_row.addWidget(save_diag_btn)
        diag_lay.addWidget(self.chk_redact)
        diag_lay.addLayout(diag_row)
        lab_lay.addWidget(diag_card)

        upd_card, upd_lay = self._card("Sparklet App Updates", "PanelCardJade")
        self.update_mode_cb = QComboBox()
        self.update_mode_cb.addItem(UPDATE_MODE_LABELS[UPDATE_MODE_MANUAL], UPDATE_MODE_MANUAL)
        self.update_mode_cb.addItem(UPDATE_MODE_LABELS[UPDATE_MODE_AUTO_CHECK], UPDATE_MODE_AUTO_CHECK)
        self.update_mode_cb.addItem(UPDATE_MODE_LABELS[UPDATE_MODE_AUTO_INSTALL], UPDATE_MODE_AUTO_INSTALL)
        idx_mode = self.update_mode_cb.findData(self.update_mode)
        if idx_mode >= 0:
            self.update_mode_cb.setCurrentIndex(idx_mode)
        self.update_mode_cb.currentIndexChanged.connect(
            lambda _i: self._set_update_mode(str(self.update_mode_cb.currentData()))
        )

        sched_row = QHBoxLayout()
        self.update_startup_chk = QCheckBox("Check on startup")
        self.update_startup_chk.setChecked(self.update_check_on_startup)
        self.update_startup_chk.setEnabled(self.update_mode != UPDATE_MODE_MANUAL)
        self.update_startup_chk.toggled.connect(
            lambda checked: self._set_update_schedule(checked, str(self.update_interval_cb.currentData() or UPDATE_INTERVAL_24H))
        )
        self.update_interval_cb = QComboBox()
        for key in VALID_UPDATE_INTERVALS:
            self.update_interval_cb.addItem(UPDATE_INTERVAL_LABELS[key], key)
        idx_int = self.update_interval_cb.findData(self.update_check_interval)
        if idx_int >= 0:
            self.update_interval_cb.setCurrentIndex(idx_int)
        self.update_interval_cb.setEnabled(self.update_mode != UPDATE_MODE_MANUAL)
        self.update_interval_cb.currentIndexChanged.connect(
            lambda _i: self._set_update_schedule(self.update_startup_chk.isChecked(), str(self.update_interval_cb.currentData() or UPDATE_INTERVAL_24H))
        )
        sched_row.addWidget(self.update_startup_chk)
        sched_row.addWidget(self.update_interval_cb, 1)

        self.update_card_status = QLabel(f"Mode: {UPDATE_MODE_LABELS[self.update_mode]}")
        self.update_card_status.setObjectName("MutedLabel")
        self.update_card_status.setWordWrap(True)
        upd_row = QHBoxLayout()
        check_upd_btn = QPushButton("↻ Check for Updates")
        check_upd_btn.setObjectName("CobaltButton")
        check_upd_btn.clicked.connect(lambda: self._start_update_check(interactive=True))
        manage_upd_btn = QPushButton("Open Update Manager...")
        manage_upd_btn.clicked.connect(self._open_update_dialog)
        upd_row.addWidget(check_upd_btn)
        upd_row.addWidget(manage_upd_btn)
        upd_lay.addWidget(self.update_mode_cb)
        upd_lay.addLayout(sched_row)
        upd_lay.addWidget(self.update_card_status)
        upd_lay.addLayout(upd_row)
        lab_lay.addWidget(upd_card)

        hist_card, hist_lay = self._card("Recent Flash Mission Log", "PanelCard")
        self.history_table = QTableWidget(0, 4)
        self.history_table.setHorizontalHeaderLabels(["Time", "Firmware", "Chip", "Result"])
        self.history_table.horizontalHeader().setSectionResizeMode(QHeaderView.ResizeMode.Stretch)
        self.history_table.setMaximumHeight(160)
        hist_lay.addWidget(self.history_table)
        lab_lay.addWidget(hist_card)
        lab_lay.addStretch()

        lab_scroll.setWidget(lab_inner)

        splitter.addWidget(serial_panel)
        splitter.addWidget(lab_scroll)
        splitter.setSizes([660, 540])
        return splitter

    # --- Theme & State Helpers ---

    def _apply_theme(self) -> None:
        self.palette_cfg = SPUTNIK_DARK if self.is_dark else OBSERVATORY_LIGHT
        QApplication.instance().setStyleSheet(build_stylesheet(self.palette_cfg, self.body_font))  # type: ignore[union-attr]
        self.header_widget.set_palette_cfg(self.palette_cfg)
        self.flash_meter.set_palette_cfg(self.palette_cfg)
        self.oscilloscope.set_palette_cfg(self.palette_cfg)

    def _toggle_theme(self) -> None:
        self.is_dark = not self.is_dark
        self.config["dark_mode"] = self.is_dark
        self.store.save_config(self.config)
        self._apply_theme()

    def _append_log(self, msg: str) -> None:
        stamp = datetime.datetime.now().strftime("%H:%M:%S")
        line = f"[{stamp}] {msg}"
        self.log_lines.append(line)
        self.flash_log.appendPlainText(line)
        self.status_bar.showMessage(msg, 6000)

    def _current_settings(self) -> BoardFlashSettings:
        return BoardFlashSettings(
            flash_mode=self.flash_mode_cb.currentText(),
            flash_freq=self.flash_freq_cb.currentText(),
            flash_size=self.flash_size_cb.currentText(),
            baud_rate=int(self.baud_cb.currentText()),
            request_full_erase=self.chk_full_erase.isChecked(),
            auto_reset_after_flash=self.chk_auto_reset.isChecked(),
        )

    def _selected_com_port(self) -> ComPortInfo | None:
        idx = self.port_combo.currentIndex()
        if 0 <= idx < len(self.ports):
            return self.ports[idx]
        return None

    def _all_entries(self) -> list[dict[str, Any]]:
        return self.manual_entries + self.catalog_entries

    def _load_initial_data(self) -> None:
        self.mode_pill.setText(f"DATA DIR: {self.store.data_dir}")
        entries, label = self.catalog_mgr.load_initial_entries()
        self.catalog_entries = entries
        self.db_status_pill.setText(f"CATALOG: {label.upper()}")
        self._refresh_category_filter()
        self._render_catalog_table()
        self._render_history_table()
        self._update_cache_badge()
        if self._all_entries():
            self._select_entry(self._all_entries()[0])
        self._append_log(
            f"Sparklet v{__version__} initialized ({'Portable' if self.store.is_portable else 'Windows 11 Installed'}) "
            f"— Data Dir: {self.store.data_dir} — {label}."
        )

    def _refresh_category_filter(self) -> None:
        prev = self.category_filter.currentText() if hasattr(self, "category_filter") else "All Categories"
        cats = sorted({str(e.get("category", "General")) for e in self._all_entries() if e.get("category")})
        self.category_filter.blockSignals(True)
        self.category_filter.clear()
        self.category_filter.addItem("All Categories")
        for c in cats:
            self.category_filter.addItem(c)
        idx = self.category_filter.findText(prev)
        self.category_filter.setCurrentIndex(idx if idx >= 0 else 0)
        self.category_filter.blockSignals(False)

    def _update_cache_badge(self) -> None:
        kb = self.store.total_cache_bytes() // 1024
        self.cache_badge.setText(f"Field Kit Cache: {kb} KB")

    # --- Help, Data Dir & Catalog Manager Actions ---

    def _open_help(self, section_id: str = "quick_start") -> None:
        if self._help_dialog is None:
            self._help_dialog = HelpDialog(
                self.palette_cfg,
                initial_section_id=section_id,
                data_dir=self.store.data_dir,
                parent=self,
            )
        else:
            self._help_dialog.palette_cfg = self.palette_cfg
            self._help_dialog.data_dir = self.store.data_dir
            self._help_dialog.select_section(section_id)
        self._help_dialog.show()
        self._help_dialog.raise_()
        self._help_dialog.activateWindow()

    def _open_help_for_current_tab(self) -> None:
        tab_sections = {0: "flash_deck", 1: "catalog", 2: "serial_and_oscilloscope"}
        self._open_help(tab_sections.get(self.tabs.currentIndex(), "quick_start"))

    def _jump_to_catalog_search(self) -> None:
        self.tabs.setCurrentIndex(1)
        self.search_edit.setFocus()
        self.search_edit.selectAll()

    def _open_data_dir_dialog(self) -> None:
        dlg = DataDirDialog(
            store=self.store,
            on_switch_dir=self._switch_data_dir,
            on_reset_default=self._reset_data_dir,
            on_scan_bins=self._scan_data_dir_bins,
            on_open_help=self._open_help,
            parent=self,
        )
        dlg.exec()

    def _switch_data_dir(self, target_dir: Path, copy_missing: bool) -> None:
        target = target_dir.expanduser().resolve()
        if copy_missing:
            copied = self.store.copy_data_to(target, overwrite=False)
            self._append_log(f"Copied {copied} file(s) to new Data Dir: {target}")
        save_custom_data_dir(target, portable=self.store.is_portable)
        self._reload_from_store(SparkletStore(data_dir=target, portable=self.store.is_portable))

    def _reset_data_dir(self) -> None:
        save_custom_data_dir(None, portable=self.store.is_portable)
        default_dir = default_data_dir(self.store.is_portable)
        self._reload_from_store(SparkletStore(data_dir=default_dir, portable=self.store.is_portable))

    def _reload_from_store(self, new_store: SparkletStore) -> None:
        self.store = new_store
        self.catalog_mgr = CatalogManager(self.store)
        self.config = self.store.load_config()
        self.is_dark = bool(self.config.get("dark_mode", self.is_dark))
        self.update_mode = normalize_update_mode(self.config.get("update_mode", self.update_mode))
        self.update_check_on_startup = bool(self.config.get("update_check_on_startup", self.update_check_on_startup))
        self.update_check_interval = normalize_update_interval(self.config.get("update_check_interval", self.update_check_interval))
        self.last_update_check_ts = float(self.config.get("last_update_check_ts", 0.0) or 0.0)
        self._sync_update_schedule_ui()
        self.webhook_edit.setText(str(self.config.get("webhook_url", "")))
        self.manual_entries = self.store.load_manual_resources()
        self.history_entries = self.store.load_history()
        self._apply_theme()
        self._load_initial_data()
        self._append_log(f"Switched active Data Dir -> {self.store.data_dir} ★")

    # --- Application Updates (Manual, Opt-in Auto-Check, Opt-in Auto-Download & Install) ---

    def _sync_update_schedule_ui(self) -> None:
        auto_enabled = self.update_mode != UPDATE_MODE_MANUAL
        if hasattr(self, "update_mode_cb"):
            idx = self.update_mode_cb.findData(self.update_mode)
            if idx >= 0 and self.update_mode_cb.currentIndex() != idx:
                self.update_mode_cb.blockSignals(True)
                self.update_mode_cb.setCurrentIndex(idx)
                self.update_mode_cb.blockSignals(False)
        if hasattr(self, "update_startup_chk"):
            self.update_startup_chk.blockSignals(True)
            self.update_startup_chk.setChecked(self.update_check_on_startup)
            self.update_startup_chk.setEnabled(auto_enabled)
            self.update_startup_chk.blockSignals(False)
        if hasattr(self, "update_interval_cb"):
            idx_i = self.update_interval_cb.findData(self.update_check_interval)
            self.update_interval_cb.blockSignals(True)
            if idx_i >= 0:
                self.update_interval_cb.setCurrentIndex(idx_i)
            self.update_interval_cb.setEnabled(auto_enabled)
            self.update_interval_cb.blockSignals(False)
        if hasattr(self, "update_card_status") and self.last_update_result is None:
            sched_txt = ""
            if auto_enabled:
                parts = []
                if self.update_check_on_startup:
                    parts.append("on startup")
                parts.append(UPDATE_INTERVAL_LABELS[self.update_check_interval].lower())
                sched_txt = f" ({', '.join(parts)})"
            self.update_card_status.setText(f"Mode: {UPDATE_MODE_LABELS[self.update_mode]}{sched_txt}")
        if self._update_dialog is not None:
            self._update_dialog.update_view(
                self.last_update_result,
                current_mode=self.update_mode,
                check_on_startup=self.update_check_on_startup,
                check_interval=self.update_check_interval,
            )

    def _set_update_mode(self, mode: str) -> None:
        normalized = normalize_update_mode(mode)
        self.update_mode = normalized
        self.config["update_mode"] = normalized
        self.store.save_config(self.config)
        self._sync_update_schedule_ui()
        self._append_log(f"Update preference saved: {UPDATE_MODE_LABELS[normalized]}")
        if normalized in (UPDATE_MODE_AUTO_CHECK, UPDATE_MODE_AUTO_INSTALL) and self.last_update_result is None:
            QTimer.singleShot(300, lambda: self._maybe_run_auto_update_check(is_startup=True))

    def _set_update_schedule(self, check_on_startup: bool, interval_key: str) -> None:
        self.update_check_on_startup = bool(check_on_startup)
        self.update_check_interval = normalize_update_interval(interval_key)
        self.config["update_check_on_startup"] = self.update_check_on_startup
        self.config["update_check_interval"] = self.update_check_interval
        self.store.save_config(self.config)
        self._sync_update_schedule_ui()
        self._append_log(
            f"Update schedule saved: startup={'ON' if self.update_check_on_startup else 'OFF'}, "
            f"interval={UPDATE_INTERVAL_LABELS[self.update_check_interval]}."
        )

    def _refresh_update_button_badge(self) -> None:
        res = self.last_update_result
        if res and res.update_available and not res.skipped:
            self.update_btn.setText("★ Update Ready")
            self.update_btn.setObjectName("PrimaryButton")
        else:
            self.update_btn.setText("⬆ Updates")
            self.update_btn.setObjectName("")
        # Re-polish button so objectName style change takes effect immediately
        self.update_btn.style().unpolish(self.update_btn)
        self.update_btn.style().polish(self.update_btn)
        self.update_btn.update()

    def _open_update_dialog(self) -> None:
        if self._update_dialog is None:
            self._update_dialog = UpdateDialog(
                current_mode=self.update_mode,
                check_on_startup=self.update_check_on_startup,
                check_interval=self.update_check_interval,
                last_result=self.last_update_result,
                is_portable=self.store.is_portable,
                on_set_mode=self._set_update_mode,
                on_set_schedule=self._set_update_schedule,
                on_check_now=lambda: self._start_update_check(interactive=True),
                on_download_install=lambda: self._download_and_install_update(silent=False),
                on_skip_build=self._skip_current_update,
                on_open_help=self._open_help,
                parent=self,
            )
        else:
            self._update_dialog.update_view(
                self.last_update_result,
                current_mode=self.update_mode,
                check_on_startup=self.update_check_on_startup,
                check_interval=self.update_check_interval,
            )
        self._update_dialog.show()
        self._update_dialog.raise_()
        self._update_dialog.activateWindow()

    def _maybe_run_auto_update_check(self, is_startup: bool = False) -> None:
        if not should_run_scheduled_check(
            mode=self.update_mode,
            check_on_startup=self.update_check_on_startup,
            interval_key=self.update_check_interval,
            last_check_ts=self.last_update_check_ts,
            now_ts=time.time(),
            is_startup=is_startup,
        ):
            return
        self._start_update_check(interactive=False)

    def _start_update_check(self, interactive: bool = True) -> None:
        if self.update_worker and self.update_worker.isRunning():
            if interactive:
                self._open_update_dialog()
            return
        if interactive and self._update_dialog is not None:
            self._update_dialog.set_busy(True, "Checking GitHub Releases for Sparklet updates...")
        elif interactive:
            self._append_log("Checking GitHub Releases for Sparklet updates...")

        is_portable = self.store.is_portable
        cfg_snapshot = dict(self.config)

        def _job(**_kw: Any) -> UpdateCheckResult:
            return check_for_updates(is_portable=is_portable, config=cfg_snapshot)

        worker = TaskWorker(_job, self)

        def _on_ok(result: UpdateCheckResult) -> None:
            self.update_worker = None
            self.last_update_result = result
            self.last_update_check_ts = time.time()
            self.config["last_update_check_ts"] = self.last_update_check_ts
            self.store.save_config(self.config)
            self._refresh_update_button_badge()
            if hasattr(self, "update_card_status"):
                self.update_card_status.setText(result.summary)
            if self._update_dialog is not None:
                self._update_dialog.update_view(
                    result,
                    current_mode=self.update_mode,
                    check_on_startup=self.update_check_on_startup,
                    check_interval=self.update_check_interval,
                )

            if result.update_available:
                self._append_log(f"Update check: {result.summary}")
                if not interactive and result.skipped:
                    return
                if not interactive and self.update_mode == UPDATE_MODE_AUTO_INSTALL:
                    if self.active_worker and self.active_worker.isRunning():
                        self._pending_auto_install = result
                        self._append_log("Update ready — will download and install automatically once current operation finishes.")
                    else:
                        self._download_and_install_update(silent=True)
                elif not interactive and self.update_mode == UPDATE_MODE_AUTO_CHECK:
                    self.status_bar.showMessage(f"{result.summary} Click '★ Update Ready' in the top bar to install.", 12000)
                elif interactive and (self._update_dialog is None or not self._update_dialog.isVisible()):
                    self._open_update_dialog()
            else:
                if interactive:
                    self._append_log(f"Update check: {result.summary}")
                    if self._update_dialog is None or not self._update_dialog.isVisible():
                        QMessageBox.information(self, "Sparklet Updates", result.summary)

        def _on_err(err: str) -> None:
            self.update_worker = None
            if self._update_dialog is not None:
                self._update_dialog.set_busy(False, f"Update check failed: {err}")
                self._update_dialog.check_btn.setEnabled(True)
            if interactive:
                self._append_log(f"Update check failed: {err}")
                QMessageBox.warning(self, "Sparklet Update Check Failed", err)

        worker.finished_ok.connect(_on_ok)
        worker.failed.connect(_on_err)
        self.update_worker = worker
        worker.start()

    def _download_and_install_update(self, silent: bool = False) -> None:
        res = self.last_update_result
        if not res or not res.remote_info:
            if not silent:
                QMessageBox.information(self, "Sparklet Updates", "Run 'Check for Updates Now' first.")
            return
        if self.update_worker and self.update_worker.isRunning():
            return
        if self.active_worker and self.active_worker.isRunning():
            self._pending_auto_install = res
            self._append_log("Deferring update install until active hardware operation completes.")
            return

        remote = res.remote_info
        local_info = res.local_info
        updates_dir = self.store.data_dir / "updates"
        if self._update_dialog is not None:
            self._update_dialog.set_busy(True, f"Downloading {remote.asset_name}...", progress_pct=0)
        self._append_log(f"Downloading Sparklet update: {remote.release_name} ({remote.asset_name})...")

        def _job(on_progress: Callable[..., None], is_cancelled: Callable[[], bool], **_kw: Any) -> Path:
            return download_update_asset(
                release=remote,
                updates_dir=updates_dir,
                on_progress=on_progress,
                is_cancelled=is_cancelled,
            )

        worker = TaskWorker(_job, self)

        def _on_prog(frac: float, msg: str) -> None:
            pct = int(max(0.0, min(1.0, frac)) * 100)
            self.status_bar.showMessage(msg, 4000)
            if self._update_dialog is not None:
                self._update_dialog.set_busy(True, msg, progress_pct=pct)

        def _on_done(downloaded_path: Path) -> None:
            self.update_worker = None
            self._pending_auto_install = None
            if remote.sha256:
                self.config["last_installed_update_sha256"] = remote.sha256
            if remote.commit_sha:
                self.config["last_installed_commit"] = remote.commit_sha
            self.config.pop("skipped_update_id", None)
            self.store.save_config(self.config)

            outcome = launch_windows_update_install(
                downloaded_path=downloaded_path,
                local_info=local_info,
                updates_dir=updates_dir,
                silent=silent,
            )
            if outcome == "restart_required":
                self._append_log(f"Verified {downloaded_path.name} (SHA-256 OK) — applying update and restarting Sparklet...")
                self._stop_serial_if_open()
                QApplication.instance().quit()  # type: ignore[union-attr]
            else:
                if self._update_dialog is not None:
                    self._update_dialog.set_busy(False, f"Verified update saved to: {downloaded_path}", progress_pct=100)
                    self._update_dialog.check_btn.setEnabled(True)
                self._append_log(f"Verified update downloaded to {downloaded_path} ★")
                if not silent:
                    QMessageBox.information(
                        self,
                        "Update Downloaded & Verified",
                        f"Verified {downloaded_path.name} (SHA-256 OK).\n\n"
                        f"Saved to:\n{downloaded_path}\n\n"
                        "Running from source — open the downloaded executable to install.",
                    )

        def _on_err(err: str) -> None:
            self.update_worker = None
            self._pending_auto_install = None
            if self._update_dialog is not None:
                self._update_dialog.set_busy(False, f"Update failed: {err}")
                self._update_dialog.check_btn.setEnabled(True)
                self._update_dialog.update_view(self.last_update_result, current_mode=self.update_mode)
            self._append_log(f"Update download/install failed: {err}")
            if not silent:
                QMessageBox.critical(self, "Sparklet Update Error", err)

        worker.progress.connect(_on_prog)
        worker.finished_ok.connect(_on_done)
        worker.failed.connect(_on_err)
        self.update_worker = worker
        worker.start()

    def _skip_current_update(self) -> None:
        res = self.last_update_result
        if not res or not res.remote_info:
            return
        remote_id = res.remote_info.sha256 or res.remote_info.commit_sha or res.remote_info.tag_name
        self.config["skipped_update_id"] = remote_id
        self.store.save_config(self.config)
        self.last_update_result = UpdateCheckResult(
            update_available=res.update_available,
            local_info=res.local_info,
            remote_info=res.remote_info,
            summary=f"Skipped {res.remote_info.release_name} — you can still install it manually anytime.",
            skipped=True,
        )
        self._refresh_update_button_badge()
        if self._update_dialog is not None:
            self._update_dialog.update_view(self.last_update_result, current_mode=self.update_mode)
        self._append_log(f"Skipped update build {res.remote_info.version_label}.")

    def _scan_data_dir_bins(self) -> int:
        existing_paths = {
            str(Path(str(e.get("downloadUrl", ""))).resolve())
            for e in self.manual_entries
            if e.get("downloadUrl") and not str(e.get("downloadUrl", "")).lower().startswith(("http://", "https://"))
        }
        added = 0
        for bin_path in self.store.scan_local_bins():
            resolved = str(bin_path.resolve())
            if resolved in existing_paths:
                continue
            try:
                info = analyze_esp_binary(bin_path.read_bytes())
                offset = "0x0" if info.is_merged_factory else "0x10000"
                entry = {
                    "id": f"dirbin-{int(time.time())}-{added}",
                    "name": info.project_name or bin_path.stem,
                    "version": info.app_version or "local",
                    "chip": info.chip_from_header or "ESP32",
                    "boardModel": "Generic DevKit",
                    "category": "Local .bin",
                    "summary": f"{info.summary_line()} (from Data Dir: {bin_path.name})",
                    "flashOffset": offset,
                    "downloadUrl": resolved,
                    "parts": [{"label": "Merged Factory" if offset == "0x0" else "Application", "flashOffset": offset, "downloadUrl": resolved}],
                    "manual": True,
                }
                self.manual_entries.insert(0, entry)
                existing_paths.add(resolved)
                added += 1
            except Exception:
                continue
        if added > 0:
            self.store.save_manual_resources(self.manual_entries)
            self._refresh_category_filter()
            self._render_catalog_table()
            self._append_log(f"Imported {added} local .bin file(s) from {self.store.data_dir} ★")
        return added

    def _open_catalog_manager_dialog(self) -> None:
        cats = sorted({str(e.get("category", "General")) for e in self._all_entries() if e.get("category")})
        dlg = CatalogManagerDialog(
            catalog_mgr=self.catalog_mgr,
            total_catalog=len(self.catalog_entries),
            total_manual=len(self.manual_entries),
            categories_summary=", ".join(cats) if cats else "None",
            on_open_tab=self._jump_to_catalog_search,
            on_sync_live=self._sync_catalog,
            on_load_local_file=self._load_local_catalog_file,
            on_import_manifest_url=self._import_manifest_url,
            on_reset_bundled=self._reset_to_bundled_catalog,
            on_open_help=self._open_help,
            parent=self,
        )
        dlg.exec()

    def _load_local_catalog_file(self) -> None:
        path, _ = QFileDialog.getOpenFileName(
            self,
            "Load Local Sparklet Catalog or ESP Web Tools Manifest",
            str(self.store.data_dir),
            "Catalog / Manifest JSON (*.json);;All Files (*.*)",
        )
        if not path:
            return
        try:
            entries, label = self.catalog_mgr.load_local_catalog_file(path)
            self.catalog_entries = entries
            self.db_status_pill.setText(f"CATALOG: {label.upper()}")
            self._refresh_category_filter()
            self._render_catalog_table()
            if self._all_entries():
                self._select_entry(self._all_entries()[0])
            self.tabs.setCurrentIndex(1)
            self._append_log(f"Loaded local catalog '{Path(path).name}' ({len(entries)} builds) ★")
        except Exception as exc:
            QMessageBox.critical(self, "Catalog Load Failed", str(exc))

    def _reset_to_bundled_catalog(self) -> None:
        entries, label = self.catalog_mgr.reset_to_bundled_catalog()
        self.catalog_entries = entries
        self.db_status_pill.setText(f"CATALOG: {label.upper()}")
        self._refresh_category_filter()
        self._render_catalog_table()
        if self._all_entries():
            self._select_entry(self._all_entries()[0])
        self._append_log(f"Restored bundled catalog — {label} ★")

    def _manage_field_kit_cache(self) -> None:
        kb = self.store.total_cache_bytes() // 1024
        msg = QMessageBox(self)
        msg.setWindowTitle("Offline Field Kit Cache")
        msg.setText(f"Cache directory:\n{self.store.cache_dir}\n\nCached size: {kb} KB")
        open_btn = msg.addButton("Open Cache Folder", QMessageBox.ButtonRole.ActionRole)
        clear_btn = msg.addButton("Clear Cache", QMessageBox.ButtonRole.DestructiveRole)
        msg.addButton("Close", QMessageBox.ButtonRole.RejectRole)
        msg.exec()
        clicked = msg.clickedButton()
        if clicked == open_btn:
            QDesktopServices.openUrl(QUrl.fromLocalFile(str(self.store.cache_dir)))
        elif clicked == clear_btn:
            removed = self.store.clear_field_kit_cache()
            self._update_cache_badge()
            self._render_catalog_table()
            self._append_log(f"Cleared {removed} cached Field Kit binary file(s).")

    def _open_selected_project_url(self) -> None:
        row = self.catalog_table.currentRow()
        if row < 0 or row >= len(self._filtered_entries):
            QMessageBox.information(self, "Project Website", "Select a firmware build in the catalog first.")
            return
        url = str(self._filtered_entries[row].get("projectUrl", "")).strip()
        if not url:
            QMessageBox.information(self, "Project Website", "This manual/local profile does not have a project website URL.")
            return
        QDesktopServices.openUrl(QUrl(url))

    def _refresh_ports(self) -> None:
        prev = self.port_combo.currentData()
        self.ports = list_esp_com_ports()
        self.port_combo.clear()
        if not self.ports:
            self.port_combo.addItem("No COM ports detected — plug in ESP32 via USB-C", None)
            return
        restore_idx = 0
        for idx, info in enumerate(self.ports):
            self.port_combo.addItem(f"{info.port} — {info.bridge_label} ({info.vid_pid_hex})", info.port)
            if info.port == prev:
                restore_idx = idx
        self.port_combo.setCurrentIndex(restore_idx)

    # --- Catalog Actions ---

    def _render_catalog_table(self) -> None:
        q = self.search_edit.text().strip().lower()
        chip_f = self.chip_filter.currentText()
        board_f = self.board_filter.currentText()
        cat_f = self.category_filter.currentText() if hasattr(self, "category_filter") else "All Categories"

        self._filtered_entries: list[dict[str, Any]] = []
        for entry in self._all_entries():
            chip = str(entry.get("chip", "ESP32"))
            board = str(entry.get("boardModel", "Generic DevKit"))
            cat = str(entry.get("category", "General"))
            hay = " ".join(str(entry.get(k, "")) for k in ("name", "version", "chip", "boardModel", "category", "summary", "projectUrl")).lower()
            if q and q not in hay:
                continue
            if chip_f != "All Chips" and chip.upper() != chip_f.upper():
                continue
            if board_f != "All Boards" and board.lower() != board_f.lower():
                continue
            if cat_f != "All Categories" and cat.lower() != cat_f.lower():
                continue
            self._filtered_entries.append(entry)

        self.catalog_table.setRowCount(len(self._filtered_entries))
        for r, entry in enumerate(self._filtered_entries):
            segs = resolved_segments(entry)
            pinned = self.store.is_pinned(str(entry.get("id", "")), len(segs))
            vals = [
                str(entry.get("name", "Untitled")),
                str(entry.get("version", "")),
                str(entry.get("chip", "ESP32")),
                str(entry.get("boardModel", "Generic DevKit")),
                str(entry.get("category", "General")),
                str(len(segs)),
                "Pinned ★" if pinned else "Online",
            ]
            for c, val in enumerate(vals):
                self.catalog_table.setItem(r, c, QTableWidgetItem(val))

    def _select_entry(self, entry: dict[str, Any]) -> None:
        self.selected_entry = entry
        segs = resolved_segments(entry)
        self.selected_title.setText(f"{entry.get('name', 'Firmware')}  ({entry.get('version', 'custom')})")
        self.selected_meta.setText(
            f"Target: {entry.get('chip', 'ESP32')}  •  Board: {entry.get('boardModel', 'Generic DevKit')}  •  {entry.get('summary', '')}"
        )
        self.segments_table.setRowCount(len(segs))
        for r, seg in enumerate(segs):
            self.segments_table.setItem(r, 0, QTableWidgetItem(str(seg["label"])))
            self.segments_table.setItem(r, 1, QTableWidgetItem(str(seg["flashOffset"])))
            self.segments_table.setItem(r, 2, QTableWidgetItem(str(seg["downloadUrl"])))

    def _load_catalog_selection_to_deck(self) -> None:
        row = self.catalog_table.currentRow()
        if row < 0 or row >= len(self._filtered_entries):
            QMessageBox.information(self, "Sparklet", "Select a firmware build in the catalog first.")
            return
        self._select_entry(self._filtered_entries[row])
        self.tabs.setCurrentIndex(0)
        self._append_log(f"Loaded '{self.selected_entry['name']}' into Flash Deck.")

    def _sync_catalog(self) -> None:
        def _job(on_progress: Callable[..., None], on_log: Callable[..., None], **_kw: Any) -> tuple[list[dict[str, Any]], str]:
            on_log("Syncing live ESP32 firmware catalog from GitHub...")
            return self.catalog_mgr.sync_live_catalog()

        def _done(result: tuple[list[dict[str, Any]], str]) -> None:
            entries, label = result
            self.catalog_entries = entries
            self.db_status_pill.setText(f"CATALOG: {label.upper()}")
            self._refresh_category_filter()
            self._render_catalog_table()
            self._append_log(f"{label} ★")

        self._run_worker(_job, _done)

    def _add_manual_firmware(self) -> None:
        dlg = ManualProfileDialog(self, on_open_help=self._open_help)
        if dlg.exec() == QDialog.DialogCode.Accepted:
            entry = dlg.build_entry()
            if not entry:
                QMessageBox.warning(self, "Invalid Profile", "Provide a name and at least one .bin path or URL.")
                return
            self.manual_entries.insert(0, entry)
            self.store.save_manual_resources(self.manual_entries)
            self._refresh_category_filter()
            self._render_catalog_table()
            self._select_entry(entry)
            self.tabs.setCurrentIndex(0)
            self._append_log(f"Added manual firmware profile '{entry['name']}'.")

    def _import_manifest_url(self) -> None:
        url, ok = QInputDialog.getText(
            self,
            "Import ESP Web Tools manifest.json",
            "Paste an ESP Web Tools manifest.json or Sparklet catalog URL:",
        )
        if not ok or not url.strip():
            return

        def _job(on_log: Callable[..., None], **_kw: Any) -> list[dict[str, Any]]:
            on_log(f"Fetching manifest: {url.strip()}")
            return self.catalog_mgr.import_esp_web_tools_manifest(url.strip())

        def _done(imported: list[dict[str, Any]]) -> None:
            self.manual_entries = imported + self.manual_entries
            self.store.save_manual_resources(self.manual_entries)
            self._render_catalog_table()
            self._select_entry(imported[0])
            self._append_log(f"Imported {len(imported)} build(s) from manifest.json ★")

        self._run_worker(_job, _done)

    def _pin_selected_catalog(self) -> None:
        row = self.catalog_table.currentRow()
        if row < 0 or row >= len(self._filtered_entries):
            QMessageBox.information(self, "Field Kit", "Select a firmware build to pin offline.")
            return
        entry = self._filtered_entries[row]

        def _job(on_log: Callable[..., None], **_kw: Any) -> int:
            on_log(f"Pinning '{entry['name']}' to offline Field Kit cache...")
            return self.catalog_mgr.pin_to_field_kit(entry)

        def _done(total_bytes: int) -> None:
            self._render_catalog_table()
            self._update_cache_badge()
            self._append_log(f"Pinned '{entry['name']}' ({total_bytes // 1024} KB) for offline flashing ★")

        self._run_worker(_job, _done)

    # --- Worker Runner ---

    def _run_worker(self, fn: Callable[..., Any], on_done: Callable[[Any], None]) -> None:
        if self.active_worker and self.active_worker.isRunning():
            QMessageBox.warning(self, "Operation Busy", "Wait for the current operation to finish or cancel it first.")
            return
        self.cancel_btn.setEnabled(True)
        self.flash_btn.setEnabled(False)
        worker = TaskWorker(fn, self)
        worker.progress.connect(self.flash_meter.set_progress)
        worker.log.connect(self._append_log)

        def _cleanup() -> None:
            self.cancel_btn.setEnabled(False)
            self.flash_btn.setEnabled(True)
            self.active_worker = None
            if self._pending_auto_install is not None and self.update_mode == UPDATE_MODE_AUTO_INSTALL:
                self._pending_auto_install = None
                QTimer.singleShot(500, lambda: self._download_and_install_update(silent=True))

        worker.finished_ok.connect(lambda res: (_cleanup(), on_done(res)))
        worker.failed.connect(lambda err: (_cleanup(), self._append_log(f"ERROR: {err}"), QMessageBox.critical(self, "Sparklet Error", err)))
        self.active_worker = worker
        worker.start()

    def _cancel_active_worker(self) -> None:
        if self.active_worker:
            self.active_worker.request_cancel()
            self._append_log("Cancellation requested...")

    def _stop_serial_if_open(self) -> None:
        if self.serial_thread and self.serial_thread.isRunning():
            self.serial_thread.stop()
            self.serial_thread.wait(1500)
            self.serial_thread = None
            self.ser_connect_btn.setText("Open Serial Console")

    # --- Flash & Hardware Actions ---

    def _probe_chip(self) -> None:
        port = self._selected_com_port()
        if not port:
            QMessageBox.warning(self, "No COM Port", "Connect an ESP32 board via USB-C and click Scan COM.")
            return
        self._stop_serial_if_open()
        manual_boot = self.chk_manual_boot.isChecked()

        def _job(on_log: Callable[..., None], **_kw: Any) -> EspChipInfo:
            transport = PySerialTransport(port.port, 115200, is_native_esp_usb=port.is_native_esp_usb)
            try:
                return EspToolFlasher(transport, on_log=on_log).probe_chip_info(manual_boot_mode=manual_boot)
            finally:
                transport.close()

        def _done(info: EspChipInfo) -> None:
            self.last_chip_info = info
            self.chip_status_label.setText(f"Detected: {info.summary_line()}")

        self._run_worker(_job, _done)

    def _launch_flash(self) -> None:
        port = self._selected_com_port()
        if not port:
            QMessageBox.warning(self, "No COM Port", "Connect an ESP32 board via USB-C and click Scan COM.")
            return
        if not self.selected_entry:
            QMessageBox.warning(self, "No Firmware", "Select a firmware build or load a local .bin first.")
            return
        self._stop_serial_if_open()
        entry = dict(self.selected_entry)
        settings = self._current_settings()
        erase_nvs = self.chk_erase_nvs.isChecked()
        verify_md5 = self.chk_verify_md5.isChecked()
        manual_boot = self.chk_manual_boot.isChecked()

        def _job(on_progress: Callable[..., None], on_log: Callable[..., None], is_cancelled: Callable[[], bool]) -> tuple[EspChipInfo, bool]:
            segs = self.catalog_mgr.load_all_segments(entry, on_progress=on_progress)
            transport = PySerialTransport(port.port, 115200, is_native_esp_usb=port.is_native_esp_usb)
            try:
                flasher = EspToolFlasher(transport, on_log=on_log)
                return flasher.flash_segments(
                    segs,
                    settings=settings,
                    erase_nvs_first=erase_nvs,
                    verify_md5=verify_md5,
                    manual_boot_mode=manual_boot,
                    on_progress=on_progress,
                    is_cancelled=is_cancelled,
                )
            finally:
                transport.close()

        def _done(res: tuple[EspChipInfo, bool]) -> None:
            info, md5_ok = res
            self.last_chip_info = info
            self.chip_status_label.setText(f"Flashed: {info.summary_line()}")
            if self.chk_batch_mode.isChecked():
                self.batch_success_count += 1
                self.batch_label.setText(f"Batch Queue: {self.batch_success_count} board(s) flashed — plug next board & launch ★")
            status_txt = "OK (MD5 Verified)" if md5_ok else "OK"
            self._record_history(entry.get("name", "Firmware"), info.chip_family, status_txt)
            self._fire_webhook_if_configured(entry.get("name", "Firmware"), info.chip_family, status_txt, True)

        self._run_worker(_job, _done)

    def _erase_nvs_only(self) -> None:
        port = self._selected_com_port()
        if not port:
            QMessageBox.warning(self, "No COM Port", "Connect an ESP32 board first.")
            return
        self._stop_serial_if_open()
        manual_boot = self.chk_manual_boot.isChecked()

        def _job(on_log: Callable[..., None], **_kw: Any) -> EspChipInfo:
            transport = PySerialTransport(port.port, 115200, is_native_esp_usb=port.is_native_esp_usb)
            try:
                return EspToolFlasher(transport, on_log=on_log).erase_region(
                    NVS_DEFAULT_OFFSET, NVS_DEFAULT_SIZE, "NVS Partition", manual_boot_mode=manual_boot
                )
            finally:
                transport.close()

        self._run_worker(_job, lambda info: self._append_log(f"NVS wiped on {info.chip_family} ★"))

    def _read_board_partition_table(self) -> None:
        port = self._selected_com_port()
        if not port:
            QMessageBox.warning(self, "No COM Port", "Connect an ESP32 board first.")
            return
        self._stop_serial_if_open()
        manual_boot = self.chk_manual_boot.isChecked()

        def _job(on_progress: Callable[..., None], on_log: Callable[..., None], **_kw: Any) -> tuple[EspChipInfo, EspPartitionTable]:
            transport = PySerialTransport(port.port, 115200, is_native_esp_usb=port.is_native_esp_usb)
            try:
                info, raw = EspToolFlasher(transport, on_log=on_log).read_flash_region(
                    0x8000, 0x1000, manual_boot_mode=manual_boot, on_progress=on_progress
                )
                return info, parse_partition_table(raw)
            finally:
                transport.close()

        def _done(res: tuple[EspChipInfo, EspPartitionTable]) -> None:
            info, pt = res
            self.last_chip_info = info
            self._display_partition_table(pt)
            self._append_log(f"Read {len(pt.entries)} partition(s) from {info.chip_family} @ 0x8000 ★")

        self._run_worker(_job, _done)

    def _backup_flash_region(self) -> None:
        port = self._selected_com_port()
        if not port:
            QMessageBox.warning(self, "No COM Port", "Connect an ESP32 board first.")
            return
        kb, ok = QInputDialog.getInt(self, "Backup ESP32 Flash", "Kilobytes to dump starting at 0x0 (e.g. 64 for headers/NVS):", 64, 4, 4096)
        if not ok:
            return
        out_path, _ = QFileDialog.getSaveFileName(self, "Save Flash Backup", "esp32_backup.bin", "Binary Files (*.bin)")
        if not out_path:
            return
        self._stop_serial_if_open()
        manual_boot = self.chk_manual_boot.isChecked()

        def _job(on_progress: Callable[..., None], on_log: Callable[..., None], **_kw: Any) -> int:
            transport = PySerialTransport(port.port, 115200, is_native_esp_usb=port.is_native_esp_usb)
            try:
                _, raw = EspToolFlasher(transport, on_log=on_log).read_flash_region(
                    0x0, kb * 1024, manual_boot_mode=manual_boot, on_progress=on_progress
                )
                Path(out_path).write_bytes(raw)
                return len(raw)
            finally:
                transport.close()

        self._run_worker(_job, lambda sz: self._append_log(f"Saved {sz // 1024} KB flash backup -> {out_path} ★"))

    def _export_merged_sd(self) -> None:
        if not self.selected_entry:
            QMessageBox.warning(self, "No Firmware", "Select a firmware profile first.")
            return
        out_path, _ = QFileDialog.getSaveFileName(
            self, "Save Merged SD Binary (0x0 Factory)", f"{self.selected_entry.get('id', 'firmware')}_merged.bin", "Binary Files (*.bin)"
        )
        if not out_path:
            return
        entry = dict(self.selected_entry)

        def _job(on_progress: Callable[..., None], **_kw: Any) -> int:
            segs = self.catalog_mgr.load_all_segments(entry, on_progress=on_progress)
            merged = merge_segments_for_sd(segs)
            Path(out_path).write_bytes(merged)
            return len(merged)

        self._run_worker(_job, lambda sz: self._append_log(f"Exported merged SD binary ({sz // 1024} KB) -> {out_path} ★"))

    def _open_wifi_ota_dialog(self) -> None:
        if not self.selected_entry:
            QMessageBox.warning(self, "No Firmware", "Select a firmware build first.")
            return
        dlg = QDialog(self)
        dlg.setWindowTitle("Wi-Fi OTA Upload (ArduinoOTA / WLED / Tasmota)")
        outer = QVBoxLayout(dlg)
        hdr_row = QHBoxLayout()
        hdr_lbl = QLabel("WI-FI OTA UPLOAD")
        hdr_lbl.setObjectName("SectionTitle")
        hdr_row.addWidget(hdr_lbl)
        hdr_row.addStretch()
        hdr_row.addWidget(make_help_circle_button(lambda: self._open_help("wifi_ota_and_sharing"), "Wi-Fi OTA Help (F1)"))
        outer.addLayout(hdr_row)
        f1 = QShortcut(QKeySequence(Qt.Key.Key_F1), dlg)
        f1.activated.connect(lambda: self._open_help("wifi_ota_and_sharing"))

        form = QFormLayout()
        mode_cb = QComboBox()
        mode_cb.addItems(["ArduinoOTA (UDP/TCP :3232)", "HTTP Multipart OTA (/update)"])
        host_ed = QLineEdit("192.168.4.1")
        port_sp = QSpinBox()
        port_sp.setRange(1, 65535)
        port_sp.setValue(3232)
        path_ed = QLineEdit("/update")
        pwd_ed = QLineEdit()
        pwd_ed.setEchoMode(QLineEdit.EchoMode.Password)
        form.addRow("Protocol:", mode_cb)
        form.addRow("ESP32 IP Address:", host_ed)
        form.addRow("Port:", port_sp)
        form.addRow("HTTP Path:", path_ed)
        form.addRow("OTA Password (optional):", pwd_ed)
        mode_cb.currentIndexChanged.connect(lambda idx: port_sp.setValue(3232 if idx == 0 else 80))
        outer.addLayout(form)
        btns = QDialogButtonBox(QDialogButtonBox.StandardButton.Ok | QDialogButtonBox.StandardButton.Cancel)
        btns.accepted.connect(dlg.accept)
        btns.rejected.connect(dlg.reject)
        outer.addWidget(btns)
        if dlg.exec() != QDialog.DialogCode.Accepted:
            return

        entry = dict(self.selected_entry)
        is_http = mode_cb.currentIndex() == 1
        host, port_num, path, pwd = host_ed.text().strip(), port_sp.value(), path_ed.text().strip(), pwd_ed.text()

        def _job(on_progress: Callable[..., None], on_log: Callable[..., None], **_kw: Any) -> str:
            segs = self.catalog_mgr.load_all_segments(entry, on_progress=on_progress)
            app_bin = segs[-1].data
            if is_http:
                on_log(f"POSTing {len(app_bin) // 1024} KB to http://{host}:{port_num}{path}...")
                code = upload_http_ota(host, port_num, path, app_bin)
                return f"HTTP {code}"
            upload_arduino_ota(host, port_num, app_bin, password=pwd, on_progress=on_progress)
            return "ArduinoOTA OK"

        self._run_worker(_job, lambda res: self._append_log(f"Wi-Fi OTA complete ({res}) ★"))

    # --- Profile, Partition & Lab Helpers ---

    def _quick_load_local_bin(self) -> None:
        path, _ = QFileDialog.getOpenFileName(self, "Load Local ESP32 .bin", "", "Firmware Binaries (*.bin);;All Files (*.*)")
        if not path:
            return
        data = Path(path).read_bytes()
        info = analyze_esp_binary(data)
        offset = "0x0" if info.is_merged_factory else "0x10000"
        entry = {
            "id": f"local-{int(time.time())}",
            "name": Path(path).stem,
            "version": info.app_version or "local",
            "chip": info.chip_from_header or "ESP32",
            "boardModel": "Generic DevKit",
            "category": "Local .bin",
            "summary": info.summary_line(),
            "flashOffset": offset,
            "downloadUrl": path,
            "parts": [{"label": "Merged Factory" if offset == "0x0" else "Application", "flashOffset": offset, "downloadUrl": path}],
            "manual": True,
        }
        self._select_entry(entry)
        self._append_log(f"Loaded local binary: {info.summary_line()} (offset {offset})")

    def _inspect_local_bin(self) -> None:
        path, _ = QFileDialog.getOpenFileName(self, "Inspect ESP32 .bin Header", "", "Firmware Binaries (*.bin);;All Files (*.*)")
        if not path:
            return
        info = analyze_esp_binary(Path(path).read_bytes())
        QMessageBox.information(
            self,
            "ESP32 Binary Header Analysis",
            f"File: {Path(path).name}\n"
            f"Valid 0xE9 Image: {info.is_valid_esp_image}\n"
            f"Merged Factory (0x8000 PT): {info.is_merged_factory}\n"
            f"Chip: {info.chip_from_header or 'Unknown'}\n"
            f"SPI: {info.spi_mode} • {info.flash_size_label} • {info.spi_freq_mhz}\n"
            f"Entry Point: {info.entry_point_hex}\n"
            f"Project: {info.project_name or 'N/A'} {info.app_version or ''}\n"
            f"ESP-IDF: {info.idf_version or 'N/A'}\n"
            f"Compiled: {info.compile_date or ''} {info.compile_time or ''}",
        )

    def _inspect_partition_bin(self) -> None:
        path, _ = QFileDialog.getOpenFileName(self, "Select Partition Table .bin", "", "Binary Files (*.bin)")
        if not path:
            return
        raw = Path(path).read_bytes()
        if len(raw) > 0x8002 and raw[0x8000] == 0xAA and raw[0x8001] == 0x50:
            raw = raw[0x8000 : 0x9000]
        pt = parse_partition_table(raw)
        self._display_partition_table(pt)
        self._append_log(f"Parsed {len(pt.entries)} partition entry(s) from {Path(path).name}.")

    def _display_partition_table(self, pt: EspPartitionTable) -> None:
        self.last_partition_table = pt
        self.part_table.setRowCount(len(pt.entries))
        for r, e in enumerate(pt.entries):
            for c, val in enumerate((e.label, e.type_name, e.subtype_name, e.offset_hex, e.size_label)):
                self.part_table.setItem(r, c, QTableWidgetItem(val))

    def _copy_profile_deeplink(self) -> None:
        if not self.selected_entry:
            return
        link = encode_profile_deeplink(self.selected_entry)
        QApplication.clipboard().setText(link)
        self._append_log("Copied sparklet:// deep-link to clipboard ★")

    def _prompt_import_deeplink(self) -> None:
        raw, ok = QInputDialog.getText(self, "Import sparklet:// Profile Link", "Paste a sparklet://profile?data=... link or JSON:")
        if ok and raw.strip():
            self._import_deeplink_text(raw.strip())

    def _import_deeplink_text(self, raw: str) -> None:
        try:
            entry = decode_profile_input(raw)
            if not isinstance(entry, dict) or not entry.get("name"):
                raise ValueError("Profile JSON is missing 'name'.")
            entry.setdefault("id", f"link-{int(time.time())}")
            entry["manual"] = True
            self.manual_entries.insert(0, entry)
            self.store.save_manual_resources(self.manual_entries)
            self._render_catalog_table()
            self._select_entry(entry)
            self.tabs.setCurrentIndex(0)
            self._append_log(f"Imported shared profile '{entry['name']}' ★")
        except Exception as exc:
            QMessageBox.critical(self, "Import Failed", str(exc))

    # --- Serial Monitor & Oscilloscope ---

    def _toggle_serial_monitor(self) -> None:
        if self.serial_thread and self.serial_thread.isRunning():
            self._stop_serial_if_open()
            return
        port = self._selected_com_port()
        if not port:
            QMessageBox.warning(self, "No COM Port", "Connect an ESP32 board on Tab 01 first.")
            return
        baud = int(self.ser_baud_cb.currentText())
        self.serial_thread = SerialMonitorThread(port.port, baud, self)
        self.serial_thread.line_received.connect(self._on_serial_line)
        self.serial_thread.status_changed.connect(self._append_log)
        self.serial_thread.error_occurred.connect(lambda e: QMessageBox.critical(self, "Serial Error", e))
        self.serial_thread.start()
        self.ser_connect_btn.setText("Disconnect Serial")

    def _on_serial_line(self, line: str) -> None:
        clean = re.sub(r"\x1b\[[0-9;]*[A-Za-z]", "", line)
        self.serial_console.appendPlainText(clean)
        samples = parse_plotter_line(clean)
        if samples:
            self.oscilloscope.push_samples(samples)

    def _send_serial_input(self) -> None:
        txt = self.tx_input.text()
        if not txt:
            return
        self._send_serial_raw(txt + "\r\n")
        self.tx_input.clear()

    def _send_serial_raw(self, payload: str) -> None:
        if self.serial_thread and self.serial_thread.isRunning():
            self.serial_thread.send_text(payload)
            self.serial_console.appendPlainText(f"> {payload.strip()}")

    def _pulse_serial_reset(self) -> None:
        if self.serial_thread and self.serial_thread.isRunning():
            self.serial_thread.pulse_reset()
            self._append_log("Pulsed ESP32 hardware RESET via RTS.")

    def _clear_serial_and_plot(self) -> None:
        self.serial_console.clear()
        self.oscilloscope.clear_traces()

    # --- Lab Tools ---

    def _inspect_fs_dump_file(self) -> None:
        path, _ = QFileDialog.getOpenFileName(self, "Open NVS / SPIFFS / LittleFS Dump", "", "Binary Files (*.bin);;All Files (*.*)")
        if not path:
            return
        report = inspect_filesystem_dump(Path(path).read_bytes())
        lines = [report.summary] + [f"• {e.name} @ {e.offset_hex}: {e.preview}" for e in report.entries[:60]]
        self.fs_result.setPlainText("\n".join(lines))

    def _convert_telemetry(self, fmt: str) -> None:
        src, _ = QFileDialog.getOpenFileName(self, "Open WiGLE CSV or NMEA Log", "", "Telemetry Files (*.csv *.txt *.log *.nmea);;All Files (*.*)")
        if not src:
            return
        pts = parse_telemetry_text(Path(src).read_text(encoding="utf-8", errors="ignore"))
        if not pts:
            QMessageBox.warning(self, "No Coordinates Found", "No valid WiGLE CSV or NMEA $GPGGA GPS points were found.")
            return
        ext = "kml" if fmt == "kml" else "geojson"
        dst, _ = QFileDialog.getSaveFileName(self, f"Export {fmt.upper()}", f"{Path(src).stem}.{ext}", f"{fmt.upper()} (*.{ext})")
        if not dst:
            return
        out = export_kml(pts, Path(src).stem) if fmt == "kml" else export_geojson(pts)
        Path(dst).write_text(out, encoding="utf-8")
        self._append_log(f"Exported {len(pts)} GPS point(s) to {dst} ★")

    def _save_webhook(self) -> None:
        url = self.webhook_edit.text().strip()
        self.config["webhook_url"] = url
        self.store.save_config(self.config)
        fmt = detect_webhook_format(url) if url else "Disabled"
        self._append_log(f"Saved webhook setting ({fmt}).")

    def _test_webhook(self) -> None:
        url = self.webhook_edit.text().strip()
        if not url:
            QMessageBox.information(self, "Webhook", "Enter a Discord, Slack, ntfy.sh, or JSON webhook URL first.")
            return

        def _job(**_kw: Any) -> int:
            return send_webhook(url, "Sparklet Windows 11 Test", "Observatory telemetry webhook verified.", "ESP32", True)

        self._run_worker(_job, lambda code: self._append_log(f"Webhook test succeeded (HTTP {code}) ★"))

    def _fire_webhook_if_configured(self, fw_name: str, chip: str, status: str, success: bool) -> None:
        url = str(self.config.get("webhook_url", "")).strip()
        if not url:
            return
        threading.Thread(
            target=lambda: self._safe_send_webhook(url, f"Flashed {fw_name}", status, chip, success),
            daemon=True,
        ).start()

    def _safe_send_webhook(self, url: str, title: str, msg: str, chip: str, ok: bool) -> None:
        try:
            send_webhook(url, title, msg, chip, ok)
        except Exception:
            pass

    def _build_bundle_text(self) -> str:
        mode = "Portable Edition" if self.store.is_portable else "Windows 11 Installed"
        return build_support_bundle(
            __version__,
            mode,
            self.ports,
            self.last_chip_info,
            self._current_settings(),
            self.log_lines,
            redact=self.chk_redact.isChecked(),
        )

    def _copy_support_bundle(self) -> None:
        QApplication.clipboard().setText(self._build_bundle_text())
        self._append_log("Copied redacted Support Bundle to clipboard ★")

    def _save_support_bundle(self) -> None:
        dst, _ = QFileDialog.getSaveFileName(self, "Save Support Bundle", "sparklet-support-bundle.txt", "Text Files (*.txt)")
        if dst:
            Path(dst).write_text(self._build_bundle_text(), encoding="utf-8")
            self._append_log(f"Saved Support Bundle -> {dst} ★")

    def _record_history(self, fw_name: str, chip: str, result: str) -> None:
        self.history_entries.insert(
            0,
            {
                "time": datetime.datetime.now().strftime("%Y-%m-%d %H:%M"),
                "firmware": fw_name,
                "chip": chip,
                "result": result,
            },
        )
        self.store.save_history(self.history_entries)
        self._render_history_table()

    def _render_history_table(self) -> None:
        self.history_table.setRowCount(len(self.history_entries[:40]))
        for r, item in enumerate(self.history_entries[:40]):
            for c, key in enumerate(("time", "firmware", "chip", "result")):
                self.history_table.setItem(r, c, QTableWidgetItem(str(item.get(key, ""))))

    def closeEvent(self, event: Any) -> None:
        self._stop_serial_if_open()
        super().closeEvent(event)
