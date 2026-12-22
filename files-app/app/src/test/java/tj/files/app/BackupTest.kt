package tj.files.app

import android.app.job.JobScheduler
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
import java.io.File
import java.io.InputStream
import java.io.OutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
    @get:Rule val tmp = TemporaryFolder()
    private val c get() = RuntimeEnvironment.getApplication()
    private val quiet: Progress = { _, _ -> }
    private val old = 1_700_000_000_000 // ноябрь 2023
    private val srv by lazy { tmp.newFolder("server") }

    @Before fun init() { Net.init(c); Net.seal = { it }; Net.unseal = { it } }
    private fun photo(n: String, t: String, time: Long = old) = File(tmp.root, n).apply { parentFile!!.mkdirs(); writeText(t); setLastModified(time) }

    /** Сервер в папке; умеет рвать связь на середине файла. */
    private inner class Local(var cut: Int = -1, val bad: String = "") : Remote {
        private fun f(p: String) = File(srv, p)
        override fun list(path: String) = (f(path).listFiles() ?: throw NetException("netMissing")).map { NetItem(it.name, it.isDirectory, it.length(), it.lastModified()) }
        override fun read(path: String, sink: (InputStream) -> Unit) = f(path).inputStream().use(sink)
        override fun write(path: String, source: (OutputStream) -> Unit) {
            check(!f(path).exists())
            if (bad.isNotEmpty() && bad in path) throw NetException("netDenied")
            f(path).outputStream().use { o -> source(o); if (cut-- == 0) { o.write(1); throw java.net.SocketTimeoutException() } }
        }
        override fun mkdir(path: String) { check(f(path).mkdir()) }
        override fun delete(path: String, dir: Boolean) { check(f(path).delete()) }
        override fun rename(from: String, to: String) { check(!f(to).exists() && f(from).renameTo(f(to))) }
        override fun close() {}
    }
    private fun tree() = srv.walk().filter { it.isFile }.associate { it.relativeTo(srv).path to it.readText() }

    @Test fun copiesByMonthAndNeverReplaces() {
        val l = listOf(photo("a/1.jpg", "one"), photo("b/1.jpg", "другое"), photo("2.jpg", "two", old + 40L * 86400_000), photo("пишется.jpg", "x", System.currentTimeMillis()))
        val m = ArrayList<File>(); val r = Backup.Result()
        Backup.copy(Local(), "/Тел", l, { m += it }, r, quiet) { false }
        val want = mapOf("Тел/2023-11/1.jpg" to "one", "Тел/2023-11/1 (1).jpg" to "другое", "Тел/2023-12/2.jpg" to "two")
        assertEquals(want, tree()); assertEquals(3, r.done); assertEquals(l.take(3), m)
        // Список скопированного потерян (например, программу переустановили): дублей всё равно нет.
        val again = Backup.Result(); Backup.copy(Local(), "/Тел", l, {}, again, quiet) { false }
        assertEquals(want, tree()); assertEquals(0, again.done)
    }

    @Test fun brokenConnectionLeavesNoHalfFiles() {
        val l = (1..5).map { photo("$it.jpg", "photo$it") }
        val m = ArrayList<File>()
        val e = runCatching { Backup.copy(Local(cut = 2), "/T", l, { m += it }, Backup.Result(), quiet) { false } }.exceptionOrNull()
        assertEquals("netHost", e?.message); assertEquals(2, m.size); assertEquals(2, tree().size)
        // Обрывок от выключенного телефона убираем и передаём заново.
        File(srv, "T/2023-11/3.jpg.fmpart").writeText("ph")
        Backup.copy(Local(), "/T", l - m.toSet(), { m += it }, Backup.Result(), quiet) { false }
        assertEquals((1..5).associate { "T/2023-11/$it.jpg" to "photo$it" }, tree())
    }

    @Test fun oneBadFileDoesNotStopOthers() {
        val r = Backup.Result(); val l = listOf(photo("1.jpg", "a"), photo("плохой.jpg", "b"), photo("3.jpg", "c"))
        Backup.copy(Local(bad = "плохой"), "/T", l, {}, r, quiet) { false }
        assertEquals(2, r.done); assertEquals(1, r.failed)
        assertEquals("cancelled", runCatching { Backup.copy(Local(), "/T", l, {}, r, quiet) { true } }.exceptionOrNull()?.message)
    }

    private fun real(type: String, top: String) {
        val p = (System.getenv("FM_NET") ?: "").split(';').associate { it.substringBefore(' ') to it.substringAfter(' ').toIntOrNull() }[type]; assumeTrue(p != null)
        val id = Net.save(JSONObject().put("type", type).put("host", "127.0.0.1").put("port", p).put("user", "tester").put("pass", "Пар0ль"))
        runCatching { Net.list(id, "/") }.exceptionOrNull()?.message?.takeIf { it.startsWith("netCert:") }?.let { Net.trust(id, it.removePrefix("netCert:")) }
        val root = "$top/Redmi ${System.nanoTime()}"
        val l = listOf(photo("a/фото.jpg", "one"), photo("b/фото.jpg", "двадцать"))
        for (want in listOf(2, 0)) { val r = Backup.Result(); Net.remote(id).use { Backup.copy(it, root, l, {}, r, quiet) { false } }; assertEquals(want, r.done); assertEquals(0, r.failed) }
        val a = Net.list(id, "$root/2023-11").getJSONArray("items")
        assertEquals(setOf("фото.jpg 3", "фото (1).jpg 16"), (0 until a.length()).map { a.getJSONObject(it).let { x -> x.getString("n") + " " + x.getLong("s") } }.toSet())
        Net.delete(id, listOf(Net.NetFile(root, true, 0)), quiet) { false }
    }
    @Test fun smb() = real("smb", "/Общая")
    @Test fun ftp() = real("ftp", "")
    @Test fun ftps() = real("ftps", "")

    @Test fun scheduleFollowsSwitch() {
        val js = c.getSystemService(JobScheduler::class.java); val o = Backup.config(c)
        assertFalse(o.getBoolean("on"))
        Backup.save(c, o.put("on", true).put("id", "x").put("dir", "/a").put("charge", true))
        val j = js.getPendingJob(41)!!; assertTrue(j.isPersisted && j.isPeriodic && j.isRequireCharging)
        File(c.filesDir, "backup.done").writeText("1\n2\n"); assertEquals(2, Backup.state(c).getInt("total"))
        Backup.save(c, o.put("video", true)); assertEquals(2, Backup.state(c).getInt("total"))
        Backup.save(c, o.put("dir", "/b")); assertEquals("новая папка — новый список", 0, Backup.state(c).getInt("total"))
        Backup.save(c, o.put("on", false)); assertTrue(js.allPendingJobs.isEmpty())
        Backup.run(c); assertFalse("ошибка записана, программа жива", Backup.state(c).isNull("last"))
    }

    /** База телефона, как настоящая: запросы выполняет SQLite. */
    class Media : android.content.ContentProvider() {
        companion object { val db: android.database.sqlite.SQLiteDatabase by lazy { android.database.sqlite.SQLiteDatabase.create(null).apply { execSQL("CREATE TABLE f(_data TEXT, _size INTEGER, date_modified INTEGER, media_type INTEGER)") } } }
        override fun onCreate() = true
        override fun query(u: android.net.Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = db.query("f", p, s, a, null, null, o)
        override fun getType(u: android.net.Uri) = null
        override fun insert(u: android.net.Uri, v: android.content.ContentValues?) = null
        override fun delete(u: android.net.Uri, s: String?, a: Array<String>?) = 0
        override fun update(u: android.net.Uri, v: android.content.ContentValues?, s: String?, a: Array<String>?) = 0
    }

    @Test fun smartFoldersAndPhotoChoice() {
        org.robolectric.Robolectric.setupContentProvider(Media::class.java, "media")
        val now = System.currentTimeMillis()
        fun add(n: String, type: Int, mb: Long, days: Long) = photo(n, "x", now - days * 86400_000).also { Media.db.execSQL("INSERT INTO f VALUES(?,?,?,?)", arrayOf<Any>(it.path, (mb shl 20) + 1, it.lastModified() / 1000, type)) }
        add("Download/Отчёт.PDF", 0, 1, 2); add("Download/старый.pdf", 0, 1, 20); add("DCIM/Camera/a.jpg", 1, 3, 1); add("DCIM/Camera/v.mp4", 3, 200, 90); add("DCIM/Screenshots/s.jpg", 1, 1, 3); add("Pictures/мем.jpg", 1, 1, 4); add("DCIM/.FMTrash/t.jpg", 1, 1, 1)
        fun q(s: String) = Fs.smart(c, JSONObject(s)).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("n") }.toSet() }
        assertEquals(setOf("Отчёт.PDF"), q("""{"kinds":["pdf"],"days":7}""")); assertEquals(setOf("v.mp4"), q("""{"kinds":["video"],"min":100}"""))
        assertEquals(setOf("s.jpg"), q("""{"kinds":["image"],"text":"ScreenShot"}""")); assertEquals(setOf("Отчёт.PDF", "старый.pdf", "a.jpg", "v.mp4", "s.jpg", "мем.jpg"), q("{}"))
        assertEquals(setOf("Отчёт.PDF"), q("""{"kinds":["pdf","video"],"text":"отчёт","days":30}"""))
        fun p(s: String, v: Boolean = false, since: Long = 0) = Fs.photos(c, s, v, since).map { it.name }
        assertEquals(listOf("a.jpg"), p("camera")); assertEquals(listOf("v.mp4", "a.jpg"), p("camera", true)); assertEquals(listOf("s.jpg", "a.jpg"), p("shots")); assertEquals(listOf("мем.jpg", "s.jpg", "a.jpg"), p("all")); assertEquals(listOf("a.jpg"), p("all", since = now - 2 * 86400_000))
    }

    @Test fun pipShape() { assertEquals(2.35, PlayerActivity.shape(4000, 1000).toDouble(), .01); assertEquals(1 / 2.35, PlayerActivity.shape(100, 900).toDouble(), .01); assertEquals(16 / 9.0, PlayerActivity.shape(1920, 1080).toDouble(), .01) }

    /** Маленькое окно: видео не останавливается, крестик закрывает проигрыватель. */
    @Test fun pipLife() {
        val f = tmp.newFile("v.mp4").path
        org.robolectric.Shadows.shadowOf(c.packageManager).setSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        val a = org.robolectric.Robolectric.buildActivity(PlayerActivity::class.java, android.content.Intent().putExtra("p", f)).setup()
        val cfg = c.resources.configuration
        a.pause(); a.get().onPictureInPictureModeChanged(true, cfg); assertFalse(a.get().isFinishing)
        a.get().onPictureInPictureModeChanged(false, cfg); a.resume(); assertFalse("развернули", a.get().isFinishing)
        a.pause(); a.get().onPictureInPictureModeChanged(true, cfg); a.stop(); assertTrue("закрыли", a.get().isFinishing); a.destroy()
    }
}
