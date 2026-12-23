"""Страницы: настройки камер, Slideshow Manager, конструктор раскладок."""
import socket
from urllib.parse import urlparse
from PySide6.QtCore import Qt, QTime, Signal
from PySide6.QtWidgets import (QCheckBox, QComboBox, QDialog, QFormLayout, QGridLayout, QHBoxLayout, QLabel,
                               QLineEdit, QListWidget, QListWidgetItem, QMessageBox, QPushButton, QSpinBox,
                               QTableWidget, QTableWidgetItem, QTimeEdit, QVBoxLayout, QWidget, QAbstractItemView)

REC_MODES_FORM = [("off", "Выключена"), ("continuous", "Постоянная"), ("motion", "По движению")]
MODES = [("auto", "Камеры по очереди"), ("group", "Группы целиком"), ("mixed", "Смешанный")]


def title(text, sub=""):
    box = QVBoxLayout()
    h = QLabel(text)
    h.setObjectName("h1")
    box.addWidget(h)
    if sub:
        s = QLabel(sub)
        s.setObjectName("sub")
        s.setWordWrap(True)
        box.addWidget(s)
    return box


class CamerasPage(QWidget):
    changed = Signal()

    def __init__(self, db):
        super().__init__()
        self.db = db
        self.cur = None
        lay = QHBoxLayout(self)
        lay.setContentsMargins(20, 18, 20, 18)
        left = QVBoxLayout()
        left.addLayout(title("Камеры", "RTSP, ONVIF, IP-камеры и регистраторы (NVR). Двойной щелчок по строке открывает редактирование."))
        self.table = QTableWidget(0, 5)
        self.table.setHorizontalHeaderLabels(["Название", "Группа", "Тип", "Запись", "Вкл."])
        self.table.horizontalHeader().setStretchLastSection(True)
        self.table.setColumnWidth(0, 200)
        self.table.setColumnWidth(1, 120)
        self.table.setColumnWidth(2, 80)
        self.table.setColumnWidth(3, 110)
        self.table.setSelectionBehavior(QAbstractItemView.SelectRows)
        self.table.setEditTriggers(QAbstractItemView.NoEditTriggers)
        self.table.verticalHeader().hide()
        self.table.itemSelectionChanged.connect(self.pick)
        left.addWidget(self.table, 1)
        lay.addLayout(left, 3)

        right = QVBoxLayout()
        self.form_title = QLabel("Новая камера")
        self.form_title.setObjectName("camName")
        right.addWidget(self.form_title)
        f = QFormLayout()
        self.name = QLineEdit()
        self.proto = QComboBox()
        self.proto.addItems(["RTSP", "ONVIF", "NVR", "Демо"])
        self.url = QLineEdit()
        self.url.setPlaceholderText("rtsp://192.168.1.64:554/Streaming/Channels/101")
        self.grp = QComboBox()
        self.grp.setEditable(True)
        self.user = QLineEdit()
        self.pwd = QLineEdit()
        self.pwd.setEchoMode(QLineEdit.Password)
        self.en = QCheckBox("Показывать камеру")
        self.en.setChecked(True)
        self.recbox = QComboBox()
        for k, t in REC_MODES_FORM:
            self.recbox.addItem(t, k)
        f.addRow("Название", self.name)
        f.addRow("Тип", self.proto)
        f.addRow("Адрес (URL)", self.url)
        f.addRow("Группа", self.grp)
        f.addRow("Логин", self.user)
        f.addRow("Пароль", self.pwd)
        f.addRow("Запись", self.recbox)
        f.addRow("", self.en)
        right.addLayout(f)
        self.msg = QLabel("")
        self.msg.setWordWrap(True)
        self.msg.setObjectName("sub")
        right.addWidget(self.msg)
        row = QHBoxLayout()
        for text, fn, oid in [("Добавить", self.add, "primary"), ("Сохранить", self.save, ""),
                              ("Проверить", self.test, ""), ("Удалить", self.delete, "danger")]:
            b = QPushButton(text)
            if oid:
                b.setObjectName(oid)
            b.clicked.connect(fn)
            row.addWidget(b)
        right.addLayout(row)
        right.addStretch()
        lay.addLayout(right, 2)
        self.reload()

    def reload(self):
        self.cams = self.db.cameras()
        self.table.blockSignals(True)
        self.table.setRowCount(len(self.cams))
        for r, c in enumerate(self.cams):
            for k, v in enumerate([c["name"], c["grp"], c["proto"], dict(REC_MODES_FORM).get(c.get("rec", "off"), ""), "да" if c["enabled"] else "нет"]):
                self.table.setItem(r, k, QTableWidgetItem(v))
        self.table.blockSignals(False)
        cur = self.grp.currentText()
        self.grp.clear()
        self.grp.addItems(self.db.groups())
        self.grp.setCurrentText(cur)

    def pick(self):
        r = self.table.currentRow()
        if r < 0 or r >= len(self.cams):
            return
        c = self.cams[r]
        self.cur = c["id"]
        self.form_title.setText("Редактирование: " + c["name"])
        self.name.setText(c["name"])
        self.proto.setCurrentText(c["proto"])
        self.url.setText(c["url"])
        self.grp.setCurrentText(c["grp"])
        self.user.setText(c["user"])
        self.pwd.setText(c["pwd"])
        self.en.setChecked(bool(c["enabled"]))
        self.recbox.setCurrentIndex(max(0, self.recbox.findData(c.get("rec", "off"))))

    def data(self):
        return {"name": self.name.text().strip() or "Камера", "url": self.url.text().strip(),
                "proto": self.proto.currentText(), "grp": self.grp.currentText().strip(),
                "user": self.user.text().strip(), "pwd": self.pwd.text(), "enabled": self.en.isChecked(),
                "rec": self.recbox.currentData()}

    def add(self):
        d = self.data()
        if not d["url"]:
            self.msg.setText("Укажите адрес камеры")
            return
        self.db.add_camera(d)
        self.msg.setText("Камера добавлена")
        self.reload()
        self.changed.emit()

    def save(self):
        if self.cur is None:
            self.msg.setText("Выберите камеру в списке")
            return
        self.db.update_camera(self.cur, self.data())
        self.msg.setText("Сохранено")
        self.reload()
        self.changed.emit()

    def delete(self):
        if self.cur is None:
            return
        if QMessageBox.question(self, "Удаление", "Удалить камеру?") == QMessageBox.Yes:
            self.db.delete_camera(self.cur)
            self.cur = None
            self.reload()
            self.changed.emit()

    def test(self):
        """Проверка соединения: доступен ли адрес и порт камеры по сети (видео не открывается)."""
        u = self.url.text().strip()
        if u.startswith("demo"):
            self.msg.setText("Демо-камера: проверка не нужна")
            return
        p = urlparse(u if "://" in u else "rtsp://" + u)
        host = p.hostname
        port = p.port or {"rtsp": 554, "http": 80, "https": 443}.get(p.scheme, 554)
        if not host:
            self.msg.setText("Не удалось разобрать адрес")
            return
        try:
            with socket.create_connection((host, port), timeout=3):
                self.msg.setText(f"Порт {port} на {host} отвечает. Если видео не идёт, проверьте логин, пароль и путь потока.")
        except OSError as e:
            self.msg.setText(f"Нет соединения с {host}:{port} ({e.__class__.__name__})")


