"""Сервер без окна (для компьютера, который только пишет и раздаёт видео): python run_server.py [порт] [--http]
Запись камер включается так же, как в программе (режим камеры). Пользователи создаются в программе с окном."""
import os, sys, time
from smartshop.api import ApiServer
from smartshop.db import DB
from smartshop.recorder import RecordingManager

port = int(next((a for a in sys.argv[1:] if a.isdigit()), 8443))
https = "--http" not in sys.argv
db = DB()
if not db.has_users():
    sys.exit("Сначала запустите программу с окном (run.py) и создайте администратора.")
rec = RecordingManager(db)
rec.sync()
api = ApiServer(db.path)
api.start(port, https)
if not api.running:
    sys.exit("Сервер не запустился: " + api.error)
print(f"Сервер работает на порту {port} ({'HTTPS' if https else 'HTTP'}).")
if https:
    print("Отпечаток сертификата:", api.fingerprint)
try:
    while True:
        time.sleep(5)
        while not rec.events.empty():
            t, kind, text, cam, level = rec.events.get()
            db.log(kind, text, cam, level, ts=t)
except KeyboardInterrupt:
    api.stop()
    rec.stop_all()
