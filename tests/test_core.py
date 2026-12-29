import sys, time, urllib.request, urllib.error
from datetime import date, datetime, timedelta
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent.parent / "src"))
import numpy as np, pytest
from schetchik.counting import *
from schetchik.storage import Camera, Db, Settings
from schetchik import report, web

man = lambda x, y: Box(x - .05, y - .1, x + .05, y + .1)

def run(n, at, line=Line()):
    t, ev = Tracker(), []
    for f in range(n): ev += t.update(at(f), f * .1, line, 1.78)
    return sum(o for o, _ in ev), sum(not o for o, _ in ev)

def test_counting():
    assert run(20, lambda f: [man(.5, .1 + f * .04)]) == (1, 0)
    assert run(20, lambda f: [man(.5, .9 - f * .04)]) == (0, 1)
    assert run(20, lambda f: [man(.5, .1 + f * .04)], Line(flipped=True)) == (0, 1)
    assert run(99, lambda f: [man(.5, .52 if f % 2 else .48)]) == (0, 0)
    assert run(20, lambda f: [man(.35, .1 + f * .04), man(.65, .9 - f * .04)]) == (1, 1)
    assert run(60, lambda f: [m for i in range(5) if 0 <= (m := man(.5, -.2 - i * .25 + f * .04)).cy <= 1]) == (5, 0)
    assert run(20, lambda f: [man(.85, .1 + f * .04)], Line(.4, .5, .6, .5)) == (0, 0)
    assert Line().moved(0, .5, .9).bx == pytest.approx(1)

def test_motion():
    m, t, ev, rng = Motion(), Tracker(), [], np.random.default_rng(1)
    for f in range(60):
        g = rng.integers(78, 84, (180, 320), np.uint8)
        if 10 <= f <= 45: y = (f - 10) * 5; g[y:y + 40, 140:180] = 210
        if f >= 50: g = g + 100
        ev += t.update(m.process(g), f * .1, Line(), 1.78)
    assert [o for o, _ in ev] == [True]

def test_storage(tmp_path):
    for d in ("photos",): (tmp_path / d).mkdir()
    db = Db(tmp_path); today = date.today()
    inv = db.add_invoice("Рис =1+1", 5, 2)
    db.add(BOX, True, 6, True, "", inv, "Дверь"); e = db.add(BOX, False, 1, False, "", inv); db.add(PERSON, False, 3, True)
    db.add(PERSON, False, 2, True, at=datetime.now() - timedelta(1))
    assert db.shipped(inv, BOX) == 5 and db.today(PERSON, False) == 3
    db.correct(e, 0, False); assert db.shipped(inv, BOX) == 6
    assert len(db.events(today, today, search="РИС")) == 2 and db.by_title(today, today) == [("Рис =1+1", 6, 0)]
    assert sum(db.by_hour(today, PERSON, False)) == 3 and [n for _, n in db.by_day(today - timedelta(1), today, PERSON, False)] == [2, 3]
    (tmp_path / "photos/a.jpg").write_bytes(b"x")
    db.backup(tmp_path / "b.zip"); db.add(SACK, True, 9, False); (tmp_path / "photos/a.jpg").unlink()
    db.restore(tmp_path / "b.zip"); assert db.today(SACK, True) == 0 and (tmp_path / "photos/a.jpg").exists()
    (tmp_path / "bad.zip").write_bytes((tmp_path / "b.zip").read_bytes()[:50])
    with pytest.raises(Exception): db.restore(tmp_path / "bad.zip")
    assert db.today(BOX, True) == 6
    report.excel(db, today - timedelta(6), today, tmp_path / "r.xlsx")
    from openpyxl import load_workbook, Workbook
    b = load_workbook(tmp_path / "r.xlsx"); assert b["По дням"].max_row == 8 and b["Журнал"].max_row == 5
    w = Workbook(); w.active.append(["№", "Товар", "Мешков", "Коробок"]); w.active.append([1, "Сахар", 4, "10"]); w.active.append([2, "", 1, 1]); w.save(tmp_path / "i.xlsx")
    assert report.read_invoices(tmp_path / "i.xlsx") == [("Сахар", 10, 4)]
    s = Settings(tmp_path); s.cameras.append(Camera(host="192.168.1.64", password="п@р#", line=Line(.2, .3, .4, .5, True))); s.set_pin("1234")
    s = Settings(tmp_path); assert s.cameras[0].password == "п@р#" and s.cameras[0].line.flipped and s.check_pin("1234") and not s.check_pin("1235")
    assert "п@р#" not in (tmp_path / "settings.json").read_text("utf-8")
    assert s.cameras[0].url().endswith("%23@192.168.1.64:554/Streaming/Channels/102")
    v = web.WebView(db, "key", lambda: [("<Дверь>", "ок")], 18765)
    try:
        page = urllib.request.urlopen("http://127.0.0.1:18765/?k=key").read().decode(); assert "<b>3</b>Вошли" in page and "<Дверь>" not in page
        with pytest.raises(urllib.error.HTTPError): urllib.request.urlopen("http://127.0.0.1:18765/?k=bad")
    finally: v.close()
