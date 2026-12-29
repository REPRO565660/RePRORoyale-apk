"""Скорость распознавания и счёт людей на записи, кадр за кадром."""
import sys, threading, time
from pathlib import Path
sys.path.insert(0, "src")
import cv2
from schetchik.counting import Line, Tracker
from schetchik.vision import Detector, resource

def go(name, every, score):
    t = time.time(); d = Detector(resource("efficientdet_lite0.tflite"), score, ["person"]); load = time.time() - t
    c = cv2.VideoCapture(sys.argv[1], cv2.CAP_FFMPEG); fps = c.get(cv2.CAP_PROP_FPS)
    tracker, n, ms, seen, i = Tracker(), [0, 0], [], 0, 0
    while True:
        ok, f = c.read()
        if not ok: break
        i += 1
        if i % every: continue
        t = time.time(); boxes = [b for _, b in d.find(f)]; ms.append(time.time() - t); seen += len(boxes)
        for out, _ in tracker.update(boxes, i / fps, Line(.5, .03, .5, .97), f.shape[1] / f.shape[0]): n[out] += 1
    ms.sort()
    print(f"MEASURE {name} every={every} score={score} video_fps={fps} load={load:.1f}s in={n[0]} out={n[1]} median={1000 * ms[len(ms) // 2]:.0f}ms max={1000 * ms[-1]:.0f}ms people={seen / len(ms):.1f}", flush=True)
    d.close()

for every in (1, 2): go("one", every, .325)
go("one", 1, .2)
ts = [threading.Thread(target=go, args=(f"thread{i}", 1, .325)) for i in range(2)]
for t in ts: t.start()
for t in ts: t.join()
