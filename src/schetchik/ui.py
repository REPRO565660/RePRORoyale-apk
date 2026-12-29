"""Окно программы."""
import socket
import sys
import time
from dataclasses import replace
from datetime import date, datetime, timedelta
from pathlib import Path
from urllib.parse import quote

import cv2
from PySide6.QtCore import QPointF, QRectF, QSize, Qt, QTimer, QUrl, Signal
from PySide6.QtGui import QColor, QDesktopServices, QFont, QGuiApplication, QIcon, QImage, QPainter, QPainterPath, QPen, QPixmap, QPolygonF
from PySide6.QtWidgets import (QApplication, QButtonGroup, QCheckBox, QComboBox, QDialog, QDialogButtonBox, QFileDialog, QFormLayout, QFrame,
                               QGridLayout, QHBoxLayout, QHeaderView, QInputDialog, QLabel, QLineEdit, QMainWindow, QMenu, QMessageBox, QPushButton,
                               QScrollArea, QSlider, QSpinBox, QStackedWidget, QSystemTrayIcon, QTableWidget, QTableWidgetItem, QVBoxLayout, QWidget)

from . import report, web
from .counting import BOX, KINDS, MANY, ONE, PERSON, SACK, Box, Line, is_work_hour
from .storage import Camera, Db, Settings, data_dir, day_text
from .vision import CONNECTING, DENIED, LIVE, LOST, CameraWorker, save_clip, save_jpeg

VERSION = "1.0.1"
COLOR = {PERSON: "#3F8CFF", BOX: "#F09A2A", SACK: "#22B07D"}
LIGHT = dict(screen="#F5F5F7", card="#FFFFFF", field="#ECECEF", text="#101012", sub="#62626A", blue="#0A66E8", on="#FFFFFF", green="#0B8457", red="#C9281C")
DARK = dict(screen="#000000", card="#1C1C1F", field="#2B2B2F", text="#F2F2F4", sub="#A0A0A8", blue="#5B9DFF", on="#000000", green="#4CD39B", red="#FF7B70")
P = dict(LIGHT)


def style():
    return """
* {{ font-family:'Segoe UI','DejaVu Sans'; font-size:15px; color:{text}; }}
QMainWindow, QDialog, #page, #body, QScrollArea, QMessageBox {{ background:{screen}; border:0; }}
#side {{ background:{card}; }}
#card {{ background:{card}; border-radius:20px; }}
QLabel {{ background:transparent; }}
#h1 {{ font-size:32px; }} #h2 {{ font-size:18px; font-weight:600; }} #sub {{ color:{sub}; font-size:14px; }}
#num {{ font-size:38px; font-weight:600; }}
QPushButton {{ background:{field}; border:2px solid transparent; border-radius:14px; padding:10px 16px; font-weight:600; min-height:20px; }}
QPushButton:hover {{ border-color:{sub}; }} QPushButton:focus {{ border-color:{blue}; }}
QPushButton:disabled {{ color:{sub}; }}
QPushButton#main, QPushButton:checked {{ background:{blue}; color:{on}; }}
#side QPushButton {{ background:transparent; text-align:left; font-weight:500; }}
#side QPushButton:checked {{ background:{field}; color:{blue}; font-weight:600; }}
QLineEdit, QSpinBox, QComboBox {{ background:{field}; border:2px solid transparent; border-radius:12px; padding:8px 12px; min-height:22px; selection-background-color:{blue}; }}
QLineEdit:focus, QSpinBox:focus, QComboBox:focus {{ border-color:{blue}; }}
QSpinBox::up-button, QSpinBox::down-button {{ width:0; }} QComboBox::drop-down {{ border:0; width:24px; }}
QComboBox QAbstractItemView, QMenu {{ background:{card}; border:1px solid {field}; selection-background-color:{field}; selection-color:{text}; }}
QCheckBox {{ spacing:12px; min-height:28px; background:transparent; }}
QCheckBox::indicator {{ width:22px; height:22px; border-radius:7px; border:2px solid {sub}; background:{field}; }}
QCheckBox::indicator:checked {{ background:{blue}; border-color:{blue}; }}
QTableWidget {{ background:{card}; border:0; gridline-color:{field}; alternate-background-color:{card}; selection-background-color:{field}; selection-color:{text}; }}
QTableWidget::item {{ padding:6px; border-bottom:1px solid {field}; }}
QHeaderView::section {{ background:{card}; color:{sub}; border:0; padding:8px; text-align:left; font-size:14px; }}
QSlider::groove:horizontal {{ height:6px; border-radius:3px; background:{field}; }} QSlider::sub-page:horizontal {{ background:{blue}; border-radius:3px; }}
QSlider::handle:horizontal {{ width:22px; height:22px; margin:-8px 0; border-radius:11px; background:{blue}; }}
QScrollBar:vertical {{ width:10px; background:transparent; }} QScrollBar::handle:vertical {{ background:{sub}; border-radius:5px; min-height:40px; }}
QScrollBar::add-line, QScrollBar::sub-line {{ height:0; }}
""".format(**P)


def label(text="", name="", wrap=True):
    l = QLabel(text)
    l.setTextFormat(Qt.PlainText)
    l.setObjectName(name)
    l.setWordWrap(wrap)
    return l


def tint(l, key):
    l.setStyleSheet(f"color:{P.get(key, key)}")


def button(text, click, main=False, color=None):
    b = QPushButton(text)
    if main: b.setObjectName("main")
    if color: b.setStyleSheet(f"background:{color};color:#101012")
    b.clicked.connect(lambda _=False: click())
    b.setCursor(Qt.PointingHandCursor)
    return b


def row(*items):
    h = QHBoxLayout()
    h.setSpacing(10)
    for i in items: h.addWidget(i, 1) if isinstance(i, QWidget) else h.addLayout(i, 1)
    return h


def clear(layout):
    while layout.count():
        i = layout.takeAt(0)
        if i.widget(): i.widget().hide(); i.widget().deleteLater()
        elif i.layout(): clear(i.layout())


class Card(QFrame):
    def __init__(self, title=""):
        super().__init__()
        self.setObjectName("card")
        self.box = QVBoxLayout(self)
        self.box.setContentsMargins(20, 18, 20, 18)
        self.box.setSpacing(12)
        if title: self.box.addWidget(label(title, "h2"))

    def add(self, *items):
        for i in items: self.box.addWidget(i) if isinstance(i, QWidget) else self.box.addLayout(i)
        return self


class Page(QScrollArea):
    def __init__(self, title):
        super().__init__()
        self.setWidgetResizable(True)
        body = QWidget()
        body.setObjectName("body")
        self.box = QVBoxLayout(body)
        self.box.setContentsMargins(28, 22, 28, 28)
        self.box.setSpacing(14)
        if title: self.box.addWidget(label(title, "h1"))
        self.setWidget(body)
        self.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)


