"""Камера в отдельных потоках: чтение видео, распознавание и подсчёт."""
import hashlib
import os
import re
import socket
import sys
import threading
import time
import types
from collections import deque
from pathlib import Path
from urllib.parse import urlsplit

os.environ.setdefault("OPENCV_FFMPEG_CAPTURE_OPTIONS", "rtsp_transport;tcp|timeout;8000000")
import cv2
import numpy as np

from .counting import KINDS, PERSON, Motion, Tracker, kind_of_label

CONNECTING, LIVE, LOST, DENIED = "connecting", "live", "lost", "denied"


def resource(name):
    return Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parents[2])) / "assets" / name


def probe(cam, timeout=6):
    """Один вход на камеру. Так неверный пароль виден сразу, и камера не блокирует вход из-за повторов."""
    uri = f"rtsp://{cam.host}:{cam.port}/{cam.rtsp_path}"
    try:
        with socket.create_connection((cam.host, cam.port), timeout) as s:
            s.settimeout(timeout)

            def ask(n, extra=""):
                s.sendall(f"DESCRIBE {uri} RTSP/1.0\r\nCSeq: {n}\r\nAccept: application/sdp\r\nUser-Agent: SchetchikPro\r\n{extra}\r\n".encode())
                data = b""
                while b"\r\n\r\n" not in data and len(data) < 65536:
                    part = s.recv(4096)
                    if not part: break
                    data += part
                head, _, body = data.partition(b"\r\n\r\n")
                head = head.decode("latin-1")
                size = re.search(r"(?im)^content-length:\s*(\d+)", head)
                while size and len(body) < int(size[1]):
                    part = s.recv(4096)
                    if not part: break
                    body += part
                code = re.match(r"RTSP/\d\.\d (\d{3})", head)
                return int(code[1]) if code else 0, head

            code, head = ask(1)
            if code == 401 and cam.user:
                digest = re.search(r"(?im)^www-authenticate:\s*digest\s+(.*)$", head)
                if digest:
                    q = dict(re.findall(r'(\w+)="?([^",]+)"?', digest[1]))
                    md5 = lambda t: hashlib.md5(t.encode()).hexdigest()
                    a1, a2 = md5(f"{cam.user}:{q.get('realm', '')}:{cam.password}"), md5(f"DESCRIBE:{uri}")
                    if "qop" in q:
                        cn = os.urandom(8).hex()
                        tail = f', qop=auth, nc=00000001, cnonce="{cn}"'
                        r = md5(f"{a1}:{q.get('nonce', '')}:00000001:{cn}:auth:{a2}")
                    else: tail, r = "", md5(f"{a1}:{q.get('nonce', '')}:{a2}")
                    auth = f'Digest username="{cam.user}", realm="{q.get("realm", "")}", nonce="{q.get("nonce", "")}", uri="{uri}", response="{r}"{tail}'
                else:
                    import base64
                    auth = "Basic " + base64.b64encode(f"{cam.user}:{cam.password}".encode()).decode()
                code, _ = ask(2, f"Authorization: {auth}\r\n")
    except socket.timeout: return LOST, "Камера не отвечает. Проверьте IP-адрес, питание камеры и сеть."
    except ConnectionRefusedError: return LOST, "Камера отклонила подключение. Проверьте порт и включён ли RTSP."
    except OSError: return LOST, "Камера не найдена. Проверьте IP-адрес и кабель или Wi-Fi."
    if code == 200: return LIVE, ""
    if code in (401, 403): return DENIED, "Камера не приняла логин или пароль. Исправьте их в настройках. После нескольких ошибок Hikvision временно блокирует вход."
    if code == 404: return LOST, "Камера ответила, но такого видео нет. Проверьте номер канала или путь."
    return LOST, "Камера ответила непонятно. Проверьте, включён ли RTSP."


