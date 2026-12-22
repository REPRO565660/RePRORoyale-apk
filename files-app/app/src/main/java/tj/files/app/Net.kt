package tj.files.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.EnumSet
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** Понятная интерфейсу ошибка сети: netHost, netAuth, netDenied, netMissing, netCert:отпечаток. */
class NetException(code: String, cause: Throwable? = null) : IOException(code, cause)

data class Conn(
    val id: String, val type: String, val name: String, val host: String, val port: Int,
    val dir: String, val user: String, val pass: String, val cert: String?,
)

class NetItem(val name: String, val dir: Boolean, val size: Long, val time: Long)

/** Соединение с одним сервером. Пути начинаются с «/»; у SMB первая часть пути — имя общей папки. */
interface Remote : Closeable {
    fun list(path: String): List<NetItem>
    fun read(path: String, sink: (InputStream) -> Unit)
    fun write(path: String, source: (OutputStream) -> Unit)
    fun mkdir(path: String)
    fun delete(path: String, dir: Boolean)
    fun rename(from: String, to: String)
}

internal class SmbRemote(private val c: Conn) : Remote {
    private val client = SMBClient(SmbConfig.builder().withTimeout(20, TimeUnit.SECONDS).withSoTimeout(40, TimeUnit.SECONDS)
        .withSocketFactory(Net.sockets).withBufferSize(1 shl 20).build())
    private val session: Session
    private val shares = HashMap<String, DiskShare>()

    init {
        try {
            val (domain, user) = if ('\\' in c.user) c.user.substringBefore('\\') to c.user.substringAfter('\\') else null to c.user
            session = client.connect(c.host, c.port).authenticate(if (user.isEmpty()) AuthenticationContext.guest() else AuthenticationContext(user, c.pass.toCharArray(), domain))
        } catch (e: Throwable) { runCatching { client.close() }; throw e }
    }

    private fun split(p: String) = p.trim('/').split('/', limit = 2).let { it[0] to it.getOrElse(1) { "" }.replace('/', '\\') }
    private fun share(n: String) = shares.getOrPut(n) { session.connectShare(n) as? DiskShare ?: throw NetException("netMissing") }

    override fun list(path: String): List<NetItem> {
        val (s, p) = split(path)
        if (s.isEmpty()) return Shares.list(session, c.host)
            // Тип 0 — обычная папка; принтеры и служебные ресурсы (имя с «$») не показываем.
            .filter { (n, t) -> n.isNotEmpty() && t and 0xFFFF == 0 && !n.endsWith("$") }.map { (n, _) -> NetItem(n, true, 0, 0) }
        return share(s).list(p).filter { it.fileName != "." && it.fileName != ".." }.map {
            NetItem(it.fileName, it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L, it.endOfFile, it.lastWriteTime.toEpochMillis())
        }
    }

    private val shareAll = EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ)

    override fun read(path: String, sink: (InputStream) -> Unit) {
        val (s, p) = split(path)
        share(s).openFile(p, EnumSet.of(AccessMask.GENERIC_READ), null, EnumSet.allOf(SMB2ShareAccess::class.java), SMB2CreateDisposition.FILE_OPEN, null).use { f -> f.inputStream.use(sink) }
    }

    override fun write(path: String, source: (OutputStream) -> Unit) {
        val (s, p) = split(path)
        if (p.isEmpty()) throw NetException("netRoot")
        // FILE_CREATE: чужой файл с таким же именем не перезапишем.
        share(s).openFile(p, EnumSet.of(AccessMask.GENERIC_WRITE), null, shareAll, SMB2CreateDisposition.FILE_CREATE, null).use { f -> f.outputStream.use(source) }
    }

    override fun mkdir(path: String) { val (s, p) = split(path); if (p.isEmpty()) throw NetException("netRoot"); share(s).mkdir(p) }

    override fun delete(path: String, dir: Boolean) {
        val (s, p) = split(path)
        if (p.isEmpty()) throw NetException("netRoot")
        if (dir) share(s).rmdir(p, true) else share(s).rm(p)
    }

    override fun rename(from: String, to: String) {
        val (s, a) = split(from)
        val (s2, b) = split(to)
        if (a.isEmpty() || b.isEmpty() || s != s2) throw NetException("netRoot")
        share(s).open(a, EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES), null, EnumSet.allOf(SMB2ShareAccess::class.java), SMB2CreateDisposition.FILE_OPEN, EnumSet.noneOf(SMB2CreateOptions::class.java)).use { it.rename(b, false) }
    }

    override fun close() { runCatching { session.close() }; runCatching { client.close() } }
}

