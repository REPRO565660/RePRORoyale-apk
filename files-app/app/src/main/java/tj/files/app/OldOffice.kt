package tj.files.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/** Текст и таблицы из старых файлов Word, Excel и PowerPoint (97–2003). */
object OldOffice {
    private const val MAX = 80L * 1024 * 1024

    fun read(f: File): JSONObject {
        check(f.length() <= MAX) { "big" }
        val b = f.readBytes()
        check(isOle(b)) { "notOffice" }
        val o = Ole(b)
        return when {
            o.has("WordDocument") -> JSONObject().put("blocks", doc(o))
            o.has("Workbook") || o.has("Book") -> xls(o.get(if (o.has("Workbook")) "Workbook" else "Book"))
            o.has("PowerPoint Document") -> JSONObject().put("slides", ppt(o.get("PowerPoint Document")))
            // Новый .docx/.xlsx с паролем лежит внутри такого же контейнера.
            o.has("EncryptedPackage") -> error("docPassword")
            else -> error("notOffice")
        }
    }

    fun isOle(b: ByteArray) = b.size > 512 && b[0] == 0xD0.toByte() && b[1] == 0xCF.toByte() && b[2] == 0x11.toByte() && b[3] == 0xE0.toByte()

    private fun ByteArray.le() = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
    private fun ByteBuffer.u8(i: Int) = get(i).toInt() and 0xFF
    private fun ByteBuffer.u16(i: Int) = getShort(i).toInt() and 0xFFFF

    /** Контейнер OLE2: внутри файла — маленькая файловая система. */
    private class Ole(val b: ByteArray) {
        private val h = b.le()
        private val sec = 1 shl h.u16(30)
        private val mini = 1 shl h.u16(32)
        private val fat = ArrayList<Int>()
        private val miniFat: List<Int>
        private val dir = LinkedHashMap<String, Pair<Int, Int>>()
        private var root = ByteArray(0)

        init {
            val fs = ArrayList<Int>()
            for (i in 0 until 109) h.getInt(76 + i * 4).let { if (it >= 0) fs += it }
            var d = h.getInt(68)
            var left = h.getInt(72)
            while (d >= 0 && left-- > 0) {
                for (i in 0 until sec / 4 - 1) h.getInt(at(d) + i * 4).let { if (it >= 0) fs += it }
                d = h.getInt(at(d) + sec - 4)
            }
            fs.forEach { s -> if (at(s) + sec <= b.size) for (i in 0 until sec / 4) fat += h.getInt(at(s) + i * 4) }
            val db = chain(h.getInt(48)).le()
            for (i in 0 until db.capacity() / 128) {
                val o = i * 128
                val n = db.u16(o + 64)
                val type = db.u8(o + 66)
                if (n < 2 || n > 64) continue
                val name = String(db.array(), o, n - 2, Charsets.UTF_16LE)
                val start = db.getInt(o + 116)
                val size = db.getInt(o + 120)
                if (type == 5) root = chain(start) else if (type == 2) dir.putIfAbsent(name, start to size)
            }
            miniFat = chain(h.getInt(60)).le().let { m -> List(m.capacity() / 4) { m.getInt(it * 4) } }
        }

        private fun at(s: Int) = (s + 1) * sec
        private fun chain(start: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            var s = start
            var guard = fat.size + 1
            while (s >= 0 && s < fat.size && guard-- > 0) {
                if (at(s) >= b.size) break
                out.write(b, at(s), minOf(sec, b.size - at(s)))
                s = fat[s]
            }
            return out.toByteArray()
        }

        fun has(n: String) = n in dir
        fun get(n: String): ByteArray {
            val (start, size) = dir[n] ?: error("notOffice")
            if (size >= 4096) return chain(start).let { it.copyOf(minOf(it.size, size)) }
            val out = java.io.ByteArrayOutputStream()
            var s = start
            var guard = miniFat.size + 1
            while (s >= 0 && s < miniFat.size && guard-- > 0 && (s + 1) * mini <= root.size) { out.write(root, s * mini, mini); s = miniFat[s] }
            return out.toByteArray().let { it.copyOf(minOf(it.size, size)) }
        }
    }

