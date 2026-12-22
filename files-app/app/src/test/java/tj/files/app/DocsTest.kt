package tj.files.app

import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Старые документы сделаны LibreOffice из файлов Word, Excel и PowerPoint. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocsTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun res(n: String) = File(javaClass.getResource("/docs/$n")!!.toURI())
    /** Результат кладём в build: его же читает проверка интерфейса. */
    private fun read(n: String) = OldOffice.read(res(n)).also { File("build/olddoc").apply { mkdirs() }.let { d -> File(d, "$n.json").writeText(it.toString()) } }
    private fun JSONArray.objs() = (0 until length()).map { getJSONObject(it) }

    @Test fun word() {
        val b = read("a.doc").getJSONArray("blocks").objs()
        val text = b.filter { it.has("p") }.map { it.getString("p") }
        assertTrue("$text", "Договор аренды" in text)
        assertTrue("$text", text.any { it.contains("жирный и красный курсив. Тоҷикӣ: ҳуҷҷат, ӯ, қ, ғ, ҷ.") })
        val rows = b.first { it.has("rows") }.getJSONArray("rows").toString().replace("\\n", "|")
        // пустые ячейки на месте объединённых не ломают строки, два абзаца в ячейке остаются в ней
        assertEquals("""[["Я11|Я12","Я13"],["Я21","Я22","Я23|Я33"],["Я31","Я32",""]]""", rows)
    }

    @Test fun excel() {
        val r = read("b.xls").getJSONArray("sheets").objs()
        assertEquals(listOf("Продажи", "Второй лист"), r.map { it.getString("name") })
        val c = r[0].getJSONArray("cells").let { a -> (0 until a.length()).map { a.getJSONArray(it) } }.associate { (it.getInt(0) to it.getInt(1)) to it.get(2) }
        assertEquals("Товар", c[0 to 0]); assertEquals(1234.5, c[1 to 1]); assertEquals(46089.0, c[1 to 2].toString().toDouble(), 0.0)
        assertEquals(2469.0, c[1 to 4].toString().toDouble(), 0.0); assertEquals("строка 899", c[898 to 0])
        assertEquals("[[3,0,3,2]]", r[0].getJSONArray("merges").toString())
    }

    @Test fun powerPoint() {
        val s = read("a.ppt").getJSONArray("slides")
        assertEquals("$s", 2, s.length())
        assertTrue("$s", s.getJSONArray(0).toString().let { "Наш план" in it && "Второй пункт" in it }); assertTrue("$s", "Таблица" in s.getJSONArray(1).toString())
    }

    @Test fun brokenFilesGiveErrors() {
        for (n in listOf("a.doc", "b.xls", "a.ppt")) for (k in listOf(600, 3000, 9000)) {
            val f = File(tmp.root, n).apply { writeBytes(res(n).readBytes().copyOf(k)) }
            runCatching { OldOffice.read(f) }.exceptionOrNull()?.let { assertTrue("$it", it is Exception) } // не зависает и не съедает память
        }
        assertEquals("notOffice", runCatching { OldOffice.read(res("a.docx")) }.exceptionOrNull()?.message)
    }

    @Test fun zipEntries() {
        val f = res("a.docx")
        assertTrue("word/document.xml" in Archives.names(f)); assertEquals(emptyList<String>(), Archives.names(res("a.doc")))
        assertNull(Archives.entry(f, "нет.xml")); assertTrue(Archives.entry(f, "word/document.xml")!!.size > 500)
        assertEquals("big", runCatching { Archives.entry(f, "word/document.xml", 100) }.exceptionOrNull()?.message)
    }

    @Test fun manifestOpensDocuments() {
        val c = RuntimeEnvironment.getApplication()
        for (e in listOf("docx", "xlsx", "pptx", "doc", "xls", "ppt", "odt", "epub", "fb2", "rtf", "csv")) {
            val m = if (e in listOf("doc", "xls", "ppt", "odt", "rtf", "csv")) mapOf("doc" to "application/msword", "xls" to "application/vnd.ms-excel", "ppt" to "application/vnd.ms-powerpoint", "odt" to "application/vnd.oasis.opendocument.text", "rtf" to "application/rtf", "csv" to "text/csv").getValue(e) else Fs.mime("x.$e")
            assertEquals("$e $m", 1, c.packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://x/1"), m).setPackage(c.packageName), 0).size)
        }
    }
}
