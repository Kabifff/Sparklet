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

from PySide6.QtCore import QPointF, QRectF, Qt, QThread, QTimer, Signal
from PySide6.QtGui import QBrush, QColor, QFont, QPainter, QPainterPath, QPen, QPolygonF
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
    QMainWindow,
    QMessageBox,
    QPlainTextEdit,
    QPushButton,
    QScrollArea,
    QSpinBox,
    QSplitter,
    QStatusBar,
    QTableWidget,
    QTableWidgetItem,
    QTabWidget,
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
from .storage import SparkletStore
from .theme import (
    OBSERVATORY_LIGHT,
    SPUTNIK_DARK,
    SparkletPalette,
    build_stylesheet,
    load_sparklet_fonts,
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
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)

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

        # Title + Subtitle
        title_font = QFont(self.display_font, 22, QFont.Weight.Bold)
        painter.setFont(title_font)
        painter.setPen(QColor(p.ink))
        painter.drawText(88, 43, "SPARKLET")

        sub_font = QFont("Segoe UI", 9, QFont.Weight.Bold)
        painter.setFont(sub_font)
        painter.setPen(QColor(p.cobalt))
        painter.drawText(
            89,
            63,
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
        self.setFixedHeight(52)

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
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        w, h = self.width(), self.height()

        painter.setFont(QFont("Segoe UI", 9, QFont.Weight.Bold))
        painter.setPen(QColor(p.ink))
        painter.drawText(2, 14, f"{self._label} ({int(self._value * 100)}%)")

        bar_rect = QRectF(2, 22, w - 4, 18)
        painter.setBrush(QBrush(QColor(p.recessed)))
        painter.setPen(QPen(QColor(p.border), 1.4))
        painter.drawRoundedRect(bar_rect, 3, 3)

        fill_w = max(0.0, (bar_rect.width() - 4) * self._value)
        if fill_w > 1:
            fill_color = QColor(p.jade if self._value >= 0.999 else p.tangerine)
            painter.setBrush(QBrush(fill_color))
            painter.setPen(Qt.PenStyle.NoPen)
            painter.drawRoundedRect(QRectF(4, 24, fill_w, 14), 2, 2)

        # Ruler tick marks at 0%, 25%, 50%, 75%, 100%
        painter.setPen(QPen(QColor(p.ink_muted), 1))
        painter.setFont(QFont("Consolas", 8))
        for pct in (0, 25, 50, 75, 100):
            tx = 2 + (w - 4) * (pct / 100.0)
            painter.drawLine(QPointF(tx, 41), QPointF(tx, 45))
            align_x = tx - (24 if pct == 100 else (0 if pct == 0 else 10))
            painter.drawText(int(align_x), 51, f"{pct}%")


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
        painter.setRenderHint(QPainter.RenderHint.Antialiasing)
        w, h = self.width(), self.height()

        painter.fillRect(0, 0, w, h, QColor(p.crt_bg))
        painter.setPen(QPen(QColor(p.crt_grid), 1))
        for i in range(1, 8):
            x = int(w * i / 8)
            painter.drawLine(x, 0, x, h)
        for j in range(1, 5):
            y = int(h * j / 5)
            painter.drawLine(0, y, w, y)

        painter.setPen(QPen(QColor(p.border), 1.5))
        painter.drawRect(0, 0, w - 1, h - 1)

        if not self.channels:
            painter.setPen(QColor(p.crt_ink))
            painter.setFont(QFont("Consolas", 10))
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
        painter.setFont(QFont("Consolas", 9, QFont.Weight.Bold))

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


# --- Dialogs ---


class ManualProfileDialog(QDialog):
    """Add custom single-file or multi-part ESP32 firmware profile by hand."""

    def __init__(self, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.setWindowTitle("Add Manual ESP32 Firmware Resource")
        self.resize(620, 460)
        layout = QVBoxLayout(self)

        form = QFormLayout()
        self.name_edit = QLineEdit()
        self.name_edit.setPlaceholderText("e.g. Custom ESP32-S3 Sensor Node")
        self.version_edit = QLineEdit("custom")
        self.chip_combo = QComboBox()
        self.chip_combo.addItems(["ESP32", "ESP32-S3", "ESP32-C3", "ESP32-C6", "ESP32-S2", "ESP32-C2", "ESP32-H2", "ESP32-P4", "ESP8266"])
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
    def __init__(self, is_portable: bool = False, initial_deeplink: str | None = None) -> None:
        super().__init__()
        self.store = SparkletStore(portable=is_portable)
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
        self.serial_thread: SerialMonitorThread | None = None

        mode_label = "Portable Edition" if self.store.is_portable else "Windows 11 Installed"
        self.setWindowTitle(f"Sparklet v{__version__} — {mode_label}")
        self.resize(1240, 820)
        self.setMinimumSize(980, 680)

        self._build_ui(mode_label)
        self._apply_theme()
        self._load_initial_data()
        self._refresh_ports()

        if initial_deeplink:
            QTimer.singleShot(250, lambda: self._import_deeplink_text(initial_deeplink))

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
        self.mode_pill = QLabel(f"DATA DIR: {self.store.data_dir}")
        self.mode_pill.setObjectName("BadgePill")
        self.db_status_pill = QLabel("CATALOG: LOADING...")
        self.db_status_pill.setObjectName("BadgePill")
        top_bar.addWidget(self.mode_pill)
        top_bar.addWidget(self.db_status_pill)
        top_bar.addStretch()

        self.sync_btn = QPushButton("↻ Sync Live DB")
        self.sync_btn.setObjectName("CobaltButton")
        self.sync_btn.clicked.connect(self._sync_catalog)
        self.theme_btn = QPushButton("☀ Lab Day / ☾ Orbit Night")
        self.theme_btn.clicked.connect(self._toggle_theme)
        top_bar.addWidget(self.sync_btn)
        top_bar.addWidget(self.theme_btn)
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
        self.status_bar.showMessage("Sparklet Observatory ready — plug in an ESP32/ESP8266 over USB-C.")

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
        self.selected_title.setStyleSheet("font-weight: 700; font-size: 14px;")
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
        self.search_edit.setPlaceholderText("Search 39+ ESP32 builds (WLED, Meshtastic, Bruce, Marauder, Tasmota, MicroPython)...")
        self.search_edit.textChanged.connect(self._render_catalog_table)

        self.chip_filter = QComboBox()
        self.chip_filter.addItems(["All Chips", "ESP32", "ESP32-S3", "ESP32-C3", "ESP32-C6", "ESP32-S2", "ESP8266"])
        self.chip_filter.currentIndexChanged.connect(self._render_catalog_table)

        self.board_filter = QComboBox()
        self.board_filter.addItems(DEFAULT_BOARD_MODELS)
        self.board_filter.currentIndexChanged.connect(self._render_catalog_table)

        filter_bar.addWidget(self.search_edit, 2)
        filter_bar.addWidget(self.chip_filter)
        filter_bar.addWidget(self.board_filter)
        lay.addLayout(filter_bar)

        action_bar = QHBoxLayout()
        add_manual_btn = QPushButton("+ Add Manual Firmware")
        add_manual_btn.setObjectName("PrimaryButton")
        add_manual_btn.clicked.connect(self._add_manual_firmware)
        import_manifest_btn = QPushButton("Import ESP Web Tools manifest.json")
        import_manifest_btn.clicked.connect(self._import_manifest_url)
        pin_btn = QPushButton("Pin Selected to Offline Field Kit")
        pin_btn.setObjectName("JadeButton")
        pin_btn.clicked.connect(self._pin_selected_catalog)
        select_flash_btn = QPushButton("Load into Flash Deck →")
        select_flash_btn.setObjectName("CobaltButton")
        select_flash_btn.clicked.connect(self._load_catalog_selection_to_deck)
        self.cache_badge = QLabel("Field Kit Cache: 0 KB")
        self.cache_badge.setObjectName("BadgePill")
        action_bar.addWidget(add_manual_btn)
        action_bar.addWidget(import_manifest_btn)
        action_bar.addWidget(pin_btn)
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
        entries, label = self.catalog_mgr.load_initial_entries()
        self.catalog_entries = entries
        self.db_status_pill.setText(f"CATALOG: {label.upper()}")
        self._render_catalog_table()
        self._render_history_table()
        self._update_cache_badge()
        if self._all_entries():
            self._select_entry(self._all_entries()[0])
        self._append_log(f"Sparklet v{__version__} initialized ({'Portable' if self.store.is_portable else 'Windows 11 Installed'}) — {label}.")

    def _update_cache_badge(self) -> None:
        kb = self.store.total_cache_bytes() // 1024
        self.cache_badge.setText(f"Field Kit Cache: {kb} KB")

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

        self._filtered_entries: list[dict[str, Any]] = []
        for entry in self._all_entries():
            chip = str(entry.get("chip", "ESP32"))
            board = str(entry.get("boardModel", "Generic DevKit"))
            hay = " ".join(str(entry.get(k, "")) for k in ("name", "version", "chip", "boardModel", "category", "summary")).lower()
            if q and q not in hay:
                continue
            if chip_f != "All Chips" and chip.upper() != chip_f.upper():
                continue
            if board_f != "All Boards" and board.lower() != board_f.lower():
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
            self._render_catalog_table()
            self._append_log(f"{label} ★")

        self._run_worker(_job, _done)

    def _add_manual_firmware(self) -> None:
        dlg = ManualProfileDialog(self)
        if dlg.exec() == QDialog.DialogCode.Accepted:
            entry = dlg.build_entry()
            if not entry:
                QMessageBox.warning(self, "Invalid Profile", "Provide a name and at least one .bin path or URL.")
                return
            self.manual_entries.insert(0, entry)
            self.store.save_manual_resources(self.manual_entries)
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
        form = QFormLayout(dlg)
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
        btns = QDialogButtonBox(QDialogButtonBox.StandardButton.Ok | QDialogButtonBox.StandardButton.Cancel)
        btns.accepted.connect(dlg.accept)
        btns.rejected.connect(dlg.reject)
        form.addRow(btns)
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
