"""Сервер для приложения Android (FastAPI). Работает в фоне внутри программы или отдельно (run_server.py).

Безопасность:
- вход по имени и паролю, дальше подписанный токен на 12 часов (HMAC-SHA256);
- роль проверяется в базе при каждом запросе (удалили пользователя: токен перестаёт работать);
- после 5 неверных паролей с одного адреса вход закрыт на 30 секунд;
- HTTPS с собственным сертификатом, отпечаток показывается в программе (приложение запоминает его);
- пароли камер наружу никогда не отдаются: видео с камер идёт через этот сервер.
"""
import base64, hashlib, hmac, ipaddress, json, os, re, secrets, socket, subprocess, sys, threading, time

from fastapi import Depends, FastAPI, HTTPException, Query, Request
from fastapi.responses import FileResponse, Response, StreamingResponse
from pydantic import BaseModel

from .db import DB, PERMS, ROLES, data_dir
from .recorder import CREATE_NO_WINDOW, cam_dir, find_ffmpeg, source_args

TOKEN_TTL = 12 * 3600
MAX_STREAMS = 8


# ---------- токены ----------
def _secret(db):
    s = db.get("api_secret")
    if not s:
        s = secrets.token_hex(32)
        db.set("api_secret", s)
    return s.encode()


def make_token(db, user):
    body = base64.urlsafe_b64encode(json.dumps({"i": user["id"], "e": int(time.time()) + TOKEN_TTL}).encode()).decode().rstrip("=")
    sig = hmac.new(_secret(db), body.encode(), hashlib.sha256).hexdigest()
    return f"{body}.{sig}"


def read_token(db, token):
    try:
        body, sig = token.split(".")
        good = hmac.new(_secret(db), body.encode(), hashlib.sha256).hexdigest()
        if not hmac.compare_digest(sig, good):
            return None
        d = json.loads(base64.urlsafe_b64decode(body + "=" * (-len(body) % 4)))
        return d["i"] if d["e"] > time.time() else None
    except Exception:
        return None


# ---------- сертификат ----------
def local_ips():
    ips = set()
    try:
        for r in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ips.add(r[4][0])
    except OSError:
        pass
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("10.255.255.255", 1))
        ips.add(s.getsockname()[0])
        s.close()
    except OSError:
        pass
    return sorted(i for i in ips if not i.startswith("127."))


