"""Полная проверка: две камеры, подсчёт, накладная, тревога с видео, все экраны."""
import os, sys, time
from datetime import date
from pathlib import Path
ROOT = Path(__file__).parent.parent
sys.path.insert(0, str(ROOT / "src"))
from PySide6.QtCore import QPointF, Qt
from PySide6.QtTest import QTest
from PySide6.QtWidgets import QApplication
from schetchik import report, ui
from schetchik.counting import *
from schetchik.storage import Camera, data_dir
from schetchik.vision import DENIED, LIVE, resource

def test_everything(tmp_path):
    os.environ["SCHETCHIK_DATA"] = str(tmp_path / "Данные")
    video, shots = os.environ["PEOPLE"], ROOT / "shots"
    shots.mkdir(exist_ok=True)
    app = QApplication.instance() or QApplication([]); app.setStyle("Fusion")
    w = ui.MainWindow(data_dir()); w.show()
    down = Line(.5, .03, .5, .97)
    smart = resource("efficientdet_lite0.tflite").exists()
    assert smart or not os.environ.get("CI"), "Нет модели людей"
    s = w.settings; s.options.collect = s.options.clips = s.options.web = True; s.options.theme = "light"
    rtsp = os.environ.get("RTSP")
    if rtsp:
        s.cameras.append(Camera(name="Дверь", host="127.0.0.1", port=8554, user="admin", password="Test#1234", path="cam", overhead=not smart, sensitivity=.5 if smart else 1, line=down))
        s.cameras.append(Camera(name="Неверный пароль", host="127.0.0.1", port=8554, user="admin", password="bad", path="cam"))
    else: s.cameras.append(Camera(name="Дверь", file=video, overhead=not smart, sensitivity=.5 if smart else 1, line=down))
    s.cameras.append(Camera(name="Склад", file=video, overhead=True, sensitivity=1, line=down))
    w.serve(); w.paint(); w.restart()
    def shot(n): QTest.qWait(400); w.grab().save(str(shots / f"{n}.png"))
    QTest.qWait(14000); door, store = w.workers[0], w.workers[-1]
    assert door.state == LIVE, door.message
    assert store.state == LIVE and not door.warning
    if rtsp: assert w.workers[1].state == DENIED
    shot("1-video"); QTest.qWait(45000)
    n = {c: sum(e["qty"] for e in w.db.events(date.today(), date.today()) if e["camera"] == c) for c in ("Дверь", "Склад")}
    print("RESULT", n, "fps", door.fps, store.fps, "smart", smart)
    assert all(n.values())
    v = w.pages[0].tiles[0]; w.pages[0].edit(v[0], v[1], v[3]); shot("2-line")
    r = v[1].area(); QTest.mousePress(v[1], Qt.LeftButton, pos=r.center().toPoint()); QTest.mouseMove(v[1], (r.center() + QPointF(60, 0)).toPoint()); QTest.mouseRelease(v[1], Qt.LeftButton)
    assert v[1].draft.ax > .5; w.pages[0].normal(v[0], v[1], v[3])
    s.options.invoice = w.db.add_invoice("Сахар, накладная 118", 1, 0); w.go(1)
    w.manual(BOX, True); w.manual(BOX, True); w.manual(SACK, True); shot("3-cargo")
    for _ in range(60):
        QTest.qWait(1000); clips = list((w.folder / "clips").glob("*.mp4"))
        if clips: break
    QTest.qWait(1000); assert clips and clips[0].stat().st_size > 20000
    assert all(e["photo"] for e in w.db.events(date.today(), date.today(), BOX)) and not any(e["photo"] for e in w.db.events(date.today(), date.today(), PERSON))
    s.options.theme = "dark"; w.paint(); w.go(2); shot("4-report")
    w.go(3); t = w.pages[3]; assert t.photo; a = t.view.area()
    QTest.mousePress(t.view, Qt.LeftButton, pos=(a.topLeft() + QPointF(80, 80)).toPoint()); QTest.mouseMove(t.view, (a.topLeft() + QPointF(260, 220)).toPoint()); QTest.mouseRelease(t.view, Qt.LeftButton)
    assert len(t.view.marks) == 1; shot("5-train"); p = t.photo; t.done(); assert p.with_suffix(".txt").read_text().startswith("BOX 0.")
    w.go(4); shot("6-settings"); w.go(0); shot("7-video-dark")
    import urllib.request; assert "Вошли" in urllib.request.urlopen(f"http://127.0.0.1:8765/?k={s.options.web_key}").read().decode()
    for f, name in ((report.excel, "r.xlsx"), (report.pdf, "r.pdf")): f(w.db, date.today(), date.today(), tmp_path / name); assert (tmp_path / name).stat().st_size > 2000
    w.leave(); assert not any(t.is_alive() for x in w.workers for t in x.threads)
