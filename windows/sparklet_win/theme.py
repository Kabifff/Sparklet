# SPDX-License-Identifier: GPL-3.0-or-later
"""1950s Space-Age Observatory Blueprint & Sputnik Avionics theme for Sparklet Windows 11."""

from __future__ import annotations

from dataclasses import dataclass

from .storage import resolve_resource_path


@dataclass(frozen=True)
class SparkletPalette:
    name: str
    is_dark: bool
    canvas: str
    panel: str
    recessed: str
    ink: str
    ink_muted: str
    border: str
    cobalt: str
    tangerine: str
    citron: str
    violet: str
    berry: str
    jade: str
    crimson: str
    indigo: str
    crt_bg: str
    crt_grid: str
    crt_ink: str


OBSERVATORY_LIGHT = SparkletPalette(
    name="Observatory Blueprint Lab",
    is_dark=False,
    canvas="#ECEFF4",
    panel="#F8FAFD",
    recessed="#E0E6EE",
    ink="#1A2233",
    ink_muted="#4B5972",
    border="#B8C4D6",
    cobalt="#3A6799",
    tangerine="#D1683D",
    citron="#939B38",
    violet="#7B62A1",
    berry="#B8597D",
    jade="#388A6E",
    crimson="#B7434D",
    indigo="#4F5C8F",
    crt_bg="#141E2B",
    crt_grid="#24384E",
    crt_ink="#7CE3BD",
)

SPUTNIK_DARK = SparkletPalette(
    name="Sputnik Night Console",
    is_dark=True,
    canvas="#101624",
    panel="#182134",
    recessed="#222E46",
    ink="#EDF2FA",
    ink_muted="#A5B4CC",
    border="#314161",
    cobalt="#7BA9DE",
    tangerine="#EB9067",
    citron="#C6CE67",
    violet="#B097D8",
    berry="#E089AA",
    jade="#6BC4A3",
    crimson="#E3757F",
    indigo="#8B97CC",
    crt_bg="#0B121C",
    crt_grid="#1D2F44",
    crt_ink="#78F0C4",
)


def load_sparklet_fonts() -> tuple[str, str]:
    """Loads bundled Righteous display and Space Grotesk UI fonts when Qt is available."""
    display_family = "Segoe UI"
    body_family = "Segoe UI"
    try:
        from PySide6.QtGui import QFontDatabase

        for rel, target in (
            ("app/src/main/res/font/righteous_regular.ttf", "display"),
            ("assets/fonts/righteous_regular.ttf", "display"),
            ("app/src/main/res/font/space_grotesk_variable.ttf", "body"),
            ("assets/fonts/space_grotesk_variable.ttf", "body"),
        ):
            path = resolve_resource_path(rel)
            if path.exists():
                font_id = QFontDatabase.addApplicationFont(str(path))
                if font_id >= 0:
                    fams = QFontDatabase.applicationFontFamilies(font_id)
                    if fams:
                        if target == "display":
                            display_family = fams[0]
                        else:
                            body_family = fams[0]
    except Exception:
        pass
    return display_family, body_family


