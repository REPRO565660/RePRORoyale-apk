package tj.files.app

import org.junit.After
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
import java.util.zip.CRC32

/** Архивы в resources/rar сделаны официальной программой rar 5.5 и 7.23, пароль 1234. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RarLabelsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var d: File
    private val sums = mapOf("r.bin" to 0xe9245538, "r2.bin" to 0xe9245538, "n.txt" to 0xaa4c4dfc, "папка/файл.txt" to 0x2e763e4eL)

    @Before fun init() { d = tmp.root; Labels.init(RuntimeEnvironment.getApplication()) }
    @After fun clean() { Labels.all().keys().asSequence().toList().let { Labels.set(it, 0) } }

    private fun rar(n: String) = File(javaClass.getResource("/rar/$n")!!.toURI())
    private fun crc(f: File) = CRC32().apply { update(f.readBytes()) }.value
    private fun unrar(f: File, pwd: String? = null, only: Set<String>? = null, to: File = tmp.newFolder(), stop: () -> Boolean = { false }) =
        to to Archives.extract(f.path, to.path, pwd, only, { _, _ -> }, stop)
    private fun fails(msg: String, b: () -> Unit) = assertEquals(msg, runCatching(b).exceptionOrNull()?.message)

    @Test fun unpacksEveryKind() {
        for ((n, pwd) in listOf("plain" to null, "solid" to null, "blake" to null, "pwd" to "1234", "hpwd" to "1234", "rar4" to null, "rar4pwd" to "1234", "rar4hpwd" to "1234", "link" to null)) {
            val f = rar("$n.rar")
            val l = Archives.list(f.path, pwd)
            assertEquals(n, 6, l.getJSONArray("entries").length())
            assertEquals(n, pwd != null, l.getBoolean("encrypted"))
            val (o, k) = unrar(f, pwd)
            assertEquals(n, 4, k)
            sums.forEach { (p, c) -> assertEquals("$n $p", c, crc(File(o, p))) }
            assertTrue(n, File(o, "пусто").isDirectory)
            assertEquals(n, 4 + 3, o.walk().count()) // ничего лишнего: ни ссылки, ни временных файлов
            assertEquals(n, "OK: проверено файлов 4", Archives.test(f.path, pwd))
        }
    }

    @Test fun unpacksOnlySelected() {
        for (n in listOf("plain", "solid", "rar4")) {
            val (o, k) = unrar(rar("$n.rar"), only = setOf("папка"))
            assertEquals(n, 1, k)
            assertEquals(n, listOf("папка", "папка/файл.txt"), o.walk().drop(1).map { it.relativeTo(o).path }.toList())
            assertEquals(sums["папка/файл.txt"], crc(File(o, "папка/файл.txt")))
        }
        // r.bin хранится как повтор r2.bin
        val (o, _) = unrar(rar("link.rar"), only = setOf("r.bin"))
        assertEquals(listOf("r.bin"), o.list()!!.toList()); assertEquals(sums["r.bin"], crc(File(o, "r.bin")))
    }

    @Test fun asksForPassword() {
        for (n in listOf("pwd", "hpwd", "rar4pwd", "rar4hpwd")) for (p in listOf(null, "0000")) {
            val o = tmp.newFolder()
            assertEquals("$n $p", "password", runCatching { unrar(rar("$n.rar"), p, to = o) }.exceptionOrNull()?.message)
            assertEquals("$n $p", 0, o.walk().count { it.isFile })
        }
        for (n in listOf("hpwd", "rar4hpwd")) for (p in listOf(null, "0000")) fails("password") { Archives.list(rar("$n.rar").path, p) }
        assertTrue(Archives.list(rar("pwd.rar").path, null).getBoolean("encrypted"))
    }

    @Test fun volumesOpenFromAnyPart() {
        for ((n, pwd) in listOf("vol.part01.rar" to null, "vol.part03.rar" to null, "vols.part01.rar" to "1234", "vols.part02.rar" to "1234", "old.rar" to null, "old.r00" to null, "sp.part01.rar" to "1234", "r4s.part02.rar" to "1234")) {
            assertEquals(n, 6, Archives.list(rar(n).path, pwd).getJSONArray("entries").length())
            val (o, k) = unrar(rar(n), pwd)
            assertEquals(n, 4, k)
            sums.forEach { (p, c) -> assertEquals("$n $p", c, crc(File(o, p))) }
            for (one in sums.keys) { val (x, m) = unrar(rar(n), pwd, setOf(one)); assertEquals("$n $one", 1, m); assertEquals("$n $one", sums[one], crc(File(x, one))) }
        }
        val a = tmp.newFolder(); val b = tmp.newFolder()
        for (i in listOf(1, 2, 4)) rar("vol.part0$i.rar").copyTo(File(a, "vol.part0$i.rar"))
        rar("vol.part02.rar").copyTo(File(b, "vol.part02.rar"))
        fails("volume") { unrar(File(a, "vol.part01.rar")) }
        fails("volume") { unrar(File(b, "vol.part02.rar")) }
    }

    @Test fun brokenArchiveKeepsOldFile() {
        val bad = File(d, "bad.rar").apply { writeBytes(rar("plain.rar").readBytes().also { it[5000] = (it[5000] + 1).toByte() }) }
        val o = tmp.newFolder(); File(o, "r2.bin").writeText("старый")
        fails("broken") { unrar(bad, to = o) }
        fails("broken") { Archives.test(bad.path, null) }
        assertEquals("старый", File(o, "r2.bin").readText())
        assertEquals(listOf("r2.bin"), o.walk().filter { it.isFile }.map { it.name }.toList())
        fails("broken") { unrar(File(d, "cut.rar").apply { writeBytes(rar("plain.rar").readBytes().copyOf(120000)) }) }
        fails("broken") { unrar(File(d, "no.rar").apply { writeText("hello") }) }
    }

    @Test fun cancelStops() {
        var n = 0
        val o = tmp.newFolder()
        val e = runCatching { unrar(rar("plain.rar"), to = o) { ++n > 2 } }.exceptionOrNull()
        assertTrue("$e", e is InterruptedException)
        assertEquals(0, o.walk().count { it.name.endsWith(".part") })
    }

    private fun f(p: String) = File(Fs.ROOT, p).apply { parentFile!!.mkdirs(); writeText(p) }
    private fun label(x: File) = Labels.all().optInt(x.absolutePath)

    @Test fun labelFollowsFile() {
        val a = f("L/a.txt"); val b = f("L/b.txt")
        Labels.set(listOf(a.path), 1); Labels.set(listOf(b.path), 2)
        Fs.rename(listOf(a to "b.txt", b to "a.txt")) // обмен именами
        assertEquals(2, label(a)); assertEquals(1, label(b))
        val dst = File(Fs.ROOT, "M").apply { mkdirs() }
        val moved = Fs.copy(File(Fs.ROOT, "L"), dst, true)
        assertEquals(2, label(File(moved, "a.txt"))); assertEquals(0, label(a))
        val copy = Fs.copy(File(moved, "a.txt"), dst, false)
        assertEquals(0, label(copy)) // копия без метки
        assertEquals(1, Labels.counts().getInt(1))
        Trash.put(File(moved, "a.txt"))
        assertEquals(0, Labels.counts().getInt(1)); assertEquals(0, Labels.items(2).length())
        val back = File(Trash.restore(Trash.list().getJSONObject(0).getString("id")))
        assertEquals(2, label(back)); assertEquals(1, Labels.items(2).length())
        Fs.deleteRec(moved)
        assertEquals(0, Labels.all().length())
        f("M/L/a.txt"); assertEquals(0, Labels.counts().getInt(1)) // новый файл с тем же именем чистый
    }

    @Test fun labelsAreSaved() {
        val x = f("s.txt"); Labels.set(listOf(x.path), 5)
        val c = RuntimeEnvironment.getApplication()
        assertEquals("{\"${x.path}\":5}", File(c.filesDir, "labels.json").readText().replace("\\/", "/"))
        fails("Нет такой метки") { Labels.set(listOf(x.path), 9) }
        Labels.set(listOf(x.path), 0); assertEquals(0, Labels.all().length())
    }
}