class LayoutDialog(QDialog):
    """Конструктор пользовательской раскладки: строки, столбцы, камера в каждой ячейке."""

    def __init__(self, db, parent=None):
        super().__init__(parent)
        self.db = db
        self.setWindowTitle("Своя раскладка")
        self.cams = db.cameras(only_enabled=True)
        lay = QVBoxLayout(self)
        top = QHBoxLayout()
        self.name = QLineEdit(db.get("custom_layout", {}).get("name", "Моя раскладка"))
        self.rows = QSpinBox()
        self.rows.setRange(1, 4)
        self.cols = QSpinBox()
        self.cols.setRange(1, 4)
        old = db.get("custom_layout", {"rows": 2, "cols": 3})
        self.rows.setValue(old.get("rows", 2))
        self.cols.setValue(old.get("cols", 3))
        for t, w in [("Название", self.name), ("Строк", self.rows), ("Столбцов", self.cols)]:
            top.addWidget(QLabel(t))
            top.addWidget(w)
        lay.addLayout(top)
        self.grid = QGridLayout()
        lay.addLayout(self.grid)
        self.boxes = []
        self.rows.valueChanged.connect(self.build)
        self.cols.valueChanged.connect(self.build)
        ok = QPushButton("Применить")
        ok.setObjectName("primary")
        ok.clicked.connect(self.accept)
        lay.addWidget(ok)
        self.saved = old.get("cells", [])
        self.build()

    def build(self):
        for b in self.boxes:
            self.grid.removeWidget(b)
            b.deleteLater()
        self.boxes = []
        r, c = self.rows.value(), self.cols.value()
        for k in range(r * c):
            b = QComboBox()
            b.addItem("(пусто)", 0)
            for cam in self.cams:
                b.addItem(cam["name"], cam["id"])
            want = self.saved[k] if k < len(self.saved) else (self.cams[k]["id"] if k < len(self.cams) else 0)
            i = b.findData(want)
            b.setCurrentIndex(max(0, i))
            self.grid.addWidget(b, k // c, k % c)
            self.boxes.append(b)

    def result_layout(self):
        d = {"name": self.name.text().strip() or "Моя раскладка", "rows": self.rows.value(), "cols": self.cols.value(),
             "cells": [b.currentData() for b in self.boxes]}
        self.db.set("custom_layout", d)
        return d


class SlidePage(QWidget):
    run_requested = Signal(dict)

    def __init__(self, db, mgr):
        super().__init__()
        self.db = db
        self.mgr = mgr
        lay = QHBoxLayout(self)
        lay.setContentsMargins(20, 18, 20, 18)
        left = QVBoxLayout()
        left.addLayout(title("Slideshow Manager", "Сценарии автоматического показа камер. Готовые сценарии можно менять."))
        self.list = QListWidget()
        self.list.currentRowChanged.connect(self.pick)
        left.addWidget(self.list, 1)
        row = QHBoxLayout()
        for t, fn, oid in [("Запустить", self.run, "primary"), ("Новый", self.new, ""), ("Удалить", self.delete, "danger")]:
            b = QPushButton(t)
            if oid:
                b.setObjectName(oid)
            b.clicked.connect(fn)
            row.addWidget(b)
        left.addLayout(row)
        lay.addLayout(left, 2)

        right = QVBoxLayout()
        f = QFormLayout()
        self.name = QLineEdit()
        self.mode = QComboBox()
        for k, t in MODES:
            self.mode.addItem(t, k)
        self.interval = QSpinBox()
        self.interval.setRange(1, 600)
        self.interval.setSuffix(" сек")
        self.rand = QCheckBox("Случайный порядок")
        self.kw = QLineEdit()
        self.kw.setPlaceholderText("слова из названий групп через запятую, например: касс, склад (пусто: все камеры)")
        self.seq = QListWidget()
        self.seq.setMaximumHeight(150)
        self.sch = QCheckBox("Запускать по расписанию")
        self.t1 = QTimeEdit(QTime(8, 0))
        self.t2 = QTimeEdit(QTime(22, 0))
        for t in (self.t1, self.t2):
            t.setDisplayFormat("HH:mm")
        trow = QHBoxLayout()
        trow.addWidget(self.sch)
        trow.addWidget(self.t1)
        trow.addWidget(QLabel("до"))
        trow.addWidget(self.t2)
        f.addRow("Название", self.name)
        f.addRow("Режим", self.mode)
        f.addRow("Интервал", self.interval)
        f.addRow("", self.rand)
        f.addRow("Группы", self.kw)
        f.addRow("Свой порядок камер", self.seq)
        f.addRow("Расписание", trow)
        right.addLayout(f)
        hint = QLabel("Свой порядок: отметьте камеры (режим «Камеры по очереди»). Кнопки ▲ ▼ меняют порядок.")
        hint.setObjectName("sub")
        hint.setWordWrap(True)
        right.addWidget(hint)
        mv = QHBoxLayout()
        for t, d in [("▲", -1), ("▼", 1)]:
            b = QPushButton(t)
            b.clicked.connect(lambda _=False, d=d: self.move(d))
            mv.addWidget(b)
        mv.addStretch()
        sv = QPushButton("Сохранить сценарий")
        sv.clicked.connect(self.save)
        mv.addWidget(sv)
        right.addLayout(mv)
        self.msg = QLabel("")
        self.msg.setObjectName("sub")
        right.addWidget(self.msg)
        right.addStretch()
        lay.addLayout(right, 3)
        self.reload()

    def reload(self, select=None):
        self.scn = self.db.scenarios()
        self.list.blockSignals(True)
        self.list.clear()
        for s in self.scn:
            self.list.addItem(s["name"])
        self.list.blockSignals(False)
        if self.scn:
            i = next((k for k, s in enumerate(self.scn) if s["name"] == select), 0)
            self.list.setCurrentRow(i)
            self.pick(i)

    def fill_seq(self, chosen):
        self.seq.clear()
        cams = self.db.cameras(only_enabled=True)
        by = {c["id"]: c for c in cams}
        order = [i for i in chosen if i in by] + [c["id"] for c in cams if c["id"] not in chosen]
        for cid in order:
            it = QListWidgetItem(by[cid]["name"])
            it.setData(Qt.UserRole, cid)
            it.setFlags(it.flags() | Qt.ItemIsUserCheckable)
            it.setCheckState(Qt.Checked if cid in chosen else Qt.Unchecked)
            self.seq.addItem(it)

    def pick(self, i):
        if i < 0 or i >= len(self.scn):
            return
        s = self.scn[i]
        self.name.setText(s["name"])
        self.mode.setCurrentIndex(max(0, self.mode.findData(s.get("mode", "auto"))))
        self.interval.setValue(int(s.get("interval", 8)))
        self.rand.setChecked(bool(s.get("random")))
        self.kw.setText(", ".join(s.get("keywords", [])))
        sch = s.get("schedule", {})
        self.sch.setChecked(bool(sch.get("enabled")))
        self.t1.setTime(QTime.fromString(sch.get("start", "08:00"), "HH:mm"))
        self.t2.setTime(QTime.fromString(sch.get("end", "22:00"), "HH:mm"))
        self.fill_seq(s.get("steps", []))

    def move(self, d):
        r = self.seq.currentRow()
        n = r + d
        if r < 0 or n < 0 or n >= self.seq.count():
            return
        it = self.seq.takeItem(r)
        self.seq.insertItem(n, it)
        self.seq.setCurrentRow(n)

    def current(self):
        steps = [self.seq.item(i).data(Qt.UserRole) for i in range(self.seq.count())
                 if self.seq.item(i).checkState() == Qt.Checked]
        return {"name": self.name.text().strip() or "Сценарий", "mode": self.mode.currentData(),
                "interval": self.interval.value(), "random": self.rand.isChecked(),
                "keywords": [k.strip() for k in self.kw.text().split(",") if k.strip()], "steps": steps,
                "schedule": {"enabled": self.sch.isChecked(), "start": self.t1.time().toString("HH:mm"),
                             "end": self.t2.time().toString("HH:mm")}}

    def save(self):
        d = self.current()
        old = self.scn[self.list.currentRow()]["name"] if self.list.currentRow() >= 0 else None
        if old and old != d["name"] and not any(s["name"] == d["name"] for s in self.scn):
            pass  # переименование сохраняется как новый сценарий
        self.db.save_scenario(d["name"], d)
        self.msg.setText("Сценарий сохранён")
        self.reload(d["name"])

    def new(self):
        self.db.save_scenario("Новый сценарий", {"name": "Новый сценарий", "mode": "auto", "interval": 8,
                                                  "random": False, "keywords": [], "steps": [],
                                                  "schedule": {"enabled": False, "start": "08:00", "end": "22:00"}})
        self.reload("Новый сценарий")

    def delete(self):
        i = self.list.currentRow()
        if i >= 0:
            self.db.delete_scenario(self.scn[i]["name"])
            self.reload()

    def run(self):
        self.run_requested.emit(self.current())


# ===================== Этап 2: архив и настройки записи =====================
import os, re, subprocess, sys, time
from datetime import datetime
from PySide6.QtCore import QDate, QUrl
from PySide6.QtGui import QColor
from PySide6.QtMultimedia import QMediaPlayer
from PySide6.QtMultimediaWidgets import QVideoWidget
from PySide6.QtWidgets import QDateEdit, QDoubleSpinBox, QFileDialog, QSlider
from .recorder import cam_dir, find_ffmpeg, cleanup_dir

REC_MODES = [("off", "Выключена"), ("continuous", "Постоянная"), ("motion", "По движению")]


def open_folder(path):
    os.makedirs(path, exist_ok=True)
    try:
        if sys.platform == "win32":
            os.startfile(path)
        elif sys.platform == "darwin":
            subprocess.Popen(["open", path])
        else:
            subprocess.Popen(["xdg-open", path])
    except Exception:
        pass


def list_segments(root, cam, day):
    """Файлы записи камеры за день: [(время, путь, размер)]."""
    d = cam_dir(root, cam)
    out = []
    if not os.path.isdir(d):
        return out
    for f in sorted(os.listdir(d)):
        m = re.match(r"(\d{4}-\d{2}-\d{2})_(\d{2})-(\d{2})-(\d{2})\.mp4$", f)
        if m and m.group(1) == day:
            p = os.path.join(d, f)
            out.append((f"{m.group(2)}:{m.group(3)}:{m.group(4)}", p, os.path.getsize(p)))
    return out


class ArchivePage(QWidget):
    def __init__(self, db, rec):
        super().__init__()
        self.db, self.rec = db, rec
        self.segs = []
        lay = QHBoxLayout(self)
        lay.setContentsMargins(20, 18, 20, 18)
        left = QVBoxLayout()
        left.addLayout(title("Архив", "Выберите камеру и дату, затем запись из списка."))
        f = QFormLayout()
        self.cam = QComboBox()
        self.date = QDateEdit(QDate.currentDate())
        self.date.setCalendarPopup(True)
        self.date.setDisplayFormat("dd.MM.yyyy")
        self.at = QTimeEdit(QTime(12, 0))
        self.at.setDisplayFormat("HH:mm")
        f.addRow("Камера", self.cam)
        f.addRow("Дата", self.date)
        f.addRow("Время", self.at)
        left.addLayout(f)
        row = QHBoxLayout()
        b = QPushButton("Найти")
        b.setObjectName("primary")
        b.clicked.connect(self.find)
        g = QPushButton("К времени")
        g.clicked.connect(self.goto_time)
        row.addWidget(b)
        row.addWidget(g)
        left.addLayout(row)
        self.list = QListWidget()
        self.list.currentRowChanged.connect(self.play_row)
        left.addWidget(self.list, 1)
        r2 = QHBoxLayout()
        for t, fn in [("Папка архива", lambda: open_folder(self.rec.cfg()["dir"])),
                      ("Папка снимков", lambda: open_folder(shots_dir(self.db)))]:
            x = QPushButton(t)
            x.clicked.connect(fn)
            r2.addWidget(x)
        left.addLayout(r2)
        lay.addLayout(left, 2)

        right = QVBoxLayout()
        self.video = QVideoWidget()
        self.video.setMinimumSize(400, 260)
        self.player = QMediaPlayer(self)
        self.player.setVideoOutput(self.video)
        right.addWidget(self.video, 1)
        self.info = QLabel("Запись не выбрана")
        self.info.setObjectName("sub")
        right.addWidget(self.info)
        self.slider = QSlider(Qt.Horizontal)
        self.slider.sliderMoved.connect(self.player.setPosition)
        self.player.positionChanged.connect(self.slider.setValue)
        self.player.durationChanged.connect(lambda d: self.slider.setRange(0, d))
        right.addWidget(self.slider)
        ctl = QHBoxLayout()
        for t, fn in [("▶ / II", self.toggle), ("−10 с", lambda: self.player.setPosition(max(0, self.player.position() - 10000))),
                      ("+10 с", lambda: self.player.setPosition(self.player.position() + 10000))]:
            x = QPushButton(t)
            x.clicked.connect(fn)
            ctl.addWidget(x)
        ctl.addStretch()
        right.addLayout(ctl)
        lay.addLayout(right, 4)
        self.reload()

    def reload(self):
        cur = self.cam.currentData()
        self.cam.clear()
        for c in self.db.cameras():
            self.cam.addItem(c["name"], c["id"])
        i = self.cam.findData(cur)
        if i >= 0:
            self.cam.setCurrentIndex(i)

    def show_at(self, cam_id, ts):
        i = self.cam.findData(cam_id)
        if i < 0:
            return
        self.cam.setCurrentIndex(i)
        self.date.setDate(QDate.fromString(ts[:10], "yyyy-MM-dd"))
        self.at.setTime(QTime.fromString(ts[11:19], "HH:mm:ss"))
        self.find()
        self.goto_time()

    def toggle(self):
        if self.player.playbackState() == QMediaPlayer.PlayingState:
            self.player.pause()
        else:
            self.player.play()

    def find(self):
        self.list.blockSignals(True)
        self.list.clear()
        cid = self.cam.currentData()
        cam = next((c for c in self.db.cameras() if c["id"] == cid), None)
        self.segs = []
        if cam:
            day = self.date.date().toString("yyyy-MM-dd")
            self.segs = list_segments(self.rec.cfg()["dir"], cam, day)
        live = self.rec.is_recording(cid)
        for k, (t, p, size) in enumerate(self.segs):
            tail = "  идёт запись" if (live and k == len(self.segs) - 1 and time.time() - os.path.getmtime(p) < 30) else ""
            self.list.addItem(f"{t}   {size / 1048576:.1f} МБ{tail}")
        self.list.blockSignals(False)
        self.info.setText(f"Найдено записей: {len(self.segs)}" if self.segs else "За этот день записей нет")
        if self.segs:
            self.list.setCurrentRow(0)

    def goto_time(self):
        if not self.segs:
            self.find()
        want = self.at.time().toString("HH:mm:ss")
        idx = 0
        for k, (t, _p, _s) in enumerate(self.segs):
            if t <= want:
                idx = k
        if self.segs:
            self.list.setCurrentRow(idx)

    def play_row(self, i):
        if 0 <= i < len(self.segs):
            t, p, size = self.segs[i]
            self.player.setSource(QUrl.fromLocalFile(p))
            self.player.play()
            self.info.setText(f"{self.date.date().toString('dd.MM.yyyy')} {t}, {size / 1048576:.1f} МБ")


def shots_dir(db):
    d = db.get("shots_dir") or os.path.join(os.path.dirname(db.path), "screenshots")
    os.makedirs(d, exist_ok=True)
    return d


class SettingsPage(QWidget):
    changed = Signal()

    def __init__(self, db, rec, api=None):
        super().__init__()
        self.db, self.rec, self.api = db, rec, api
        lay = QVBoxLayout(self)
        lay.setContentsMargins(24, 20, 24, 20)
        lay.addLayout(title("Настройки записи", "Запись идёт в фоне, независимо от просмотра и слайд-шоу. Режим записи камеры выбирается во вкладке «Камеры»."))
        f = QFormLayout()
        c = rec.cfg()
        self.dir = QLineEdit(c["dir"])
        browse = QPushButton("Выбрать…")
        browse.clicked.connect(self.pick_dir)
        drow = QHBoxLayout()
        drow.addWidget(self.dir, 1)
        drow.addWidget(browse)
        self.seg = QSpinBox()
        self.seg.setRange(10, 3600)
        self.seg.setSuffix(" сек")
        self.seg.setValue(c["segment_sec"])
        self.days = QSpinBox()
        self.days.setRange(1, 365)
        self.days.setSuffix(" дн.")
        self.days.setValue(c["retention_days"])
        self.gb = QDoubleSpinBox()
        self.gb.setRange(1, 20000)
        self.gb.setSuffix(" ГБ")
        self.gb.setValue(c["max_gb"])
        self.mp = QDoubleSpinBox()
        self.mp.setRange(0.1, 50)
        self.mp.setSuffix(" % кадра")
        self.mp.setValue(c["motion_pct"])
        self.tail = QSpinBox()
        self.tail.setRange(2, 300)
        self.tail.setSuffix(" сек")
        self.tail.setValue(c["motion_tail"])
        f.addRow("Папка архива", drow)
        f.addRow("Длина одного файла", self.seg)
        f.addRow("Хранить", self.days)
        f.addRow("Предел размера архива", self.gb)
        f.addRow("Чувствительность движения", self.mp)
        f.addRow("Дописывать после движения", self.tail)
        lay.addLayout(f)
        self.ff = QLabel("")
        self.ff.setWordWrap(True)
        lay.addWidget(self.ff)
        row = QHBoxLayout()
        b = QPushButton("Сохранить")
        b.setObjectName("primary")
        b.clicked.connect(self.save)
        cl = QPushButton("Очистить сейчас")
        cl.clicked.connect(self.clean)
        row.addWidget(b)
        row.addWidget(cl)
        row.addStretch()
        lay.addLayout(row)
        self.msg = QLabel("")
        self.msg.setObjectName("sub")
        lay.addWidget(self.msg)
        if api is not None:
            lay.addSpacing(10)
            h = QLabel("Сервер для приложения Android")
            h.setObjectName("h2")
            lay.addWidget(h)
            r = QHBoxLayout()
            self.api_on = QCheckBox("Включить сервер")
            self.api_on.setChecked(bool(db.get("api_enabled", False)))
            self.api_port = QSpinBox()
            self.api_port.setRange(1024, 65535)
            self.api_port.setValue(int(db.get("api_port", 8443)))
            self.api_https = QCheckBox("HTTPS (рекомендуется)")
            self.api_https.setChecked(bool(db.get("api_https", True)))
            ab = QPushButton("Применить")
            ab.clicked.connect(self.apply_api)
            for w_ in (self.api_on, QLabel("Порт"), self.api_port, self.api_https, ab):
                r.addWidget(w_)
            r.addStretch()
            lay.addLayout(r)
            self.api_info = QLabel("")
            self.api_info.setWordWrap(True)
            self.api_info.setTextInteractionFlags(Qt.TextSelectableByMouse)
            lay.addWidget(self.api_info)
            self.show_api()
        lay.addStretch()
        self.refresh_ff()

    def apply_api(self):
        db, api = self.db, self.api
        db.set("api_enabled", self.api_on.isChecked())
        db.set("api_port", self.api_port.value())
        db.set("api_https", self.api_https.isChecked())
        api.stop()
        if self.api_on.isChecked():
            api.start(self.api_port.value(), self.api_https.isChecked())
            db.log("system", "Сервер для Android включён" if api.running else f"Сервер не запустился: {api.error}", level="info" if api.running else "warn")
        else:
            db.log("system", "Сервер для Android выключен")
        self.show_api()

    def show_api(self):
        from .api import local_ips
        api = self.api
        if api.running:
            sch = "https" if self.api_https.isChecked() else "http"
            addr = "\n".join(f"{sch}://{ip}:{self.api_port.value()}" for ip in local_ips()) or "адрес не определён"
            fp = f"\nОтпечаток сертификата (SHA-256), сверьте его в приложении при первом подключении:\n{api.fingerprint}" if api.fingerprint and self.api_https.isChecked() else ""
            self.api_info.setText(f"Сервер работает. Адрес для телефона в этой же Wi-Fi сети:\n{addr}{fp}")
        else:
            self.api_info.setText("Сервер выключен." + (f" Ошибка: {api.error}" if api.error else ""))

    def refresh_ff(self):
        p = find_ffmpeg()
        self.ff.setText(f"FFmpeg найден: {p}" if p else
                        "FFmpeg не найден, запись не работает. Установите FFmpeg (команда winget install ffmpeg) "
                        "или положите ffmpeg.exe в папку ffmpeg рядом с программой.")

    def pick_dir(self):
        d = QFileDialog.getExistingDirectory(self, "Папка архива", self.dir.text())
        if d:
            self.dir.setText(d)

    def save(self):
        db = self.db
        db.set("rec_dir", self.dir.text().strip())
        db.set("segment_sec", self.seg.value())
        db.set("retention_days", self.days.value())
        db.set("max_gb", self.gb.value())
        db.set("motion_pct", self.mp.value())
        db.set("motion_tail", self.tail.value())
        self.msg.setText("Сохранено. Новые настройки применятся к записи после перезапуска записи камеры.")
        self.changed.emit()

    def clean(self):
        c = self.rec.cfg()
        n = cleanup_dir(c["dir"], c["retention_days"], c["max_gb"]) if os.path.isdir(c["dir"]) else 0
        self.msg.setText(f"Удалено файлов: {n}")


# ===================== Этап 3: пользователи и журнал =====================
from .db import ROLES
from PySide6.QtWidgets import QInputDialog, QMessageBox

KINDS = [("", "Все события"), ("login", "Вход"), ("cam", "Камеры"), ("rec", "Запись"), ("motion", "Движение"), ("system", "Система")]


class UsersPage(QWidget):
    def __init__(self, db, me):
        super().__init__()
        self.db, self.me = db, me
        self.rows = []
        lay = QHBoxLayout(self)
        lay.setContentsMargins(20, 18, 20, 18)
        left = QVBoxLayout()
        left.addLayout(title("Пользователи", "Администратор: всё. Оператор: просмотр, слайд-шоу, архив, снимки, журнал. Наблюдатель: только просмотр и слайд-шоу."))
        self.table = QTableWidget(0, 2)
        self.table.setHorizontalHeaderLabels(["Имя", "Роль"])
        self.table.horizontalHeader().setStretchLastSection(True)
        self.table.setSelectionBehavior(QTableWidget.SelectRows)
        self.table.setEditTriggers(QTableWidget.NoEditTriggers)
        self.table.verticalHeader().hide()
        self.table.setColumnWidth(0, 240)
        left.addWidget(self.table, 1)
        lay.addLayout(left, 3)
        right = QVBoxLayout()
        h = QLabel("Новый пользователь")
        h.setObjectName("h2")
        right.addWidget(h)
        f = QFormLayout()
        self.name = QLineEdit()
        self.pw = QLineEdit()
        self.pw.setEchoMode(QLineEdit.Password)
        self.role = QComboBox()
        for k, t in ROLES.items():
            self.role.addItem(t, k)
        self.role.setCurrentIndex(1)
        f.addRow("Имя", self.name)
        f.addRow("Пароль", self.pw)
        f.addRow("Роль", self.role)
        right.addLayout(f)
        add = QPushButton("Добавить")
        add.setObjectName("primary")
        add.clicked.connect(self.add)
        right.addWidget(add)
        right.addSpacing(14)
        h2 = QLabel("Выбранный пользователь")
        h2.setObjectName("h2")
        right.addWidget(h2)
        for t, fn in [("Сменить пароль", self.change_pw), ("Сменить роль", self.change_role), ("Удалить", self.delete)]:
            b = QPushButton(t)
            b.clicked.connect(fn)
            right.addWidget(b)
        self.msg = QLabel("")
        self.msg.setWordWrap(True)
        self.msg.setObjectName("sub")
        right.addWidget(self.msg)
        right.addStretch()
        lay.addLayout(right, 2)
        self.reload()

    def reload(self):
        self.rows = self.db.users()
        self.table.setRowCount(len(self.rows))
        for r, u in enumerate(self.rows):
            self.table.setItem(r, 0, QTableWidgetItem(u["name"] + ("  (вы)" if u["id"] == self.me["id"] else "")))
            self.table.setItem(r, 1, QTableWidgetItem(ROLES.get(u["role"], u["role"])))

    def sel(self):
        r = self.table.currentRow()
        return self.rows[r] if 0 <= r < len(self.rows) else None

    def add(self):
        n, p = self.name.text().strip(), self.pw.text()
        if not n:
            self.msg.setText("Введите имя")
        elif len(p) < 8:
            self.msg.setText("Пароль: не меньше 8 символов")
        elif any(u["name"].lower() == n.lower() for u in self.rows):
            self.msg.setText("Такое имя уже есть")
        else:
            self.db.create_user(n, p, self.role.currentData())
            self.db.log("system", f"{self.me['name']} создал пользователя {n} ({ROLES[self.role.currentData()]})")
            self.name.clear()
            self.pw.clear()
            self.msg.setText(f"Пользователь {n} добавлен")
            self.reload()

    def change_pw(self):
        u = self.sel()
        if not u:
            self.msg.setText("Выберите пользователя в списке")
            return
        p, ok = QInputDialog.getText(self, "Новый пароль", f"Новый пароль для {u['name']} (не меньше 8 символов):", QLineEdit.Password)
        if ok:
            if len(p) < 8:
                self.msg.setText("Пароль не изменён: меньше 8 символов")
            else:
                self.db.set_password(u["id"], p)
                self.db.log("system", f"{self.me['name']} сменил пароль пользователя {u['name']}")
                self.msg.setText("Пароль изменён")

    def change_role(self):
        u = self.sel()
        if not u:
            self.msg.setText("Выберите пользователя в списке")
            return
        names = list(ROLES.values())
        t, ok = QInputDialog.getItem(self, "Роль", f"Роль для {u['name']}:", names, names.index(ROLES.get(u["role"], names[0])), False)
        if not ok:
            return
        role = list(ROLES)[names.index(t)]
        if u["role"] == "admin" and role != "admin" and self.db.admins() <= 1:
            self.msg.setText("Нельзя убрать права у последнего администратора")
            return
        self.db.set_role(u["id"], role)
        self.db.log("system", f"{self.me['name']} изменил роль {u['name']}: {t}")
        self.msg.setText("Роль изменена. Для самого себя вступит в силу после нового входа.")
        self.reload()

    def delete(self):
        u = self.sel()
        if not u:
            self.msg.setText("Выберите пользователя в списке")
            return
        if u["id"] == self.me["id"]:
            self.msg.setText("Себя удалить нельзя")
            return
        if u["role"] == "admin" and self.db.admins() <= 1:
            self.msg.setText("Нельзя удалить последнего администратора")
            return
        if QMessageBox.question(self, "Удаление", f"Удалить пользователя {u['name']}? Это нельзя отменить.") == QMessageBox.Yes:
            self.db.delete_user(u["id"])
            self.db.log("system", f"{self.me['name']} удалил пользователя {u['name']}")
            self.reload()


class EventsPage(QWidget):
    open_archive = Signal(int, str)  # id камеры, "ГГГГ-ММ-ДД ЧЧ:ММ:СС"

    def __init__(self, db, can_purge):
        super().__init__()
        self.db = db
        self.rows = []
        lay = QVBoxLayout(self)
        lay.setContentsMargins(20, 18, 20, 18)
        lay.addLayout(title("Журнал событий", "Входы, связь с камерами, запись и движение. Двойной щелчок по событию камеры открывает запись в архиве."))
        bar = QHBoxLayout()
        self.day = QDateEdit(QDate.currentDate())
        self.day.setCalendarPopup(True)
        self.day.setDisplayFormat("dd.MM.yyyy")
        self.all_days = QCheckBox("Все дни")
        self.kind = QComboBox()
        for k, t in KINDS:
            self.kind.addItem(t, k)
        b = QPushButton("Обновить")
        b.setObjectName("primary")
        b.clicked.connect(self.reload)
        bar.addWidget(QLabel("Дата"))
        bar.addWidget(self.day)
        bar.addWidget(self.all_days)
        bar.addWidget(self.kind)
        bar.addWidget(b)
        bar.addStretch()
        if can_purge:
            p = QPushButton("Удалить старше 30 дней")
            p.clicked.connect(self.purge)
            bar.addWidget(p)
        lay.addLayout(bar)
        self.table = QTableWidget(0, 4)
        self.table.setHorizontalHeaderLabels(["Время", "Тип", "Камера", "Событие"])
        self.table.horizontalHeader().setStretchLastSection(True)
        self.table.setEditTriggers(QTableWidget.NoEditTriggers)
        self.table.setSelectionBehavior(QTableWidget.SelectRows)
        self.table.verticalHeader().hide()
        self.table.setColumnWidth(0, 175)
        self.table.setColumnWidth(1, 100)
        self.table.setColumnWidth(2, 160)
        self.table.cellDoubleClicked.connect(self.dbl)
        lay.addWidget(self.table, 1)
        self.count = QLabel("")
        self.count.setObjectName("sub")
        lay.addWidget(self.count)

    def reload(self):
        day = None if self.all_days.isChecked() else self.day.date().toString("yyyy-MM-dd")
        self.rows = self.db.events(day, self.kind.currentData() or None)
        names = dict(KINDS)
        self.table.setRowCount(len(self.rows))
        for r, e in enumerate(self.rows):
            vals = [time.strftime("%d.%m.%Y %H:%M:%S", time.localtime(e["ts"])), names.get(e["kind"], e["kind"]), e["cam"] or "", e["text"]]
            for k, v in enumerate(vals):
                it = QTableWidgetItem(v)
                if e["level"] == "warn":
                    it.setForeground(QColor("#F0883E"))
                self.table.setItem(r, k, it)
        self.count.setText(f"Показано событий: {len(self.rows)}" + (" (не больше 500)" if len(self.rows) >= 500 else ""))

    def dbl(self, r, _c):
        if 0 <= r < len(self.rows) and self.rows[r]["cam_id"]:
            e = self.rows[r]
            self.open_archive.emit(e["cam_id"], time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(e["ts"])))

    def purge(self):
        n = self.db.purge_events(30)
        self.reload()
        self.count.setText(f"Удалено событий: {n}")
