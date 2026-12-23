"""Slideshow Manager: автоматическое переключение камер и групп."""
import random
from PySide6.QtCore import QObject, QTimer, Signal, QTime


class SlideshowManager(QObject):
    step_changed = Signal(list, str)   # id камер для показа, подпись
    state_changed = Signal(bool, bool, str)  # идёт, пауза, имя сценария

    def __init__(self, db, parent=None):
        super().__init__(parent)
        self.db = db
        self.scn = None
        self.steps = []
        self.i = -1
        self.running = False
        self.paused = False
        self.by_schedule = False
        self.timer = QTimer(self)
        self.timer.timeout.connect(self.next)
        self.sched = QTimer(self)
        self.sched.timeout.connect(self.check_schedule)
        self.sched.start(20000)

    # --- построение шагов ---
    def cameras_for(self, scn):
        cams = self.db.cameras(only_enabled=True)
        kw = [k.lower() for k in scn.get("keywords", []) if k.strip()]
        if kw:
            sel = [c for c in cams if any(k in c["grp"].lower() for k in kw)]
            cams = sel or cams
        return cams

    def build_steps(self, scn):
        cams = self.cameras_for(scn)
        ids = [c["id"] for c in cams]
        custom = [i for i in scn.get("steps", []) if i in ids]
        groups = {}
        for c in cams:
            groups.setdefault(c["grp"] or "Без группы", []).append(c["id"])
        mode = scn.get("mode", "auto")
        steps = []
        if mode == "auto":
            for cid in (custom or ids):
                steps.append(([cid], self._name(cams, cid)))
        elif mode == "group":
            for g, gi in groups.items():
                steps.append((gi, "Группа: " + g))
        else:  # смешанное: группа целиком, затем каждая её камера
            for g, gi in groups.items():
                steps.append((gi, "Группа: " + g))
                for cid in gi:
                    steps.append(([cid], self._name(cams, cid)))
        if scn.get("random"):
            random.shuffle(steps)
        return steps

    @staticmethod
    def _name(cams, cid):
        return next((c["name"] for c in cams if c["id"] == cid), str(cid))

    # --- управление ---
    def start(self, scn, by_schedule=False):
        self.stop(silent=True)
        self.scn = scn
        self.steps = self.build_steps(scn)
        if not self.steps:
            self.state_changed.emit(False, False, "")
            return False
        self.i = -1
        self.running, self.paused, self.by_schedule = True, False, by_schedule
        self.timer.start(max(1, int(scn.get("interval", 8))) * 1000)
        self.next()
        self.state_changed.emit(True, False, scn["name"])
        return True

    def stop(self, silent=False):
        self.timer.stop()
        was = self.running
        self.running = self.paused = self.by_schedule = False
        if was and not silent:
            self.state_changed.emit(False, False, "")

    def pause(self):
        if self.running and not self.paused:
            self.paused = True
            self.timer.stop()
            self.state_changed.emit(True, True, self.scn["name"])

    def resume(self):
        if self.running and self.paused:
            self.paused = False
            self.timer.start()
            self.state_changed.emit(True, False, self.scn["name"])

    def toggle_pause(self):
        self.resume() if self.paused else self.pause()

    def _show(self):
        ids, label = self.steps[self.i]
        self.step_changed.emit(ids, label)

    def next(self):
        if not self.steps:
            return
        self.i += 1
        if self.i >= len(self.steps):
            self.i = 0
            if self.scn.get("random"):
                self.steps = self.build_steps(self.scn)
        self._show()
        if self.running and not self.paused:
            self.timer.start()

    def prev(self):
        if not self.steps:
            return
        self.i = (self.i - 1) % len(self.steps)
        self._show()
        if self.running and not self.paused:
            self.timer.start()

    # --- расписание ---
    @staticmethod
    def in_window(sch, now=None):
        now = now or QTime.currentTime()
        s = QTime.fromString(sch.get("start", "00:00"), "HH:mm")
        e = QTime.fromString(sch.get("end", "00:00"), "HH:mm")
        if s <= e:
            return s <= now < e
        return now >= s or now < e  # окно через полночь

    def check_schedule(self):
        if self.running and not self.by_schedule:
            return  # ручной запуск важнее расписания
        for scn in self.db.scenarios():
            sch = scn.get("schedule", {})
            if not sch.get("enabled"):
                continue
            inside = self.in_window(sch)
            if inside and not self.running:
                self.start(scn, by_schedule=True)
                return
            if not inside and self.running and self.by_schedule and self.scn["name"] == scn["name"]:
                self.stop()
