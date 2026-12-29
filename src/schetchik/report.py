"""Файлы Excel и PDF."""
from datetime import datetime, timedelta

from openpyxl import Workbook, load_workbook
from openpyxl.styles import Font

from .counting import BOX, ONE, PERSON, SACK

HEAD = ["Дата", "Вошло", "Вышло", "Коробки вывоз", "Коробки возврат", "Мешки вывоз", "Мешки возврат", "Чеки"]


def days(db, start, end):
    for i in range((end - start).days + 1):
        d = start + timedelta(i)
        n = lambda k, out: db.total(d, d, k, out)
        yield [d, n(PERSON, False), n(PERSON, True), n(BOX, True), n(BOX, False), n(SACK, True), n(SACK, False), db.checks(d)]


def safe(text):
    """Текст, похожий на формулу, Excel не должен выполнять."""
    return "'" + text if text[:1] in ("=", "+", "-", "@") else text


def excel(db, start, end, path):
    book = Workbook()
    a = book.active
    a.title = "По дням"
    b, c = book.create_sheet("Журнал"), book.create_sheet("По товарам")
    a.append(HEAD)
    for r in days(db, start, end): a.append(r)
    b.append(["Дата", "Время", "Что", "Куда", "Количество", "Источник", "Камера", "Накладная", "Правка"])
    for e in db.events(start, end, limit=100_000):
        t = datetime.fromtimestamp(e["time"])
        b.append([t.date(), t.strftime("%H:%M:%S"), ONE[e["kind"]], "Наружу" if e["out"] else "Внутрь", e["qty"],
                  "Камера" if e["auto"] else "Вручную", safe(e["camera"]), safe(e["title"]), "Исправлено" if e["edited"] else ""])
    c.append(["Накладная", "Коробки", "Мешки"])
    for t, x, y in db.by_title(start, end): c.append([safe(t), x, y])
    for s, widths in ((a, [13, 10, 10, 16, 18, 14, 16, 9]), (b, [13, 11, 12, 11, 13, 12, 20, 28, 13]), (c, [34, 12, 12])):
        for cell in s[1]: cell.font = Font(bold=True)
        for i, w in enumerate(widths): s.column_dimensions["ABCDEFGHI"[i]].width = w
        s.freeze_panes = "A2"
    for s in (a, b):
        for row in s.iter_rows(min_row=2, max_col=1):
            row[0].number_format = "DD.MM.YYYY"
    book.save(path)


def pdf(db, start, end, path):
    from PySide6.QtCore import QMarginsF, QRectF, Qt
    from PySide6.QtGui import QFont, QPageLayout, QPageSize, QPainter, QPdfWriter
    w = QPdfWriter(str(path))
    w.setResolution(96)
    w.setPageLayout(QPageLayout(QPageSize(QPageSize.A4), QPageLayout.Portrait, QMarginsF(14, 14, 14, 14)))
    p = QPainter(w)
    font = lambda size, bold=False: QFont("Segoe UI", size, QFont.Bold if bold else QFont.Normal)
    rows = list(days(db, start, end))
    total = ["Всего"] + [sum(r[i] for r in rows) for i in range(1, 8)]
    lines = [[f"{r[0]:%d.%m.%Y}"] + r[1:] for r in rows] + [total]
    cell = w.width() / 8
    for n in range(0, len(lines), 34):
        if n: w.newPage()
        p.setFont(font(18, True)); p.drawText(QRectF(0, 0, w.width(), 40), Qt.AlignLeft, "Отчёт Счётчик Pro")
        p.setFont(font(10)); p.drawText(QRectF(0, 42, w.width(), 24), Qt.AlignLeft, f"{start:%d.%m.%Y} – {end:%d.%m.%Y}")
        p.setFont(font(9, True))
        for i, t in enumerate(["Дата", "Вошло", "Вышло", "Коробки\nвывоз", "Коробки\nвозврат", "Мешки\nвывоз", "Мешки\nвозврат", "Чеки"]):
            p.drawText(QRectF(i * cell, 78, cell, 38), Qt.AlignLeft | Qt.AlignBottom, t)
        for k, line in enumerate(lines[n:n + 34]):
            p.setFont(font(10, line is total))
            for i, v in enumerate(line): p.drawText(QRectF(i * cell, 122 + k * 25, cell, 25), Qt.AlignLeft | Qt.AlignVCenter, str(v))
    p.end()


def read_invoices(path):
    """Накладные из Excel: название, коробки, мешки. Столбцы ищем по заголовкам, иначе берём первые три."""
    book = load_workbook(path, read_only=True, data_only=True)
    try: rows = [list(r) for r in book.active.iter_rows(values_only=True) if any(v not in (None, "") for v in r)]
    finally: book.close()
    if not rows: return []
    head = [str(v or "").lower() for v in rows[0]]
    find = lambda *w: next((i for i, h in enumerate(head) if any(x in h for x in w)), None)
    t, b, s = find("накладн", "товар", "назван", "наимен"), find("короб"), find("меш")
    if t is None and b is None and s is None: t, b, s = 0, 1, 2
    else: rows = rows[1:]; t = 0 if t is None else t

    def number(r, i):
        try: return max(0, int(float(str(r[i]).replace(" ", "").replace(",", "."))))
        except (TypeError, ValueError, IndexError): return 0
    result = []
    for r in rows:
        title = str(r[t]).strip() if t < len(r) and r[t] is not None else ""
        n = number(r, b) if b is not None else 0, number(r, s) if s is not None else 0
        if title and any(n): result.append((title, *n))
    return result
