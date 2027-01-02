package tj.repro.schetchik

import org.junit.Assert.*
import org.junit.Test

class CountingTest {
    private val line = GateLine()
    private fun man(x: Float, y: Float) = Box(x - 0.05f, y - 0.1f, x + 0.05f, y + 0.1f)

    /** Прогоняет кадры по 100 мс и возвращает (вышли, вошли). */
    private fun run(frames: Int, line: GateLine = this.line, at: (Int) -> List<Box>): Pair<Int, Int> {
        val t = Tracker()
        val all = (0 until frames).flatMap { t.update(at(it), it * 100L, line, 1.78f) }
        return all.count { it.out } to all.count { !it.out }
    }

    @Test fun walksOutAndIn() {
        assertEquals(1 to 0, run(20) { listOf(man(0.5f, 0.1f + it * 0.04f)) })
        assertEquals(0 to 1, run(20) { listOf(man(0.5f, 0.9f - it * 0.04f)) })
        assertEquals(0 to 1, run(20, line.copy(flipped = true)) { listOf(man(0.5f, 0.1f + it * 0.04f)) })
    }

    @Test fun standingOnLineIsNotCounted() =
        assertEquals(0 to 0, run(100) { listOf(man(0.5f, 0.5f + if (it % 2 == 0) 0.02f else -0.02f)) })

    @Test fun twoPeopleMeet() = assertEquals(1 to 1, run(20) {
        listOf(man(0.35f, 0.1f + it * 0.04f), man(0.65f, 0.9f - it * 0.04f))
    })

    @Test fun fiveInARow() = assertEquals(5 to 0, run(60) { f ->
        (0 until 5).map { man(0.5f, -0.2f - it * 0.25f + f * 0.04f) }.filter { it.cy in 0f..1f }
    })

    @Test fun passesBesideTheDoor() = assertEquals(0 to 0, run(20, GateLine(0.4f, 0.5f, 0.6f, 0.5f)) {
        listOf(man(0.85f, 0.1f + it * 0.04f))
    })

    @Test fun shortLossIsForgiven() = assertEquals(1 to 0, run(20) {
        if (it in 9..12) emptyList() else listOf(man(0.5f, 0.1f + it * 0.04f))
    })

    @Test fun motionFindsWalkerAndSurvivesLight() {
        val w = 96; val h = 54
        val m = MotionDetector(w, h)
        val t = Tracker()
        val out = mutableListOf<Crossing>()
        for (f in 0 until 60) {
            val light = if (f >= 50) 120 else 0
            val y0 = (f - 10) * 2
            val gray = IntArray(w * h) { i ->
                val x = i % w; val y = i / w
                (if (f in 10..40 && x in 40..52 && y in y0..y0 + 12) 200 else 80 + (i * 7 + f) % 5) .plus(light).coerceAtMost(255)
            }
            out += t.update(m.process(gray), f * 100L, line, 1.78f)
        }
        assertEquals(1, out.size)
        assertTrue(out[0].out)
    }

    @Test fun slowPhone() {
        val t = Tracker()
        assertEquals(1, (0 until 12).flatMap { t.update(listOf(man(0.5f, 0.1f + it * 0.07f)), it * 1800L, line, 1.78f) }.count { it.out })
    }

    @Test fun feetOutsideTheFrame() = assertEquals(1 to 0, run(20) {
        val y = 0.1f + it * 0.04f
        listOf(Box(0.4f, y - 0.3f, 0.6f, minOf(1f, y + 0.6f)))
    })

    @Test fun lineStaysInsideTheFrame() {
        val l = GateLine(0.1f, 0.5f, 0.9f, 0.5f)
        assertEquals(1f, l.moved(0, 0.5f, 0.9f).bx, 0.001f)
        assertEquals(1f, l.moved(0, 0f, 0.9f).ay, 0.001f)
        assertEquals(0.3f, l.moved(1, 0.2f, 0f).ax, 0.001f)
        assertEquals(0.9f, l.moved(1, 0.2f, 0f).bx, 0.001f)
    }

    @Test fun invoicesFromExcel() {
        val f = java.io.File.createTempFile("nakl", ".xlsx")
        f.outputStream().use { Xlsx.write(it, listOf(Xlsx.Sheet("А", listOf(listOf("№", "Товар", "Мешков", "Коробок"), listOf(1, "Сахар & соль", 4, "10"), listOf(2, "", 1, 1)), listOf(5, 5, 5, 5)))) }
        assertEquals(listOf(Triple("Сахар & соль", 10, 4)), XlsxReader.invoices(XlsxReader.rows(f.inputStream())))
        assertEquals(listOf(Triple("Рис", 3, 0)), XlsxReader.invoices(listOf(listOf("Рис", "3"))))
    }

    @Test fun cargoAnswerBecomesBoxes() {
        val boxes = arrayOf(floatArrayOf(0.5f, 0.5f, 0.2f, 0.2f), floatArrayOf(0.51f, 0.5f, 0.2f, 0.2f), floatArrayOf(0.2f, 0.2f, 0.1f, 0.1f), floatArrayOf(0.8f, 0.8f, 0.1f, 0.1f))
        val logits = arrayOf(floatArrayOf(-5f, 3f, -4f), floatArrayOf(-5f, 2f, -4f), floatArrayOf(-5f, -3f, 1.5f), floatArrayOf(9f, -6f, -6f))
        val r = cargoBoxes(boxes, logits, listOf("-", "box", "sack"), 0.5f)
        assertEquals(listOf(Kind.BOX, Kind.SACK), r.map { it.first })
        assertEquals(0.4f, r[0].second.left, 0.001f)
    }

    @Test fun labelsAndHours() {
        assertEquals(Kind.BOX, kindOfLabel("Cardboard box"))
        assertEquals(Kind.SACK, kindOfLabel("мешок"))
        assertNull(kindOfLabel("person"))
        assertTrue(isWorkHour(9, 8, 20)); assertFalse(isWorkHour(20, 8, 20))
        assertTrue(isWorkHour(1, 20, 4)); assertFalse(isWorkHour(12, 20, 4))
    }

    @Test fun excelFileIsWritten() {
        val f = java.io.File.createTempFile("report", ".xlsx")
        f.outputStream().use { Xlsx.write(it, listOf(Xlsx.Sheet("По дням", listOf(listOf("Дата", "Люди"), listOf("30.12 <&>", 5)), listOf(14, 10)))) }
        assertTrue(f.length() > 500)
        println("xlsx " + f.path)
    }
}
