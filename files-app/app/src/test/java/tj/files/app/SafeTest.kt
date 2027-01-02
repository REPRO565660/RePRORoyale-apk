package tj.files.app

import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** Подмена хранилища ключей Android: на компьютере его нет. */
object Fake { val keys = HashMap<String, Key>() }
class FakeStore : KeyStoreSpi() {
    override fun engineGetKey(a: String, p: CharArray?) = Fake.keys[a]
    override fun engineContainsAlias(a: String) = a in Fake.keys
    override fun engineLoad(s: InputStream?, p: CharArray?) {}
    override fun engineGetCertificateChain(a: String?) = null
    override fun engineGetCertificate(a: String?) = null
    override fun engineGetCreationDate(a: String?) = Date()
    override fun engineSetKeyEntry(a: String, k: Key, p: CharArray?, c: Array<java.security.cert.Certificate>?) { Fake.keys[a] = k }
    override fun engineSetKeyEntry(a: String?, k: ByteArray?, c: Array<java.security.cert.Certificate>?) {}
    override fun engineSetCertificateEntry(a: String?, c: java.security.cert.Certificate?) {}
    override fun engineDeleteEntry(a: String?) {}
    override fun engineAliases() = Collections.enumeration(Fake.keys.keys)
    override fun engineSize() = Fake.keys.size
    override fun engineIsKeyEntry(a: String?) = true
    override fun engineIsCertificateEntry(a: String?) = false
    override fun engineGetCertificateAlias(c: java.security.cert.Certificate?) = null
    override fun engineStore(s: OutputStream?, p: CharArray?) {}
}
class FakeGen : KeyGeneratorSpi() {
    private var name = ""
    override fun engineInit(r: SecureRandom?) {}
    override fun engineInit(p: AlgorithmParameterSpec, r: SecureRandom?) { name = (p as android.security.keystore.KeyGenParameterSpec).keystoreAlias }
    override fun engineInit(n: Int, r: SecureRandom?) {}
    override fun engineGenerateKey(): SecretKey = SecretKeySpec(ByteArray(32).also { SecureRandom().nextBytes(it) }, "AES").also { Fake.keys[name] = it }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SafeTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var d: File
    private val c get() = RuntimeEnvironment.getApplication()
    private val quiet: Progress = { _, _ -> }
    private val no = { false }
    @Before fun init() {
        d = tmp.root
        Fake.keys.clear()
        Security.removeProvider("AndroidKeyStore")
        Security.addProvider(object : Provider("AndroidKeyStore", 1.0, "") { init { put("KeyStore.AndroidKeyStore", FakeStore::class.java.name); put("KeyGenerator.AES", FakeGen::class.java.name) } })
    }
    private fun f(p: String, t: String = p) = File(d, p).apply { parentFile!!.mkdirs(); writeText(t) }
    private fun err(b: () -> Unit) = runCatching(b).exceptionOrNull()?.message

    // ---------- Сейф
    @Test fun vaultFrom22Opens() {
        val a = f("дом/тайна.txt", "секрет".repeat(50000)); val b = f("дом/б.bin", "x")
        val old = tj.files.old.Vault(c); old.setPin("4711"); assertEquals(2, old.add(listOf(a.path, b.path), quiet, no))
        assertFalse(a.exists())
        val v = Vault(c)
        assertTrue(v.hasPin); assertEquals("vaultLocked", err { v.items() })
        assertFalse(v.check("0000")); assertTrue(v.check("4711"))
        val l = v.items(); assertEquals(2, l.length())
        val id = (0..1).map { l.getJSONObject(it) }.first { it.getString("n") == "тайна.txt" }.getString("id")
        assertEquals("секрет".repeat(50000), v.openTemp(id).readText())
        v.clearTemp()
        assertEquals(a.path, v.export(id, null)); assertEquals("секрет".repeat(50000), a.readText())
        // И обратно: записанное новой версией читает старая, то есть формат прежний.
        v.add(listOf(a.path), quiet, no)
        val o = tj.files.old.Vault(c); assertTrue(o.check("4711"))
        val n = o.list().let { x -> (0 until x.length()).map { x.getJSONObject(it) }.first { it.getString("n") == "тайна.txt" } }
        assertEquals("секрет".repeat(50000), o.openTemp(n.getString("id")).readText())
    }