    // ---------- Word ----------
    private fun doc(o: Ole): JSONArray {
        val raw = o.get("WordDocument")
        val w = raw.le()
        val flags = w.u16(10)
        check(flags and 0x100 == 0) { "docPassword" }
        val t = o.get(if (flags and 0x200 != 0) "1Table" else "0Table").le()
        var p = 32
        p += 2 + w.u16(p) * 2
        val lw = p + 2
        val body = w.getInt(lw + 12)
        p = lw + w.u16(p) * 4
        val fc = p + 2
        // Таблица кусков: где в файле лежит каждая часть текста.
        var c = w.getInt(fc + 33 * 8)
        val end = c + w.getInt(fc + 33 * 8 + 4)
        while (c < end && t.u8(c) == 1) c += 3 + t.u16(c + 1)
        val len = t.getInt(c + 1)
        val n = (len - 4) / 12
        val base = c + 5
        val text = StringBuilder()
        val pos = ArrayList<Int>() // где в файле кончается каждый знак: по этому месту узнаём свойства абзаца
        for (i in 0 until n) {
            val from = t.getInt(base + i * 4)
            val cnt = minOf(t.getInt(base + i * 4 + 4), body) - from
            if (cnt <= 0) continue
            val f = t.getInt(base + (n + 1) * 4 + i * 8 + 2)
            if (f and 0x40000000 != 0) ((f and 0x3FFFFFFF) / 2).let { text.append(String(raw, it, minOf(cnt, raw.size - it), Charset.forName("windows-1252"))); while (pos.size < text.length) pos += it + cnt - (text.length - pos.size) + 1 }
            else { text.append(String(raw, f, minOf(cnt * 2, raw.size - f), Charsets.UTF_16LE)); while (pos.size < text.length) pos += f + (cnt - (text.length - pos.size) + 1) * 2 }
        }
        return blocks(text, pos, paragraphs(w, t, fc))
    }

    /** Место конца абзаца → 1 (внутри таблицы) или 2 (конец строки таблицы). */
    private fun paragraphs(w: ByteBuffer, t: ByteBuffer, fc: Int): Map<Int, Int> = HashMap<Int, Int>().also { out ->
        runCatching {
            val o = w.getInt(fc + 13 * 8)
            val n = (w.getInt(fc + 13 * 8 + 4) - 4) / 8
            for (k in 0 until n) {
                val page = (t.getInt(o + (n + 1) * 4 + k * 4) and 0x3FFFFF) * 512
                val cnt = w.u8(page + 511)
                for (i in 0 until cnt) {
                    val x = w.u8(page + (cnt + 1) * 4 + i * 13) * 2
                    if (x == 0) continue
                    val cb = w.u8(page + x)
                    var p = page + x + if (cb == 0) 2 else 1
                    val end = p + if (cb == 0) w.u8(page + x + 1) * 2 else cb * 2 - 1
                    p += 2 // номер стиля
                    var r = 0
                    while (p + 2 < end) {
                        val op = w.u16(p)
                        if (op == 0x2416 && w.u8(p + 2) != 0) r = maxOf(r, 1)
                        if (op == 0x2417 && w.u8(p + 2) != 0) r = 2
                        p += 2 + when (op shr 13) { 0, 1 -> 1; 2, 4, 5 -> 2; 3 -> 4; 7 -> 3; else -> if (op == 0xD608) w.u16(p + 2) + 1 else w.u8(p + 2) + 1 }
                    }
                    if (r > 0) out[w.getInt(page + (i + 1) * 4)] = r
                }
            }
        }
    }

    private fun blocks(s: CharSequence, pos: List<Int>, marks: Map<Int, Int>): JSONArray {
        val out = JSONArray()
        val cur = StringBuilder()
        var row = JSONArray()
        var rows = JSONArray()
        val fields = ArrayDeque<Boolean>() // true — идёт код поля, его не показываем
        fun flush() { if (rows.length() > 0) { out.put(JSONObject().put("rows", rows)); rows = JSONArray() } }
        for ((i, ch) in s.withIndex()) {
            when (ch) {
                '\u0013' -> { fields.addLast(true); continue }
                '\u0014' -> { if (fields.isNotEmpty()) { fields.removeLast(); fields.addLast(false) }; continue }
                '\u0015' -> { fields.removeLastOrNull(); continue }
            }
            if (fields.any { it }) continue
            when (ch) {
                '\u0007' -> if (if (marks.isEmpty()) cur.isEmpty() && row.length() > 0 else marks[pos[i]] == 2) { rows.put(row); row = JSONArray() } else { row.put(cur.toString().trim()); cur.clear() }
                '\r', '\u000C' -> if (row.length() > 0 || marks[pos[i]] == 1) cur.append('\n') else { flush(); out.put(JSONObject().put("p", cur.toString())); cur.clear() }
                '\u000B' -> cur.append('\n')
                '\u001E' -> cur.append('\u2011')
                else -> if (ch >= ' ' || ch == '\t') cur.append(ch)
            }
        }
        if (row.length() > 0) rows.put(row)
        flush()
        if (cur.isNotEmpty()) out.put(JSONObject().put("p", cur.toString()))
        return out
    }