internal class FtpRemote(c: Conn) : Remote {
    /** Последнее соединение для данных: нужно, чтобы закрыть его без потери конца файла. */
    private var data: Socket? = null
    private val ftp: FTPClient = if (c.type == "ftps") object : FTPSClient(false) {
        override fun _openDataConnection_(command: String, arg: String?): Socket? = super._openDataConnection_(command, arg).also { data = it }
    }.apply {
        trustManager = PinTrust(c.cert)
        isEndpointCheckingEnabled = c.cert == null
    } else FTPClient()
    private val mlst: Boolean

    init {
        try {
            ftp.connectTimeout = 8000
            ftp.setDefaultTimeout(20000)
            ftp.setDataTimeout(java.time.Duration.ofSeconds(40))
            ftp.controlEncoding = "UTF-8"
            ftp.setAutodetectUTF8(true)
            ftp.connect(c.host, c.port)
            if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw NetException("netHost")
            if (!ftp.login(c.user.ifEmpty { "anonymous" }, if (c.user.isEmpty()) "guest" else c.pass)) throw NetException("netAuth")
            (ftp as? FTPSClient)?.apply { execPBSZ(0); execPROT("P") }
            ftp.enterLocalPassiveMode()
            ftp.setFileType(FTP.BINARY_FILE_TYPE)
            mlst = runCatching { ftp.hasFeature("MLST") }.getOrDefault(false)
        } catch (e: Throwable) { close(); throw e }
    }

    private fun need(ok: Boolean) {
        if (ok) return
        throw when (ftp.replyCode) { 530, 532 -> NetException("netAuth"); 550, 553 -> NetException("netDenied"); 552, 452 -> NetException("noSpace"); else -> NetException(ftp.replyString?.trim() ?: "netHost") }
    }

    override fun list(path: String): List<NetItem> {
        need(ftp.changeWorkingDirectory(path))
        val l = if (mlst) ftp.mlistDir() else ftp.listFiles()
        need(FTPReply.isPositiveCompletion(ftp.replyCode))
        return l.filter { it != null && it.isValid && it.name != "." && it.name != ".." && (it.isDirectory || it.isFile) }
            .map { NetItem(it.name.substringAfterLast('/'), it.isDirectory, it.size.coerceAtLeast(0), it.timestampInstant?.toEpochMilli() ?: 0L) }.filter { it.name.isNotEmpty() }
    }

    override fun read(path: String, sink: (InputStream) -> Unit) {
        val i = ftp.retrieveFileStream(path)
        need(i != null)
        i.use(sink)
        need(ftp.completePendingCommand())
    }

