"""SQLite: камеры, сценарии слайд-шоу, настройки, пользователи."""
import hashlib, json, os, secrets, sqlite3, time
from . import secure

ROLES = {"admin": "Администратор", "operator": "Оператор", "viewer": "Наблюдатель"}
# что разрешено роли: live, slides, archive, shot, cams, users, settings, events
PERMS = {"admin": {"live", "slides", "archive", "shot", "cams", "users", "settings", "events"},
         "operator": {"live", "slides", "archive", "shot", "events"},
         "viewer": {"live", "slides"}}


def data_dir():
    base = os.environ.get("SMARTSHOP_DATA") or os.path.join(os.path.expanduser("~"), ".smartshop")
    os.makedirs(base, exist_ok=True)
    return base


PRESETS = [
    {"name": "Обзор всего магазина", "mode": "group", "interval": 8, "random": False, "keywords": [], "steps": [],
     "schedule": {"enabled": False, "start": "08:00", "end": "22:00"}},
    {"name": "Контроль кассы", "mode": "auto", "interval": 6, "random": False, "keywords": ["касс"], "steps": [],
     "schedule": {"enabled": False, "start": "08:00", "end": "22:00"}},
    {"name": "Контроль склада", "mode": "auto", "interval": 6, "random": False, "keywords": ["склад"], "steps": [],
     "schedule": {"enabled": False, "start": "08:00", "end": "22:00"}},
    {"name": "Вход и выход", "mode": "mixed", "interval": 5, "random": False, "keywords": ["вход", "выход", "улиц"], "steps": [],
     "schedule": {"enabled": False, "start": "08:00", "end": "22:00"}},
    {"name": "Ночной мониторинг", "mode": "auto", "interval": 15, "random": True, "keywords": [], "steps": [],
     "schedule": {"enabled": False, "start": "22:00", "end": "06:00"}},
]

DEMO = [("Зал 1", "Зал"), ("Зал 2", "Зал"), ("Касса 1", "Касса"), ("Касса 2", "Касса"),
        ("Склад А", "Склад"), ("Склад Б", "Склад"), ("Вход", "Вход"), ("Парковка", "Вход")]


