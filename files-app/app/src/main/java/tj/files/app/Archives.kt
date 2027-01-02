package tj.files.app

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.tukaani.xz.LZMA2Options
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/** Архивы: ZIP, 7z, RAR4, RAR5, TAR, GZ, BZ2, XZ. */
object Archives {
    private fun kind(f: File): String {
        val n = f.name.lowercase()
        fun e(vararg s: String) = s.any { n.endsWith(it) }
        return when {
            e(".tar.gz", ".tgz") -> "tgz"
            e(".tar.bz2", ".tbz2") -> "tbz"
            e(".tar.xz", ".txz") -> "txz"
            e(".tar") -> "tar"
            e(".7z") || Regex("\\.7z\\.\\d{3}$").containsMatchIn(n) -> "7z"
            e(".rar") || Regex("\\.r\\d\\d$").containsMatchIn(n) -> "rar"
            e(".gz") -> "gz"
            e(".bz2") -> "bz2"
            e(".xz") -> "xz"
            else -> "zip"
        }
    }

    /** Защита от архивов, которые пытаются записать файл за пределы папки. */
    internal fun safe(dest: File, name: String): File {
        val f = File(dest, name.replace('\\', '/').trimStart('/'))
        check(f.canonicalPath == dest.canonicalPath || f.canonicalPath.startsWith(dest.canonicalPath + "/")) { "Небезопасный путь в архиве: $name" }
        return f
    }

    private fun unpack(i: InputStream, k: String): InputStream = when (k) {
        "tgz", "gz" -> GzipCompressorInputStream(i, true)
        "tbz", "bz2" -> BZip2CompressorInputStream(i, true)
        "txz", "xz" -> XZCompressorInputStream(i, true)
        else -> i
    }

    private fun tar(f: File, k: String) = TarArchiveInputStream(unpack(f.inputStream().buffered(65536), k))
    private fun seven(f: File, pwd: String?): SevenZFile = SevenZFile.builder().setFile(f).apply { if (!pwd.isNullOrEmpty()) setPassword(pwd.toCharArray()) }.get()
    private fun zip(f: File, pwd: String?) = ZipFile(f, pwd?.toCharArray())
    private fun inner(f: File) = f.name.substringBeforeLast('.')

    /** Имена внутри .docx, .epub и похожих файлов; пусто, если это не ZIP. */
    fun names(f: File): List<String> = runCatching { java.util.zip.ZipFile(f).use { z -> z.entries().asSequence().map { it.name }.toList() } }.getOrDefault(emptyList())

