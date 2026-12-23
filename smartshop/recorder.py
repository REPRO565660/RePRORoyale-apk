"""Запись видео через FFmpeg. Работает в фоне, независимо от просмотра и слайд-шоу.

Режимы камеры: off (выкл), continuous (постоянная), motion (по движению).
Файлы: <папка архива>/<id>_<имя>/ГГГГ-ММ-ДД_ЧЧ-ММ-СС.mp4, куски по segment_sec секунд.
"""
import os, queue, re, shutil, subprocess, sys, threading, time
import numpy as np

CREATE_NO_WINDOW = 0x08000000 if sys.platform == "win32" else 0
FRAG = "movflags=+frag_keyframe+empty_moov+default_base_moof"


def find_ffmpeg():
    here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    exe = "ffmpeg.exe" if sys.platform == "win32" else "ffmpeg"
    exe_dir = os.path.dirname(sys.executable)
    for p in (os.path.join(exe_dir, "ffmpeg", exe), os.path.join(here, "ffmpeg", exe), os.path.join(here, exe)):
        if os.path.isfile(p):
            return p
    return shutil.which("ffmpeg")


def safe(name):
    return re.sub(r"[^\w\-]+", "_", name, flags=re.UNICODE).strip("_") or "cam"


def cam_dir(root, cam):
    return os.path.join(root, f"{cam['id']}_{safe(cam['name'])}")


def source_args(cam):
    u = cam["url"]
    user, pwd = cam.get("user", ""), cam.get("pwd", "")
    if u.startswith("demo"):
        return ["-re", "-f", "lavfi", "-i", "testsrc2=size=640x360:rate=15"], True
    if user and "@" not in u and "://" in u:
        scheme, rest = u.split("://", 1)
        u = f"{scheme}://{user}:{pwd}@{rest}"
    args = ["-rtsp_transport", "tcp"] if u.startswith("rtsp") else []
    return args + ["-i", u], False


class CamRecorder(threading.Thread):
    def __init__(self, cam, mode, cfg, emit=None):
        super().__init__(daemon=True)
        self.cam, self.mode, self.cfg = cam, mode, cfg
        self.emit = emit or (lambda *a, **k: None)
        self.stop_ev = threading.Event()
        self.writer = None
        self.recording = False
        self.motion = False
        self.error = ""

    # ---- писатель ----
    def start_writer(self):
        ff = find_ffmpeg()
        src, encode = source_args(self.cam)
        d = cam_dir(self.cfg["dir"], self.cam)
        os.makedirs(d, exist_ok=True)
        codec = ["-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-g", "30"] if encode else ["-c:v", "copy"]
        cmd = [ff, "-hide_banner", "-loglevel", "error", *src, *codec, "-an", "-f", "segment",
               "-segment_time", str(self.cfg["segment_sec"]), "-segment_format", "mp4",
               "-segment_format_options", FRAG, "-reset_timestamps", "1", "-strftime", "1",
               os.path.join(d, "%Y-%m-%d_%H-%M-%S.mp4")]
        self.writer = subprocess.Popen(cmd, stdin=subprocess.PIPE, stderr=subprocess.PIPE,
                                       creationflags=CREATE_NO_WINDOW)
        self.recording = True
        self.error = ""
        self.emit("motion" if self.mode == "motion" else "rec", "Движение: запись началась" if self.mode == "motion" else "Запись началась", self.cam)

    def stop_writer(self):
        w, self.writer = self.writer, None
        was = self.recording
        self.recording = False
        if not w:
            return
        if was:
            self.emit("rec", "Запись остановлена", self.cam)
        try:
            w.stdin.write(b"q")
            w.stdin.flush()
            w.wait(timeout=8)
        except Exception:
            w.kill()

    def writer_alive(self):
        return self.writer is not None and self.writer.poll() is None

    # ---- детектор движения ----
    def run(self):
        try:
            if self.mode == "continuous":
                self.run_continuous()
            elif self.mode == "motion":
                self.run_motion()
        finally:
            self.stop_writer()

    def run_continuous(self):
        while not self.stop_ev.is_set():
            self.start_writer()
            while not self.stop_ev.is_set() and self.writer_alive():
                time.sleep(0.5)
            if self.stop_ev.is_set():
                break
            # соединение пропало: пауза и новая попытка (автовосстановление)
            self.recording = False
            self.emit("cam", "Нет связи с камерой, переподключение", self.cam, "warn")
            self.error = "переподключение"
            self.stop_ev.wait(5)

    def run_motion(self):
        ff = find_ffmpeg()
        src, _ = source_args(self.cam)
        quiet_since = None
        while not self.stop_ev.is_set():
            cmd = [ff, "-hide_banner", "-loglevel", "error", *src, "-vf", "fps=2,scale=160:90,format=gray",
                   "-f", "rawvideo", "-"]
            p = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, creationflags=CREATE_NO_WINDOW)
            prev = None
            size = 160 * 90
            while not self.stop_ev.is_set():
                buf = p.stdout.read(size)
                if len(buf) < size:
                    break
                frame = np.frombuffer(buf, np.uint8).astype(np.int16)
                if prev is not None:
                    changed = (np.abs(frame - prev) > 25).mean()
                    self.motion = changed > self.cfg["motion_pct"] / 100.0
                    now = time.time()
                    if self.motion:
                        quiet_since = None
                        if not self.writer_alive():
                            self.start_writer()
                    elif self.writer_alive():
                        quiet_since = quiet_since or now
                        if now - quiet_since > self.cfg["motion_tail"]:
                            self.stop_writer()
                            quiet_since = None
                prev = frame
            p.kill()
            self.stop_writer()
            if not self.stop_ev.is_set():
                self.error = "переподключение"
                self.stop_ev.wait(5)

    def stop(self):
        self.stop_ev.set()