class Detector:
    def __init__(self, model, score, only=None):
        # Звук нам не нужен. Без заглушки библиотека не запускается на компьютере без звуковой карты.
        sys.modules.setdefault("sounddevice", types.ModuleType("sounddevice"))
        from mediapipe.tasks.python import BaseOptions, vision
        import mediapipe as mp
        self.mp = mp
        # Файл передаём содержимым: пути с русскими буквами на Windows библиотека не открывает.
        o = vision.ObjectDetectorOptions(base_options=BaseOptions(model_asset_buffer=Path(model).read_bytes()),
                                         running_mode=vision.RunningMode.IMAGE, max_results=20, score_threshold=score, category_allowlist=only)
        self.net = vision.ObjectDetector.create_from_options(o)

    def find(self, frame):
        from .counting import Box
        h, w = frame.shape[:2]
        rgb = np.ascontiguousarray(cv2.cvtColor(frame, cv2.COLOR_BGR2RGB))
        for d in self.net.detect(self.mp.Image(image_format=self.mp.ImageFormat.SRGB, data=rgb)).detections:
            r = d.bounding_box
            yield d.categories[0].category_name or "", Box(r.origin_x / w, r.origin_y / h, (r.origin_x + r.width) / w, (r.origin_y + r.height) / h)

    def close(self): self.net.close()