    @Test fun vaultIsClosedUntilPin() {
        val v = Vault(c); v.setPin("1111"); v.add(listOf(f("a.txt").path), quiet, no)
        val id = v.items().getJSONObject(0).getString("id")
        v.open = false
        for (b in listOf<() -> Unit>({ v.items() }, { v.openTemp(id) }, { v.export(id, null) }, { v.remove(id) }, { v.setPin("2222") })) assertEquals("vaultLocked", err(b))
        assertEquals(1, v.add(listOf(f("b.txt").path), quiet, no)) // положить в закрытый сейф можно
        assertTrue(v.check("1111")); assertEquals(2, v.items().length())
    }

    @Test fun wrongPinWaitsAndSurvivesRestart() {
        val t = 1_800_000_000_000L
        Vault(c).apply { setPin("1234"); open = false }
        repeat(4) { assertFalse(Vault(c).check("0000", t)); assertEquals(0, Vault(c).wait(t)) }
        assertFalse(Vault(c).check("0000", t)); assertEquals(30, Vault(c).wait(t))
        assertEquals("pinWait:30", err { Vault(c).check("1234", t) }) // даже верный PIN ждёт
        assertFalse(Vault(c).check("0000", t + 30000)); assertEquals(60, Vault(c).wait(t + 30000))
        assertEquals(60, Vault(c).wait(t - 999999)) // часы назад не помогают
        repeat(9) { i -> runCatching { Vault(c).check("0000", t + (i + 1) * 4000000L) } }
        assertEquals(3600, Vault(c).wait(t + 9 * 4000000L))
        assertTrue(Vault(c).check("1234", t + 99 * 4000000L)); assertEquals(0, Vault(c).wait(t))
    }

    @Test fun failedVaultAddKeepsOriginal() {
        val v = Vault(c); v.setPin("1111")
        val x = f("big.bin", "y".repeat(400000)); var n = 0
        assertEquals("cancelled", err { v.add(listOf(x.path), quiet) { ++n > 2 } })
        assertEquals(400000, x.length()); assertEquals(0, v.items().length())
        assertEquals(0, File(c.filesDir, "vault").list()!!.count { it.endsWith(".bin") })
    }

    @Test fun vaultLocksInBackground() {
        val k = Robolectric.buildActivity(MainActivity::class.java).create().start().resume(); val act = k.get()
        val v = MainActivity::class.java.getDeclaredMethod("getVault").apply { isAccessible = true }.invoke(act) as Vault
        val view = MainActivity::class.java.getDeclaredField("viewing").apply { isAccessible = true }
        val loop = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        v.setPin("1111"); k.pause().stop(); assertFalse(v.open)
        k.restart().start().resume(); assertTrue(v.check("1111"))
        // Файл открыт в другой программе: пять минут отсрочки
        view.setBoolean(act, true); k.pause().stop(); loop.idleFor(java.time.Duration.ofMinutes(4)); assertTrue(v.open)
        k.restart().start().resume(); assertFalse(view.getBoolean(act)); loop.idleFor(java.time.Duration.ofMinutes(10)); assertTrue(v.open)
        view.setBoolean(act, true); k.pause().stop(); loop.idleFor(java.time.Duration.ofMinutes(6)); assertFalse(v.open)
        k.destroy()
    }

    // ---------- Корзина
    @Test fun cleaningOldTrashKeepsNewFiles() {
        Trash.empty()
        val old = File(Fs.ROOT, "старый.txt").apply { writeText("1") }; assertTrue(Trash.put(old))
        val ids = Trash.list().let { l -> (0 until l.length()).map { l.getJSONObject(it).getString("id") } }
        ids.forEach(Trash::remove)
        val x = File(Fs.ROOT, "нужный.txt").apply { writeText("2") }; assertTrue(Trash.put(x))
        assertEquals(1, Trash.list().length()); assertEquals("2", File(Trash.restore(Trash.list().getJSONObject(0).getString("id"))).readText())
    }