    override fun write(path: String, source: (OutputStream) -> Unit) {
        val o = ftp.storeFileStream(path)
        need(o != null)
        var sent = 0L
        o.use { raw ->
            val x = object : java.io.FilterOutputStream(raw) { override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); sent += len } }
            source(x)
            x.flush()
            // TLS 1.3: если закрыть соединение, не дочитав служебные данные сервера, он получит сброс и потеряет конец файла.
            (data as? javax.net.ssl.SSLSocket)?.let { s -> runCatching { s.soTimeout = 200; val b = ByteArray(1024); while (s.inputStream.read(b) >= 0) Unit } }
        }
        need(ftp.completePendingCommand())
        // Не верим на слово: сервер должен сохранить столько же байт.
        ftp.getSize(path)?.trim()?.toLongOrNull()?.let { if (it != sent) throw NetException("netBroken") }
    }

    override fun mkdir(path: String) = need(ftp.makeDirectory(path))
    override fun delete(path: String, dir: Boolean) {
        if (dir) { list(path).forEach { delete(path.trimEnd('/') + "/" + it.name, it.dir) }; need(ftp.changeWorkingDirectory("/") && ftp.removeDirectory(path)) } else need(ftp.deleteFile(path))
    }
    override fun rename(from: String, to: String) = need(ftp.rename(from, to))
    override fun close() { runCatching { if (ftp.isConnected) ftp.logout() }; runCatching { ftp.disconnect() } }

    /** Сертификат проверяет система. Самодельный (как у домашних серверов) принимаем, только если пользователь уже подтвердил его отпечаток. */
    private class PinTrust(val pin: String?) : X509TrustManager {
        private val sys = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first()
        override fun getAcceptedIssuers(): Array<X509Certificate> = sys.acceptedIssuers
        override fun checkClientTrusted(c: Array<X509Certificate>, t: String) = sys.checkClientTrusted(c, t)
        override fun checkServerTrusted(c: Array<X509Certificate>, t: String) {
            val fp = MessageDigest.getInstance("SHA-256").digest(c[0].encoded).joinToString(":") { "%02X".format(it) }
            if (pin != null) { if (pin != fp) throw CertificateException("netCert:$fp"); return }
            try { sys.checkServerTrusted(c, t) } catch (e: CertificateException) { throw CertificateException("netCert:$fp", e) }
        }
    }
}

object Net {
    /** Обычный Socket ждёт недоступный адрес минутами, поэтому задаём свой предел. */
    internal val sockets = object : javax.net.SocketFactory() {
        private fun open(a: InetSocketAddress) = Socket().apply { try { connect(a, 8000) } catch (e: IOException) { close(); throw e } }
        override fun createSocket() = Socket()
        override fun createSocket(h: String, p: Int) = open(InetSocketAddress(h, p))
        override fun createSocket(h: String, p: Int, l: java.net.InetAddress, lp: Int) = open(InetSocketAddress(h, p))
        override fun createSocket(h: java.net.InetAddress, p: Int) = open(InetSocketAddress(h, p))
        override fun createSocket(h: java.net.InetAddress, p: Int, l: java.net.InetAddress, lp: Int) = open(InetSocketAddress(h, p))
    }

    // ---------- Сохранённые подключения ----------
    /** Пароли на диске только в зашифрованном виде; в тестах вместо Keystore ставится замена. */
    internal var seal: (String) -> String = { s -> cipher(Cipher.ENCRYPT_MODE, null).let { Base64.encodeToString(it.iv + it.doFinal(s.toByteArray()), Base64.NO_WRAP) } }
    internal var unseal: (String) -> String = { s -> Base64.decode(s, Base64.NO_WRAP).let { b -> String(cipher(Cipher.DECRYPT_MODE, b).doFinal(b, 12, b.size - 12)) } }

