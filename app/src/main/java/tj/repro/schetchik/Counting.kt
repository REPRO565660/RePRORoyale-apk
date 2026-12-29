package tj.repro.schetchik

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class Kind(val title: String, val many: String) {
    PERSON("Человек", "Люди"), BOX("Коробка", "Коробки"), SACK("Мешок", "Мешки")
}

/** Рамка объекта. Координаты от 0 до 1 относительно кадра. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float, val score: Float = 1f) {
    val cx get() = (left + right) / 2
    val cy get() = (top + bottom) / 2
    val area get() = max(0f, right - left) * max(0f, bottom - top)

    fun iou(o: Box): Float {
        val w = min(right, o.right) - max(left, o.left)
        val h = min(bottom, o.bottom) - max(top, o.top)
        if (w <= 0 || h <= 0) return 0f
        return w * h / (area + o.area - w * h)
    }

    fun shifted(dx: Float, dy: Float) = copy(left = left + dx, right = right + dx, top = top + dy, bottom = bottom + dy)
}

/** Линия на проёме. По умолчанию «наружу» значит вниз по кадру. */
data class GateLine(
    val ax: Float = 0.1f, val ay: Float = 0.5f,
    val bx: Float = 0.9f, val by: Float = 0.5f,
    val flipped: Boolean = false,
) {
    /** Сдвиг: 0 вся линия, 1 первый конец, 2 второй конец. Линия не выходит за кадр. */
    fun moved(part: Int, dx: Float, dy: Float): GateLine {
        if (part == 1) return copy(ax = (ax + dx).coerceIn(0f, 1f), ay = (ay + dy).coerceIn(0f, 1f))
        if (part == 2) return copy(bx = (bx + dx).coerceIn(0f, 1f), by = (by + dy).coerceIn(0f, 1f))
        val x = dx.coerceIn(-min(ax, bx), 1f - max(ax, bx))
        val y = dy.coerceIn(-min(ay, by), 1f - max(ay, by))
        return copy(ax = ax + x, bx = bx + x, ay = ay + y, by = by + y)
    }

    /** Расстояние до линии: больше нуля снаружи, меньше нуля внутри. */
    fun distance(x: Float, y: Float, aspect: Float): Float {
        val dx = (bx - ax) * aspect
        val dy = by - ay
        val length = max(hypot(dx, dy), 1e-4f)
        val d = (dx * (y - ay) - dy * (x - ax) * aspect) / length
        return if (flipped) -d else d
    }

    /** Проходит ли путь из точки 1 в точку 2 через сам проём, а не мимо него. */
    fun crossedBy(x1: Float, y1: Float, x2: Float, y2: Float, aspect: Float): Boolean {
        val d1 = distance(x1, y1, aspect)
        val d2 = distance(x2, y2, aspect)
        if (d1 * d2 > 0 || d1 == d2) return false
        val k = d1 / (d1 - d2)
        val x = (x1 + (x2 - x1) * k - ax) * aspect
        val y = y1 + (y2 - y1) * k - ay
        val dx = (bx - ax) * aspect
        val dy = by - ay
        val t = (x * dx + y * dy) / max(dx * dx + dy * dy, 1e-6f)
        return t in -0.05f..1.05f
    }
}

data class Crossing(val trackId: Int, val out: Boolean, val box: Box)

/** Даёт каждому объекту номер и замечает, когда он перешёл линию. */
class Tracker {
    private class Track(val id: Int, var box: Box, var time: Long) {
        var vx = 0f
        var vy = 0f
        var hits = 1
        var side = 0
        var sideX = 0f
        var sideY = 0f
    }

    private var tracks = mutableListOf<Track>()
    private var nextId = 1
    private var last = 0L

    val visible: List<Pair<Int, Box>> get() = tracks.filter { it.hits >= 2 }.map { it.id to it.box }

    fun reset() = tracks.clear()

    fun update(found: List<Box>, time: Long, line: GateLine, aspect: Float): List<Crossing> {
        // На медленном телефоне кадры идут редко, поэтому ждём объект дольше.
        val step = if (last == 0L) 0L else time - last
        last = time
        val keep = maxOf(KEEP_MS, minOf(step * 3, 6000L))
        tracks.removeAll { time - it.time > keep }
        val pairs = mutableListOf<Triple<Float, Track, Int>>()
        for (t in tracks) {
            val dt = min(time - t.time, max(600L, min(step, 2500L))).toFloat()
            val expected = t.box.shifted(t.vx * dt, t.vy * dt)
            found.forEachIndexed { i, b ->
                val size = max(0.05f, hypot((b.right - b.left) * aspect, b.bottom - b.top))
                val far = hypot((b.cx - expected.cx) * aspect, b.cy - expected.cy) / size
                val ratio = b.area / max(expected.area, 1e-5f)
                if ((far < 0.7f || b.iou(expected) > 0.2f) && ratio in 0.2f..5f) {
                    pairs += Triple(far - b.iou(expected), t, i)
                }
            }
        }
        val usedTracks = HashSet<Int>()
        val usedBoxes = HashSet<Int>()
        val events = mutableListOf<Crossing>()
        for ((_, t, i) in pairs.sortedBy { it.first }) {
            if (t.id in usedTracks || i in usedBoxes) continue
            usedTracks += t.id
            usedBoxes += i
            val b = found[i]
            val dt = max(1L, time - t.time).toFloat()
            t.vx = 0.6f * t.vx + 0.4f * (b.cx - t.box.cx) / dt
            t.vy = 0.6f * t.vy + 0.4f * (b.cy - t.box.cy) / dt
            t.box = b
            t.time = time
            t.hits++
            check(t, line, aspect)?.let { events += it }
        }
        found.forEachIndexed { i, b ->
            if (i !in usedBoxes) tracks += Track(nextId++, b, time).also { check(it, line, aspect) }
        }
        return events
    }