class VideoView(QWidget):
    """Видео с рамками и линией. В режиме настройки линию двигают мышью."""
    opened = Signal()

    def __init__(self, worker):
        super().__init__()
        self.worker, self.draft, self.drag, self.image, self.number = worker, None, None, None, -1
        self.setMinimumSize(280, 160)

    def refresh(self):
        w = self.worker
        if w.number != self.number and w.frame is not None:
            self.number, f = w.number, w.frame
            self.image = QImage(f.data, f.shape[1], f.shape[0], f.strides[0], QImage.Format_BGR888).copy()
        self.update()

    def area(self):
        s = QSize(self.image.size() if self.image else QSize(16, 9)).scaled(self.size(), Qt.KeepAspectRatio)
        return QRectF((self.width() - s.width()) / 2, (self.height() - s.height()) / 2, s.width(), s.height())

    def paintEvent(self, _):
        p, r = QPainter(self), self.area()
        p.setRenderHints(QPainter.Antialiasing | QPainter.SmoothPixmapTransform)
        path = QPainterPath()
        path.addRoundedRect(r, 18, 18)
        p.setClipPath(path)
        p.fillRect(r, Qt.black)
        w = self.worker
        if self.image: p.drawImage(r, self.image)
        at = lambda x, y: QPointF(r.x() + x * r.width(), r.y() + y * r.height())
        for kind, b in list(w.marks):
            p.setPen(QPen(QColor(COLOR[kind]), 3))
            p.drawRect(QRectF(at(b.left, b.top), at(b.right, b.bottom)))
        if w.state != LIVE:
            p.fillRect(r, QColor(0, 0, 0, 170))
            p.setPen(Qt.white)
            text = "Подключаюсь…" if w.state == CONNECTING else (w.message + ("" if w.state == DENIED else "\nПодключусь снова сам"))
            p.drawText(r.adjusted(30, 20, -30, -20), Qt.AlignCenter | Qt.TextWordWrap, text)
            return
        line, red = self.draft or w.cam.line, QColor("#FF4D3D")
        a, b = at(line.ax, line.ay), at(line.bx, line.by)
        p.setPen(QPen(red, 4)); p.drawLine(a, b)
        d = b - a
        n = QPointF(-d.y(), d.x()) / max(1.0, (d.x() ** 2 + d.y() ** 2) ** .5) * (-1 if line.flipped else 1)
        mid = (a + b) / 2
        tip, side = mid + n * 34, QPointF(-n.y(), n.x()) * 8
        p.drawLine(mid, tip); p.drawPolyline(QPolygonF([tip - n * 10 + side, tip, tip - n * 10 - side]))
        t = QRectF(0, 0, 64, 24)
        t.moveCenter(tip + n * 20)
        t.moveLeft(max(r.left(), min(t.left(), r.right() - 64))); t.moveTop(max(r.top(), min(t.top(), r.bottom() - 24)))
        p.fillRect(t, QColor(0, 0, 0, 180)); p.setPen(Qt.white); p.drawText(t, Qt.AlignCenter, "Выход")
        if self.draft:
            p.setBrush(red); p.setPen(QPen(Qt.white, 4))
            for o in (a, b): p.drawEllipse(o, 12, 12)

    def mousePressEvent(self, e):
        if not self.draft: return
        r, m = self.area(), e.position()
        far = lambda x, y: ((m.x() - r.x() - x * r.width()) ** 2 + (m.y() - r.y() - y * r.height()) ** 2) ** .5
        l = self.draft
        a, b = far(l.ax, l.ay), far(l.bx, l.by)
        self.drag = (m, l, 0 if min(a, b) > 36 else 1 if a < b else 2)

    def mouseMoveEvent(self, e):
        if self.drag:
            m, l, part = self.drag
            r, d = self.area(), e.position() - m
            self.draft = l.moved(part, d.x() / r.width(), d.y() / r.height())
            self.update()

    def mouseReleaseEvent(self, _): self.drag = None

    def mouseDoubleClickEvent(self, _):
        if not self.draft: self.opened.emit()


class FullVideo(QWidget):
    def __init__(self, worker):
        super().__init__()
        self.setWindowTitle(worker.cam.name)
        self.setStyleSheet("background:black")
        self.view = VideoView(worker)
        QVBoxLayout(self).addWidget(self.view)
        self.view.opened.connect(self.close)
        self.timer = QTimer(self, interval=50, timeout=self.view.refresh)
        self.timer.start()
        self.setAttribute(Qt.WA_DeleteOnClose)

    def keyPressEvent(self, e):
        if e.key() == Qt.Key_Escape: self.close()


