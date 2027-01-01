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


def preferred_ui_font_family() -> str:
    """Returns a crisp, native ClearType-hinted UI font family for the current OS."""
    import sys

    if sys.platform == "win32":
        return "Segoe UI"
    if sys.platform == "darwin":
        return "SF Pro Text"
    return "Noto Sans"


def preferred_mono_font_family() -> str:
    """Returns a crisp monospace font family for terminals and hex readouts."""
    import sys

    if sys.platform == "win32":
        return "Cascadia Mono"
    if sys.platform == "darwin":
        return "SF Mono"
    return "DejaVu Sans Mono"


def make_ui_font(
    family: str,
    point_size: float,
    weight: int | None = None,
    no_hinting: bool = False,
):
    """Creates a smoothly antialiased QFont configured for crisp Windows 11 rendering."""
    from PySide6.QtGui import QFont

    f = QFont(family)
    f.setPointSizeF(point_size)
    if weight is not None:
        f.setWeight(weight)
    f.setStyleStrategy(QFont.StyleStrategy.PreferAntialias | QFont.StyleStrategy.PreferQuality)
    f.setHintingPreference(
        QFont.HintingPreference.PreferNoHinting
        if no_hinting
        else QFont.HintingPreference.PreferDefaultHinting
    )
    return f


def load_sparklet_fonts() -> tuple[str, str]:
    """Loads bundled Righteous display font for the vector title while keeping a crisp ClearType UI font.

    Note: We intentionally do NOT bind space_grotesk_variable.ttf as the Qt body font on Windows,
    because Qt's Windows GDI backend renders variable TTFs (default wght=300) with jagged, uneven
    strokes and smeared faux-bold. Native Segoe UI renders with full DirectWrite/ClearType hinting.
    """
    display_family = preferred_ui_font_family()
    body_family = preferred_ui_font_family()
    try:
        from PySide6.QtGui import QFontDatabase

        for rel in (
            "app/src/main/res/font/righteous_regular.ttf",
            "assets/fonts/righteous_regular.ttf",
        ):
            path = resolve_resource_path(rel)
            if path.exists():
                font_id = QFontDatabase.addApplicationFont(str(path))
                if font_id >= 0:
                    fams = QFontDatabase.applicationFontFamilies(font_id)
                    if fams:
                        display_family = fams[0]
                        break
    except Exception:
        pass
    return display_family, body_family


