"""Три темы оформления."""
THEMES = {
    "Dark Security": dict(bg="#0D1117", panel="#161B22", card="#1C232D", text="#E6EDF3", sub="#8B98A8",
                          acc="#2EC4B6", acc_text="#06201D", line="#2A3340", ok="#3FB950", bad="#F85149"),
    "Modern Blue": dict(bg="#0B1B33", panel="#112544", card="#173158", text="#EAF2FF", sub="#9DB4D6",
                        acc="#4C9AFF", acc_text="#06182F", line="#254A7C", ok="#4ADE80", bad="#FF6B6B"),
    "Light Professional": dict(bg="#EEF2F6", panel="#FFFFFF", card="#FFFFFF", text="#14213D", sub="#5B6B82",
                               acc="#0B7F75", acc_text="#FFFFFF", line="#D5DDE6", ok="#1F9D55", bad="#D33A3A"),
}


def colors(name):
    return THEMES.get(name, THEMES["Dark Security"])


def qss(name):
    c = colors(name)
    return f"""
* {{ font-family: 'Segoe UI','Noto Sans','DejaVu Sans'; font-size: 14px; }}
QMainWindow, QWidget#root {{ background: {c['bg']}; }}
QWidget {{ color: {c['text']}; }}
QFrame#sidebar {{ background: {c['panel']}; border-right: 1px solid {c['line']}; }}
QFrame#topbar {{ background: {c['panel']}; border-bottom: 1px solid {c['line']}; }}
QFrame#rightPanel {{ background: {c['panel']}; border-left: 1px solid {c['line']}; }}
QLabel#statusCard {{ background: {c['card']}; border: 1px solid {c['line']}; border-radius: 12px; padding: 12px; margin: 8px; color: {c['sub']}; }}
QLabel#logo {{ font-size: 18px; font-weight: 700; color: {c['acc']}; }}
QLabel#sub {{ color: {c['sub']}; }}
QLabel#h1 {{ font-size: 22px; font-weight: 700; }}
QPushButton {{ background: {c['card']}; border: 1px solid {c['line']}; border-radius: 10px; padding: 8px 14px; }}
QPushButton:disabled {{ color: {c['sub']}; background: transparent; border-color: {c['line']}; }}
QPushButton:hover {{ border-color: {c['acc']}; }}
QPushButton:checked, QPushButton#primary {{ background: {c['acc']}; color: {c['acc_text']}; border-color: {c['acc']}; font-weight: 600; }}
QPushButton#nav {{ text-align: left; padding: 12px 16px; border: none; background: transparent; }}
QPushButton#nav:checked {{ background: {c['card']}; color: {c['acc']}; border-left: 3px solid {c['acc']}; border-radius: 0; }}
QPushButton#danger {{ color: {c['bad']}; }}
QFrame#camCard {{ background: {c['card']}; border: 1px solid {c['line']}; border-radius: 14px; }}
QFrame#camCard[focus="true"] {{ border: 2px solid {c['acc']}; }}
QLabel#camName {{ font-weight: 600; }}
QLabel#online {{ background: {c['ok']}; color: #04210E; border-radius: 8px; padding: 2px 10px; font-size: 12px; font-weight: 700; }}
QLabel#offline {{ background: {c['bad']}; color: white; border-radius: 8px; padding: 2px 10px; font-size: 12px; font-weight: 700; }}
QLabel#rec {{ color: {c['bad']}; font-weight: 700; font-size: 12px; }}
QLineEdit, QComboBox, QSpinBox, QDoubleSpinBox, QDateEdit, QTimeEdit, QListWidget, QTableWidget {{ background: {c['panel']}; border: 1px solid {c['line']}; border-radius: 8px; padding: 6px; selection-background-color: {c['acc']}; selection-color: {c['acc_text']}; }}
QListWidget::item {{ padding: 5px 6px; }}
QHeaderView::section {{ background: {c['card']}; border: none; padding: 6px; color: {c['sub']}; }}
QCheckBox {{ spacing: 8px; }}
QCheckBox::indicator, QListWidget::indicator {{ width: 18px; height: 18px; border: 2px solid {c['sub']}; border-radius: 5px; background: {c['panel']}; }}
QCheckBox::indicator:checked, QListWidget::indicator:checked {{ background: {c['acc']}; border-color: {c['acc']}; }}
QScrollBar:vertical {{ background: transparent; width: 10px; }}
QScrollBar::handle:vertical {{ background: {c['line']}; border-radius: 5px; }}
QToolTip {{ background: {c['card']}; color: {c['text']}; border: 1px solid {c['line']}; }}
"""