    private fun check(t: Track, line: GateLine, aspect: Float): Crossing? {
        val x = t.box.cx
        val y = t.box.cy // Середина фигуры: ноги у двери часто не видны.
        val d = line.distance(x, y, aspect)
        // Полоса вокруг линии: качание на месте не считается переходом.
        if (abs(d) < DEAD_ZONE) return null
        val side = if (d > 0) 1 else -1
        val crossed = t.side != 0 && side != t.side && line.crossedBy(t.sideX, t.sideY, x, y, aspect)
        t.side = side
        t.sideX = x
        t.sideY = y
        return if (crossed) Crossing(t.id, side > 0, t.box) else null
    }

    private companion object {
        const val KEEP_MS = 1200L
        const val DEAD_ZONE = 0.035f
    }
}

/** Находит движущиеся предметы. Нужен, когда камера смотрит строго вниз и людей сложно узнать. */
class MotionDetector(private val w: Int, private val h: Int, private val minArea: Float = 0.015f) {
    private var background: FloatArray? = null

    fun reset() { background = null }

    fun process(gray: IntArray): List<Box> {
        val bg = background ?: FloatArray(gray.size) { gray[it].toFloat() }.also { background = it; return emptyList() }
        val mask = BooleanArray(gray.size) { abs(gray[it] - bg[it]) > 24 }
        val moving = mask.count { it }
        if (moving > gray.size * 0.6f) { // Включили или выключили свет.
            for (i in gray.indices) bg[i] = gray[i].toFloat()
            return emptyList()
        }
        for (i in gray.indices) bg[i] += (gray[i] - bg[i]) * if (mask[i]) 0.004f else 0.05f

        val solid = grow(shrink(mask), 2)
        val seen = BooleanArray(gray.size)
        val stack = IntArray(gray.size)
        val result = mutableListOf<Box>()
        for (start in solid.indices) {
            if (!solid[start] || seen[start]) continue
            var top = 0
            stack[top++] = start
            seen[start] = true
            var n = 0; var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
            while (top > 0) {
                val p = stack[--top]
                val x = p % w
                val y = p / w
                n++
                x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                for ((nx, ny) in arrayOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) {
                    if (nx !in 0 until w || ny !in 0 until h) continue
                    val q = ny * w + nx
                    if (solid[q] && !seen[q]) { seen[q] = true; stack[top++] = q }
                }
            }
            if (n >= minArea * gray.size) {
                result += Box(x0 / w.toFloat(), y0 / h.toFloat(), (x1 + 1) / w.toFloat(), (y1 + 1) / h.toFloat())
            }
        }
        return result
    }

    private fun shrink(m: BooleanArray) = BooleanArray(m.size) { i ->
        val x = i % w; val y = i / w
        m[i] && x > 0 && x < w - 1 && y > 0 && y < h - 1 && m[i - 1] && m[i + 1] && m[i - w] && m[i + w]
    }

    private fun grow(m: BooleanArray, r: Int): BooleanArray {
        val out = BooleanArray(m.size)
        for (i in m.indices) if (m[i]) {
            val x = i % w; val y = i / w
            for (yy in max(0, y - r)..min(h - 1, y + r)) for (xx in max(0, x - r)..min(w - 1, x + r)) out[yy * w + xx] = true
        }
        return out
    }
}

/** Вид груза по названию класса в загруженной модели. */
fun kindOfLabel(label: String): Kind? {
    val l = label.lowercase()
    return when {
        "box" in l || "carton" in l || "короб" in l -> Kind.BOX
        "sack" in l || "bag" in l || "меш" in l -> Kind.SACK
        else -> null
    }
}

/** Рабочие часы. Если начало позже конца, смена идёт через полночь. */
fun isWorkHour(hour: Int, from: Int, to: Int): Boolean =
    if (from == to) true else if (from < to) hour in from until to else hour >= from || hour < to