    // ---------- Excel ----------
    /** Читает строки, которые Excel режет между записями CONTINUE. */
    private class Pieces(val l: List<ByteArray>) {
        var i = 0
        var p = 0
        fun u8(): Int { while (i < l.size && p >= l[i].size) { i++; p = 0 }; check(i < l.size) { "broken" }; return l[i][p++].toInt() and 0xFF }
        fun u16() = u8() or (u8() shl 8)
        fun i32() = u16() or (u16() shl 16)
        fun skip(n: Int) = repeat(n) { u8() }
        fun str(): String {
            val n = u16()
            val f = u8()
            val rich = if (f and 8 != 0) u16() else 0
            val ext = if (f and 4 != 0) i32() else 0
            var wide = f and 1 != 0
            val s = StringBuilder()
            repeat(n) {
                // На границе записей признак ширины букв повторяется.
                if (p >= l[i].size) wide = u8() and 1 != 0
                s.append((if (wide) u16() else u8()).toChar())
            }
            skip(rich * 4 + ext)
            return s.toString()
        }
    }

    private fun rk(v: Int): Double {
        val d = if (v and 2 != 0) (v shr 2).toDouble() else Double.fromBits((v and 3.inv()).toLong() shl 32)
        return if (v and 1 != 0) d / 100 else d
    }

