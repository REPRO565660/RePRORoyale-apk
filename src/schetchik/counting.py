"""Подсчёт переходов через линию. Те же правила, что в приложении для Android."""
from dataclasses import dataclass, replace
from math import hypot

import cv2
import numpy as np

PERSON, BOX, SACK = "PERSON", "BOX", "SACK"
KINDS = (PERSON, BOX, SACK)
ONE = {PERSON: "Человек", BOX: "Коробка", SACK: "Мешок"}
MANY = {PERSON: "Люди", BOX: "Коробки", SACK: "Мешки"}


@dataclass(frozen=True)
class Box:
    left: float
    top: float
    right: float
    bottom: float

    @property
    def cx(self): return (self.left + self.right) / 2

    @property
    def cy(self): return (self.top + self.bottom) / 2

    @property
    def area(self): return max(0, self.right - self.left) * max(0, self.bottom - self.top)

    def iou(self, o):
        w = min(self.right, o.right) - max(self.left, o.left)
        h = min(self.bottom, o.bottom) - max(self.top, o.top)
        return 0 if w <= 0 or h <= 0 else w * h / (self.area + o.area - w * h)

    def shifted(self, dx, dy):
        return Box(self.left + dx, self.top + dy, self.right + dx, self.bottom + dy)


def clamp(v, a=0.0, b=1.0):
    return max(a, min(b, v))


@dataclass(frozen=True)
class Line:
    """Линия на проёме. По умолчанию «наружу» значит вниз по кадру."""
    ax: float = 0.1
    ay: float = 0.5
    bx: float = 0.9
    by: float = 0.5
    flipped: bool = False

    def moved(self, part, dx, dy):
        """part: 0 вся линия, 1 первый конец, 2 второй конец."""
        if part == 1: return replace(self, ax=clamp(self.ax + dx), ay=clamp(self.ay + dy))
        if part == 2: return replace(self, bx=clamp(self.bx + dx), by=clamp(self.by + dy))
        x = clamp(dx, -min(self.ax, self.bx), 1 - max(self.ax, self.bx))
        y = clamp(dy, -min(self.ay, self.by), 1 - max(self.ay, self.by))
        return replace(self, ax=self.ax + x, bx=self.bx + x, ay=self.ay + y, by=self.by + y)

    def distance(self, x, y, aspect):
        dx, dy = (self.bx - self.ax) * aspect, self.by - self.ay
        d = (dx * (y - self.ay) - dy * (x - self.ax) * aspect) / max(hypot(dx, dy), 1e-4)
        return -d if self.flipped else d

    def crossed_by(self, x1, y1, x2, y2, aspect):
        d1, d2 = self.distance(x1, y1, aspect), self.distance(x2, y2, aspect)
        if d1 * d2 > 0 or d1 == d2: return False
        k = d1 / (d1 - d2)
        x, y = (x1 + (x2 - x1) * k - self.ax) * aspect, y1 + (y2 - y1) * k - self.ay
        dx, dy = (self.bx - self.ax) * aspect, self.by - self.ay
        return -0.05 <= (x * dx + y * dy) / max(dx * dx + dy * dy, 1e-6) <= 1.05


class _Track:
    def __init__(self, id_, box, time):
        self.id, self.box, self.time = id_, box, time
        self.vx = self.vy = 0.0
        self.hits, self.side, self.at = 1, 0, (0, 0)


class Tracker:
    KEEP, DEAD_ZONE = 1.2, 0.035

    def __init__(self):
        self.tracks, self.next_id = [], 1

    def reset(self): self.tracks = []

    @property
    def visible(self): return [t.box for t in self.tracks if t.hits >= 2]

    def update(self, found, time, line, aspect):
        """Возвращает список (наружу, рамка) для тех, кто пересёк линию."""
        self.tracks = [t for t in self.tracks if time - t.time <= self.KEEP]
        pairs = []
        for t in self.tracks:
            dt = min(time - t.time, 0.6)
            e = t.box.shifted(t.vx * dt, t.vy * dt)
            for i, b in enumerate(found):
                size = max(0.05, hypot((b.right - b.left) * aspect, b.bottom - b.top))
                far = hypot((b.cx - e.cx) * aspect, b.cy - e.cy) / size
                iou = b.iou(e)
                if (far < 0.7 or iou > 0.2) and 0.2 <= b.area / max(e.area, 1e-5) <= 5:
                    pairs.append((far - iou, t.id, i, t))
        used_t, used_b, events = set(), set(), []
        for _, tid, i, t in sorted(pairs, key=lambda p: p[0]):
            if tid in used_t or i in used_b: continue
            used_t.add(tid); used_b.add(i)
            b, dt = found[i], max(1e-3, time - t.time)
            t.vx = 0.6 * t.vx + 0.4 * (b.cx - t.box.cx) / dt
            t.vy = 0.6 * t.vy + 0.4 * (b.cy - t.box.cy) / dt
            t.box, t.time, t.hits = b, time, t.hits + 1
            out = self._check(t, line, aspect)
            if out is not None: events.append((out, b))
        for i, b in enumerate(found):
            if i not in used_b:
                t = _Track(self.next_id, b, time)
                self.next_id += 1
                self._check(t, line, aspect)
                self.tracks.append(t)
        return events

    def _check(self, t, line, aspect):
        x, y = t.box.cx, t.box.cy
        d = line.distance(x, y, aspect)
        if abs(d) < self.DEAD_ZONE: return None  # Качание на линии не считается.
        side = 1 if d > 0 else -1
        crossed = t.side and side != t.side and line.crossed_by(*t.at, x, y, aspect)
        t.side, t.at = side, (x, y)
        return side > 0 if crossed else None


class Motion:
    """Ищет движение. Нужен, когда камера смотрит строго вниз."""
    W, H = 160, 90

    def __init__(self, min_area=0.015):
        self.min_area, self.back = min_area, None

    def process(self, frame):
        g = cv2.resize(frame, (self.W, self.H), interpolation=cv2.INTER_AREA)
        if g.ndim == 3: g = cv2.cvtColor(g, cv2.COLOR_BGR2GRAY)
        g = g.astype(np.float32)
        if self.back is None:
            self.back = g
            return []
        mask = np.abs(g - self.back) > 24
        if mask.mean() > 0.6:  # Включили или выключили свет.
            self.back = g
            return []
        self.back = self.back + (g - self.back) * np.where(mask, 0.004, 0.05).astype(np.float32)
        m = cv2.morphologyEx(mask.astype(np.uint8), cv2.MORPH_OPEN, np.ones((3, 3), np.uint8))
        m = cv2.dilate(m, np.ones((5, 5), np.uint8))
        n, _, stats, _ = cv2.connectedComponentsWithStats(m, connectivity=4)
        return [Box(x / self.W, y / self.H, (x + w) / self.W, (y + h) / self.H)
                for x, y, w, h, a in stats[1:n].tolist() if a >= self.min_area * m.size]


def kind_of_label(label):
    l = label.lower()
    if any(s in l for s in ("box", "carton", "короб")): return BOX
    if any(s in l for s in ("sack", "bag", "меш")): return SACK
    return None


def is_work_hour(hour, start, end):
    if start == end: return True
    return start <= hour < end if start < end else hour >= start or hour < end