def ensure_cert(folder=None):
    """Создаёт самоподписанный сертификат (если нет). Возвращает (crt, key, отпечаток SHA-256)."""
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import NameOID
    import datetime
    folder = folder or data_dir()
    crt, key = os.path.join(folder, "server.crt"), os.path.join(folder, "server.key")
    if not (os.path.exists(crt) and os.path.exists(key)):
        k = ec.generate_private_key(ec.SECP256R1())
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "Smart Shop CCTV Pro")])
        san = [x509.DNSName("localhost"), x509.IPAddress(ipaddress.ip_address("127.0.0.1"))]
        for ip in local_ips():
            san.append(x509.IPAddress(ipaddress.ip_address(ip)))
        now = datetime.datetime.now(datetime.timezone.utc)
        c = (x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(k.public_key())
             .serial_number(x509.random_serial_number()).not_valid_before(now - datetime.timedelta(days=1))
             .not_valid_after(now + datetime.timedelta(days=3650))
             .add_extension(x509.SubjectAlternativeName(san), False).sign(k, hashes.SHA256()))
        with open(key, "wb") as f:
            f.write(k.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
        try:
            os.chmod(key, 0o600)
        except OSError:
            pass
        with open(crt, "wb") as f:
            f.write(c.public_bytes(serialization.Encoding.PEM))
    from cryptography import x509 as _x
    cert = _x.load_pem_x509_certificate(open(crt, "rb").read())
    fp = hashlib.sha256(cert.public_bytes(serialization.Encoding.DER)).hexdigest().upper()
    return crt, key, ":".join(fp[i:i + 2] for i in range(0, len(fp), 2))


# ---------- приложение ----------
class LoginBody(BaseModel):
    name: str
    password: str


def create_app(db_path):
    app = FastAPI(title="Smart Shop CCTV Pro API", docs_url=None, redoc_url=None, openapi_url=None)
    db = DB(db_path, shared=True)
    lock = threading.Lock()
    fails = {}      # ip -> (число, до какого времени закрыт)
    streams = {"n": 0}

    def user_from(request: Request, token: str = ""):
        h = request.headers.get("authorization", "")
        tok = h[7:] if h.lower().startswith("bearer ") else token
        with lock:
            uid = read_token(db, tok) if tok else None
            u = None
            if uid:
                r = db.c.execute("SELECT id,name,role FROM users WHERE id=?", (uid,)).fetchone()
                u = dict(r) if r else None
        if not u:
            raise HTTPException(401, "Нужен вход")
        return u

    def need(perm):
        def dep(request: Request, token: str = Query("")):
            u = user_from(request, token)
            if perm not in PERMS.get(u["role"], set()):
                raise HTTPException(403, "Нет прав")
            return u
        return dep

    def cam_by_id(cid):
        with lock:
            for c in db.cameras(only_enabled=True):
                if c["id"] == cid:
                    return c
        raise HTTPException(404, "Камера не найдена")

    @app.get("/api/ping")
    def ping():
        return {"app": "Smart Shop CCTV Pro", "api": 1}

    @app.post("/api/login")
    def login(body: LoginBody, request: Request):
        ip = request.client.host if request.client else "?"
        n, until = fails.get(ip, (0, 0))
        if until > time.time():
            raise HTTPException(429, f"Слишком много попыток. Подождите {int(until - time.time())} сек.")
        with lock:
            u = db.check_user(body.name.strip(), body.password)
            if u:
                fails.pop(ip, None)
                db.log("login", f"Вход с телефона: {u['name']} ({ip})")
                return {"token": make_token(db, u), "name": u["name"], "role": u["role"],
                        "role_name": ROLES.get(u["role"], ""), "perms": sorted(PERMS.get(u["role"], []))}
            n += 1
            db.log("login", f"Неверный пароль с телефона для «{body.name[:30]}» ({ip})", level="warn")
        fails[ip] = (n, time.time() + 30 if n >= 5 else 0)
        if n >= 5:
            fails[ip] = (0, time.time() + 30)
        raise HTTPException(401, "Неверное имя или пароль")

    @app.get("/api/me")
    def me(u=Depends(need("live"))):
        return {"name": u["name"], "role": u["role"], "role_name": ROLES.get(u["role"], ""), "perms": sorted(PERMS.get(u["role"], []))}

    @app.get("/api/cameras")
    def cameras(u=Depends(need("live"))):
        with lock:
            cams = db.cameras(only_enabled=True)
        return [{"id": c["id"], "name": c["name"], "group": c["grp"], "rec": c.get("rec", "off")} for c in cams]

    @app.get("/api/scenarios")
    def scenarios(u=Depends(need("slides"))):
        with lock:
            return db.scenarios()

    def grab_frame(cam):
        ff = find_ffmpeg()
        if not ff:
            raise HTTPException(503, "FFmpeg не найден")
        src, _ = source_args(cam)
        cmd = [ff, "-hide_banner", "-loglevel", "error", *src, "-frames:v", "1", "-vf", "scale=960:-2", "-q:v", "5", "-f", "image2pipe", "-vcodec", "mjpeg", "-"]
        try:
            r = subprocess.run(cmd, capture_output=True, timeout=15, creationflags=CREATE_NO_WINDOW)
        except subprocess.TimeoutExpired:
            raise HTTPException(504, "Камера не отвечает")
        if not r.stdout:
            raise HTTPException(502, "Нет изображения с камеры")
        return r.stdout

    @app.get("/api/cameras/{cid}/snapshot.jpg")
    def snapshot(cid: int, u=Depends(need("live"))):
        return Response(grab_frame(cam_by_id(cid)), media_type="image/jpeg", headers={"Cache-Control": "no-store"})

    @app.get("/api/cameras/{cid}/stream.mjpg")
    def stream(cid: int, fps: int = Query(5, ge=1, le=15), u=Depends(need("live"))):
        cam = cam_by_id(cid)
        ff = find_ffmpeg()
        if not ff:
            raise HTTPException(503, "FFmpeg не найден")
        if streams["n"] >= MAX_STREAMS:
            raise HTTPException(503, "Слишком много потоков")
        src, _ = source_args(cam)
        cmd = [ff, "-hide_banner", "-loglevel", "error", *src, "-vf", f"fps={fps},scale=960:-2", "-q:v", "6", "-f", "mpjpeg", "-boundary_tag", "frame", "-"]
        p = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, creationflags=CREATE_NO_WINDOW)
        streams["n"] += 1

        def gen():
            try:
                while True:
                    chunk = p.stdout.read(16384)
                    if not chunk:
                        break
                    yield chunk
            finally:
                p.kill()
                streams["n"] -= 1

        return StreamingResponse(gen(), media_type="multipart/x-mixed-replace;boundary=frame")

    def rec_root():
        with lock:
            g = db.get
            return g("rec_dir") or os.path.join(os.path.dirname(db.path), "archive")

    @app.get("/api/archive")
    def archive(cam: int, day: str = Query(..., pattern=r"^\d{4}-\d{2}-\d{2}$"), u=Depends(need("archive"))):
        c = cam_by_id(cam)
        d = cam_dir(rec_root(), c)
        out = []
        if os.path.isdir(d):
            for f in sorted(os.listdir(d)):
                m = re.match(r"(\d{4}-\d{2}-\d{2})_(\d{2})-(\d{2})-(\d{2})\.mp4$", f)
                if m and m.group(1) == day:
                    out.append({"file": f, "time": f"{m.group(2)}:{m.group(3)}:{m.group(4)}", "size": os.path.getsize(os.path.join(d, f))})
        return out

    @app.get("/api/archive/file/{cam}/{name}")
    def archive_file(cam: int, name: str, u=Depends(need("archive"))):
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2}\.mp4", name):
            raise HTTPException(400, "Неверное имя файла")
        p = os.path.join(cam_dir(rec_root(), cam_by_id(cam)), name)
        if not os.path.isfile(p):
            raise HTTPException(404, "Файла нет")
        return FileResponse(p, media_type="video/mp4")  # поддерживает перемотку (Range)

    @app.get("/api/events")
    def events(day: str = Query("", pattern=r"^(\d{4}-\d{2}-\d{2})?$"), kind: str = "", limit: int = Query(200, ge=1, le=500), u=Depends(need("events"))):
        with lock:
            rows = db.events(day or None, kind or None, limit)
        return [{"time": time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(e["ts"])), "kind": e["kind"], "level": e["level"],
                 "cam_id": e["cam_id"], "cam": e["cam"], "text": e["text"]} for e in rows]

    return app