def build_stylesheet(p: SparkletPalette, body_family: str = "Segoe UI") -> str:
    """Returns the Observatory Blueprint QSS stylesheet with smooth ClearType typography."""
    btn_text_on_accent = "#0F1624" if p.is_dark else "#F8FAFD"
    pill_hover_bg = "#2B3A57" if p.is_dark else "#D3DFEE"
    return f"""
    QMainWindow, QDialog, QWidget {{
        background-color: {p.canvas};
        color: {p.ink};
        font-family: "{body_family}", "Segoe UI", sans-serif;
        font-size: 9.75pt;
    }}
    QFrame#PanelCard {{
        background-color: {p.panel};
        border: 1px solid {p.border};
        border-left: 4px solid {p.cobalt};
        border-radius: 5px;
    }}
    QFrame#PanelCardAccent {{
        background-color: {p.panel};
        border: 1px solid {p.border};
        border-left: 4px solid {p.tangerine};
        border-radius: 5px;
    }}
    QFrame#PanelCardJade {{
        background-color: {p.panel};
        border: 1px solid {p.border};
        border-left: 4px solid {p.jade};
        border-radius: 5px;
    }}
    QFrame#PanelCardViolet {{
        background-color: {p.panel};
        border: 1px solid {p.border};
        border-left: 4px solid {p.violet};
        border-radius: 5px;
    }}
    QLabel {{
        background: transparent;
    }}
    QLabel#SectionTitle {{
        font-weight: 600;
        font-size: 9.25pt;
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
        border-radius: 4px;
        padding: 4px 9px;
        font-weight: 600;
        font-size: 8.75pt;
        color: {p.cobalt};
    }}
    QPushButton#BadgePillBtn {{
        background-color: {p.recessed};
        border: 1px solid {p.border};
        border-bottom: 2px solid {p.border};
        border-radius: 4px;
        padding: 4px 10px;
        font-weight: 600;
        font-size: 8.75pt;
        color: {p.cobalt};
        text-align: left;
    }}
    QPushButton#BadgePillBtn:hover {{
        background-color: {pill_hover_bg};
        border-color: {p.cobalt};
        color: {p.ink};
    }}
    QPushButton#BadgePillBtn:pressed {{
        border-bottom: 1px solid {p.cobalt};
        padding-top: 5px;
    }}
    QPushButton#HelpCircleBtn {{
        background-color: {p.panel};
        color: {p.cobalt};
        border: 2px solid {p.cobalt};
        border-radius: 15px;
        min-width: 30px;
        max-width: 30px;
        min-height: 30px;
        max-height: 30px;
        padding: 0px;
        font-weight: 700;
        font-size: 11pt;
    }}
    QPushButton#HelpCircleBtn:hover {{
        background-color: {p.cobalt};
        color: {btn_text_on_accent};
        border-color: {p.cobalt};
    }}
    QPushButton#HelpCircleBtn:pressed {{
        background-color: {p.indigo};
        border-color: {p.indigo};
        color: {btn_text_on_accent};
    }}
    QTabWidget::pane {{
        border: 1px solid {p.border};
        background-color: {p.canvas};
        border-radius: 4px;
        top: -1px;
    }}
    QTabBar::tab {{
        background-color: {p.recessed};
        color: {p.ink_muted};
        border: 1px solid {p.border};
        border-bottom: none;
        padding: 8px 18px;
        margin-right: 4px;
        font-weight: 600;
        font-size: 9.5pt;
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
        border: 1px solid {p.border};
        border-bottom: 2px solid {p.border};
        border-radius: 4px;
        padding: 6px 13px;
        font-weight: 600;
        font-size: 9.5pt;
    }}
    QPushButton:hover {{
        border-color: {p.cobalt};
    }}
    QPushButton:pressed {{
        border-bottom: 1px solid {p.cobalt};
        padding-top: 7px;
    }}
    QPushButton:disabled {{
        color: {p.ink_muted};
    }}
    QPushButton#PrimaryButton {{
        background-color: {p.tangerine};
        color: {btn_text_on_accent};
        border: 1px solid {p.tangerine};
        border-bottom: 2px solid {p.crimson};
        font-size: 10pt;
        font-weight: 600;
        padding: 8px 16px;
    }}
    QPushButton#CobaltButton {{
        background-color: {p.cobalt};
        color: {btn_text_on_accent};
        border: 1px solid {p.cobalt};
        border-bottom: 2px solid {p.indigo};
    }}
    QPushButton#JadeButton {{
        background-color: {p.jade};
        color: {btn_text_on_accent};
        border: 1px solid {p.jade};
    }}
    QPushButton#DangerButton {{
        background-color: {p.crimson};
        color: #F8FAFD;
        border: 1px solid {p.crimson};
    }}
    QLineEdit, QComboBox, QSpinBox, QPlainTextEdit, QTextEdit, QTextBrowser {{
        background-color: {p.recessed};
        color: {p.ink};
        border: 1px solid {p.border};
        border-radius: 4px;
        padding: 5px 8px;
        selection-background-color: {p.cobalt};
        selection-color: {btn_text_on_accent};
    }}
    QTextBrowser#HelpViewer {{
        background-color: {p.panel};
        color: {p.ink};
        border: 1px solid {p.border};
        border-radius: 4px;
        padding: 12px 16px;
        font-size: 10pt;
    }}
    QListWidget {{
        background-color: {p.panel};
        color: {p.ink};
        border: 1px solid {p.border};
        border-radius: 4px;
        padding: 4px;
    }}
    QListWidget::item {{
        padding: 7px 10px;
        border-radius: 3px;
    }}
    QListWidget::item:selected {{
        background-color: {p.cobalt};
        color: {btn_text_on_accent};
        font-weight: 600;
    }}
    QPlainTextEdit#CrtConsole {{
        background-color: {p.crt_bg};
        color: {p.crt_ink};
        border: 1px solid {p.border};
        font-family: "Cascadia Mono", "Consolas", "Courier New", monospace;
        font-size: 9.25pt;
    }}
    QTableWidget {{
        background-color: {p.panel};
        alternate-background-color: {p.recessed};
        color: {p.ink};
        gridline-color: {p.border};
        border: 1px solid {p.border};
        border-radius: 4px;
        selection-background-color: {p.cobalt};
        selection-color: {btn_text_on_accent};
    }}
    QHeaderView::section {{
        background-color: {p.recessed};
        color: {p.cobalt};
        padding: 6px 8px;
        border: none;
        border-bottom: 1px solid {p.border};
        border-right: 1px solid {p.border};
        font-weight: 600;
        font-size: 8.75pt;
    }}
    QCheckBox {{
        spacing: 7px;
        background: transparent;
    }}
    QCheckBox::indicator {{
        width: 16px;
        height: 16px;
        border: 1px solid {p.border};
        border-radius: 3px;
        background-color: {p.recessed};
    }}
    QCheckBox::indicator:checked {{
        background-color: {p.cobalt};
        border-color: {p.cobalt};
    }}
    QRadioButton {{
        spacing: 8px;
        background: transparent;
        padding: 3px 0px;
    }}
    QRadioButton::indicator {{
        width: 15px;
        height: 15px;
        border: 1.5px solid {p.border};
        border-radius: 8px;
        background-color: {p.recessed};
    }}
    QRadioButton::indicator:checked {{
        background-color: {p.cobalt};
        border-color: {p.cobalt};
    }}
    QProgressBar {{
        background-color: {p.recessed};
        border: 1px solid {p.border};
        border-radius: 4px;
        text-align: center;
        color: {p.ink};
        height: 20px;
        font-size: 8.75pt;
        font-weight: 600;
    }}
    QProgressBar::chunk {{
        background-color: {p.tangerine};
        border-radius: 3px;
    }}
    QScrollArea {{
        border: none;
        background: transparent;
    }}
    QStatusBar {{
        background-color: {p.panel};
        border-top: 1px solid {p.border};
        color: {p.ink_muted};
        font-size: 9pt;
    }}
    """
