"""Запускает установленную программу с записью вместо камеры и проверяет, что счёт идёт."""
import json, os, sqlite3, subprocess, sys, tempfile, time
from pathlib import Path
exe, video = sys.argv[1], str(Path(sys.argv[2]).resolve())
data = Path(tempfile.mkdtemp()) / "Данные"; data.mkdir()
(data / "settings.json").write_text(json.dumps({"options": {}, "cameras": [{"name": "Проверка", "file": video, "line": {"ax": .5, "ay": .03, "bx": .5, "by": .97, "flipped": False}}]}), "utf-8")
p = subprocess.Popen([exe], env=dict(os.environ, SCHETCHIK_DATA=str(data)))
n = 0
for _ in range(40):
    time.sleep(3)
    assert p.poll() is None, f"Программа закрылась, код {p.returncode}"
    try: n = sqlite3.connect(data / "counter.db").execute("SELECT COUNT(*) FROM events").fetchone()[0]
    except sqlite3.Error: pass
    if n >= 3: break
print("RESULT smoke events", n)
p.kill()
assert n >= 3