class CameraWorker:
    """on_cross(worker, kind, out, frame) вызывается из рабочего потока."""

    def __init__(self, cam, model, collect, frames_dir, on_cross):
        self.cam, self.model, self.collect, self.frames_dir, self.on_cross = cam, model, collect, Path(frames_dir), on_cross
        self.state, self.message, self.warning = CONNECTING, "", ""
        self.frame, self.marks, self.fps, self.drops, self.number = None, [], 0, 0, 0
        self.lost_since = time.monotonic()
        self.recent = deque(maxlen=60)  # Последние 10 секунд для видео тревоги.
        self._stop, self._retry, self._new = threading.Event(), threading.Event(), threading.Event()
        self.threads = [threading.Thread(target=t, daemon=True) for t in (self._read, self._think)]
        for t in self.threads: t.start()

    @property
    def aspect(self): return self.frame.shape[1] / self.frame.shape[0] if self.frame is not None else 16 / 9

    def retry(self): self._retry.set()

    def stop(self, wait=False):
        self._stop.set(); self._retry.set(); self._new.set()
        if wait:
            for t in self.threads: t.join(12)

    def _lost(self, state, message):
        if self.state == LIVE: self.drops += 1
        if not self.lost_since: self.lost_since = time.monotonic()
        self.state, self.message, self.marks = state, message, []

    def _read(self):
        attempt = 0
        while not self._stop.is_set():
            self._retry.clear()
            if self.state != LIVE: self.state = CONNECTING
            state, message = (LIVE, "") if self.cam.file else probe(self.cam)
            if state == LIVE:
                cap = cv2.VideoCapture(self.cam.file or self.cam.url(), cv2.CAP_FFMPEG)
                good, message = self._play(cap)
                cap.release()
                state = LOST
                if good: attempt = 0
            if self._stop.is_set(): break
            if self.cam.file and not message: continue  # Запись закончилась, начинаем сначала.
            self._lost(state, message)
            attempt += 1
            # Неверный пароль сам не повторяем.
            self._retry.wait(None if state == DENIED else min(3 * 2 ** (attempt - 1), 30))

    def _play(self, cap):
        if not cap.isOpened(): return False, "Не удалось открыть видео. Включите на камере H.264 для этого потока."
        rate = cap.get(cv2.CAP_PROP_FPS) if self.cam.file else 0
        step, due, saved, count = 1 / rate if 1 <= rate <= 120 else 0, time.monotonic(), 0.0, 0
        while not self._stop.is_set():
            ok, frame = cap.read()
            if not ok: break
            count += 1
            now = time.monotonic()
            self.frame, self.number = frame, self.number + 1
            self.state, self.message, self.lost_since = LIVE, "", 0
            self._new.set()
            if now - saved > 0.18:
                saved = now
                small = cv2.resize(frame, (640, max(2, round(640 * frame.shape[0] / frame.shape[1]) // 2 * 2)))
                self.recent.append((now, cv2.imencode(".jpg", small, [cv2.IMWRITE_JPEG_QUALITY, 75])[1]))
            if step:
                due += step
                if due > now: self._stop.wait(due - now)
                else: due = now
        return count > 25, "" if self.cam.file else "Видео прервалось. Проверьте сеть и питание камеры."

    def _think(self):
        c, score = self.cam, 0.55 - 0.45 * self.cam.sensitivity
        people = cargo = motion = None
        if c.people and c.overhead: motion = Motion(0.035 - 0.03 * c.sensitivity)
        elif c.people:
            try: people = Detector(resource("efficientdet_lite0.tflite"), score, ["person"])
            except Exception as e: self.warning = "Не удалось запустить распознавание людей"; print("Модель людей:", e, file=sys.stderr)
        if self.model:
            try: cargo = Detector(self.model, score)
            except Exception as e: self.warning = "Модель груза не подошла. Нужен TFLite с метаданными"; print("Модель груза:", e, file=sys.stderr)
        watch, trackers, last_saved, speed = Motion(0.005), {k: Tracker() for k in KINDS}, 0.0, 0.0
        while not self._stop.is_set():
            started = time.monotonic()
            self._new.wait(1)
            self._new.clear()
            if self._stop.is_set(): break
            frame = self.frame
            if self.state != LIVE or frame is None:
                for t in trackers.values(): t.reset()
                self.fps = 0
                continue
            found = {k: [] for k in KINDS}
            try:
                if people: found[PERSON] += [b for _, b in people.find(frame)]
                if motion: found[PERSON] += motion.process(frame)
                if cargo:
                    for label, b in cargo.find(frame):
                        kind = kind_of_label(label)
                        if kind: found[kind].append(b)
                if self.collect and watch.process(frame) and started - last_saved > 1.5:
                    last_saved = started
                    if sum(1 for _ in self.frames_dir.glob("*.jpg")) < 1500: save_jpeg(self.frames_dir / f"{time.time_ns() // 1_000_000}.jpg", frame)
            except Exception as e:
                self.warning = "Ошибка распознавания"; print("Распознавание:", e, file=sys.stderr)
            marks = []
            for kind, t in trackers.items():
                for out, _ in t.update(found[kind], started, c.line, frame.shape[1] / frame.shape[0]): self.on_cross(self, kind, out, frame)
                marks += [(kind, b) for b in t.visible]
            self.marks = marks
            self._stop.wait(max(0, 0.07 - (time.monotonic() - started)))  # 14 кадров в секунду достаточно.
            speed = speed * 0.9 + 0.1 / max(1e-3, time.monotonic() - started)
            self.fps = round(speed)
        for d in (people, cargo):
            if d: d.close()


def save_jpeg(path, frame):
    """cv2.imwrite на Windows не понимает русские буквы в пути, поэтому пишем сами."""
    Path(path).write_bytes(cv2.imencode(".jpg", frame, [cv2.IMWRITE_JPEG_QUALITY, 88])[1].tobytes())


def save_clip(path, frames):
    if len(frames) < 2: return False
    import tempfile
    first = cv2.imdecode(frames[0][1], 1)
    fps = max(1.0, (len(frames) - 1) / max(0.1, frames[-1][0] - frames[0][0]))
    with tempfile.TemporaryDirectory() as t:
        tmp = Path(t) / "clip.mp4"
        w = cv2.VideoWriter(str(tmp), cv2.VideoWriter_fourcc(*"mp4v"), fps, (first.shape[1], first.shape[0]))
        for _, j in frames:
            f = cv2.imdecode(j, 1)
            if f.shape == first.shape: w.write(f)
        w.release()
        if not tmp.exists() or tmp.stat().st_size < 1000: return False
        Path(path).write_bytes(tmp.read_bytes())
    return True