# ---------- запуск ----------
class ApiServer:
    """Запуск и остановка сервера в отдельном потоке."""

    def __init__(self, db_path):
        self.db_path = db_path
        self.server = None
        self.thread = None
        self.error = ""
        self.fingerprint = ""

    @property
    def running(self):
        return bool(self.thread and self.thread.is_alive())

    def start(self, port=8443, https=True, host="0.0.0.0"):
        import uvicorn
        if self.running:
            return
        self.error = ""
        kw = {}
        if https:
            crt, key, self.fingerprint = ensure_cert(os.path.dirname(self.db_path))
            kw = {"ssl_certfile": crt, "ssl_keyfile": key}
        cfg = uvicorn.Config(create_app(self.db_path), host=host, port=port, log_level="warning", **kw)
        self.server = uvicorn.Server(cfg)

        def run():
            try:
                self.server.run()
            except BaseException as e:  # порт занят и т.п.
                self.error = str(e)

        self.thread = threading.Thread(target=run, daemon=True)
        self.thread.start()
        for _ in range(50):
            if self.server.started or not self.thread.is_alive():
                break
            time.sleep(0.1)
        if not self.server.started and not self.error:
            self.error = "Сервер не запустился (возможно, порт занят)"

    def stop(self):
        if self.server:
            self.server.should_exit = True
        if self.thread:
            self.thread.join(timeout=5)
        self.thread = None