    private fun xls(raw: ByteArray): JSONObject {
        val b = raw.le()
        var sst = emptyList<String>()
        val formats = HashMap<Int, String>()
        val xf = ArrayList<Int>()
        val names = ArrayList<Triple<String, Int, Boolean>>()
        var d1904 = false
        fun short(o: Int, n: Int, wide: Boolean) = if (wide) String(raw, o, n * 2, Charsets.UTF_16LE) else String(raw, o, n, Charsets.ISO_8859_1)

        /** Проходит записи начиная с pos до EOF своего раздела. */
        fun each(pos: Int, f: (id: Int, o: Int, len: Int) -> Unit) {
            var p = pos
            var depth = 0
            while (p + 4 <= raw.size) {
                val id = b.u16(p)
                val len = b.u16(p + 2)
                if (p + 4 + len > raw.size) return
                if (id == 0x809) depth++
                if (depth <= 1) f(id, p + 4, len)
                p += 4 + len
                if (id == 0x0A && --depth <= 0) return
            }
        }
        val parts = ArrayList<ByteArray>()
        var inSst = false
        each(0) { id, o, len ->
            if (id != 0x3C) inSst = false
            when (id) {
                0x2F -> error("docPassword")
                0x809 -> check(b.u16(o) == 0x600) { "oldFormat" }
                0x22 -> d1904 = b.u16(o) == 1
                0x85 -> names += Triple(short(o + 8, b.u8(o + 6), b.u8(o + 7) and 1 != 0), b.getInt(o), b.u8(o + 5) == 0 && b.u8(o + 4) and 3 == 0)
                0x41E -> formats[b.u16(o)] = short(o + 5, b.u16(o + 2), b.u8(o + 4) and 1 != 0)
                0xE0 -> xf += b.u16(o + 2)
                0xFC -> { inSst = true; parts += raw.copyOfRange(o, o + len) }
                0x3C -> if (inSst) parts += raw.copyOfRange(o, o + len)
            }
        }
        if (parts.isNotEmpty()) Pieces(parts).let { p -> p.i32(); val n = p.i32(); sst = ArrayList<String>().apply { repeat(n) { add(p.str()) } } }

        val sheets = JSONArray()
        for ((name, pos, show) in names) {
            if (!show) continue
            val cells = JSONArray()
            val merges = JSONArray()
            var last: JSONArray? = null
            fun put(r: Int, c: Int, x: Int, v: Any) {
                val id = xf.getOrElse(x) { 0 }
                last = JSONArray().put(r).put(c).put(v).put(formats[id] ?: id).also { cells.put(it) }
            }
            fun num(o: Int) = b.getDouble(o).let { if (it.isFinite()) it else 0.0 }
            each(pos) { id, o, len ->
                when (id) {
                    0xFD -> put(b.u16(o), b.u16(o + 2), b.u16(o + 4), sst.getOrElse(b.getInt(o + 6)) { "" })
                    0x203 -> put(b.u16(o), b.u16(o + 2), b.u16(o + 4), num(o + 6))
                    0x27E -> put(b.u16(o), b.u16(o + 2), b.u16(o + 4), rk(b.getInt(o + 6)))
                    0xBD -> for (i in 0 until (len - 6) / 6) put(b.u16(o), b.u16(o + 2) + i, b.u16(o + 4 + i * 6), rk(b.getInt(o + 6 + i * 6)))
                    0x204 -> put(b.u16(o), b.u16(o + 2), b.u16(o + 4), short(o + 9, b.u16(o + 6), b.u8(o + 8) and 1 != 0))
                    0x205 -> put(b.u16(o), b.u16(o + 2), b.u16(o + 4), if (b.u8(o + 7) == 1) "#ERR" else if (b.u8(o + 6) == 1) "TRUE" else "FALSE")
                    0x06 -> if (b.u16(o + 12) == 0xFFFF) put(b.u16(o), b.u16(o + 2), b.u16(o + 4), when (b.u8(o + 6)) { 1 -> if (b.u8(o + 8) == 1) "TRUE" else "FALSE"; 2 -> "#ERR"; else -> "" })
                    else put(b.u16(o), b.u16(o + 2), b.u16(o + 4), num(o + 6))
                    0x207 -> last?.put(2, short(o + 3, b.u16(o), b.u8(o + 2) and 1 != 0)) // текст, который вернула формула
                    0xE5 -> for (i in 0 until b.u16(o)) (o + 2 + i * 8).let { merges.put(JSONArray().put(b.u16(it)).put(b.u16(it + 4)).put(b.u16(it + 2)).put(b.u16(it + 6))) }
                }
            }
            sheets.put(JSONObject().put("name", name).put("cells", cells).put("merges", merges))
        }
        return JSONObject().put("sheets", sheets).put("d1904", d1904)
    }

    // ---------- PowerPoint ----------
    private fun ppt(raw: ByteArray): JSONArray {
        val b = raw.le()
        val outline = ArrayList<ArrayList<String>>()
        val slides = ArrayList<ArrayList<String>>()
        fun text(id: Int, o: Int, len: Int) = if (id == 0xFA0) String(raw, o, len, Charsets.UTF_16LE) else String(raw, o, len, Charsets.ISO_8859_1)
        fun walk(from: Int, to: Int, level: Int, dest: ArrayList<ArrayList<String>>?) {
            var p = from
            while (p + 8 <= to) {
                val head = b.u16(p)
                val id = b.u16(p + 2)
                val len = b.getInt(p + 4)
                val o = p + 8
                if (len < 0 || o + len > to) return
                when {
                    id == 0x3EE -> { slides += ArrayList<String>(); if (level < 32) walk(o, o + len, level + 1, slides) }
                    id == 0xFF0 -> if (head shr 4 == 0) walk(o, o + len, level + 1, outline)
                    id == 0x3F3 && dest === outline -> outline += ArrayList<String>()
                    id == 0xFA0 || id == 0xFA8 -> dest?.lastOrNull()?.add(text(id, o, len))
                    id == 0x3F0 || id == 0x3F8 -> Unit // заметки и образцы
                    head and 0xF == 0xF && level < 32 -> walk(o, o + len, level + 1, dest)
                }
                p = o + len
            }
        }
        walk(0, raw.size, 0, null)
        return JSONArray().also { out ->
            for (i in 0 until maxOf(outline.size, slides.size)) {
                val l = (outline.getOrElse(i) { arrayListOf() } + slides.getOrElse(i) { arrayListOf() }).map { it.replace('\u000B', '\n').replace('\r', '\n').trim() }.filter { it.isNotEmpty() && it != "*" }.distinct()
                out.put(JSONArray(l))
            }
        }
    }
}
