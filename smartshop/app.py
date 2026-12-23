"""Главное окно Smart Shop CCTV Pro (Windows, этап 1)."""
import os, sys
from PySide6.QtCore import Qt, QTimer
from PySide6.QtGui import QColor, QKeySequence, QShortcut
from PySide6.QtWidgets import (QApplication, QComboBox, QDialog, QFrame, QHBoxLayout, QLabel, QMainWindow, QMessageBox,
                               QListWidget, QListWidgetItem, QPushButton, QSizePolicy, QSpinBox, QStackedWidget,
                               QVBoxLayout, QWidget, QGridLayout)
from . import APP_NAME, AUTHOR, VERSION
from .auth import LoginDialog
from .api import ApiServer
from .db import DB, PERMS, ROLES
from .live_view import LiveView
from .pages import ArchivePage, CamerasPage, EventsPage, LayoutDialog, SettingsPage, SlidePage, UsersPage, shots_dir
from .recorder import RecordingManager
from .slideshow import SlideshowManager
from .theme import THEMES, qss

VIEW_MODES = [("1", "1"), ("2x2", "2×2"), ("3x3", "3×3"), ("4x4", "4×4"), ("main", "Главная+")]
SHOW_MODES = [("auto", "Слайд-шоу"), ("group", "Группы"), ("mixed", "Смешанное")]


