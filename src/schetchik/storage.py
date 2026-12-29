"""Журнал, накладные, настройки и резервная копия."""
import base64
import hashlib
import json
import os
import secrets
import sqlite3
import sys
import tempfile
import threading
import zipfile
from dataclasses import asdict, dataclass, field, fields
from datetime import date, datetime, timedelta
from pathlib import Path

from .counting import BOX, KINDS, PERSON, SACK, Line


def data_dir():
    base = os.environ.get("SCHETCHIK_DATA")
    if not base:
        root = os.environ.get("APPDATA") or str(Path.home() / ".local/share")
        base = str(Path(root) / "SchetchikPro")
    p = Path(base)
    for s in ("photos", "frames", "clips", "reports"): (p / s).mkdir(parents=True, exist_ok=True)
    return p


def _dpapi(data, lock):
    """Шифрование средствами Windows: файл прочитает только этот пользователь на этом компьютере."""
    import ctypes
    from ctypes import wintypes

    class Blob(ctypes.Structure):
        _fields_ = [("size", wintypes.DWORD), ("data", ctypes.POINTER(ctypes.c_char))]
    src = Blob(len(data), ctypes.cast(ctypes.create_string_buffer(data, len(data)), ctypes.POINTER(ctypes.c_char)))
    out = Blob()
    call = ctypes.windll.crypt32.CryptProtectData if lock else ctypes.windll.crypt32.CryptUnprotectData
    if not call(ctypes.byref(src), None, None, None, None, 0, ctypes.byref(out)): raise OSError("DPAPI")
    try: return ctypes.string_at(out.data, out.size)
    finally: ctypes.windll.kernel32.LocalFree(out.data)


def lock_text(text):
    if not text: return ""
    raw = text.encode()
    return base64.b64encode(_dpapi(raw, True) if sys.platform == "win32" else raw).decode()


def unlock_text(text):
    if not text: return ""
    try:
        raw = base64.b64decode(text)
        return (_dpapi(raw, False) if sys.platform == "win32" else raw).decode()
    except Exception: return ""


@dataclass
class Camera:
    name: str = "Камера 1"
    host: str = ""
    port: int = 554
    user: str = "admin"
    password: str = ""
    channel: int = 1
    light: bool = True
    path: str = ""
    file: str = ""  # Запись для проверки вместо камеры.
    people: bool = True
    overhead: bool = False
    sensitivity: float = 0.5
    line: Line = field(default_factory=Line)

    @property
    def rtsp_path(self):
        return self.path.strip().lstrip("/") or f"Streaming/Channels/{self.channel}0{2 if self.light else 1}"

    def url(self):
        from urllib.parse import quote
        login = f"{quote(self.user, safe='')}:{quote(self.password, safe='')}@" if self.user else ""
        return f"rtsp://{login}{self.host}:{self.port}/{self.rtsp_path}"

    def problem(self):
        import re
        if self.file: return None if Path(self.file).exists() else "Файл видео не найден"
        if not self.host: return "Введите IP-адрес камеры"
        if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9.-]*", self.host): return "В поле IP нужен только адрес, например 192.168.1.64"
        return None


@dataclass
class Options:
    theme: str = "auto"
    alarm_excess: bool = True
    alarm_camera: bool = True
    alarm_hours: bool = False
    work_from: int = 8
    work_to: int = 20
    sound: bool = True
    clips: bool = False
    whatsapp: str = ""
    web: bool = False
    web_key: str = ""
    daily_report: bool = True
    last_report: str = ""
    pin: str = ""
    collect: bool = False
    invoice: int = 0
    model: str = ""