    /** Один файл из документа. Размер ограничен, чтобы испорченный документ не занял всю память. */
    fun entry(f: File, name: String, max: Int = 64 shl 20): ByteArray? = java.util.zip.ZipFile(f).use { z ->
        val e = z.getEntry(name) ?: return null
        val out = java.io.ByteArrayOutputStream()
        z.getInputStream(e).use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; check(out.size() + n <= max) { "big" }; out.write(b, 0, n) } }
        out.toByteArray()
    }

    fun list(path: String, pwd: String?): JSONObject {
        val f = File(path)
        val k = kind(f)
        val out = JSONArray()
        var enc = false
        fun add(n: String, d: Boolean, s: Long, m: Long) { out.put(JSONObject().put("n", n).put("d", d).put("s", s).put("m", m)) }
        when (k) {
            "zip" -> zip(f, null).use { z ->
                check(z.isValidZipFile) { "Архив повреждён" }
                enc = z.isEncrypted
                z.fileHeaders.forEach { add(it.fileName, it.isDirectory, it.uncompressedSize, it.lastModifiedTimeEpoch) }
            }
            "7z" -> seven(f, pwd).use { z -> z.entries.forEach { add(it.name ?: inner(f), it.isDirectory, it.size, if (it.hasLastModifiedDate) it.lastModifiedDate.time else 0L) } }
            "rar" -> Rar.list(f, pwd).let { (l, e) -> enc = e; l.forEach { add(it.name, it.dir, it.size, it.time) } }
            "tar", "tgz", "tbz", "txz" -> tar(f, k).use { t -> generateSequence { t.nextEntry }.forEach { add(it.name, it.isDirectory, it.size, it.modTime.time) } }
            else -> add(inner(f), false, -1, f.lastModified())
        }
        return JSONObject().put("entries", out).put("encrypted", enc).put("kind", k)
    }

    fun extract(path: String, dst: String, pwd: String?, only: Set<String>?, progress: Progress, cancelled: () -> Boolean, replace: Boolean = false): Int {
        val f = File(path)
        val dest = File(dst).apply { mkdirs() }
        val k = kind(f)
        val want = { n: String -> only == null || only.any { n == it || n.startsWith(it.trimEnd('/') + "/") } }
        val stop = { if (cancelled()) throw InterruptedException("cancelled") }
        var n = 0
        // Файлы, которые уже лежат в папке, не трогаем: новый получит номер. Повтор внутри одного архива заменяет сам себя.
        val made = HashMap<String, File>()
        fun put(name: String, time: Long, body: (java.io.OutputStream) -> Unit) {
            val t = safe(dest, name)
            t.parentFile?.mkdirs()
            made[t.path] = Fs.write(made[t.path] ?: t, time, replace = replace || t.path in made, body = body)
            n++
        }
        when (k) {
            "zip" -> zip(f, pwd).use { z ->
                val l = z.fileHeaders.filter { want(it.fileName) }
                l.forEachIndexed { i, h ->
                    stop()
                    progress(i * 100 / l.size, h.fileName)
                    // Ссылки пропускаем: они могут указывать за пределы папки.
                    val link = h.externalFileAttributes?.let { it.size == 4 && (it[3].toInt() and 0xF0) == 0xA0 } == true
                    if (h.isDirectory) safe(dest, h.fileName).mkdirs()
                    else if (!link) put(h.fileName, h.lastModifiedTimeEpoch) { o -> z.getInputStream(h).use { Fs.copyStream(it, o, cancelled = cancelled) } }
                }
            }
            "7z" -> try {
                seven(f, pwd).use { z ->
                    val total = z.entries.count().coerceAtLeast(1)
                    var i = 0
                    val b = ByteArray(65536)
                    generateSequence { z.nextEntry }.forEach { e ->
                        stop()
                        val name = e.name ?: inner(f)
                        if (want(name)) {
                            if (e.isDirectory) safe(dest, name).mkdirs()
                            else put(name, if (e.hasLastModifiedDate) e.lastModifiedDate.time else 0) { o -> while (true) { stop(); val r = z.read(b); if (r < 0) break; o.write(b, 0, r) } }
                        }
                        progress(++i * 100 / total, name)
                    }
                }
            } catch (e: java.io.IOException) {
                // 7z не сообщает о неверном пароле прямо: данные просто не распаковываются.
                if (!pwd.isNullOrEmpty()) throw IllegalStateException("password", e)
                throw e
            }
            "rar" -> n = Rar.extract(f, dest, pwd, want, progress, replace, stop)
            "tar", "tgz", "tbz", "txz" -> tar(f, k).use { t ->
                generateSequence { t.nextEntry }.forEach { e ->
                    stop()
                    // Ссылки пропускаем: они могут указывать за пределы папки.
                    if (want(e.name) && !e.isSymbolicLink && !e.isLink) {
                        if (e.isDirectory) safe(dest, e.name).mkdirs() else put(e.name, e.modTime.time) { Fs.copyStream(t, it, cancelled = cancelled) }
                        progress(-1, e.name)
                    }
                }
            }
            else -> { unpack(f.inputStream().buffered(65536), k).use { i -> put(inner(f), 0) { Fs.copyStream(i, it, cancelled = cancelled) } } }
        }
        progress(100, "")
        return n
    }

    fun create(paths: List<String>, target: String, fmt: String, level: Int, pwd: String?, splitMb: Int, progress: Progress, cancelled: () -> Boolean): File {
        val src = paths.map(::File)
        val base = src.first().parentFile!!
        val out = File(target)
        check(!out.exists()) { "exists" } // иначе ошибка или отмена стёрла бы чужой архив
        out.parentFile?.mkdirs()
        // Сам архив внутрь себя не кладём.
        val all = src.flatMap { it.walkTopDown().toList() }.filter { it.absolutePath != out.absolutePath }.map { it to it.absolutePath.removePrefix(base.absolutePath).trimStart('/') }
        val total = all.sumOf { if (it.first.isFile) it.first.length() else 0L }.coerceAtLeast(1)
        var done = 0L
        val step = { f: File, n: String -> if (f.isFile) done += f.length(); progress((done * 100 / total).toInt(), n) }
        val stop = { if (cancelled()) throw InterruptedException("cancelled") }
        try {
            when (fmt) {
                "zip" -> {
                    val zp = ZipParameters().apply {
                        compressionMethod = if (level == 0) CompressionMethod.STORE else CompressionMethod.DEFLATE
                        compressionLevel = when { level <= 1 -> CompressionLevel.FASTEST; level <= 3 -> CompressionLevel.FAST; level <= 6 -> CompressionLevel.NORMAL; level <= 8 -> CompressionLevel.MAXIMUM; else -> CompressionLevel.ULTRA }
                        if (!pwd.isNullOrEmpty()) { isEncryptFiles = true; encryptionMethod = EncryptionMethod.AES; aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256 }
                        defaultFolderPath = base.absolutePath
                    }
                    zip(out, pwd).use { z ->
                        if (splitMb > 0) { progress(-1, out.name); z.createSplitZipFile(all.map { it.first }.filter { it.isFile }, zp, true, splitMb * 1048576L) }
                        else for ((f, n) in all) {
                            stop()
                            if (f.isFile) z.addFile(f, ZipParameters(zp).apply { fileNameInZip = n })
                            else if (f.list().isNullOrEmpty()) z.addStream(ByteArrayInputStream(ByteArray(0)), ZipParameters(zp).apply { fileNameInZip = "$n/"; isEncryptFiles = false })
                            step(f, n)
                        }
                    }
                }
                "7z" -> SevenZOutputFile(out).use { z ->
                    z.setContentMethods(listOf(if (level == 0) SevenZMethodConfiguration(SevenZMethod.COPY) else SevenZMethodConfiguration(SevenZMethod.LZMA2, LZMA2Options(level.coerceIn(1, 6)))))
                    val b = ByteArray(65536)
                    for ((f, n) in all) {
                        stop()
                        z.putArchiveEntry(z.createArchiveEntry(f, n))
                        if (f.isFile) f.inputStream().use { i -> while (true) { stop(); val r = i.read(b); if (r < 0) break; z.write(b, 0, r) } }
                        z.closeArchiveEntry()
                        step(f, n)
                    }
                }
                else -> TarArchiveOutputStream(GzipCompressorOutputStream(out.outputStream().buffered())).use { t ->
                    t.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    t.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                    t.setAddPaxHeadersForNonAsciiNames(true)
                    for ((f, n) in all) {
                        stop()
                        t.putArchiveEntry(TarArchiveEntry(f, n))
                        if (f.isFile) f.inputStream().use { Fs.copyStream(it, t, cancelled = cancelled) }
                        t.closeArchiveEntry()
                        step(f, n)
                    }
                }
            }
        } catch (e: Throwable) {
            out.delete() // недописанный архив не нужен
            throw e
        }
        progress(100, "")
        return out
    }

    fun test(path: String, pwd: String?, progress: Progress = { _, _ -> }, cancelled: () -> Boolean = { false }): String {
        val f = File(path)
        var n = 0
        when (kind(f)) {
            "zip" -> zip(f, pwd).use { z ->
                if (!z.isValidZipFile) return "Архив повреждён"
                z.fileHeaders.filter { !it.isDirectory }.forEach { h -> z.getInputStream(h).use { s -> val b = ByteArray(65536); while (s.read(b) >= 0) Unit }; n++ }
            }
            "7z" -> seven(f, pwd).use { z ->
                val b = ByteArray(65536)
                generateSequence { z.nextEntry }.forEach { if (!it.isDirectory) { while (z.read(b) >= 0) Unit; n++ } }
            }
            "rar" -> n = Rar.extract(f, null, pwd, { true }, progress) { if (cancelled()) throw InterruptedException("cancelled") }
            else -> { list(path, pwd); return "OK: структура архива читается" }
        }
        return "OK: проверено файлов $n"
    }
}