class MainWindow(QMainWindow):
    def __init__(self, db, user=None):
        super().__init__()
        self.db = db
        self.user = user or {"id": 0, "name": "admin", "role": "admin"}
        self.perms = PERMS.get(self.user["role"], set())
        self.prev_state = {}
        self.setWindowTitle(f"{APP_NAME}")
        self.resize(1360, 820)
        self.mgr = SlideshowManager(db, self)
        self.rec = RecordingManager(db)
        self.api = ApiServer(db.path)
        root = QWidget()
        root.setObjectName("root")
        self.setCentralWidget(root)
        outer = QHBoxLayout(root)
        outer.setContentsMargins(0, 0, 0, 0)
        outer.setSpacing(0)

        # --- боковая панель ---
        side = QFrame()
        side.setObjectName("sidebar")
        side.setFixedWidth(210)
        sl = QVBoxLayout(side)
        sl.setContentsMargins(0, 16, 0, 12)
        logo = QLabel("  SMART SHOP\n  CCTV PRO")
        logo.setObjectName("logo")
        sl.addWidget(logo)
        sl.addSpacing(14)
        self.nav = {}
        for i, t in enumerate(["Просмотр", "Слайд-шоу", "Камеры", "О программе"]):
            b = QPushButton(t)
            b.setObjectName("nav")
            b.setCheckable(True)
            b.clicked.connect(lambda _=False, i=i: self.page(i))
            sl.addWidget(b)
            self.nav[i] = b
            if i == 2 and "cams" not in self.perms:
                b.setEnabled(False)
                b.setToolTip("Только для администратора")
        for t, pg, perm in [("Аналитика AI", None, None), ("Пользователи", 6, "users"), ("Журнал событий", 7, "events")]:
            b = QPushButton(t)
            b.setObjectName("nav")
            b.setCheckable(pg is not None)
            if pg is None:
                b.setEnabled(False)
                b.setToolTip("Будет в следующих этапах")
            elif perm not in self.perms:
                b.setEnabled(False)
                b.setToolTip("Нет прав для этой роли")
            else:
                b.clicked.connect(lambda _=False, i=pg: self.page(i))
            if pg is not None:
                self.nav[pg] = b
            sl.addWidget(b)
        sl.addStretch()
        self.status_card = QLabel("")
        self.status_card.setObjectName("statusCard")
        self.status_card.setWordWrap(True)
        sl.addWidget(self.status_card)
        self.theme = QComboBox()
        self.theme.addItems(list(THEMES))
        self.theme.setCurrentText(db.get("theme", "Dark Security"))
        self.theme.currentTextChanged.connect(self.set_theme)
        tl = QLabel("  Тема")
        tl.setObjectName("sub")
        sl.addWidget(tl)
        sl.addWidget(self.theme)
        fs = QPushButton("Полный экран (F11)")
        fs.clicked.connect(self.fullscreen)
        sl.addWidget(fs)
        outer.addWidget(side)

        # --- правая часть ---
        right = QVBoxLayout()
        right.setSpacing(0)
        right.addWidget(self.make_topbar())
        self.stack = QStackedWidget()
        self.live = LiveView(db)
        self.slides = SlidePage(db, self.mgr)
        self.cams = CamerasPage(db)
        self.stack.addWidget(self.make_live_page())
        self.stack.addWidget(self.slides)
        self.stack.addWidget(self.cams)
        self.stack.addWidget(self.make_about())
        self.archive = ArchivePage(db, self.rec)
        self.settings = SettingsPage(db, self.rec, self.api)
        self.stack.addWidget(self.archive)
        self.stack.addWidget(self.settings)
        self.users = UsersPage(db, self.user)
        self.events = EventsPage(db, "settings" in self.perms)
        self.stack.addWidget(self.users)
        self.stack.addWidget(self.events)
        right.addWidget(self.stack, 1)
        outer.addLayout(right, 1)

        # --- связи ---
        self.live.info.connect(self.caption.setText)
        self.mgr.step_changed.connect(self.on_step)
        self.mgr.state_changed.connect(self.on_state)
        self.slides.run_requested.connect(self.run_scenario)
        self.cams.changed.connect(self.live.reload)
        self.cams.changed.connect(self.fill_cam_list)
        self.cams.changed.connect(self.rec.sync)
        self.cams.changed.connect(self.archive.reload)
        self.settings.changed.connect(self.restart_rec)
        self.settings.changed.connect(lambda: self.db.log("system", f"{self.user['name']} изменил настройки записи"))
        self.cams.changed.connect(lambda: self.db.log("system", f"{self.user['name']} изменил список камер"))
        self.events.open_archive.connect(self.show_in_archive)
        self.slides.run_requested.connect(lambda _s: None)
        self.status_timer = QTimer(self)
        self.status_timer.timeout.connect(self.update_status)
        self.status_timer.start(1500)
        QShortcut(QKeySequence("F11"), self, self.fullscreen)
        QShortcut(QKeySequence("Escape"), self, self.leave_fullscreen)
        QShortcut(QKeySequence("Space"), self, self.mgr.toggle_pause)
        QShortcut(QKeySequence("Right"), self, self.go_next)
        QShortcut(QKeySequence("Left"), self, self.go_prev)
        self.set_theme(self.theme.currentText())
        self.live.reload()
        self.fill_cam_list()
        self.rec.sync()
        if db.get("api_enabled", False):
            self.api.start(int(db.get("api_port", 8443)), bool(db.get("api_https", True)))
            self.settings.show_api()
        self.update_status()
        self.page(0)

    # ---- верхняя панель ----
    def make_topbar(self):
        top = QFrame()
        top.setObjectName("topbar")
        top.setFixedHeight(64)
        l = QHBoxLayout(top)
        l.setContentsMargins(16, 0, 16, 0)
        for t, i, on in [("Онлайн", 0, "live"), ("Архив", 4, "archive"), ("События", 7, "events"), ("Настройки", 5, "settings")]:
            b = QPushButton(t)
            on = on in self.perms
            b.setEnabled(on)
            if t == "Онлайн":
                b.setObjectName("primary")
            if not on:
                b.setToolTip("Нет прав для этой роли")
            else:
                b.clicked.connect(lambda _=False, i=i: self.page(i))
            l.addWidget(b)
        l.addStretch()
        self.caption = QLabel("")
        self.caption.setObjectName("sub")
        self.caption.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
        l.addWidget(self.caption, 2)
        self.store = QComboBox()
        self.store.setEditable(True)
        self.store.addItems(self.db.get("stores", ["Магазин №1"]))
        self.store.setToolTip("Название магазина")
        l.addWidget(self.store)
        who = QLabel(f"{ROLES.get(self.user['role'], '')}: {self.user['name']}")
        l.addWidget(who)
        return top

    def make_live_page(self):
        page = QWidget()
        v = QVBoxLayout(page)
        v.setContentsMargins(0, 0, 0, 0)
        v.setSpacing(0)
        mid = QHBoxLayout()
        mid.setSpacing(0)
        mid.addWidget(self.live, 1)
        # правая панель: список камер и PTZ
        rp = QFrame()
        rp.setObjectName("rightPanel")
        rp.setFixedWidth(230)
        rl = QVBoxLayout(rp)
        self.cam_title = QLabel("Камеры")
        self.cam_title.setObjectName("camName")
        rl.addWidget(self.cam_title)
        self.cam_list = QListWidget()
        self.cam_list.itemClicked.connect(lambda it: self.live.focus_camera(it.data(Qt.UserRole)))
        rl.addWidget(self.cam_list, 1)
        pt = QLabel("PTZ управление")
        pt.setObjectName("camName")
        rl.addWidget(pt)
        pad = QGridLayout()
        for txt, r, c in [("▲", 0, 1), ("◀", 1, 0), ("●", 1, 1), ("▶", 1, 2), ("▼", 2, 1), ("+", 0, 2), ("−", 2, 2)]:
            b = QPushButton(txt)
            b.setEnabled(False)
            b.setToolTip("PTZ: следующие этапы")
            pad.addWidget(b, r, c)
        rl.addLayout(pad)
        mid.addWidget(rp)
        v.addLayout(mid, 1)
        # нижняя панель
        bar = QFrame()
        bar.setObjectName("topbar")
        bar.setFixedHeight(64)
        l = QHBoxLayout(bar)
        l.setContentsMargins(16, 0, 16, 0)
        self.mode_btns = {}
        for key, text in VIEW_MODES:
            b = QPushButton(text)
            b.setCheckable(True)
            b.clicked.connect(lambda _=False, k=key: self.pick_view(k))
            l.addWidget(b)
            self.mode_btns[key] = b
        cust = QPushButton("Своя")
        cust.setCheckable(True)
        cust.clicked.connect(self.pick_custom)
        l.addWidget(cust)
        self.mode_btns["custom"] = cust
        l.addSpacing(12)
        for t, fn in [("◀", self.go_prev), ("II", lambda: self.mgr.toggle_pause()), ("▶", self.go_next), ("■", self.stop_show)]:
            b = QPushButton(t)
            b.setFixedWidth(44)
            b.clicked.connect(lambda _=False, fn=fn: fn())
            l.addWidget(b)
        l.addStretch()
        for key, text in SHOW_MODES:
            b = QPushButton(text)
            b.setCheckable(True)
            b.clicked.connect(lambda _=False, k=key: self.pick_show(k))
            l.addWidget(b)
            self.mode_btns["show_" + key] = b
        shot = QPushButton("Снимок")
        shot.setToolTip("Сохранить кадр с камер на экране")
        shot.clicked.connect(self.screenshot)
        shot.setEnabled("shot" in self.perms)
        l.addWidget(shot)
        l.addWidget(QLabel("Сценарий:"))
        self.scn_box = QComboBox()
        self.scn_box.setMinimumWidth(190)
        self.scn_box.activated.connect(self.run_from_box)
        l.addWidget(self.scn_box)
        fs = QPushButton("⛶")
        fs.setFixedWidth(44)
        fs.setToolTip("Полный экран (F11)")
        fs.clicked.connect(self.fullscreen)
        l.addWidget(fs)
        v.addWidget(bar)
        self.fill_scn_box()
        return page

    def screenshot(self):
        from datetime import datetime
        d = shots_dir(self.db)
        n = 0
        stamp = datetime.now().strftime("%Y-%m-%d_%H-%M-%S")
        for w in self.live.shown:
            img = w.surface.img
            if img is not None and not img.isNull():
                img.save(os.path.join(d, f"{w.cam['name'].replace('/', '_')}_{stamp}.jpg"), "JPG", 92)
                n += 1
        self.caption.setText(f"Снимков сохранено: {n}" if n else "Нет изображения для снимка")

    def restart_rec(self):
        self.rec.stop_all()
        self.rec = RecordingManager(self.db)
        self.archive.rec = self.rec
        self.settings.rec = self.rec
        self.rec.sync()

    def fill_scn_box(self):
        self.scn_box.clear()
        for sc in self.db.scenarios():
            self.scn_box.addItem(sc["name"], sc)

    def run_from_box(self, i):
        sc = self.scn_box.itemData(i)
        if sc:
            self.run_scenario(sc)

    def fill_cam_list(self):
        self.cam_list.clear()
        cams = self.db.cameras(only_enabled=True)
        self.cam_title.setText(f"Камеры ({len(cams)})")
        for c in cams:
            it = QListWidgetItem("● " + c["name"])
            it.setData(Qt.UserRole, c["id"])
            self.cam_list.addItem(it)
        self.fill_scn_box()
        self.update_status()

    def update_status(self):
        allc = self.db.cameras()
        on = sum(1 for w in self.live.widgets.values() if w.online)
        shown = len(self.live.shown)
        for k in range(self.cam_list.count()):
            it = self.cam_list.item(k)
            w = self.live.widgets.get(it.data(Qt.UserRole))
            vis = w in self.live.shown if w else False
            it.setForeground(QColor("#3FB950") if (w and w.online) else QColor("#8B98A8"))
        self.drain_events()
        cams = {c["id"]: c for c in allc}
        for cid, w in self.live.widgets.items():
            w.set_recording(self.rec.is_recording(cid))
            was = self.prev_state.get(cid)
            now = (w.online, w.running)
            if was and was[1] and now[1] and was[0] != now[0] and cid in cams:
                self.db.log("cam", "Связь восстановлена" if now[0] else "Связь потеряна", cams[cid], "info" if now[0] else "warn")
            self.prev_state[cid] = now
        rec = self.rec.count()
        rec_text = f"идёт ({rec})" if rec else ("не включена" if self.rec.available() else "нет FFmpeg")
        self.status_card.setText(f"Камеры: {len(allc)} в списке\nНа экране: {shown}, онлайн: {on}\nЗапись: {rec_text}\nСлайд-шоу: {'идёт' if self.mgr.running else 'выключено'}")

    def make_about(self):
        w = QWidget()
        l = QVBoxLayout(w)
        l.setContentsMargins(30, 26, 30, 26)
        t = QLabel("О программе")
        t.setObjectName("h1")
        l.addWidget(t)
        info = QLabel(f"{APP_NAME}\nВерсия {VERSION}\nАвтор: {AUTHOR}\n\n"
                      "Система просмотра камер видеонаблюдения для магазинов и складов.\n"
                      "Этап 1: режимы просмотра, Slideshow Manager, настройки камер, вход.\n"
                      "Этап 2: запись FFmpeg (постоянная и по движению), архив, снимки, автоочистка.\n"
                      "Этап 3: пользователи и роли, журнал событий, шифрование паролей камер.\n"
                      "Этап 4: сервер для Android (токены, HTTPS, камеры, архив, события).\n"
                      "Приложение Android: следующий этап.")
        info.setWordWrap(True)
        l.addWidget(info)
        l.addStretch()
        return w

    # ---- действия ----
    PAGE_PERM = {0: "live", 1: "slides", 2: "cams", 4: "archive", 5: "settings", 6: "users", 7: "events"}

    def page(self, i):
        need = self.PAGE_PERM.get(i)
        if need and need not in self.perms:
            return
        self.stack.setCurrentIndex(i)
        for k, b in self.nav.items():
            b.setChecked(k == i)
        if i == 4:
            self.archive.reload()
            self.archive.find()
        elif i == 6:
            self.users.reload()
        elif i == 7:
            self.drain_events()
            self.events.reload()

    def show_in_archive(self, cam_id, ts):
        if "archive" not in self.perms:
            return
        self.page(4)
        self.archive.show_at(cam_id, ts)

    def drain_events(self):
        q = self.rec.events
        while not q.empty():
            t, kind, text, cam, level = q.get()
            self.db.log(kind, text, cam, level, ts=t)

    def mark(self, key):
        for k, b in self.mode_btns.items():
            b.setChecked(k == key)

    def pick_view(self, key):
        self.mgr.stop()
        self.page(0)
        self.mark(key)
        self.live.set_mode(key)

    def pick_custom(self):
        d = LayoutDialog(self.db, self)
        if d.exec() == QDialog.Accepted:
            self.mgr.stop()
            self.page(0)
            self.mark("custom")
            self.live.set_custom(d.result_layout())
        else:
            self.mark(self.live.mode if self.live.mode in self.mode_btns else "2x2")

    def pick_show(self, mode):
        self.page(0)
        scn = next((s for s in self.db.scenarios() if s.get("mode") == mode), None)
        if scn is None:
            scn = {"name": dict(SHOW_MODES)[mode], "mode": mode, "interval": 8, "random": False, "keywords": [], "steps": []}
        self.run_scenario(scn, key="show_" + mode)

    def run_scenario(self, scn, key=None):
        self.page(0)
        if not self.mgr.start(scn):
            QMessageBox.information(self, "Слайд-шоу", "В сценарии нет камер. Добавьте камеры или измените группы.")
            return
        self.mark(key or "show_" + scn.get("mode", "auto"))

    def on_step(self, ids, label):
        self.live.show_ids(ids, label)
        if self.mgr.running:
            self.caption.setText(f"{self.mgr.scn['name']}: {label}")
            self.setWindowTitle(f"{APP_NAME}: {self.mgr.scn['name']}, {label}")

    def on_state(self, running, paused, name):
        if not running:
            self.caption.setText("")
        elif paused:
            self.caption.setText(f"{name}: пауза")

    def go_next(self):
        if self.mgr.running:
            self.mgr.next()
        else:
            self.live.turn(1)

    def go_prev(self):
        if self.mgr.running:
            self.mgr.prev()
        else:
            self.live.turn(-1)

    def stop_show(self):
        self.mgr.stop()
        self.mark(self.live.mode if self.live.mode in self.mode_btns else "2x2")
        self.live.set_mode("2x2" if self.live.mode == "ids" else self.live.mode)

    def set_theme(self, name):
        QApplication.instance().setStyleSheet(qss(name))
        self.db.set("theme", name)

    def fullscreen(self):
        self.showNormal() if self.isFullScreen() else self.showFullScreen()

    def leave_fullscreen(self):
        if self.isFullScreen():
            self.showNormal()

    def closeEvent(self, e):
        for w in self.live.widgets.values():
            w.stop()
        self.api.stop()
        self.rec.stop_all()
        self.drain_events()
        self.db.log("login", f"Выход: {self.user['name']}")
        super().closeEvent(e)


def main():
    app = QApplication(sys.argv)
    app.setApplicationName(APP_NAME)
    db = DB()
    app.setStyleSheet(qss(db.get("theme", "Dark Security")))
    user = None
    if not os.environ.get("SMARTSHOP_NOLOGIN"):
        dlg = LoginDialog(db)
        if dlg.exec() != QDialog.Accepted:
            return 0
        user = dlg.user
    db.purge_events(90)
    db.log("system", "Программа запущена")
    w = MainWindow(db, user)
    w.show()
    w.mark("2x2")
    w.live.set_mode("2x2")
    return app.exec()