class Settings:
    def __init__(self, folder):
        self.path = Path(folder) / "settings.json"
        self.options, self.cameras = Options(), []
        try: raw = json.loads(self.path.read_text("utf-8"))
        except (OSError, ValueError): raw = {}
        self._fill(self.options, raw.get("options", {}))
        for c in raw.get("cameras", [])[:4]:
            cam = Camera()
            line = c.pop("line", {})
            self._fill(cam, c)
            cam.password = unlock_text(c.get("password", ""))
            try: cam.line = Line(**line)
            except TypeError: pass
            self.cameras.append(cam)
        if not self.options.web_key: self.options.web_key = secrets.token_urlsafe(9)

    @staticmethod
    def _fill(obj, raw):
        for f in fields(obj):
            old = getattr(obj, f.name)
            v = raw.get(f.name, old)
            if isinstance(v, type(old)) or (isinstance(old, float) and isinstance(v, int)): setattr(obj, f.name, v)

    def save(self):
        cams = []
        for c in self.cameras:
            d = asdict(c)
            d["password"] = lock_text(c.password)
            cams.append(d)
        tmp = self.path.with_suffix(".tmp")
        tmp.write_text(json.dumps({"options": asdict(self.options), "cameras": cams}, ensure_ascii=False, indent=1), "utf-8")
        tmp.replace(self.path)

    def set_pin(self, pin):
        if not pin: self.options.pin = ""
        else:
            salt = secrets.token_hex(8)
            self.options.pin = salt + ":" + hashlib.pbkdf2_hmac("sha256", pin.encode(), salt.encode(), 200_000).hex()
        self.save()

    def check_pin(self, pin):
        salt, _, want = self.options.pin.partition(":")
        return secrets.compare_digest(hashlib.pbkdf2_hmac("sha256", pin.encode(), salt.encode(), 200_000).hex(), want)


