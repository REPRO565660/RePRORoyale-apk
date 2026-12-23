"""Карточка камеры: видео, индикаторы ONLINE/OFFLINE и REC, автопереподключение."""
import math
from PySide6.QtCore import Qt, QTimer, QUrl, Signal
from PySide6.QtGui import QColor, QFont, QImage, QPainter, QPen
from PySide6.QtMultimedia import QMediaPlayer, QVideoSink
from PySide6.QtWidgets import QFrame, QHBoxLayout, QLabel, QVBoxLayout, QWidget


class VideoSurface(QWidget):
    def __init__(self):
        super().__init__()
        self.img = None
        self.text = "Нет сигнала"
        self.setMinimumSize(120, 70)

    def set_image(self, img):
        self.img = img
        self.update()

    def paintEvent(self, _):
        p = QPainter(self)
        p.fillRect(self.rect(), QColor("#05080C"))
        if self.img is not None and not self.img.isNull():
            s = self.img.size().scaled(self.size(), Qt.KeepAspectRatio)
            x, y = (self.width() - s.width()) // 2, (self.height() - s.height()) // 2
            p.setRenderHint(QPainter.SmoothPixmapTransform)
            p.drawImage(self.rect().adjusted(x, y, -x, -y), self.img)
        else:
            p.setPen(QColor("#6B7787"))
            p.setFont(QFont("Segoe UI", 12))
            p.drawText(self.rect(), Qt.AlignCenter, self.text)


class CameraWidget(QFrame):
    focus_requested = Signal(int)
    clicked = Signal(int)

    def __init__(self, cam):
        super().__init__()
        self.cam = cam
        self.cid = cam["id"]
        self.setObjectName("camCard")
        self.online = False
        self.recording = False  # запись появится в этапе 2
        self.tick = 0
        lay = QVBoxLayout(self)
        lay.setContentsMargins(10, 8, 10, 10)
        lay.setSpacing(6)
        head = QHBoxLayout()
        self.name = QLabel(cam["name"])
        self.name.setObjectName("camName")
        self.status = QLabel("OFFLINE")
        self.status.setObjectName("offline")
        self.rec = QLabel("● REC")
        self.rec.setObjectName("rec")
        self.rec.hide()
        head.addWidget(self.name)
        head.addStretch()
        head.addWidget(self.rec)
        head.addWidget(self.status)
        lay.addLayout(head)
        self.surface = VideoSurface()
        lay.addWidget(self.surface, 1)

        self.demo = cam["url"].startswith("demo")
        self.player = None
        self.sink = None
        self.reconnect = QTimer(self)
        self.reconnect.setSingleShot(True)
        self.reconnect.timeout.connect(self._open)
        self.watchdog = QTimer(self)
        self.watchdog.timeout.connect(self._check_frames)
        self.anim = QTimer(self)
        self.anim.timeout.connect(self._demo_frame)
        self.frames = 0
        self.last_frames = 0
        self.running = False

    # ---- запуск / остановка ----
    def start(self):
        if self.running:
            return
        self.running = True
        if self.demo:
            self.anim.start(60)
            self._set_online(True)
        else:
            self._open()
            self.watchdog.start(8000)

    def stop(self):
        self.running = False
        self.anim.stop()
        self.watchdog.stop()
        self.reconnect.stop()
        if self.player:
            self.player.stop()
        self._set_online(False)

    def _url(self):
        u = self.cam["url"]
        user, pwd = self.cam.get("user", ""), self.cam.get("pwd", "")
        if user and "@" not in u and "://" in u:
            scheme, rest = u.split("://", 1)
            u = f"{scheme}://{user}:{pwd}@{rest}"
        return u

    def _open(self):
        if not self.running:
            return
        if self.player is None:
            self.player = QMediaPlayer(self)
            self.sink = QVideoSink(self)
            self.player.setVideoSink(self.sink)
            self.sink.videoFrameChanged.connect(self._on_frame)
            self.player.errorOccurred.connect(lambda *_: self._lost())
        self.player.setSource(QUrl(self._url()))
        self.player.play()

    def _on_frame(self, frame):
        if not frame.isValid():
            return
        self.frames += 1
        self.surface.set_image(frame.toImage())
        if not self.online:
            self._set_online(True)

    def _check_frames(self):
        if self.frames == self.last_frames:  # нет новых кадров: переподключаемся
            self._lost()
        self.last_frames = self.frames

    def _lost(self):
        self._set_online(False)
        if self.running and not self.reconnect.isActive():
            self.reconnect.start(5000)

    def _set_online(self, ok):
        self.online = ok
        self.status.setText("ONLINE" if ok else "OFFLINE")
        self.status.setObjectName("online" if ok else "offline")
        self.status.style().unpolish(self.status)
        self.status.style().polish(self.status)
        if not ok:
            self.surface.img = None
            self.surface.text = "Нет сигнала. Переподключение…" if self.running else "Остановлено"
            self.surface.update()

    def set_recording(self, on):
        self.recording = on
        self.rec.setVisible(on)

    def set_focus(self, on):
        self.setProperty("focus", on)
        self.style().unpolish(self)
        self.style().polish(self)

    # ---- демо-картинка вместо камеры ----
    def _demo_frame(self):
        self.tick += 1
        w, h = 640, 360
        img = QImage(w, h, QImage.Format_RGB32)
        hue = (self.cid * 47) % 360
        p = QPainter(img)
        p.fillRect(0, 0, w, h, QColor.fromHsv(hue, 90, 55))
        p.setPen(QPen(QColor(255, 255, 255, 30), 1))
        for x in range(0, w, 40):
            p.drawLine(x, 0, x, h)
        for y in range(0, h, 40):
            p.drawLine(0, y, w, y)
        x = int((math.sin(self.tick / 25 + self.cid) * 0.5 + 0.5) * (w - 90))
        y = int(h - 150 + math.sin(self.tick / 9) * 6)
        p.fillRect(x, y, 70, 110, QColor.fromHsv(hue, 40, 200))
        p.setBrush(QColor.fromHsv(hue, 30, 230))
        p.drawEllipse(x + 15, y - 30, 40, 40)
        p.setPen(QColor("white"))
        p.setFont(QFont("Sans", 18, QFont.Bold))
        p.drawText(16, 36, f"{self.cam['name']}")
        p.setFont(QFont("Sans", 12))
        p.drawText(16, h - 14, "ДЕМО-ИЗОБРАЖЕНИЕ")
        p.end()
        self.surface.set_image(img)

    def mouseDoubleClickEvent(self, e):
        self.focus_requested.emit(self.cid)

    def mousePressEvent(self, e):
        self.clicked.emit(self.cid)
