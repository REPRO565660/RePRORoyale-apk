"""Область просмотра: сетки 1, 2x2, 3x3, 4x4, главная камера + миниатюры, свои раскладки."""
import math
from PySide6.QtCore import Signal
from PySide6.QtWidgets import QGridLayout, QWidget
from .camera_widget import CameraWidget

CELLS = {"1": 1, "2x2": 4, "3x3": 9, "4x4": 16}


class LiveView(QWidget):
    info = Signal(str)  # подпись: страница, режим

    def __init__(self, db):
        super().__init__()
        self.db = db
        self.widgets = {}
        self.order = []
        self.mode = "2x2"
        self.page = 0
        self.main_id = None
        self.forced = []
        self.custom = None
        self.shown = []
        self.grid = QGridLayout(self)
        self.grid.setContentsMargins(14, 14, 14, 14)
        self.grid.setSpacing(12)

    # ---- камеры ----
    def reload(self):
        for w in self.widgets.values():
            w.stop()
            self.grid.removeWidget(w)
            w.deleteLater()
        self.widgets, self.shown = {}, []
        cams = self.db.cameras(only_enabled=True)
        self.order = [c["id"] for c in cams]
        for c in cams:
            w = CameraWidget(c)
            w.focus_requested.connect(self.focus_camera)
            w.clicked.connect(self._clicked)
            w.hide()
            self.widgets[c["id"]] = w
        if self.main_id not in self.widgets:
            self.main_id = self.order[0] if self.order else None
        self.refresh()

    def _clicked(self, cid):
        if self.mode == "main" and cid in self.widgets:
            self.main_id = cid
            self.refresh()

    def focus_camera(self, cid):
        self.main_id = cid
        self.set_mode("main")

    # ---- режимы ----
    def set_mode(self, mode, page=0):
        self.mode, self.page = mode, page
        self.refresh()

    def show_ids(self, ids, label=""):
        self.mode = "ids"
        self.forced = [i for i in ids if i in self.widgets]
        self.refresh(label)

    def set_custom(self, layout):
        self.custom = layout
        self.set_mode("custom")

    def pages(self):
        if self.mode in CELLS:
            return max(1, math.ceil(len(self.order) / CELLS[self.mode]))
        if self.mode == "1":
            return max(1, len(self.order))
        return 1

    def turn(self, d):
        n = self.pages()
        self.page = (self.page + d) % n
        self.refresh()

    # ---- раскладка ----
    @staticmethod
    def auto_dims(n):
        if n <= 1:
            return 1, 1
        if n == 2:
            return 1, 2
        if n <= 4:
            return 2, 2
        if n <= 6:
            return 2, 3
        if n <= 9:
            return 3, 3
        return 4, 4

    def refresh(self, label=""):
        for w in self.shown:
            self.grid.removeWidget(w)
            w.hide()
            w.stop()
            w.set_focus(False)
        self.shown = []
        for i in range(8):
            self.grid.setRowStretch(i, 0)
            self.grid.setColumnStretch(i, 0)
        items = []  # (id, row, col, rowspan, colspan)
        text = ""
        m = self.mode
        if m in CELLS:
            n = CELLS[m]
            cols = int(math.sqrt(n))
            ids = self.order[self.page * n:(self.page + 1) * n]
            for k, cid in enumerate(ids):
                items.append((cid, k // cols, k % cols, 1, 1))
            rows = cols
            text = f"Сетка {m if m != '1' else '1 камера'}, страница {self.page + 1} из {self.pages()}"
        elif m == "main" and self.main_id is not None:
            thumbs = [i for i in self.order if i != self.main_id][:5]
            rows = max(1, len(thumbs))
            items.append((self.main_id, 0, 0, rows, 1))
            for k, cid in enumerate(thumbs):
                items.append((cid, k, 1, 1, 1))
            cols = 2
            self.grid.setColumnStretch(0, 4)
            self.grid.setColumnStretch(1, 1)
            text = "Главная камера и миниатюры (нажмите на миниатюру)"
        elif m == "ids":
            ids = self.forced[:16]
            rows, cols = self.auto_dims(len(ids))
            for k, cid in enumerate(ids):
                items.append((cid, k // cols, k % cols, 1, 1))
            text = label
        elif m == "custom" and self.custom:
            rows, cols = self.custom["rows"], self.custom["cols"]
            for k, cid in enumerate(self.custom["cells"]):
                if cid in self.widgets:
                    items.append((cid, k // cols, k % cols, 1, 1))
            text = "Своя раскладка: " + self.custom.get("name", "")
        else:
            rows = cols = 1
        for i in range(rows):
            if m != "main":
                self.grid.setRowStretch(i, 1)
        if m == "main":
            for i in range(rows):
                self.grid.setRowStretch(i, 1)
        for i in range(cols):
            if m != "main":
                self.grid.setColumnStretch(i, 1)
        for cid, r, c, rs, cs in items:
            w = self.widgets[cid]
            self.grid.addWidget(w, r, c, rs, cs)
            w.show()
            w.start()
            self.shown.append(w)
        if m == "main" and self.main_id in self.widgets:
            self.widgets[self.main_id].set_focus(True)
        self.info.emit(text)