def build_stylesheet(p: SparkletPalette, body_family: str = "Segoe UI") -> str:
    """Returns the Observatory Blueprint QSS stylesheet with Bakelite rocker controls."""
    btn_text_on_accent = "#0F1624" if p.is_dark else "#F8FAFD"
    return f"""
    QMainWindow, QWidget {{
        background-color: {p.canvas};
        color: {p.ink};
        font-family: "{body_family}", "Segoe UI", sans-serif;
        font-size: 13px;
    }}
    QFrame#PanelCard {{
        background-color: {p.panel};
        border: 1.5px solid {p.border};
        border-left: 5px solid {p.cobalt};
        border-radius: 4px;
    }}
    QFrame#PanelCardAccent {{
        background-color: {p.panel};
        border: 1.5px solid {p.border};
        border-left: 5px solid {p.tangerine};
        border-radius: 4px;
    }}
    QFrame#PanelCardJade {{
        background-color: {p.panel};
        border: 1.5px solid {p.border};
        border-left: 5px solid {p.jade};
        border-radius: 4px;
    }}
    QFrame#PanelCardViolet {{
        background-color: {p.panel};
        border: 1.5px solid {p.border};
        border-left: 5px solid {p.violet};
        border-radius: 4px;
    }}
    QLabel#SectionTitle {{
        font-weight: 700;
        font-size: 12px;
        letter-spacing: 1.2px;
        color: {p.cobalt};
        background: transparent;
    }}
    QLabel#MutedLabel {{
        color: {p.ink_muted};
        background: transparent;
    }}
    QLabel#BadgePill {{
        background-color: {p.recessed};
        border: 1px solid {p.border};
        border-radius: 3px;
        padding: 3px 8px;
        font-weight: 700;
        font-size: 11px;
        color: {p.cobalt};
    }}
    QTabWidget::pane {{
        border: 1.5px solid {p.border};
        background-color: {p.canvas};
        border-radius: 4px;
        top: -1px;
    }}
    QTabBar::tab {{
        background-color: {p.recessed};
        color: {p.ink_muted};
        border: 1.5px solid {p.border};
        border-bottom: none;
        padding: 9px 18px;
        margin-right: 4px;
        font-weight: 700;
        letter-spacing: 0.9px;
        border-top-left-radius: 4px;
        border-top-right-radius: 4px;
    }}
    QTabBar::tab:selected {{
        background-color: {p.panel};
        color: {p.ink};
        border-top: 3px solid {p.tangerine};
    }}
    QPushButton {{
        background-color: {p.recessed};
        color: {p.ink};
        border: 1.5px solid {p.border};
        border-bottom: 3px solid {p.border};
        border-radius: 3px;
        padding: 7px 13px;
        font-weight: 700;
    }}
    QPushButton:hover {{
        border-color: {p.cobalt};
    }}
    QPushButton:pressed {{
        border-bottom: 1.5px solid {p.cobalt};
        padding-top: 8px;
    }}
    QPushButton:disabled {{
        color: {p.ink_muted};
        opacity: 0.55;
    }}
    QPushButton#PrimaryButton {{
        background-color: {p.tangerine};
        color: {btn_text_on_accent};
        border: 1.5px solid {p.tangerine};
        border-bottom: 3px solid {p.crimson};
        font-size: 13px;
        padding: 9px 16px;
    }}
    QPushButton#CobaltButton {{
        background-color: {p.cobalt};
        color: {btn_text_on_accent};
        border: 1.5px solid {p.cobalt};
        border-bottom: 3px solid {p.indigo};
    }}
    QPushButton#JadeButton {{
        background-color: {p.jade};
        color: {btn_text_on_accent};
        border: 1.5px solid {p.jade};
    }}
    QPushButton#DangerButton {{
        background-color: {p.crimson};
        color: #F8FAFD;
        border: 1.5px solid {p.crimson};
    }}
    QLineEdit, QComboBox, QSpinBox, QPlainTextEdit, QTextEdit {{
        background-color: {p.recessed};
        color: {p.ink};
        border: 1.5px solid {p.border};
        border-radius: 3px;
        padding: 5px 8px;
        selection-background-color: {p.cobalt};
        selection-color: {btn_text_on_accent};
    }}
    QPlainTextEdit#CrtConsole {{
        background-color: {p.crt_bg};
        color: {p.crt_ink};
        border: 1.5px solid {p.border};
        font-family: "Cascadia Mono", "Consolas", "Courier New", monospace;
        font-size: 12px;
    }}
    QTableWidget {{
        background-color: {p.panel};
        alternate-background-color: {p.recessed};
        color: {p.ink};
        gridline-color: {p.border};
        border: 1.5px solid {p.border};
        border-radius: 3px;
        selection-background-color: {p.cobalt};
        selection-color: {btn_text_on_accent};
    }}
    QHeaderView::section {{
        background-color: {p.recessed};
        color: {p.cobalt};
        padding: 6px;
        border: none;
        border-bottom: 1.5px solid {p.border};
        border-right: 1px solid {p.border};
        font-weight: 700;
        font-size: 11px;
    }}
    QCheckBox {{
        spacing: 7px;
        background: transparent;
    }}
    QCheckBox::indicator {{
        width: 16px;
        height: 16px;
        border: 1.5px solid {p.border};
        border-radius: 2px;
        background-color: {p.recessed};
    }}
    QCheckBox::indicator:checked {{
        background-color: {p.cobalt};
        border-color: {p.cobalt};
    }}
    QScrollArea {{
        border: none;
        background: transparent;
    }}
    QStatusBar {{
        background-color: {p.panel};
        border-top: 1.5px solid {p.border};
        color: {p.ink_muted};
    }}
    """