    @Test fun trashShowsFilesWithoutDescription() {
        Trash.empty()
        File(Trash.dir, "abc_1234").apply { writeText("жив"); setLastModified(1000) }
        val o = Trash.list().getJSONObject(0)
        assertEquals("", o.getString("name")); assertEquals(30, o.getInt("left"))
        Trash.purgeOld(); assertEquals(1, Trash.list().length())
        assertEquals("жив", File(Trash.restore("abc_1234")).readText()); assertEquals(0, Trash.list().length())
        // Перенос прошёл, а переименовать описание не успели
        val x = File(Fs.ROOT, "t.txt").apply { writeText("3") }; Trash.put(x)
        val id = Trash.list().getJSONObject(0).getString("id"); File(Trash.dir, "$id.json").renameTo(File(Trash.dir, "$id.tmp"))
        assertEquals("t.txt", Trash.list().getJSONObject(0).getString("name")); assertEquals(x.path, Trash.restore(id))
        assertFalse(File(Trash.dir, "$id.tmp").exists())
    }

    // ---------- Архивы
    @Test fun unpackingNeverReplaces() {
        f("src/a.txt", "из архива"); f("src/п/b.txt", "b")
        for ((fmt, ext) in listOf("zip" to "zip", "7z" to "7z", "tgz" to "tar.gz")) {
            val a = Archives.create(listOf(File(d, "src/a.txt").path, File(d, "src/п").path), File(d, "x.$ext").path, fmt, 5, null, 0, quiet, no)
            val o = tmp.newFolder(); File(o, "a.txt").writeText("мой")
            assertEquals(fmt, 2, Archives.extract(a.path, o.path, null, null, quiet, no))
            assertEquals(fmt, "мой", File(o, "a.txt").readText()); assertEquals(fmt, "из архива", File(o, "a (1).txt").readText()); assertEquals("b", File(o, "п/b.txt").readText())
            Archives.extract(a.path, o.path, null, null, quiet, no, replace = true)
            assertEquals(fmt, "из архива", File(o, "a.txt").readText())
            assertFalse(fmt, File(o, "a (2).txt").exists())
            assertEquals(0, o.walk().count { it.name.endsWith(".part") })
            assertEquals("exists", err { Archives.create(listOf(File(d, "src/a.txt").path), a.path, fmt, 5, null, 0, quiet, no) }); assertTrue(a.length() > 0)
        }
        val g = File(d, "one.txt.gz"); java.util.zip.GZIPOutputStream(g.outputStream()).use { it.write("gz".toByteArray()) }
        val o = tmp.newFolder(); repeat(2) { Archives.extract(g.path, o.path, null, null, quiet, no) }
        assertEquals(setOf("one.txt", "one (1).txt"), o.list()!!.toSet())
        val r = File(d, "plain.rar").apply { writeBytes(SafeTest::class.java.getResourceAsStream("/rar/plain.rar")!!.readBytes()) }
        val q = tmp.newFolder(); File(q, "r2.bin").writeText("мой"); Archives.extract(r.path, q.path, null, null, quiet, no)
        assertEquals("мой", File(q, "r2.bin").readText()); assertTrue(File(q, "r2 (1).bin").length() > 3)
    }

    @Test fun brokenZipLeavesNothing() {
        val b = ByteArrayOutputStream(); ZipOutputStream(b).use { z -> z.putNextEntry(ZipEntry("a.bin")); z.write(ByteArray(300000) { (it * 7 % 251).toByte() }) }
        val z = File(d, "b.zip").apply { writeBytes(b.toByteArray().also { it[400] = (it[400] + 1).toByte() }) }
        val o = tmp.newFolder(); File(o, "a.bin").writeText("мой")
        assertNotNull(err { Archives.extract(z.path, o.path, null, null, quiet, no) })
        assertEquals(listOf("a.bin"), o.list()!!.toList()); assertEquals("мой", File(o, "a.bin").readText())
    }

