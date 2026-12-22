package tj.files.app

import android.graphics.Bitmap
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Сеть проверяется на настоящих серверах: FM_NET="smb порт;ftp порт;ftps порт", пользователь tester, пароль «Пар0ль», общая папка «Общая». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetTest {
    @get:Rule val tmp = TemporaryFolder()
    private val c get() = RuntimeEnvironment.getApplication()
    private val quiet: Progress = { _, _ -> }
    private val no = { false }

    @Before fun init() { Net.init(c); Labels.init(c); Net.seal = { "z" + it.reversed() }; Net.unseal = { it.drop(1).reversed() } }
    private fun fails(msg: String, b: () -> Unit) = assertEquals(msg, runCatching(b).exceptionOrNull()?.message)
    private fun files(id: String, d: String) = Net.list(id, d).getJSONArray("items").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

    private fun round(type: String, port: Int, top: String) {
        fun add(pass: String = "Пар0ль", p: Int = port) = Net.save(JSONObject().put("type", type).put("host", "127.0.0.1").put("port", p).put("user", "tester").put("pass", pass))
        val id = add()
        if (type == "ftps") {
            val e = runCatching { Net.list(id, "/") }.exceptionOrNull()!!.message!!
            assertTrue(e, e.startsWith("netCert:"))
            Net.trust(id, "00:11"); assertEquals(e, runCatching { Net.list(id, "/") }.exceptionOrNull()?.message) // чужой сертификат не принят
            Net.trust(id, e.removePrefix("netCert:"))
        }
        if (type == "smb") assertEquals(listOf("Общая"), files(id, "").map { it.getString("n") })
        val dir = "$top/проба ${System.nanoTime()}"
        Net.mkdir(id, top.ifEmpty { "/" }, dir.substringAfterLast('/'))
        fails("exists") { Net.mkdir(id, top.ifEmpty { "/" }, dir.substringAfterLast('/')) }
        // Туда и обратно: папка, русские и таджикские имена, пустой и большой файл.
        val src = tmp.newFolder("Ҳуҷҷатҳо $type")
        File(src, "вложенная").mkdirs()
        File(src, "привет.txt").writeText("Салом")
        File(src, "пустой").writeText("")
        val big = File(src, "вложенная/большой.bin").apply { writeBytes(ByteArray(9_000_001) { (it * 31 / 7).toByte() }) }
        assertEquals(3, Net.put(id, listOf(src), dir, quiet, no))
        assertEquals(1, Net.put(id, listOf(File(src, "привет.txt")), dir, quiet, no))
        assertEquals(1, Net.put(id, listOf(File(src, "привет.txt")), dir, quiet, no)) // одноимённый не заменяем
        assertEquals(setOf(src.name, "привет.txt", "привет (1).txt"), files(id, dir).map { it.getString("n") }.toSet())
        val one = files(id, dir).first { it.getString("n") == "привет.txt" }
        assertEquals(10L, one.getLong("s")); assertTrue(one.getLong("m") > 1_600_000_000_000)
        val out = tmp.newFolder("out-$type")
        val got = Net.get(id, listOf(Net.NetFile("$dir/${src.name}", true, 0)), out, quiet, no)
        assertEquals(src.walk().map { it.relativeTo(src).path }.toSet(), got[0].walk().map { it.relativeTo(got[0]).path }.toSet())
        assertArrayEquals(big.readBytes(), File(got[0], "вложенная/большой.bin").readBytes())
        assertEquals("Салом", File(Net.fetch(c, id, Net.NetFile("$dir/привет.txt", false, 10), quiet, no)).readText())
        // Отмена посреди передачи не оставляет обрывков ни здесь, ни на сервере.
        var n = 0
        fails("cancelled") { Net.get(id, listOf(Net.NetFile("$dir/${src.name}/вложенная/большой.bin", false, big.length())), out, quiet) { ++n > 4 } }
        assertEquals(1, out.list()!!.size)
        n = 0; fails("cancelled") { Net.put(id, listOf(big), dir, quiet) { ++n > 4 } }
        assertFalse(files(id, dir).any { it.getString("n") == "большой.bin" })
        Net.rename(id, "$dir/привет (1).txt", "новое имя.txt")
        fails("exists") { Net.rename(id, "$dir/новое имя.txt", "привет.txt") }
        assertTrue(files(id, dir).any { it.getString("n") == "новое имя.txt" })
        fails(if (type == "smb") "netMissing" else "netDenied") { Net.list(id, "$dir/нет такой") }
        Net.delete(id, listOf(Net.NetFile(dir, true, 0)), quiet, no)
        assertFalse(files(id, top).any { it.getString("n") == dir.substringAfterLast('/') })
        val wrong = add("мимо"); if (type == "ftps") Net.trust(wrong, JSONObject(File(c.filesDir, "net.json").readText().let { """{"a":$it}""" }).getJSONArray("a").getJSONObject(0).getString("cert"))
        fails("netAuth") { Net.list(wrong, "") }
        fails("netHost") { Net.list(add(p = 1), "") }
    }

    private fun env() = (System.getenv("FM_NET") ?: "").split(';').associate { it.substringBefore(' ') to it.substringAfter(' ').toIntOrNull() }
    @Test fun smb() { val p = env()["smb"]; assumeTrue(p != null); round("smb", p!!, "/Общая") }
    @Test fun ftp() { val p = env()["ftp"]; assumeTrue(p != null); round("ftp", p!!, "") }
    @Test fun ftps() { val p = env()["ftps"]; assumeTrue(p != null); round("ftps", p!!, "") }

    @Test fun passwordsStaySafe() {
        val o = JSONObject().put("type", "smb").put("host", " \\\\nas\\ ").put("user", "u").put("pass", "secret")
        val id = Net.save(o)
        val raw = { File(c.filesDir, "net.json").readText() }
        assertFalse(raw().contains("secret")); assertFalse(Net.all().toString().contains("terces")); assertEquals("nas", Net.all().getJSONObject(0).getString("host"))
        o.remove("pass"); o.put("id", id).put("host", "nas").put("name", "Дом"); Net.save(o); assertTrue(raw().contains("zterces"))
        o.put("host", "чужой.example"); Net.save(o); assertFalse("пароль не уходит на другой сервер", raw().contains("terces"))
        fails("netAddr") { Net.save(JSONObject().put("type", "ftp").put("host", "a b")) }
        Net.remove(id); assertEquals(0, Net.all().length())
    }

    @Test fun brokenShareAnswers() {
        fails("netBroken") { Shares.parse(ByteArray(30) { 1 }) }
        fails("netBroken") { Shares.parse(ByteArray(2)) }
        val b = java.nio.ByteBuffer.allocate(40).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(1).putInt(1).putInt(1).putInt(0x7fffffff).putInt(1)
        fails("netBroken") { Shares.parse(b.array()) }
        // Ответ из двух кусков, второй пришёл в два приёма.
        fun part(flag: Int, t: String) = java.nio.ByteBuffer.allocate(24 + t.length).order(java.nio.ByteOrder.LITTLE_ENDIAN).put(5).put(0).put(2).put(flag.toByte()).putInt(16).putShort((24 + t.length).toShort()).also { it.position(24); it.put(t.toByteArray()) }.array()
        val two = part(2, "world"); val q = ArrayDeque(listOf(two.copyOf(10), two.copyOfRange(10, two.size)))
        assertEquals("hello world", String(Shares.answer(part(1, "hello ")) { q.removeFirst() }))
        fails("netBroken") { Shares.answer(part(1, "x")) { ByteArray(0) } }
    }

    @Test fun queue() {
        val q = Queue(listOf("a", "b", "c"), 1)
        assertTrue(q.next(true)); assertEquals("c", q.current); assertFalse(q.next(true)); assertEquals("c", q.current)
        q.next(false); assertEquals("a", q.current); q.prev(); assertEquals("c", q.current)
        q.repeat = "one"; assertTrue(q.next(true)); assertEquals("c", q.current)
        q.repeat = "off"; q.shuffle(true)
        val seen = mutableSetOf(q.current); while (q.next(true)) seen += q.current
        assertEquals(3, seen.size)
    }

    /** Служба музыки целиком, на подменённом проигрывателе Android. */
    @Test fun musicService() {
        val a = tmp.newFile("Песня 1.mp3").path; val b = tmp.newFile("Песня 2.mp3").path
        listOf(a, b).forEach { org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(org.robolectric.shadows.util.DataSource.toDataSource(it), org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(60000, 0)) }
        fun idle() = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val s = org.robolectric.Robolectric.buildService(PlayerService::class.java).create()
        fun cmd(x: String, v: String = "") { s.get().onStartCommand(android.content.Intent(x).putExtra("v", v), 0, 1); idle() }
        PlayerService.play(c, listOf(a, b), 0); cmd("start")
        fun st() = PlayerService.state!!
        assertEquals(a, st().getString("p")); assertTrue(st().getBoolean("play")); assertEquals(60000, st().getInt("dur")); assertEquals("Песня 1", st().getString("title"))
        assertNotNull("есть уведомление", org.robolectric.Shadows.shadowOf(s.get()).lastForegroundNotification)
        cmd("toggle"); assertFalse(st().getBoolean("play")); cmd("toggle"); assertTrue(st().getBoolean("play"))
        cmd("seek", "30000"); assertEquals(30000, st().getInt("pos"))
        cmd("next"); assertEquals(b, st().getString("p")); cmd("jump", "0"); assertEquals(a, st().getString("p"))
        cmd("repeat", "all"); assertEquals("all", st().getString("repeat"))
        s.destroy(); assertNull(PlayerService.state)
    }

    private fun png(w: Int, h: Int) = ByteArrayOutputStream().also { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    private fun zip(vararg e: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> e.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()

    @Test fun iconPacks() {
        val inner = zip("res/drawable-xxhdpi/com.android.fileexplorer.png" to png(200, 100), "res/drawable-xxhdpi/com.miui.player.png" to png(64, 64), "transform_config.xml" to "x".toByteArray())
        val mtz = tmp.newFile("тема.mtz").apply { writeBytes(zip("description.xml" to "x".toByteArray(), "icons" to inner)) }
        assertEquals(2, Icons.importPack(c, mtz))
        assertEquals(setOf("folder", "audio"), Icons.all(c).keys().asSequence().toSet())
        assertEquals(1, Icons.importPack(c, tmp.newFile("a.zip").apply { writeBytes(zip("My/Video.PNG" to png(9, 9), "лишнее.png" to png(9, 9))) }))
        fails("noIcons") { Icons.importPack(c, tmp.newFile("b.zip").apply { writeBytes(zip("readme.txt" to ByteArray(3))) }) }
        fails("noIcons") { Icons.importPack(c, tmp.newFile("c.zip").apply { writeText("не архив") }) }
        Icons.reset(c, "folder"); assertFalse(Icons.all(c).has("folder")); Icons.reset(c, null); assertEquals(0, Icons.all(c).length())
        assertTrue(runCatching { Icons.file(c, "../x") }.isFailure)
    }

    @Test fun organizeAndUndo() {
        val d = tmp.newFolder("Загрузки")
        fun f(n: String, t: String = n) = File(d, n).apply { parentFile!!.mkdirs(); writeText(t) }
        val a = f("a.jpg"); val b = f("b.pdf"); f("Фото/a.jpg", "старое"); f("Документы", "файл с именем папки"); val deep = f("sub/c.jpg")
        Labels.set(listOf(a.path), 3)
        val before = d.walk().filter { it.isFile }.associate { it.path to it.readText() }
        val r = Fs.organize(d, listOf("Фото" to listOf(a.path, deep.path), "Документы" to listOf(b.path)), quiet, no)
        assertEquals("старое", File(d, "Фото/a.jpg").readText()); assertEquals("a.jpg", File(d, "Фото/a (1).jpg").readText())
        assertTrue(File(d, "Документы (1)/b.pdf").isFile); assertTrue(deep.isFile)
        assertEquals(3, Labels.all().getInt(File(d, "Фото/a (1).jpg").path))
        val m = r.getJSONArray("moves").let { x -> (0 until x.length()).map { x.getJSONArray(it).let { p -> File(p.getString(0)) to File(p.getString(1)) } } }
        Fs.organizeUndo(m, r.getJSONArray("made").let { x -> (0 until x.length()).map { File(x.getString(it)) } })
        assertEquals(before, d.walk().filter { it.isFile }.associate { it.path to it.readText() })
        assertFalse(File(d, "Документы (1)").exists()); assertEquals(3, Labels.all().getInt(a.path))
    }
}
