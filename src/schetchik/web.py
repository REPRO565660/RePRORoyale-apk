"""Страница со счётом для телефона в той же сети. Только просмотр."""
import html
import secrets
import socket
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

from .counting import BOX, PERSON, SACK
from .storage import summary

PORT = 8765


def address():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("192.0.2.1", 9))  # Пакеты не отправляются, узнаём только свой адрес.
        return s.getsockname()[0]
    except OSError: return "127.0.0.1"
    finally: s.close()


class WebView:
    def __init__(self, db, key, status, port=PORT):
        class Page(BaseHTTPRequestHandler):
            timeout = 10

            def do_GET(self):
                given = parse_qs(urlsplit(self.path).query).get("k", [""])[0]
                if not secrets.compare_digest(given.encode(), key.encode()): return self.send_error(403)
                s = summary(db)
                inside = max(0, s[PERSON][0] - s[PERSON][1])
                card = lambda t, n: f"<div><b>{n}</b>{t}</div>"
                cams = "".join(f"<p>{html.escape(n)}: {html.escape(t)}</p>" for n, t in status())
                body = f"""<!DOCTYPE html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><meta http-equiv="refresh" content="5"><title>Счётчик Pro</title>
<style>:root{{color-scheme:light dark}}body{{margin:0;padding:22px;font:17px system-ui;background:light-dark(#f5f5f7,#000);color:light-dark(#101012,#f2f2f4)}}h1{{font-weight:400;font-size:32px}}section{{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;padding:18px;margin:12px 0;border-radius:22px;background:light-dark(#fff,#1c1c1f)}}b{{display:block;font-size:36px}}</style>
<h1>Сегодня</h1><section>{card('Вошли', s[PERSON][0])}{card('Вышли', s[PERSON][1])}{card('Внутри', inside)}</section>
<section>{card('Коробок вывезли', s[BOX][1])}{card('Мешков вывезли', s[SACK][1])}{card('Вернули', s[BOX][0] + s[SACK][0])}</section>{cams}</html>""".encode()
                self.send_response(200)
                for k, v in (("Content-Type", "text/html; charset=utf-8"), ("Content-Length", str(len(body))), ("Cache-Control", "no-store"), ("Referrer-Policy", "no-referrer")): self.send_header(k, v)
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *a): pass
        self.server = ThreadingHTTPServer(("0.0.0.0", port), Page)
        self.server.daemon_threads = True
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def close(self): self.server.shutdown(); self.server.server_close()