class Db:
    COLUMNS = "id,time,day,hour,kind,out,qty,auto,photo,invoice,edited,camera"

    def __init__(self, folder):
        self.lock = threading.RLock()
        self.folder = Path(folder)
        self.con = sqlite3.connect(self.folder / "counter.db", check_same_thread=False)
        self.con.row_factory = sqlite3.Row
        self.con.executescript("""
            CREATE TABLE IF NOT EXISTS events(id INTEGER PRIMARY KEY, time REAL, day TEXT, hour INTEGER, kind TEXT, out INTEGER,
                qty INTEGER, auto INTEGER, photo TEXT, invoice INTEGER, edited INTEGER DEFAULT 0, camera TEXT DEFAULT '');
            CREATE INDEX IF NOT EXISTS events_day ON events(day, kind);
            CREATE TABLE IF NOT EXISTS invoices(id INTEGER PRIMARY KEY, time REAL, title TEXT, boxes INTEGER, sacks INTEGER, closed INTEGER DEFAULT 0);
            CREATE TABLE IF NOT EXISTS checks(day TEXT PRIMARY KEY, n INTEGER);""")

    def _all(self, sql, *args):
        with self.lock: return self.con.execute(sql, args).fetchall()

    def _run(self, sql, *args):
        with self.lock, self.con: return self.con.execute(sql, args).lastrowid

    def add(self, kind, out, qty, auto, photo="", invoice=0, camera="", at=None):
        at = at or datetime.now()
        return self._run("INSERT INTO events(time,day,hour,kind,out,qty,auto,photo,invoice,camera) VALUES(?,?,?,?,?,?,?,?,?,?)",
                         at.timestamp(), at.date().isoformat(), at.hour, kind, int(out), qty, int(auto), photo, invoice, camera)

    def correct(self, id_, qty, out):
        self._run("UPDATE events SET qty=?, out=?, edited=1 WHERE id=?", qty, int(out), id_)

    def total(self, start, end, kind, out):
        return self._all("SELECT COALESCE(SUM(qty),0) n FROM events WHERE day BETWEEN ? AND ? AND kind=? AND out=?",
                         start.isoformat(), end.isoformat(), kind, int(out))[0]["n"]

    def today(self, kind, out): return self.total(date.today(), date.today(), kind, out)

    def events(self, start, end, kind=None, search="", limit=500):
        sql = f"SELECT {','.join('e.' + c for c in self.COLUMNS.split(','))}, COALESCE(i.title,'') title FROM events e LEFT JOIN invoices i ON i.id=e.invoice WHERE e.day BETWEEN ? AND ?"
        args = [start.isoformat(), end.isoformat()]
        if kind: sql += " AND e.kind=?"; args.append(kind)
        rows = self._all(sql + " ORDER BY e.time DESC, e.id DESC", *args)
        s = search.strip().lower()  # SQLite не сравнивает русские буквы без учёта регистра.
        if s: rows = [r for r in rows if s in f"{r['title']} {r['camera']} {datetime.fromtimestamp(r['time']):%H:%M}".lower()]
        return rows[:limit]

    def by_hour(self, day, kind, out):
        got = {r["hour"]: r["n"] for r in self._all("SELECT hour, SUM(qty) n FROM events WHERE day=? AND kind=? AND out=? GROUP BY hour", day.isoformat(), kind, int(out))}
        return [got.get(h, 0) for h in range(24)]

    def by_day(self, start, end, kind, out):
        got = {r["day"]: r["n"] for r in self._all("SELECT day, SUM(qty) n FROM events WHERE day BETWEEN ? AND ? AND kind=? AND out=? GROUP BY day", start.isoformat(), end.isoformat(), kind, int(out))}
        days = [start + timedelta(i) for i in range((end - start).days + 1)]
        return [(d, got.get(d.isoformat(), 0)) for d in days]

    def by_title(self, start, end):
        """Чистый вывоз по каждому товару из накладных: (название, коробки, мешки)."""
        got = {}
        for r in self._all("SELECT i.title t, e.kind k, SUM(CASE WHEN e.out=1 THEN e.qty ELSE -e.qty END) n FROM events e JOIN invoices i ON i.id=e.invoice WHERE e.day BETWEEN ? AND ? GROUP BY i.title, e.kind", start.isoformat(), end.isoformat()):
            got.setdefault(r["t"], {})[r["k"]] = r["n"]
        return [(t, v.get(BOX, 0), v.get(SACK, 0)) for t, v in sorted(got.items())]

    def add_invoice(self, title, boxes, sacks):
        return self._run("INSERT INTO invoices(time,title,boxes,sacks) VALUES(?,?,?,?)", datetime.now().timestamp(), title, boxes, sacks)

    def close_invoice(self, id_, closed=True): self._run("UPDATE invoices SET closed=? WHERE id=?", int(closed), id_)

    def invoices(self): return self._all("SELECT * FROM invoices ORDER BY closed, id DESC LIMIT 300")

    def invoice(self, id_):
        rows = self._all("SELECT * FROM invoices WHERE id=? AND closed=0", id_) if id_ else []
        return rows[0] if rows else None

    def shipped(self, invoice, kind):
        return self._all("SELECT COALESCE(SUM(CASE WHEN out=1 THEN qty ELSE -qty END),0) n FROM events WHERE invoice=? AND kind=?", invoice, kind)[0]["n"]

    def checks(self, day):
        rows = self._all("SELECT n FROM checks WHERE day=?", day.isoformat())
        return rows[0]["n"] if rows else 0

    def set_checks(self, day, n): self._run("INSERT INTO checks VALUES(?,?) ON CONFLICT(day) DO UPDATE SET n=excluded.n", day.isoformat(), n)

    def backup(self, target):
        with tempfile.TemporaryDirectory() as t:
            copy = sqlite3.connect(Path(t) / "counter.db")
            with self.lock: self.con.backup(copy)
            copy.close()
            with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as z:
                z.write(Path(t) / "counter.db", "counter.db")
                for p in (self.folder / "photos").glob("*.jpg"): z.write(p, "photos/" + p.name)

    def restore(self, source):
        with zipfile.ZipFile(source) as z, tempfile.TemporaryDirectory() as t:
            if "counter.db" not in z.namelist(): raise ValueError("Это не резервная копия Счётчик Pro")
            fresh = Path(t) / "counter.db"
            fresh.write_bytes(z.read("counter.db"))
            src = sqlite3.connect(fresh)
            try:
                names = {r[0] for r in src.execute("SELECT name FROM sqlite_master WHERE type='table'")}
                if not {"events", "invoices", "checks"} <= names or src.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
                    raise ValueError("Файл копии повреждён")
                with self.lock: src.backup(self.con)
            finally: src.close()
            for n in z.namelist():
                name = Path(n).name  # Берём только имя, чтобы файл не вышел из папки.
                if n.startswith("photos/") and name.endswith(".jpg"): (self.folder / "photos" / name).write_bytes(z.read(n))


def summary(db, day=None):
    day = day or date.today()
    return {k: (db.total(day, day, k, False), db.total(day, day, k, True)) for k in KINDS}


def day_text(db, day=None):
    day = day or date.today()
    s = summary(db, day)
    return (f"Итог за {day:%d.%m.%Y}\nВошли: {s[PERSON][0]}, вышли: {s[PERSON][1]}\n"
            f"Коробки: вывезли {s[BOX][1]}, вернули {s[BOX][0]}\nМешки: вывезли {s[SACK][1]}, вернули {s[SACK][0]}")