class RecordingManager:
    def __init__(self, db):
        self.db = db
        self.rec = {}
        self.events = queue.Queue()
        self.cleaner = None
        self.stop_clean = threading.Event()

    def cfg(self):
        g = self.db.get
        d = g("rec_dir") or os.path.join(os.path.dirname(self.db.path), "archive")
        return {"dir": d, "segment_sec": int(g("segment_sec", 300)), "retention_days": int(g("retention_days", 7)),
                "max_gb": float(g("max_gb", 50)), "motion_pct": float(g("motion_pct", 1.0)),
                "motion_tail": int(g("motion_tail", 10))}

    def available(self):
        return find_ffmpeg() is not None

    def sync(self):
        """Привести запущенные записи в соответствие с настройками камер."""
        if not self.available():
            return
        cfg = self.cfg()
        wanted = {c["id"]: c for c in self.db.cameras(only_enabled=True) if c.get("rec", "off") != "off"}
        for cid in list(self.rec):
            r = self.rec[cid]
            c = wanted.get(cid)
            if c is None or c["rec"] != r.mode or c["url"] != r.cam["url"] or not r.is_alive():
                r.stop()
                r.join(timeout=10)
                del self.rec[cid]
        for cid, c in wanted.items():
            if cid not in self.rec:
                r = CamRecorder(c, c["rec"], cfg, self._emit)
                self.rec[cid] = r
                r.start()
        if self.cleaner is None:
            self.cleaner = threading.Thread(target=self._clean_loop, daemon=True)
            self.cleaner.start()

    def _emit(self, kind, text, cam, level="info"):
        self.events.put((time.time(), kind, text, cam, level))

    def is_recording(self, cid):
        r = self.rec.get(cid)
        return bool(r and r.recording)

    def count(self):
        return sum(1 for r in self.rec.values() if r.recording)

    def stop_all(self):
        self.stop_clean.set()
        for r in self.rec.values():
            r.stop()
        for r in self.rec.values():
            r.join(timeout=12)
        self.rec = {}

    # ---- автоочистка ----
    def _clean_loop(self):
        while not self.stop_clean.is_set():
            try:
                self.cleanup()
            except Exception:
                pass
            self.stop_clean.wait(600)

    def cleanup(self):
        cfg = self.cfg()
        return cleanup_dir(cfg["dir"], cfg["retention_days"], cfg["max_gb"])


def cleanup_dir(root, days, max_gb, now=None):
    """Удаляет записи старше days дней и самые старые файлы, пока размер больше max_gb. Возвращает число файлов."""
    now = now or time.time()
    files = []
    for dp, _dn, fn in os.walk(root):
        for f in fn:
            if f.endswith(".mp4"):
                p = os.path.join(dp, f)
                try:
                    st = os.stat(p)
                except OSError:
                    continue
                files.append((st.st_mtime, st.st_size, p))
    files.sort()
    removed = 0
    limit = days * 86400
    keep = []
    for m, s, p in files:
        if now - m > limit:
            os.remove(p)
            removed += 1
        else:
            keep.append((m, s, p))
    total = sum(s for _m, s, _p in keep)
    cap = max_gb * 1024 ** 3
    for m, s, p in keep[:-1]:  # самую свежую не трогаем
        if total <= cap:
            break
        os.remove(p)
        total -= s
        removed += 1
    return removed