    // ---------- Редактор и запись
    @Test fun editorKeepsEncoding() {
        fun round(name: String, b: ByteArray, edit: (String) -> String): ByteArray { val x = File(d, name).apply { writeBytes(b) }; val o = Texts.read(x); Texts.write(x, edit(o.getString("t").replace("\r\n", "\n")), o.getString("cs"), o.getBoolean("bom"), o.getBoolean("crlf")); return x.readBytes() }
        val t = "Привет, это старый файл\r\nвторая строка\r\n"
        for (cs in listOf("UTF-8", "windows-1251", "IBM866")) assertArrayEquals(cs, (t + "ещё").toByteArray(charset(cs)), round("$cs.txt", t.toByteArray(charset(cs))) { it + "ещё" })
        val bom = "\uFEFF$t"
        for (cs in listOf("UTF-8", "UTF-16LE", "UTF-16BE")) assertArrayEquals(cs, bom.toByteArray(charset(cs)), round("b$cs.txt", bom.toByteArray(charset(cs))) { it })
        assertArrayEquals("a\nb\n".toByteArray(), round("lf.txt", "a\nb\n".toByteArray()) { it })
        assertEquals("ғӯҷ", String(round("tj.txt", "Привет всем".toByteArray(charset("windows-1251"))) { "ғӯҷ" }))
        assertEquals("binary", err { Texts.read(File(d, "x.bin").apply { writeBytes(byteArrayOf(1, 0, 2)) }) })
        assertEquals("big", err { Texts.read(File(d, "y.txt").apply { writeBytes(ByteArray(2000001)) }) })
    }

    @Test fun failedWriteKeepsOldFile() {
        val x = f("z.txt", "старое")
        assertEquals("сбой", err { Fs.write(x, replace = true) { it.write(5); error("сбой") } })
        assertEquals("старое", x.readText()); assertEquals(listOf("z.txt"), d.list()!!.toList())
        val m = f("m/q.bin", "1".repeat(300000)); File(d, "to").mkdirs(); var n = 0
        assertEquals("cancelled", err { Fs.copy(m, File(d, "to"), false, {}, { ++n > 2 }, sync = true) })
        assertTrue(m.exists()); assertEquals(0, File(d, "to").list()!!.size)
    }

    // ---------- Wi-Fi
    @Test fun wifiDoesNotRunPagesFromPhone() {
        for (n in listOf("a.html", "a.HTM", "a.svg", "a.xhtml", "a.xml")) { val h = WifiService.head(n, 1, false); assertTrue(n, "attachment" in h && "octet-stream" in h) }
        for (n in listOf("a.jpg", "a.docx", "a.html")) { val h = WifiService.head(n, 1, false); assertTrue(n, "sandbox" in h && "nosniff" in h && "no-referrer" in h && h.endsWith("\r\n\r\n")) }
        assertFalse("attachment" in WifiService.head("a.jpg", 1, false)); assertTrue("attachment" in WifiService.head("a.jpg", 1, true))
    }

    @Test fun wifiStopClosesConnections() {
        val s = Robolectric.buildService(WifiService::class.java).create().startCommand(0, 1)
        try {
            File(Fs.ROOT, "w.html").writeText("<script>1</script>")
            val path = WifiService.url!!.substringAfter(":8080")
            val u = java.net.URL("http://127.0.0.1:8080${path}w.html").openConnection(java.net.Proxy.NO_PROXY)
            assertTrue(u.getHeaderField("Content-Disposition").startsWith("attachment")); assertEquals("nosniff", u.getHeaderField("X-Content-Type-Options"))
            val p = java.net.URL("http://127.0.0.1:8080$path").openConnection(java.net.Proxy.NO_PROXY); assertTrue("connect-src 'self'" in p.getHeaderField("Content-Security-Policy"))
            val k = java.net.Socket("127.0.0.1", 8080); k.soTimeout = 8000; k.getOutputStream().write("GET ".toByteArray()); Thread.sleep(300)
            s.destroy()
            assertTrue(runCatching { k.getInputStream().read() }.let { it.getOrNull() == -1 || it.exceptionOrNull() is java.net.SocketException })
        } finally { runCatching { s.destroy() } }
    }
}
