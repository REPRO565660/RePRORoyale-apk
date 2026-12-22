package tj.files.app

import android.content.Intent
import android.net.Uri
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var d: File
    private val no = { false }
    private val quiet: Progress = { _, _ -> }

    @Before fun init() { d = tmp.root }
    private fun f(p: String, t: String = p) = File(d, p).apply { parentFile!!.mkdirs(); writeText(t) }
    private fun fails(msg: String, b: () -> Unit) {
        val e = runCatching(b).exceptionOrNull()
        assertNotNull("ожидалась ошибка $msg", e)
        assertTrue("${e!!.message}", (e.message ?: "").contains(msg, true))
    }

    @Test fun copyKeepsBothAndMoveRemovesSource() {
        f("a/x.txt", "1"); f("b/x.txt", "2")
        val c = Fs.copy(File(d, "a/x.txt"), File(d, "b"), false)
        assertEquals("x (1).txt", c.name)
        assertEquals("2", File(d, "b/x.txt").readText())
        Fs.copy(File(d, "a"), File(d, "b"), true)
        assertFalse(File(d, "a").exists())
        assertEquals("1", File(d, "b/a/x.txt").readText())
    }

    @Test fun moveToSameFolderAndIntoItselfAreSafe() {
        val x = f("a/x.txt")
        assertEquals(x, Fs.copy(x, File(d, "a"), true))
        assertTrue(x.exists())
        File(d, "a/sub").mkdirs()
        fails("саму себя") { Fs.copy(File(d, "a"), File(d, "a/sub"), true) }
        assertTrue(x.exists())
    }

    @Test fun cancelledCopyLeavesNoPartialFile() {
        File(d, "out").mkdirs()
        val y = f("y.bin", "data")
        fails("cancelled") { Fs.copy(y, File(d, "out"), false, {}, { true }) }
        assertFalse(File(d, "out/y.bin").exists())
        assertTrue(y.exists())
    }

    @Test fun groupRenameHandlesOverlapAndConflicts() {
        val a = f("1.txt", "a"); val b = f("2.txt", "b")
        Fs.rename(listOf(a to "2.txt", b to "3.txt"))
        assertEquals("a", File(d, "2.txt").readText())
        assertEquals("b", File(d, "3.txt").readText())
        f("busy.txt")
        fails("exists") { Fs.rename(listOf(File(d, "2.txt") to "busy.txt")) }
        fails("exists") { Fs.rename(listOf(File(d, "2.txt") to "q.txt", File(d, "3.txt") to "Q.txt")) }
        fails("Недопустимое") { Fs.rename(listOf(File(d, "2.txt") to "../z.txt")) }
        assertEquals(setOf("2.txt", "3.txt", "busy.txt"), d.list()!!.toSet())
    }

    @Test fun archivesRoundTrip() {
        val src = f("src/папка/файл.txt", "привет"); f("src/b.bin", "x".repeat(200000)); File(d, "src/пусто").mkdirs()
        for ((fmt, ext) in listOf("zip" to "zip", "7z" to "7z", "tgz" to "tar.gz")) {
            val a = Archives.create(listOf(File(d, "src").path), "$d/o.$ext", fmt, 5, null, 0, quiet, no)
            assertTrue(fmt, Archives.list(a.path, null).getJSONArray("entries").length() >= 3)
            assertTrue(fmt, Archives.test(a.path, null).startsWith("OK"))
            val n = Archives.extract(a.path, "$d/out-$fmt", null, null, quiet, no)
            assertEquals(fmt, 2, n)
            assertEquals(fmt, src.readText(), File(d, "out-$fmt/src/папка/файл.txt").readText())
            assertTrue(fmt, File(d, "out-$fmt/src/пусто").isDirectory)
            assertEquals(fmt, 1, Archives.extract(a.path, "$d/one-$fmt", null, setOf("src/папка"), quiet, no))
        }
    }

    @Test fun zipPassword() {
        f("s.txt", "секрет")
        val a = Archives.create(listOf("$d/s.txt"), "$d/p.zip", "zip", 5, "1234", 0, quiet, no)
        assertTrue(Archives.list(a.path, null).getBoolean("encrypted"))
        fails("password") { Archives.extract(a.path, "$d/e0", null, null, quiet, no) }
        fails("password") { Archives.extract(a.path, "$d/e1", "0000", null, quiet, no) }
        Archives.extract(a.path, "$d/e2", "1234", null, quiet, no)
        assertEquals("секрет", File(d, "e2/s.txt").readText())
    }

    @Test fun evilArchiveCannotEscape() {
        val z = File(d, "evil.zip")
        ZipOutputStream(z.outputStream()).use { it.putNextEntry(ZipEntry("../hack.txt")); it.write(1); it.closeEntry() }
        assertTrue(runCatching { Archives.extract(z.path, "$d/safe", null, null, quiet, no) }.isFailure)
        assertFalse(File(d, "hack.txt").exists())
    }

    @Test fun trashRestoresToOldPlace() {
        val x = File(Fs.ROOT, "Docs/t.txt").apply { parentFile!!.mkdirs(); writeText("1") }
        assertTrue(Trash.put(x)); assertFalse(x.exists())
        val e = Trash.list().getJSONObject(0)
        assertEquals("t.txt", e.getString("name"))
        x.writeText("новый")
        val back = File(Trash.restore(e.getString("id")))
        assertEquals("t (1).txt", back.name); assertEquals("1", back.readText())
        assertEquals(0, Trash.list().length())
    }

    @Test fun duplicatesOldestFirst() {
        val a = f("a.bin", "z".repeat(300000)).apply { setLastModified(2000000) }
        val b = f("b.bin", "z".repeat(300000)).apply { setLastModified(1000000) }
        val c = f("c.bin", "z".repeat(150000) + "y" + "z".repeat(149999))
        val r = Cleaner.dupes(listOf(a, b, c).map { it to it.length() }, no)
        assertEquals(1, r.length())
        assertEquals("b.bin", r.getJSONArray(0).getJSONObject(0).getString("n"))
        assertEquals(2, r.getJSONArray(0).length())
    }

    @Test fun manifestOpensEveryDeclaredType() {
        val c = RuntimeEnvironment.getApplication()
        for (m in listOf("image/png", "video/mp4", "audio/mpeg", "application/pdf", "text/plain", "application/zip", "application/vnd.rar")) {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://x/1"), m).setPackage(c.packageName)
            assertEquals(m, 1, c.packageManager.queryIntentActivities(i, 0).size)
        }
        Opener.enable(c, "image", false)
        val d = Opener.defaults(c)
        assertEquals(5, d.length())
        assertFalse(d.getJSONObject(0).getBoolean("on")); assertTrue(d.getJSONObject(1).getBoolean("on"))
    }

    @Test fun providerUriRoundTrip() {
        val x = f("имя # 100%.txt")
        assertEquals(x.absolutePath, FilesProvider.file(Uri.parse(FilesProvider.uri(x).toString())).path)
    }
}