    private fun cipher(mode: Int, b: ByteArray?): Cipher {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias("fm_net")) KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("fm_net", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build())
        }.generateKey()
        val key = ks.getKey("fm_net", null) as SecretKey
        return Cipher.getInstance("AES/GCM/NoPadding").apply { if (b == null) init(mode, key) else init(mode, key, GCMParameterSpec(128, b, 0, 12)) }
    }

    private lateinit var file: File
    fun init(c: Context) { file = File(c.filesDir, "net.json") }

    @Synchronized private fun load(): JSONArray = runCatching { JSONArray(file.readText()) }.getOrDefault(JSONArray())
    @Synchronized private fun store(a: JSONArray) { val t = File(file.path + ".tmp"); t.writeText(a.toString()); check(t.renameTo(file)) { "Не удалось сохранить" } }
    private fun JSONArray.objs() = (0 until length()).map { getJSONObject(it) }

    /** Список для интерфейса: без паролей. */
    fun all(): JSONArray = JSONArray().also { o -> load().objs().forEach { x -> o.put(JSONObject(x.toString()).apply { put("hasPass", optString("pass").isNotEmpty()); remove("pass"); remove("cert") }) } }

    @Synchronized fun save(o: JSONObject): String {
        val type = o.getString("type")
        require(type in listOf("smb", "ftp", "ftps"))
        val host = o.getString("host").trim().removePrefix("smb://").removePrefix("ftp://").removePrefix("ftps://").trim('\\', '/')
        require(host.isNotEmpty() && host.none { it.isWhitespace() || it == '/' }) { "netAddr" }
        val l = load().objs().toMutableList()
        val i = l.indexOfFirst { it.getString("id") == o.optString("id") }
        val old = l.getOrNull(i)
        val port = o.optInt("port").takeIf { it in 1..65535 } ?: if (type == "smb") 445 else 21
        val same = old != null && old.getString("host") == host && old.getString("type") == type && old.getInt("port") == port
        val id = old?.getString("id") ?: java.util.UUID.randomUUID().toString().take(8)
        val x = JSONObject().put("id", id).put("type", type).put("host", host).put("name", o.optString("name").trim().ifEmpty { host })
            .put("port", port).put("dir", "/" + o.optString("dir").replace('\\', '/').trim('/')).put("user", o.optString("user").trim())
        // Пустое поле у старого подключения значит «пароль не менять», но на другой сервер старый пароль не отправляем.
        x.put("pass", if (o.has("pass")) o.getString("pass").let { if (it.isEmpty()) "" else seal(it) } else if (same) old!!.optString("pass") else "")
        if (same && old!!.has("cert")) x.put("cert", old.getString("cert"))
        if (i < 0) l += x else l[i] = x
        store(JSONArray(l)); drop(id)
        return id
    }

    @Synchronized fun trust(id: String, cert: String) { val a = load(); a.objs().first { it.getString("id") == id }.put("cert", cert); store(a); drop(id) }
    @Synchronized fun remove(id: String) { store(JSONArray(load().objs().filter { it.getString("id") != id })); drop(id) }

    private fun conn(id: String) = load().objs().firstOrNull { it.getString("id") == id }?.let {
        val p = it.optString("pass")
        Conn(id, it.getString("type"), it.getString("name"), it.getString("host"), it.getInt("port"), it.getString("dir"), it.getString("user"), if (p.isEmpty()) "" else runCatching { unseal(p) }.getOrElse { e -> throw NetException("netAuth", e) }, it.optString("cert").ifEmpty { null })
    } ?: throw NetException("netMissing")

    // ---------- Соединения ----------
    internal fun open(c: Conn): Remote = guard { if (c.type == "smb") SmbRemote(c) else FtpRemote(c) }

    internal fun <T> guard(f: () -> T): T = try { f() } catch (e: Throwable) {
        val all = generateSequence(e) { it.cause }.take(10).toList()
        all.firstOrNull { it is InterruptedException }?.let { throw it }
        all.firstOrNull { it is NetException }?.let { throw it }
        all.firstOrNull { it.message?.startsWith("netCert:") == true }?.let { throw NetException(it.message!!, e) }
        (all.firstOrNull { it is SMBApiException } as SMBApiException?)?.let { s ->
            throw NetException(when (s.status) {
                NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_ACCOUNT_DISABLED, NtStatus.STATUS_PASSWORD_EXPIRED, NtStatus.STATUS_LOGON_TYPE_NOT_GRANTED -> "netAuth"
                NtStatus.STATUS_ACCESS_DENIED, NtStatus.STATUS_SHARING_VIOLATION -> "netDenied"
                NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_BAD_NETWORK_NAME -> "netMissing"
                NtStatus.STATUS_OBJECT_NAME_COLLISION -> "exists"
                else -> s.status.name
            }, e)
        }
        if (all.any { it is java.net.UnknownHostException || it is java.net.ConnectException || it is java.net.NoRouteToHostException || it is java.net.SocketTimeoutException || it is java.util.concurrent.TimeoutException }) throw NetException("netHost", e)
        throw e
    }

    private class Slot(var remote: Remote? = null)
    private val slots = HashMap<String, Slot>()
    private fun drop(id: String) { val s = synchronized(slots) { slots.remove(id) } ?: return; Thread { synchronized(s) { s.remote?.close(); s.remote = null } }.start() }

    /** Для просмотра папок держим одно соединение; если сервер его закрыл, подключаемся ещё раз. */
    private fun <T> browse(id: String, retry: Boolean, f: (Remote) -> T): T {
        val s = synchronized(slots) { slots.getOrPut(id) { Slot() } }
        synchronized(s) {
            val reused = s.remote != null
            val r = s.remote ?: open(conn(id)).also { s.remote = it }
            try { return guard { f(r) } } catch (e: Throwable) {
                if (e is NetException && e.message in listOf("netDenied", "netMissing", "exists", "netRoot")) throw e
                r.close(); s.remote = null
                if (!reused || !retry) throw e
            }
            val n = open(conn(id)).also { s.remote = it }
            return guard { f(n) }
        }
    }

    private fun bad(n: String) = n.isEmpty() || n == "." || n == ".." || '/' in n || '\\' in n || '\u0000' in n
    private fun join(d: String, n: String) = d.trimEnd('/') + "/" + n

    fun list(id: String, path: String): JSONObject {
        val p = path.ifEmpty { conn(id).dir }
        val l = browse(id, true) { it.list(p) }.filter { !bad(it.name) }
        return JSONObject().put("path", p).put("items", JSONArray().also { o -> l.forEach { i -> o.put(JSONObject().put("n", i.name).put("p", join(p, i.name)).put("d", i.dir).put("s", i.size).put("m", i.time)) } })
    }
    fun mkdir(id: String, dir: String, name: String) { check(!bad(name)) { "Недопустимое имя: $name" }; browse(id, false) { r -> check(r.list(dir).none { it.name.equals(name, true) }) { "exists" }; r.mkdir(join(dir, name)) } }
    fun rename(id: String, path: String, name: String) { check(!bad(name)) { "Недопустимое имя: $name" }; val d = path.substringBeforeLast('/').ifEmpty { "/" }; browse(id, false) { r -> check(r.list(d).none { it.name == name }) { "exists" }; r.rename(path, join(d, name)) } }
    fun delete(id: String, items: List<NetFile>, progress: Progress, stop: () -> Boolean) = browse(id, false) { r ->
        items.forEachIndexed { i, x -> if (stop()) throw InterruptedException("cancelled"); r.delete(x.path, x.dir); progress((i + 1) * 100 / items.size, x.path.substringAfterLast('/')) }
        items.size
    }

    internal fun remote(id: String) = open(conn(id))

    class NetFile(val path: String, val dir: Boolean, val size: Long)

    internal fun local(n: String) = n.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_").let { if (it == "." || it == "..") "_" else it }

    /** Скачать на телефон. Возвращает созданные файлы и папки. */
    fun get(id: String, items: List<NetFile>, dst: File, progress: Progress, stop: () -> Boolean): List<File> = open(conn(id)).use { r -> get(r, items, dst, progress, stop) }

    internal fun get(r: Remote, items: List<NetFile>, dst: File, progress: Progress, stop: () -> Boolean): List<File> = guard {
        dst.mkdirs()
        val plan = ArrayList<Pair<NetFile, String>>() // файл → место внутри dst
        fun walk(f: NetFile, rel: String, depth: Int) {
            if (stop()) throw InterruptedException("cancelled")
            check(depth < 40) { "netMissing" }
            plan += f to rel
            if (f.dir) r.list(f.path).filter { !bad(it.name) }.forEach { walk(NetFile(join(f.path, it.name), it.dir, it.size), rel + "/" + local(it.name), depth + 1) }
        }
        val tops = items.map { it to Fs.uniqueTarget(dst, local(it.path.substringAfterLast('/'))) }
        tops.forEach { (f, t) -> walk(f, t.name, 0) }
        val total = plan.sumOf { it.first.size.coerceAtLeast(0) }
        check(total < dst.usableSpace - (20L shl 20)) { "noSpace" }
        var done = 0L
        for ((f, rel) in plan) {
            val t = File(dst, rel)
            if (f.dir) { t.mkdirs(); continue }
            t.parentFile?.mkdirs()
            val tmp = File(t.parentFile, ".fm_${System.nanoTime().toString(36)}.part")
            try {
                r.read(f.path) { i -> tmp.outputStream().use { o -> Fs.copyStream(i, o, { n -> done += n; progress(if (total > 0) (done * 100 / total).toInt().coerceAtMost(100) else -1, t.name) }, stop) } }
                if (tmp.length() < f.size) throw NetException("netBroken")
                check(tmp.renameTo(if (t.exists()) Fs.uniqueTarget(t.parentFile!!, t.name) else t)) { "Не удалось записать ${t.name}" }
            } finally { tmp.delete() }
        }
        tops.map { it.second }
    }

    /** Отправить с телефона на сервер. Одноимённые файлы на сервере не заменяются. */
    fun put(id: String, src: List<File>, dir: String, progress: Progress, stop: () -> Boolean): Int = open(conn(id)).use { put(it, src, dir, progress, stop) }

    internal fun put(r: Remote, src: List<File>, dir: String, progress: Progress, stop: () -> Boolean): Int = guard {
        val total = src.sumOf { Fs.totalSize(it) }.coerceAtLeast(1)
        var done = 0L
        var n = 0
        val busy = r.list(dir).map { it.name.lowercase() }.toMutableSet()
        fun send(f: File, to: String) {
            if (stop()) throw InterruptedException("cancelled")
            if (f.isDirectory) { r.mkdir(to); f.listFiles()?.forEach { send(it, join(to, it.name)) }; return }
            var opened = false
            try {
                r.write(to) { o -> opened = true; f.inputStream().use { i -> Fs.copyStream(i, o, { k -> done += k; progress((done * 100 / total).toInt().coerceAtMost(100), f.name) }, stop) } }
            } catch (e: Throwable) { if (opened) runCatching { r.delete(to, false) }; throw e }
            n++
        }
        for (f in src) {
            val e = if (f.isFile && f.name.lastIndexOf('.') > 0) "." + f.name.substringAfterLast('.') else ""
            var name = f.name
            var i = 1
            while (name.lowercase() in busy) name = "${f.name.removeSuffix(e)} (${i++})$e"
            busy += name.lowercase()
            send(f, join(dir, name))
        }
        n
    }

    /** Файл для просмотра: временная копия в кэше. */
    fun fetch(c: Context, id: String, f: NetFile, progress: Progress, stop: () -> Boolean): String {
        val d = File(cache(c), MessageDigest.getInstance("SHA-256").digest("$id|${f.path}|${System.nanoTime()}".toByteArray()).take(8).joinToString("") { "%02x".format(it) })
        return get(id, listOf(f), d, progress, stop).first().path
    }
    fun cache(c: Context) = File(c.cacheDir, "net").apply { mkdirs() }

    /** Поиск компьютеров и серверов рядом: проверяем порты SMB и FTP у адресов своей сети. */
    fun find(ip: String?, progress: Progress, stop: () -> Boolean): JSONArray {
        val base = (ip ?: throw NetException("netWifi")).substringBeforeLast('.')
        val pool = Executors.newFixedThreadPool(64)
        try {
            val jobs = (1..254).map { "$base.$it" }.filter { it != ip }.flatMap { h -> listOf("smb" to 445, "ftp" to 21).map { (t, p) -> pool.submit(Callable { runCatching { Socket().use { s -> s.connect(InetSocketAddress(h, p), 500) } }.isSuccess to JSONObject().put("host", h).put("type", t) }) } }
            val out = JSONArray()
            jobs.forEachIndexed { i, j -> if (stop()) throw InterruptedException("cancelled"); val (ok, o) = j.get(); if (ok) out.put(o); progress(i * 100 / jobs.size, o.getString("host")) }
            return out
        } finally { pool.shutdownNow() }
    }
}