class VideoPage(Page):
    def __init__(self, app):
        super().__init__("Видео")
        self.app, self.tiles = app, []
        numbers = QHBoxLayout()
        numbers.setSpacing(14)
        self.n = {}
        for key, title, color in (("in", "Вошли", "blue"), ("out", "Вышли", "text"), ("now", "Внутри", "green"), ("box", "Коробки", "text"), ("sack", "Мешки", "text")):
            v = label("0", "num"); v.color = color
            self.n[key] = v
            numbers.addWidget(Card().add(v, label(title, "sub")))
        self.box.addLayout(numbers)
        self.grid = QGridLayout()
        self.grid.setSpacing(14)
        self.box.addLayout(self.grid)
        self.box.addStretch(1)

    def rebuild(self):
        clear(self.grid)
        self.tiles = []
        if not self.app.workers:
            c = Card("Камера ещё не добавлена").add(label("Укажите IP-адрес, логин и пароль. Компьютер должен быть в одной сети с камерой.", "sub"),
                                                    button("Добавить камеру", lambda: self.app.go(4), True))
            self.grid.addWidget(c, 0, 0)
            return
        two = len(self.app.workers) > 1
        for i, w in enumerate(self.app.workers):
            view, status = VideoView(w), label("", "sub")
            view.setMinimumHeight(250 if two else 430)
            view.opened.connect(lambda w=w: self.app.full(w))
            tools = QGridLayout()
            tools.setSpacing(10)
            c = Card(w.cam.name).add(view, status, tools)
            self.grid.addWidget(c, i // 2, i % 2)
            self.tiles.append((w, view, status, tools))
            self.normal(w, view, tools)

    def normal(self, w, view, tools):
        clear(tools)
        view.draft = None
        self.put_tools(tools, button("Линия" if len(self.app.workers) > 1 else "Настроить линию", lambda: self.edit(w, view, tools), True), button("Весь экран", lambda: self.app.full(w)), button("Подключить", w.retry))

    def put_tools(self, tools, *buttons):
        wide = (2 if len(buttons) > 3 else 3) if len(self.app.workers) > 1 else 6
        for i, b in enumerate(buttons): tools.addWidget(b, i // wide, i % wide)

    def edit(self, w, view, tools):
        clear(tools)
        view.draft = w.cam.line

        def put(**k): view.draft = replace(view.draft, **k); view.update()

        def save():
            w.cam.line = view.draft
            self.app.settings.save()
            self.normal(w, view, tools)
        self.put_tools(tools, button("Горизонтально", lambda: put(ax=.05, ay=.5, bx=.95, by=.5)), button("Вертикально", lambda: put(ax=.5, ay=.05, bx=.5, by=.95)),
                  button("Поменять выход", lambda: put(flipped=not view.draft.flipped)), button("Отмена", lambda: self.normal(w, view, tools)), button("Сохранить", save, True))

    def numbers(self):
        db = self.app.db
        i, o = db.today(PERSON, False), db.today(PERSON, True)
        for k, v in dict(zip(("in", "out", "now", "box", "sack"), (i, o, max(0, i - o), db.today(BOX, True), db.today(SACK, True)))).items():
            self.n[k].setText(str(v)); tint(self.n[k], self.n[k].color)

    def tick(self):
        for w, view, status, _ in self.tiles:
            view.refresh()
            people = sum(k == PERSON for k, _ in w.marks)
            status.setText((w.warning + ". " if w.warning else "") + f"Вижу людей: {people}. Кадров в секунду: {w.fps}, обрывов: {w.drops}")


class Chart(QWidget):
    def __init__(self):
        super().__init__()
        self.data, self.color, self.setup = [], COLOR[PERSON], None
        self.setMinimumHeight(250)

    def show_data(self, data, color): self.data, self.color = data, color; self.update()

    def paintEvent(self, _):
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing)
        n, top = len(self.data), max([v for _, v in self.data], default=0)
        if not top:
            p.setPen(QColor(P["sub"])); p.drawText(self.rect(), Qt.AlignCenter, "За этот период записей нет")
            return
        w, h = self.width() / n, self.height() - 52
        f = QFont(self.font()); f.setPixelSize(12); p.setFont(f)
        step = max(1, round(46 / w + .49))
        for i, (t, v) in enumerate(self.data):
            x, bar = i * w, h * v / top
            if v:
                p.setPen(Qt.NoPen); p.setBrush(QColor(self.color)); p.drawRoundedRect(QRectF(x + w / 2 - min(w * .7, 90) / 2, 24 + h - bar, min(w * .7, 90), bar), 4, 4)
                p.setPen(QColor(P["text"])); p.drawText(QRectF(x - 10, 4 + h - bar, w + 20, 18), Qt.AlignCenter, str(v))
            if i % step == 0: p.setPen(QColor(P["sub"])); p.drawText(QRectF(x - 20, h + 28, w + 40, 20), Qt.AlignCenter, t)


def table(*heads):
    t = QTableWidget(0, len(heads))
    t.setHorizontalHeaderLabels(heads)
    t.verticalHeader().hide()
    t.setShowGrid(False)
    t.setEditTriggers(QTableWidget.NoEditTriggers)
    t.setSelectionBehavior(QTableWidget.SelectRows)
    t.setSelectionMode(QTableWidget.SingleSelection)
    t.horizontalHeader().setSectionResizeMode(QHeaderView.Stretch)
    t.horizontalHeader().setDefaultAlignment(Qt.AlignLeft | Qt.AlignVCenter)
    t.verticalHeader().setDefaultSectionSize(42)
    t.setMinimumHeight(330)
    return t


def fill(t, rows):
    t.setRowCount(len(rows))
    for r, vals in enumerate(rows):
        for c, v in enumerate(vals): t.setItem(r, c, QTableWidgetItem(str(v)))


def chooser(names, on_pick):
    h, g = QHBoxLayout(), QButtonGroup()
    h.setSpacing(8)
    for i, n in enumerate(names):
        b = QPushButton(n); b.setCheckable(True); b.setChecked(i == 0); g.addButton(b, i); h.addWidget(b)
    h.addStretch(1)
    g.idClicked.connect(on_pick)
    h.group = g
    return h


class CargoPage(Page):
    def __init__(self, app):
        super().__init__("Груз")
        self.app, self.day, self.kind, self.rows, self.n, self.back = app, date.today(), None, [], {}, {}
        cards = QHBoxLayout(); cards.setSpacing(14)
        for k in (BOX, SACK):
            self.n[k], self.back[k] = label("0", "num"), label("", "sub")
            self.n[k].setStyleSheet(f"color:{COLOR[k]}")
            cards.addWidget(Card(MANY[k]).add(self.n[k], self.back[k], row(button("Возврат −1", lambda k=k: app.manual(k, False)), button("Вывоз +1", lambda k=k: app.manual(k, True), color=COLOR[k]))))
        self.box.addLayout(cards)
        self.active = label()
        self.pick = QComboBox()
        self.pick.activated.connect(lambda i: self.select(self.pick.itemData(i)))
        self.box.addWidget(Card("Накладная").add(self.pick, self.active, row(button("Новая накладная", self.new, True), button("Загрузить из Excel", self.load), button("Закрыть накладную", self.close_active))))
        self.search = QLineEdit(placeholderText="Поиск: накладная, камера или время")
        self.search.textChanged.connect(lambda _: self.journal())
        self.when = label("", "h2", False)
        days = QHBoxLayout(); days.setSpacing(10)
        for w in (button("‹", lambda: self.shift(-1)), self.when, button("›", lambda: self.shift(1)), self.search): days.addWidget(w, 1 if w is self.search else 0)
        self.filter = chooser(["Всё", "Коробки", "Мешки", "Люди"], self.set_kind)
        self.table = table("Время", "Что", "Куда", "Штук", "Источник", "Накладная", "Правка")
        self.table.cellDoubleClicked.connect(lambda r, _: self.edit(self.rows[r]))
        self.box.addWidget(Card("Журнал").add(days, self.filter, self.table, label("Чтобы посмотреть фото или исправить запись, нажмите на неё дважды.", "sub")))
        self.box.addStretch(1)

    def set_kind(self, i): self.kind = (None, BOX, SACK, PERSON)[i]; self.journal()

    def shift(self, n): self.day = min(date.today(), self.day + timedelta(n)); self.journal()

    def select(self, id_): self.app.settings.options.invoice = id_ or 0; self.app.settings.save(); self.refresh()

    def refresh(self):
        db = self.app.db
        for k in (BOX, SACK): self.n[k].setText(str(db.today(k, True))); self.back[k].setText(f"Сегодня вернули: {db.today(k, False)}")
        a = db.invoice(self.app.settings.options.invoice)
        self.pick.clear(); self.pick.addItem("Без накладной", 0)
        for i in db.invoices():
            if not i["closed"]: self.pick.addItem(f"{i['title']}, коробок {i['boxes']}, мешков {i['sacks']}", i["id"])
        self.pick.setCurrentIndex(max(0, self.pick.findData(a["id"] if a else 0)))
        text, extra = [], False
        if a:
            for k, plan in ((BOX, a["boxes"]), (SACK, a["sacks"])):
                n = db.shipped(a["id"], k)
                if plan or n: text.append(f"{MANY[k]}: {n} из {plan}" + (f", лишних {n - plan}" if n > plan else ""))
                extra |= n > plan
        self.active.setText("\n".join(text) or "Груз считается без сверки."); tint(self.active, "red" if extra else "text")
        self.journal()

    def journal(self):
        self.when.setText(f"{self.day:%d.%m.%Y}")
        self.rows = self.app.db.events(self.day, self.day, self.kind, self.search.text())
        fill(self.table, [[f"{datetime.fromtimestamp(e['time']):%H:%M:%S}", ONE[e["kind"]], "Наружу" if e["out"] else "Внутрь", e["qty"],
                           (e["camera"] or "Камера") if e["auto"] else "Вручную", e["title"], "Исправлено" if e["edited"] else ""] for e in self.rows])

    def new(self):
        d, f = QDialog(self), QFormLayout()
        d.setWindowTitle("Новая накладная")
        t, b, s = QLineEdit(), QSpinBox(maximum=999999), QSpinBox(maximum=999999)
        for n, w in (("Номер или товар", t), ("Коробок", b), ("Мешков", s)): f.addRow(n, w)
        v = QVBoxLayout(d); v.addLayout(f)
        v.addLayout(row(button("Отмена", d.reject), button("Создать", lambda: d.accept() if t.text().strip() else t.setFocus(), True)))
        if d.exec(): self.select(self.app.db.add_invoice(t.text().strip(), b.value(), s.value()))

    def load(self):
        path, _ = QFileDialog.getOpenFileName(self, "Накладные из Excel", "", "Excel (*.xlsx)")
        if not path: return
        try: got = report.read_invoices(path)
        except Exception: return QMessageBox.warning(self, "Счётчик Pro", "Не удалось прочитать файл. Нужен Excel в формате .xlsx.")
        if not got: return QMessageBox.information(self, "Счётчик Pro", "Накладных не нашла. В файле нужны столбцы: товар, коробки, мешки.")
        for i in got: self.app.db.add_invoice(*i)
        self.refresh()
        QMessageBox.information(self, "Счётчик Pro", f"Загружено накладных: {len(got)}. Выберите нужную в списке.")

    def close_active(self):
        o = self.app.settings.options
        if o.invoice: self.app.db.close_invoice(o.invoice); self.select(0)

    def edit(self, e):
        d = QDialog(self); d.setWindowTitle("Исправить запись")
        v = QVBoxLayout(d)
        photo = self.app.folder / "photos" / Path(e["photo"]).name if e["photo"] else None
        if photo and photo.exists():
            pic = QLabel(); pic.setPixmap(QPixmap(str(photo)).scaled(560, 420, Qt.KeepAspectRatio, Qt.SmoothTransformation)); v.addWidget(pic)
        q = QSpinBox(maximum=99999, value=e["qty"]); to = QComboBox(); to.addItems(["Внутрь", "Наружу"]); to.setCurrentIndex(e["out"])
        f = QFormLayout(); f.addRow("Штук", q); f.addRow("Куда", to); v.addLayout(f)
        v.addWidget(label("Для стопки укажите, сколько в ней штук. Если камера ошиблась, поставьте 0.", "sub"))
        v.addLayout(row(button("Отмена", d.reject), button("Сохранить", d.accept, True)))
        if d.exec(): self.app.db.correct(e["id"], q.value(), to.currentIndex()); self.app.changed()


class ReportPage(Page):
    def __init__(self, app):
        super().__init__("Отчёты")
        self.app, self.period, self.kind = app, 0, PERSON
        self.box.addLayout(chooser(["Сегодня", "7 дней", "30 дней"], self.set_period))
        self.box.addLayout(chooser([MANY[k] for k in KINDS], self.set_kind))
        self.n, self.text, self.chart = label("0", "num"), label(), Chart()
        self.box.addWidget(Card().add(self.n, self.text, self.chart))
        self.checks = QSpinBox(maximum=999999); self.checks.valueChanged.connect(self.set_checks)
        self.buy = label("", "sub")
        f = QFormLayout(); f.addRow("Чеков сегодня", self.checks)
        self.box.addWidget(Card("Сколько людей купили").add(f, self.buy))
        self.goods = table("Накладная", "Коробки", "Мешки"); self.goods.setMinimumHeight(200)
        self.box.addWidget(Card("По товарам").add(self.goods))
        self.box.addWidget(Card("Сохранить или отправить").add(row(button("Excel", lambda: self.save("xlsx"), True), button("PDF", lambda: self.save("pdf")), button("Итог дня в WhatsApp", lambda: app.whatsapp(day_text(app.db))))))
        self.box.addStretch(1)

    def set_period(self, i): self.period = i; self.refresh()
    def set_kind(self, i): self.kind = KINDS[i]; self.refresh()
    def set_checks(self, n): self.app.db.set_checks(date.today(), n); self.buyers()

    @property
    def span(self): return date.today() - timedelta((0, 6, 29)[self.period]), date.today()

    def refresh(self):
        db, k, (a, b) = self.app.db, self.kind, self.span
        main = k != PERSON  # У людей главное число вошедшие, у груза вывезенное.
        total, other = db.total(a, b, k, main), db.total(a, b, k, not main)
        self.n.setText(str(total)); self.n.setStyleSheet(f"color:{COLOR[k]}")
        text = ("вошли, вышли " if k == PERSON else "вывезли, вернули ") + str(other)
        n = (b - a).days + 1
        before = db.total(a - timedelta(n), b - timedelta(n), k, main)
        text += f"\n{'Вчера за весь день' if n == 1 else f'Прошлые {n} дней'}: {before}"
        self.text.setText(text)
        if n == 1:
            h = db.by_hour(b, k, main); used = [i for i, v in enumerate(h) if v]
            data = [(f"{i:02}:00", h[i]) for i in range(min(used), max(used) + 1)] if used else []
        else: data = [(f"{d:%d.%m}", v) for d, v in db.by_day(a, b, k, main)]
        self.chart.show_data(data, COLOR[k])
        self.checks.blockSignals(True); self.checks.setValue(db.checks(b)); self.checks.blockSignals(False)
        self.buyers()
        fill(self.goods, db.by_title(a, b))

    def buyers(self):
        came, n = self.app.db.today(PERSON, False), self.checks.value()
        self.buy.setText(f"Купили {n * 100 // came}% вошедших" if came and n else "Введите число чеков, и программа сравнит его с вошедшими.")

    def save(self, kind):
        a, b = self.span
        path, _ = QFileDialog.getSaveFileName(self, "Сохранить отчёт", str(Path.home() / f"schetchik_{a}_{b}.{kind}"), f"*.{kind}")
        if not path: return
        try: (report.excel if kind == "xlsx" else report.pdf)(self.app.db, a, b, path)
        except OSError: return QMessageBox.warning(self, "Счётчик Pro", "Не удалось сохранить. Возможно, этот файл открыт в другой программе.")
        QDesktopServices.openUrl(QUrl.fromLocalFile(path))


class MarkView(QWidget):
    """Фото, на котором груз обводят мышью."""
    def __init__(self):
        super().__init__()
        self.pix, self.marks, self.start, self.now, self.kind = None, [], None, None, BOX
        self.setMinimumHeight(430); self.setCursor(Qt.CrossCursor)

    def area(self):
        s = (self.pix.size() if self.pix else QSize(16, 9)).scaled(self.size(), Qt.KeepAspectRatio)
        return QRectF((self.width() - s.width()) / 2, 0, s.width(), s.height())

    def point(self, m):
        r = self.area()
        return max(0, min(1, (m.x() - r.x()) / r.width())), max(0, min(1, (m.y() - r.y()) / r.height()))

    def current(self):
        (a, b), (c, d) = self.start, self.now
        return Box(min(a, c), min(b, d), max(a, c), max(b, d))

    def paintEvent(self, _):
        if not self.pix: return
        p, r = QPainter(self), self.area()
        p.setRenderHint(QPainter.SmoothPixmapTransform)
        p.drawPixmap(r.toRect(), self.pix)
        for k, b in self.marks + ([(self.kind, self.current())] if self.start else []):
            p.setPen(QPen(QColor(COLOR[k]), 3))
            p.drawRect(QRectF(r.x() + b.left * r.width(), r.y() + b.top * r.height(), (b.right - b.left) * r.width(), (b.bottom - b.top) * r.height()))

    def mousePressEvent(self, e):
        if self.pix: self.start = self.now = self.point(e.position())

    def mouseMoveEvent(self, e):
        if self.start: self.now = self.point(e.position()); self.update()

    def mouseReleaseEvent(self, _):
        if self.start:
            b = self.current(); self.start = None
            if b.right - b.left > .015 and b.bottom - b.top > .015: self.marks.append((self.kind, b))
            self.update()


class TrainPage(Page):
    def __init__(self, app):
        super().__init__("Обучение")
        self.app, self.photo = app, None
        self.count = label("", "h2")
        self.status = label("", "sub")
        self.auto = QCheckBox("Собирать фото самому, когда у двери есть движение. На фото могут быть люди")
        self.auto.setChecked(app.settings.options.collect); self.auto.toggled.connect(self.set_auto)
        self.box.addWidget(Card().add(self.count, label("Начните с 30 фото, для хорошей точности нужно около 200: разные коробки и мешки, днём и вечером, в руках и на тележке.", "sub"), self.auto,
                                      row(button("Снять фото с камеры", self.shoot, True), button("Добавить фото из папки", self.bring), button("Сохранить архив", self.pack)), self.status))
        self.view = MarkView()
        self.work = Card("Обведите груз мышью").add(chooser(["Коробка", "Мешок"], self.set_kind), self.view, label("Рамка должна плотно охватывать груз. Каждую коробку обводите отдельно.", "sub"),
                                                    row(button("Стереть рамку", self.undo), button("Удалить фото", self.drop), button("Готово, дальше", self.done, True)))
        self.box.addWidget(self.work)
        self.model = label()
        self.box.addWidget(Card("Модель груза").add(self.model, label("После обучения загрузите сюда файл .tflite. Он подходит и для ПК, и для Android.", "sub"), row(button("Загрузить модель", self.load), button("Отключить модель", self.unload))))
        self.box.addStretch(1)

    @property
    def folder(self): return self.app.folder / "frames"

    def set_kind(self, i): self.view.kind = (BOX, SACK)[i]
    def set_auto(self, on): self.app.settings.options.collect = on; self.app.settings.save(); self.app.restart()
    def undo(self): self.view.marks = self.view.marks[:-1]; self.view.update()

    def refresh(self):
        photos = sorted(self.folder.glob("*.jpg"))
        ready = sum(p.with_suffix(".txt").exists() for p in photos)
        self.count.setText(f"Готово фото: {ready}, осталось разметить: {len(photos) - ready}")
        m = self.app.settings.options.model
        self.model.setText(f"Загружена: {m}" if m else "Не загружена. Пока отмечайте груз кнопками на вкладке «Груз».")
        if self.photo is None or not self.photo.exists() or self.photo.with_suffix(".txt").exists():
            self.photo = next((p for p in photos if not p.with_suffix(".txt").exists()), None)
            self.view.pix, self.view.marks = QPixmap(str(self.photo)) if self.photo else None, []
        self.work.setVisible(self.photo is not None)
        self.view.update()

    def shoot(self):
        w = next((w for w in self.app.workers if w.state == LIVE), None)
        if not w: return self.status.setText("Нет видео с камеры")
        if len(self.app.workers) > 1:
            names = [w.cam.name for w in self.app.workers if w.state == LIVE]
            name, ok = QInputDialog.getItem(self, "Снять фото", "Камера", names, 0, False)
            if not ok: return
            w = next(w for w in self.app.workers if w.cam.name == name)
        save_jpeg(self.folder / f"{time.time_ns() // 1_000_000}.jpg", w.frame); self.status.setText(""); self.refresh()

    def bring(self):
        paths, _ = QFileDialog.getOpenFileNames(self, "Фото груза", "", "Фото (*.jpg *.jpeg *.png)")
        for i, p in enumerate(paths):
            img = QImage(p)
            if not img.isNull(): img.scaled(1280, 1280, Qt.KeepAspectRatio, Qt.SmoothTransformation).save(str(self.folder / f"{time.time_ns() // 1_000_000 + i}.jpg"), "JPG", 90)
        self.refresh()

    def drop(self):
        if self.photo: self.photo.unlink(missing_ok=True); self.photo = None; self.refresh()

    def done(self):
        if self.photo:
            self.photo.with_suffix(".txt").write_text("\n".join(f"{k} {b.left:.4f} {b.top:.4f} {b.right:.4f} {b.bottom:.4f}" for k, b in self.view.marks), "utf-8"); self.refresh()

    def pack(self):
        import zipfile
        files = [f for t in self.folder.glob("*.txt") for f in (t, t.with_suffix(".jpg")) if f.exists()]
        if not files: return self.status.setText("Сначала разметьте фото")
        path, _ = QFileDialog.getSaveFileName(self, "Сохранить архив", str(Path.home() / "kadry.zip"), "*.zip")
        if path:
            with zipfile.ZipFile(path, "w") as z:
                for f in files: z.write(f, f.name)
            self.status.setText("Архив сохранён. Отправьте его в чат, где делали программу. Не выкладывайте в открытый доступ: на фото могут быть люди.")

    def load(self):
        path, _ = QFileDialog.getOpenFileName(self, "Модель груза", "", "Модель (*.tflite)")
        if not path: return
        from .vision import Detector
        try: Detector(path, .5).close()
        except Exception: return QMessageBox.warning(self, "Счётчик Pro", "Эта модель не подошла. Нужен TFLite с метаданными.")
        self.app.settings.options.model = ""; self.app.restart(wait=True)
        (self.app.folder / "cargo.tflite").write_bytes(Path(path).read_bytes())
        self.app.settings.options.model = Path(path).name; self.app.settings.save(); self.app.restart(); self.refresh()

    def unload(self): self.app.settings.options.model = ""; self.app.settings.save(); self.app.restart(); self.refresh()


class SettingsPage(Page):
    def __init__(self, app):
        super().__init__("Настройки")
        self.app = app
        o = app.settings.options
        self.cams = Card("Камеры"); self.cam_list = QVBoxLayout(); self.cam_list.setSpacing(8)
        self.cams.add(self.cam_list, row(button("Добавить камеру", lambda: self.camera(None), True), button("Проверить на записанном видео", self.test_file)))
        self.box.addWidget(self.cams)
        theme = chooser(["Как в системе", "Белая", "Чёрная"], lambda i: (self.put("theme", ("auto", "light", "dark")[i]), app.paint()))
        theme.group.button(("auto", "light", "dark").index(o.theme) if o.theme in ("auto", "light", "dark") else 0).setChecked(True)
        self.box.addWidget(Card("Оформление").add(theme))
        hours = QFormLayout(); a, b = QSpinBox(maximum=23, value=o.work_from), QSpinBox(maximum=23, value=o.work_to)
        a.valueChanged.connect(lambda v: self.put("work_from", v)); b.valueChanged.connect(lambda v: self.put("work_to", v))
        hours.addRow("Открытие, час", a); hours.addRow("Закрытие, час", b)
        self.box.addWidget(Card("Тревоги").add(self.check("alarm_excess", "Вывезли больше накладной"), self.check("alarm_camera", "Камера недоступна дольше 30 секунд"), self.check("alarm_hours", "Движение в нерабочее время"), hours,
                                              self.check("sound", "Звук при тревоге"), self.check("clips", "Сохранять видео тревоги: 10 секунд до и 5 после. На видео могут быть люди"),
                                              row(button("Проверить тревогу", lambda: app.alarm("Проверка", "Тревоги работают")), button("Открыть папку с видео", lambda: app.open(app.folder / "clips")))))
        self.phone, self.phone_note = QLineEdit(o.whatsapp, placeholderText="Номер с кодом страны, например 992…"), label("Программа откроет чат с готовым текстом, останется нажать «Отправить».", "sub")
        self.phone.textChanged.connect(self.set_phone)
        self.box.addWidget(Card("WhatsApp").add(self.phone, self.phone_note, button("Проверить", lambda: app.whatsapp("Проверка: Счётчик Pro подключён"))))
        w = self.check("web", "Показывать счёт на телефоне в той же сети"); w.toggled.connect(lambda _: (app.serve(), self.web_text()))
        self.link = label("", ""); self.link.setTextInteractionFlags(Qt.TextSelectableByMouse)
        self.box.addWidget(Card("Просмотр на телефоне").add(w, self.link))
        self.box.addWidget(Card("Данные").add(self.check("daily_report", "Сохранять отчёт Excel за каждый день"),
                                             row(button("Папка с отчётами", lambda: app.open(app.folder / "reports")), button("Создать копию", self.backup), button("Восстановить из копии", self.restore))))
        start = QCheckBox("Запускать вместе с Windows"); start.setChecked(app.autostart()); start.setEnabled(sys.platform == "win32"); start.toggled.connect(app.set_autostart)
        self.box.addWidget(Card("Запуск и защита").add(start, label("Когда окно закрыто, подсчёт продолжается. Программа остаётся в значках у часов.", "sub"), row(button("Задать PIN-код для настроек", self.pin), button("Убрать PIN-код", lambda: app.settings.set_pin("")))))
        self.box.addWidget(Card("О программе").add(label(f"Счётчик Pro для ПК {VERSION}", "h2"), label("Автор: REPRO5656"), label("Считает людей, коробки и мешки. Лица не распознаёт. MediaPipe и EfficientDet-Lite0: Apache 2.0, Qt: LGPL 3, OpenCV: Apache 2.0.", "sub")))
        self.box.addStretch(1)
        self.web_text()

    def put(self, name, v): setattr(self.app.settings.options, name, v); self.app.settings.save()

    def check(self, name, text):
        c = QCheckBox(text); c.setChecked(getattr(self.app.settings.options, name)); c.toggled.connect(lambda v: self.put(name, v))
        return c

    def set_phone(self, t):
        d = "".join(ch for ch in t if ch.isdigit())
        self.put("whatsapp", d if 10 <= len(d) <= 15 else "")

    def web_text(self):
        o = self.app.settings.options
        self.link.setText((f"Откройте на телефоне: http://{web.address()}:{web.PORT}/?k={o.web_key}\nЕсли Windows спросит о доступе к сети, разрешите для частных сетей. Не показывайте ссылку посторонним." if self.app.server else self.app.web_problem) if o.web else "Телефон увидит только цифры, видео и настройки ему недоступны.")

    def refresh(self):
        clear(self.cam_list)
        if not self.app.settings.cameras: self.cam_list.addWidget(label("Камер пока нет", "sub"))
        for c in self.app.settings.cameras:
            self.cam_list.addLayout(row(label(f"{c.name}: {Path(c.file).name if c.file else c.host}"), button("Изменить", lambda c=c: self.camera(c)), button("Удалить", lambda c=c: self.remove(c))))

    def remove(self, c):
        if QMessageBox.question(self, "Счётчик Pro", f"Удалить «{c.name}»? Журнал сохранится.") == QMessageBox.Yes: self.app.settings.cameras.remove(c); self.apply()

    def apply(self): self.app.settings.save(); self.app.restart(); self.refresh()

    def full(self):
        if len(self.app.settings.cameras) < 4: return False
        QMessageBox.information(self, "Счётчик Pro", "Можно добавить не больше 4 камер."); return True

    def test_file(self):
        if self.full(): return
        path, _ = QFileDialog.getOpenFileName(self, "Записанное видео", "", "Видео (*.mp4 *.avi *.mkv *.mov)")
        if path:
            QMessageBox.information(self, "Счётчик Pro", "Видео будет повторяться по кругу. Счёт с него попадёт в журнал, поэтому после проверки удалите эту камеру.")
            self.app.settings.cameras.append(Camera(name="Проверка", file=path)); self.apply(); self.app.go(0)

    def camera(self, old):
        if old is None and self.full(): return
        c = replace(old) if old else Camera(name=f"Камера {len(self.app.settings.cameras) + 1}")
        d = QDialog(self); d.setWindowTitle("Камера"); d.setMinimumWidth(520)
        v, f, note = QVBoxLayout(d), QFormLayout(), label()
        f.setVerticalSpacing(10); tint(note, "red")
        name, host, user, pw, path = QLineEdit(c.name), QLineEdit(c.host, placeholderText="192.168.1.64"), QLineEdit(c.user), QLineEdit(c.password), QLineEdit(c.path, placeholderText="Только если камера не Hikvision")
        pw.setEchoMode(QLineEdit.Password)
        port, ch = QSpinBox(minimum=1, maximum=65535, value=c.port), QSpinBox(minimum=1, maximum=64, value=c.channel)
        light, people = QCheckBox("Облегчённое видео, меньше нагрузка"), QCheckBox("Считать людей"); light.setChecked(c.light); people.setChecked(c.people)
        view = QComboBox(); view.addItems(["Под углом, узнаёт человека по фигуре", "Строго вниз, считает всё, что движется"]); view.setCurrentIndex(c.overhead)
        sens = QSlider(Qt.Horizontal, minimum=0, maximum=100, value=round(c.sensitivity * 100))
        for n, w in (("Название", name), ("IP-адрес", host), ("Логин", user), ("Пароль", pw), ("Порт", port), ("Канал", ch), ("Свой путь", path), ("", light), ("", people), ("Как смотрит камера", view), ("Чувствительность", sens)): f.addRow(n, w)
        v.addLayout(f); v.addWidget(note)

        def ok():
            c.name, c.host, c.user, c.password, c.path = name.text().strip() or "Камера", host.text().strip(), user.text().strip(), pw.text(), path.text().strip()
            c.port, c.channel, c.light, c.people, c.overhead, c.sensitivity = port.value(), ch.value(), light.isChecked(), people.isChecked(), bool(view.currentIndex()), sens.value() / 100
            bad = c.problem()
            note.setText(bad or "")
            if not bad: d.accept()
        v.addLayout(row(button("Отмена", d.reject), button("Сохранить", ok, True)))
        if d.exec():
            cams = self.app.settings.cameras
            if old: cams[cams.index(old)] = c
            else: cams.append(c)
            self.apply(); self.app.go(0)

    def pin(self):
        p, ok = QInputDialog.getText(self, "PIN-код", "Новый PIN-код, от 4 цифр", QLineEdit.Password)
        if ok:
            if p.isdigit() and len(p) >= 4: self.app.settings.set_pin(p)
            else: QMessageBox.information(self, "PIN-код", "Нужно не меньше 4 цифр.")

    def backup(self):
        path, _ = QFileDialog.getSaveFileName(self, "Резервная копия", str(Path.home() / f"schetchik_kopiya_{date.today()}.zip"), "*.zip")
        if path:
            try: self.app.db.backup(path); QMessageBox.information(self, "Счётчик Pro", "Копия сохранена: журнал, накладные и фото. Настройки камер и пароли в неё не входят.")
            except OSError: QMessageBox.warning(self, "Счётчик Pro", "Не удалось сохранить копию.")

    def restore(self):
        path, _ = QFileDialog.getOpenFileName(self, "Резервная копия", "", "*.zip")
        if path and QMessageBox.question(self, "Счётчик Pro", "Журнал и накладные будут заменены данными из копии. Продолжить?") == QMessageBox.Yes:
            try:
                self.app.db.backup(self.app.folder / "do_vosstanovleniya.zip")
                self.app.db.restore(path)
            except Exception: return QMessageBox.warning(self, "Счётчик Pro", "Файл копии не подошёл. Данные не изменены.")
            self.app.changed(); QMessageBox.information(self, "Счётчик Pro", "Данные восстановлены.")


class MainWindow(QMainWindow):
    crossed = Signal(object, str, bool, object)

    def __init__(self, folder=None):
        super().__init__()
        self.folder = folder or data_dir()
        self.settings, self.db = Settings(self.folder), Db(self.folder)
        self.workers, self.told, self.last_hours, self.server, self.web_problem, self.quitting, self.videos = [], set(), 0, None, "", False, []
        self.setWindowTitle("Счётчик Pro"); self.setWindowIcon(icon()); self.resize(1280, 820); self.setMinimumSize(980, 640)
        self.crossed.connect(lambda w, k, out, f: self.record(k, out, 1, True, f, w))
        root = QWidget(); root.setObjectName("page"); h = QHBoxLayout(root); h.setContentsMargins(0, 0, 0, 0); h.setSpacing(0)
        side = QWidget(); side.setObjectName("side"); side.setFixedWidth(210); side.setAttribute(Qt.WA_StyledBackground)
        v = QVBoxLayout(side); v.setContentsMargins(14, 24, 14, 20); v.setSpacing(6); v.addWidget(label("Счётчик Pro", "h2")); v.addSpacing(14)
        self.nav, self.stack = QButtonGroup(self), QStackedWidget()
        for i, n in enumerate(("Видео", "Груз", "Отчёты", "Обучение", "Настройки")):
            b = QPushButton(n); b.setCheckable(True); b.setCursor(Qt.PointingHandCursor); self.nav.addButton(b, i); v.addWidget(b)
        v.addStretch(1); v.addWidget(label("Автор: REPRO5656", "sub"))
        self.serve()
        self.pages = [VideoPage(self), CargoPage(self), ReportPage(self), TrainPage(self), SettingsPage(self)]
        for p in self.pages: self.stack.addWidget(p)
        self.nav.idClicked.connect(self.go)
        h.addWidget(side); h.addWidget(self.stack, 1); self.setCentralWidget(root)
        self.tray = QSystemTrayIcon(icon(), self); m = QMenu(self)
        m.addAction("Открыть", self.front); m.addAction("Выйти", self.leave); self.tray.setContextMenu(m)
        self.tray.activated.connect(lambda r: self.front() if r != QSystemTrayIcon.Context else None); self.tray.messageClicked.connect(self.front); self.tray.show()
        self.fast = QTimer(self, interval=60, timeout=self.tick); self.fast.start()
        self.slow = QTimer(self, interval=1000, timeout=self.every_second); self.slow.start()
        QGuiApplication.styleHints().colorSchemeChanged.connect(lambda _: self.paint())
        self.paint(); self.restart(); self.go(0)

    # --- окно
    def paint(self):
        t = self.settings.options.theme
        dark = t == "dark" or t == "auto" and QGuiApplication.styleHints().colorScheme() == Qt.ColorScheme.Dark
        P.update(DARK if dark else LIGHT); QApplication.instance().setStyleSheet(style()); self.changed()

    def go(self, i):
        if i == 4 and self.settings.options.pin and self.stack.currentIndex() != 4:
            p, ok = QInputDialog.getText(self, "Настройки", "Введите PIN-код", QLineEdit.Password)
            if not ok or not self.settings.check_pin(p): i = self.stack.currentIndex()
        self.nav.button(i).setChecked(True); self.stack.setCurrentIndex(i)
        p = self.pages[i]
        if hasattr(p, "refresh"): p.refresh()

    def front(self): self.showNormal(); self.raise_(); self.activateWindow()

    def full(self, w): v = FullVideo(w); v.showFullScreen(); self.videos = [v]

    def leave(self):
        self.quitting = True
        for w in self.workers: w.stop()
        for w in self.workers: w.stop(wait=True)
        if self.server: self.server.close()
        self.tray.hide(); QApplication.instance().quit()

    def closeEvent(self, e):
        if self.quitting or not self.tray.isVisible(): self.leave(); return e.accept()
        e.ignore(); self.hide()
        self.tray.showMessage("Счётчик Pro работает", "Подсчёт продолжается. Чтобы выйти, нажмите на значок правой кнопкой.", icon(), 4000)

    def open(self, path): QDesktopServices.openUrl(QUrl.fromLocalFile(str(path)))

    def changed(self):
        self.pages[0].numbers()
        p = self.stack.currentWidget()
        if self.stack.currentIndex() in (1, 2): p.refresh()

    # --- камеры
    def restart(self, wait=False):
        for w in self.workers: w.stop()
        if wait:
            for w in self.workers: w.stop(wait=True)
        o = self.settings.options
        model = self.folder / "cargo.tflite" if o.model and (self.folder / "cargo.tflite").exists() else None
        self.workers = [CameraWorker(c, model, o.collect, self.folder / "frames", self.crossed.emit) for c in self.settings.cameras if not c.problem()]
        self.told = set(); self.pages[0].rebuild()

    def tick(self):
        if self.isVisible() and self.stack.currentIndex() == 0: self.pages[0].tick()

    def every_second(self):
        now = time.monotonic()
        for w in self.workers:
            if not w.lost_since: self.told.discard(w)
            elif now - w.lost_since > 30 and w not in self.told and self.settings.options.alarm_camera:
                self.told.add(w); self.alarm("Камера недоступна", f"{w.cam.name}: {w.message or 'нет видео'}")
        o, today = self.settings.options, date.today()
        if o.last_report != today.isoformat():
            first, o.last_report = not o.last_report, today.isoformat(); self.settings.save()
            y = today - timedelta(1)
            if o.daily_report and not first:
                try: report.excel(self.db, y, y, self.folder / "reports" / f"schetchik_{y}.xlsx")
                except OSError: pass
            self.pages[1].day = today; self.changed()

    # --- события
    def manual(self, kind, out):
        w = next((w for w in self.workers if w.state == LIVE), None)
        self.record(kind, out, 1, False, w.frame if w else None, w)

    def record(self, kind, out, qty, auto, frame, worker):
        if worker is not None and auto and worker not in self.workers: return
        o, photo = self.settings.options, ""
        if frame is not None and kind != PERSON:  # Людей не фотографируем.
            photo = f"{time.time_ns() // 1_000_000}-{kind}.jpg"
            try: save_jpeg(self.folder / "photos" / photo, frame)
            except OSError: photo = ""
        inv = self.db.invoice(o.invoice) if kind != PERSON else None
        name = worker.cam.name if worker else ""
        self.db.add(kind, out, qty, auto, photo, inv["id"] if inv else 0, name)
        if o.alarm_excess and out and inv:
            plan, n = inv["boxes"] if kind == BOX else inv["sacks"], self.db.shipped(inv["id"], kind)
            if n > plan: self.alarm(f"Лишний груз: {n - plan}", f"{MANY[kind]}: вывезли {n}, в накладной «{inv['title']}» {plan}", worker)
        if o.alarm_hours and not is_work_hour(datetime.now().hour, o.work_from, o.work_to) and time.monotonic() - self.last_hours > 300:
            self.last_hours = time.monotonic(); self.alarm("Движение в нерабочее время", f"{name}: {ONE[kind].lower()} {'наружу' if out else 'внутрь'}", worker)
        self.changed()

    def alarm(self, title, text, worker=None):
        o = self.settings.options
        self.tray.showMessage(title, text, QSystemTrayIcon.Warning, 10000)
        if o.sound:
            if sys.platform == "win32":
                import winsound
                winsound.PlaySound("SystemHand", winsound.SND_ALIAS | winsound.SND_ASYNC)
            else: QApplication.beep()
        if o.clips and worker:
            path, start = self.folder / "clips" / f"{datetime.now():%Y-%m-%d_%H-%M-%S}.mp4", time.monotonic() - 10

            def later():
                import threading
                frames = [f for f in list(worker.recent) if f[0] >= start - 5]
                threading.Thread(target=save_clip, args=(path, before + [f for f in frames if not before or f[0] > before[-1][0]]), daemon=True).start()
            before = list(worker.recent)
            QTimer.singleShot(5000, later)
        if o.whatsapp:
            b = QMessageBox(self if self.isVisible() else None); b.setIcon(QMessageBox.Warning); b.setWindowTitle(title); b.setText(f"{title}\n{text}")
            send = b.addButton("Отправить в WhatsApp", QMessageBox.AcceptRole); b.addButton("Закрыть", QMessageBox.RejectRole)
            b.setModal(False); b.setAttribute(Qt.WA_DeleteOnClose); send.clicked.connect(lambda: self.whatsapp(f"{title}\n{text}"))
            old = getattr(self, "alert", None)
            try:
                if old: old.close()
            except RuntimeError: pass
            self.alert = b; b.show()

    def whatsapp(self, text):
        phone = self.settings.options.whatsapp
        if not phone: return QMessageBox.information(self, "WhatsApp", "Сначала введите номер WhatsApp в настройках, вместе с кодом страны.")
        QDesktopServices.openUrl(QUrl(f"https://wa.me/{phone}?text={quote(text)}"))

    def serve(self):
        if self.server: self.server.close(); self.server = None
        self.web_problem = ""
        if self.settings.options.web:
            words = {LIVE: "видео идёт", CONNECTING: "подключается", LOST: "нет видео", DENIED: "вход не выполнен"}
            try: self.server = web.WebView(self.db, self.settings.options.web_key, lambda: [(w.cam.name, words[w.state]) for w in list(self.workers)])
            except OSError: self.web_problem = f"Порт {web.PORT} занят другой программой."

    # --- запуск вместе с Windows
    KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"

    def autostart(self):
        if sys.platform != "win32": return False
        import winreg
        try:
            with winreg.OpenKey(winreg.HKEY_CURRENT_USER, self.KEY) as k: winreg.QueryValueEx(k, "SchetchikPro"); return True
        except OSError: return False

    def set_autostart(self, on):
        import winreg
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, self.KEY, 0, winreg.KEY_SET_VALUE) as k:
            if on: winreg.SetValueEx(k, "SchetchikPro", 0, winreg.REG_SZ, f'"{sys.executable}" --hidden')
            else:
                try: winreg.DeleteValue(k, "SchetchikPro")
                except OSError: pass


def icon():
    p = QPixmap(256, 256); p.fill(Qt.transparent)
    q = QPainter(p); q.setRenderHint(QPainter.Antialiasing); q.setPen(Qt.NoPen)
    q.setBrush(QColor("#16242B")); q.drawRoundedRect(0, 0, 256, 256, 56, 56)
    q.fillRect(58, 54, 140, 98, QColor("#E0A458")); q.fillRect(117, 54, 22, 98, QColor("#F0CD9A")); q.fillRect(34, 180, 188, 16, QColor("#FF5A45"))
    q.end()
    return QIcon(p)