class DB:
    def __init__(self, path=None, shared=False):
        self.path = path or os.path.join(data_dir(), "smartshop.db")
        self.c = sqlite3.connect(self.path, check_same_thread=not shared, timeout=10)
        self.c.row_factory = sqlite3.Row
        self.c.execute("PRAGMA journal_mode=WAL")
        self.c.executescript("""
        CREATE TABLE IF NOT EXISTS cameras(id INTEGER PRIMARY KEY, name TEXT, url TEXT, proto TEXT DEFAULT 'RTSP',
            grp TEXT DEFAULT '', user TEXT DEFAULT '', pwd TEXT DEFAULT '', enabled INTEGER DEFAULT 1);
        CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY, value TEXT);
        CREATE TABLE IF NOT EXISTS scenarios(id INTEGER PRIMARY KEY, name TEXT UNIQUE, data TEXT);
        CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY, name TEXT UNIQUE, salt BLOB, hash BLOB, role TEXT);
        CREATE TABLE IF NOT EXISTS events(id INTEGER PRIMARY KEY, ts REAL, level TEXT, kind TEXT, cam_id INTEGER, cam TEXT, text TEXT);
        CREATE INDEX IF NOT EXISTS ev_ts ON events(ts);
        """)
        try:
            self.c.execute("ALTER TABLE cameras ADD COLUMN rec TEXT DEFAULT 'off'")
            self.c.commit()
        except sqlite3.OperationalError:
            pass
        for r in self.c.execute("SELECT id,pwd FROM cameras").fetchall():  # миграция: шифруем старые пароли
            if r["pwd"] and not r["pwd"].startswith(("dpapi1:", "fernet1:")):
                self.c.execute("UPDATE cameras SET pwd=? WHERE id=?", (secure.encrypt(r["pwd"], os.path.dirname(self.path)), r["id"]))
        self.c.commit()
        if self.get("seeded") is None:
            for i, (n, g) in enumerate(DEMO, 1):
                self.add_camera({"name": n, "url": f"demo://{i}", "proto": "Демо", "grp": g})
            for p in PRESETS:
                self.save_scenario(p["name"], p)
            self.set("seeded", "1")

    # настройки
    def get(self, key, default=None):
        r = self.c.execute("SELECT value FROM settings WHERE key=?", (key,)).fetchone()
        return json.loads(r[0]) if r else default

    def set(self, key, value):
        self.c.execute("INSERT OR REPLACE INTO settings VALUES(?,?)", (key, json.dumps(value)))
        self.c.commit()

    # камеры
    def cameras(self, only_enabled=False):
        q = "SELECT * FROM cameras" + (" WHERE enabled=1" if only_enabled else "") + " ORDER BY id"
        out = [dict(r) for r in self.c.execute(q)]
        for c in out:
            c["pwd"] = secure.decrypt(c["pwd"], os.path.dirname(self.path))
        return out

    def _enc(self, pwd):
        return secure.encrypt(pwd, os.path.dirname(self.path))

    def add_camera(self, d):
        cur = self.c.execute("INSERT INTO cameras(name,url,proto,grp,user,pwd,enabled,rec) VALUES(?,?,?,?,?,?,?,?)",
                             (d.get("name", ""), d.get("url", ""), d.get("proto", "RTSP"), d.get("grp", ""),
                              d.get("user", ""), self._enc(d.get("pwd", "")), int(d.get("enabled", 1)), d.get("rec", "off")))
        self.c.commit()
        return cur.lastrowid

    def update_camera(self, cid, d):
        self.c.execute("UPDATE cameras SET name=?,url=?,proto=?,grp=?,user=?,pwd=?,enabled=?,rec=? WHERE id=?",
                       (d["name"], d["url"], d["proto"], d["grp"], d["user"], self._enc(d["pwd"]), int(d["enabled"]), d.get("rec", "off"), cid))
        self.c.commit()

    def delete_camera(self, cid):
        self.c.execute("DELETE FROM cameras WHERE id=?", (cid,))
        self.c.commit()

    def groups(self):
        return sorted({c["grp"] for c in self.cameras() if c["grp"]})

    # сценарии
    def scenarios(self):
        return [dict(json.loads(r["data"]), name=r["name"]) for r in self.c.execute("SELECT * FROM scenarios ORDER BY id")]

    def save_scenario(self, name, data):
        self.c.execute("INSERT OR REPLACE INTO scenarios(id,name,data) VALUES((SELECT id FROM scenarios WHERE name=?),?,?)",
                       (name, name, json.dumps(data, ensure_ascii=False)))
        self.c.commit()

    def delete_scenario(self, name):
        self.c.execute("DELETE FROM scenarios WHERE name=?", (name,))
        self.c.commit()

    # пользователи (пароль хранится только в виде PBKDF2)
    @staticmethod
    def _hash(pw, salt):
        return hashlib.pbkdf2_hmac("sha256", pw.encode(), salt, 200_000)

    def has_users(self):
        return self.c.execute("SELECT COUNT(*) FROM users").fetchone()[0] > 0

    def create_user(self, name, pw, role="admin"):
        salt = secrets.token_bytes(16)
        self.c.execute("INSERT INTO users(name,salt,hash,role) VALUES(?,?,?,?)", (name, salt, self._hash(pw, salt), role))
        self.c.commit()

    def check_user(self, name, pw):
        """Возвращает {"id","name","role"} или None."""
        r = self.c.execute("SELECT * FROM users WHERE name=?", (name,)).fetchone()
        if r and secrets.compare_digest(r["hash"], self._hash(pw, r["salt"])):
            return {"id": r["id"], "name": r["name"], "role": r["role"]}
        return None

    def users(self):
        return [dict(r) for r in self.c.execute("SELECT id,name,role FROM users ORDER BY id")]

    def set_password(self, uid, pw):
        salt = secrets.token_bytes(16)
        self.c.execute("UPDATE users SET salt=?, hash=? WHERE id=?", (salt, self._hash(pw, salt), uid))
        self.c.commit()

    def set_role(self, uid, role):
        self.c.execute("UPDATE users SET role=? WHERE id=?", (role, uid))
        self.c.commit()

    def delete_user(self, uid):
        self.c.execute("DELETE FROM users WHERE id=?", (uid,))
        self.c.commit()

    def admins(self):
        return self.c.execute("SELECT COUNT(*) FROM users WHERE role='admin'").fetchone()[0]

    # журнал событий
    def log(self, kind, text, cam=None, level="info", ts=None):
        cid, cname = (cam["id"], cam["name"]) if cam else (None, "")
        self.c.execute("INSERT INTO events(ts,level,kind,cam_id,cam,text) VALUES(?,?,?,?,?,?)",
                       (ts or time.time(), level, kind, cid, cname, text))
        self.c.commit()

    def events(self, day=None, kind=None, limit=500):
        q, a = "SELECT * FROM events WHERE 1=1", []
        if day:
            t0 = time.mktime(time.strptime(day, "%Y-%m-%d"))
            q += " AND ts>=? AND ts<?"
            a += [t0, t0 + 86400]
        if kind:
            q += " AND kind=?"
            a.append(kind)
        q += " ORDER BY ts DESC LIMIT ?"
        a.append(limit)
        return [dict(r) for r in self.c.execute(q, a)]

    def purge_events(self, days):
        n = self.c.execute("DELETE FROM events WHERE ts<?", (time.time() - days * 86400,)).rowcount
        self.c.commit()
        return n
