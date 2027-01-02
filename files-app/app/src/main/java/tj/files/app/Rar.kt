package tj.files.app

import com.github.junrar.Archive
import com.github.junrar.ArchiveOptions
import com.github.junrar.exception.CrcErrorException
import com.github.junrar.exception.InitDeciphererFailedException
import com.github.junrar.exception.MissingNextVolumeException
import com.github.junrar.exception.MissingPreviousVolumeException
import com.github.junrar.exception.UnsupportedDictionarySizeException
import com.github.junrar.exception.UnsupportedRarEncryptedException
import com.github.junrar.exception.WrongPasswordException
import com.github.junrar.rarfile.EndArcHeader
import com.github.junrar.rarfile.FileHeader
import com.github.junrar.rarfile.rar5.Rar5MainHeader
import com.github.junrar.rarfile.rar5.Rar5RedirType
import com.github.junrar.volume.FileVolume
import java.io.File
import java.io.OutputStream

/** RAR4 и RAR5: пароль, непрерывные и многотомные архивы. Только распаковка. */
internal object Rar {
    class Entry(val name: String, val dir: Boolean, val size: Long, val time: Long)

    private val FileHeader.path get() = fileName.replace('\\', '/').trim('/')
    private val FileHeader.time get() = lastModifiedTime?.toMillis() ?: 0L
    private val FileHeader.type get() = redirection?.type ?: Rar5RedirType.NONE
    /** Повтор уже сохранённого в архиве файла. */
    private val FileHeader.isCopy get() = type == Rar5RedirType.FILE_COPY || type == Rar5RedirType.HARDLINK
    /** Символические ссылки пропускаем: они могут указывать за пределы папки. */
    private val FileHeader.isLink get() = type != Rar5RedirType.NONE && !isCopy

    /** Многотомный архив читается только с первой части, какую бы часть ни открыли. */
    internal fun first(f: File): File {
        Regex("^(.*\\.part)(\\d+)(\\.rar)$", RegexOption.IGNORE_CASE).find(f.name)?.let { m ->
            val (a, n, b) = m.destructured
            if (n.toLong() == 1L) return f
            return File(f.parentFile, a + "1".padStart(n.length, '0') + b).also { check(it.exists()) { "volume" } }
        }
        if (Regex("\\.r\\d\\d$", RegexOption.IGNORE_CASE).containsMatchIn(f.name))
            return File(f.parentFile, f.name.dropLast(4) + ".rar").also { check(it.exists()) { "volume" } }
        return f
    }

    private fun <T> open(f: File, pwd: String?, body: (Archive) -> T): T {
        var protected = false
        try {
            val limit = (Runtime.getRuntime().maxMemory() / 2).coerceAtLeast(64L shl 20)
            val o = ArchiveOptions.builder().password(pwd?.ifEmpty { null }).maxDictionarySize(limit).build()
            return Archive(first(f), o).use { a ->
                protected = a.isPasswordProtected
                if (a.isEncrypted && a.fileHeaders.isEmpty()) error("password") // RAR4 со скрытыми именами
                body(a)
            }
        } catch (e: OutOfMemoryError) {
            throw IllegalStateException("memory", e)
        } catch (e: Exception) {
            val all = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
            fun has(vararg c: Class<*>) = all.any { x -> c.any { it.isInstance(x) } }
            throw when {
                has(InterruptedException::class.java) -> InterruptedException("cancelled")
                has(MissingNextVolumeException::class.java, MissingPreviousVolumeException::class.java) -> IllegalStateException("volume", e)
                has(UnsupportedDictionarySizeException::class.java) -> IllegalStateException("memory", e)
                has(WrongPasswordException::class.java, UnsupportedRarEncryptedException::class.java, InitDeciphererFailedException::class.java) -> IllegalStateException("password", e)
                // Старый RAR не проверяет пароль заранее: с неверным не сходится контрольная сумма.
                protected && has(CrcErrorException::class.java) -> IllegalStateException("password", e)
                has(java.io.FileNotFoundException::class.java) || !has(com.github.junrar.exception.RarException::class.java) -> e
                // RAR4 со скрытыми именами и неверным паролем неотличим от испорченного.
                !pwd.isNullOrEmpty() && !protected -> IllegalStateException("password", e)
                else -> IllegalStateException("broken", e)
            }
        }
    }

    private fun Archive.hasNext() = headers.any { (it is Rar5MainHeader && it.isNextVolume) || (it is EndArcHeader && it.flags.toInt() and 1 != 0) } || fileHeaders.lastOrNull()?.isSplitAfter == true

    /** Файлы из всех частей: библиотека показывает только те, что начинаются в открытой части. */
    private class Part(val h: FileHeader, val file: File)

    /** strict — ошибка, если какой-то части нет; иначе показываем то, что есть. */
    private fun scan(a: Archive, strict: Boolean): List<Part> {
        val out = ArrayList<Part>()
        while (true) {
            val v = a.volume as FileVolume
            check(!strict || !a.hasBrokenHeaders()) { "broken" }
            a.fileHeaders.filter { !it.isSplitBefore }.forEach { out += Part(it, v.file) }
            if (!a.hasNext()) return out
            val next = a.volumeManager.nextVolume(a, v) as FileVolume
            if (!next.file.exists()) { check(!strict) { "volume" }; return out }
            a.setVolume(next)
        }
    }

    fun list(f: File, pwd: String?): Pair<List<Entry>, Boolean> = open(f, pwd) { a ->
        val l = scan(a, false).map { it.h }
        l.filter { !it.isLink }.map { Entry(it.path, it.isDirectory, it.fullUnpackSize, it.time) } to (a.isEncrypted || l.any { it.isEncrypted })
    }

    private class Sink(val o: OutputStream?, val onBytes: (Int) -> Unit, val stop: () -> Unit) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) { stop(); o?.write(b, off, len); onBytes(len) }
    }

    /** dest == null — только проверить. Возвращает число файлов. */
    fun extract(f: File, dest: File?, pwd: String?, want: (String) -> Boolean, progress: Progress, replace: Boolean = false, stop: () -> Unit): Int = open(f, pwd) { a ->
        val parts = scan(a, true)
        val all = parts.map { it.h }
        val where = parts.associate { it.h to it.file }
        val pick = all.filter { !it.isLink && want(it.path) }
        val copies = pick.filter { it.isCopy }.groupBy { it.redirection.target.replace('\\', '/').trim('/') }
        val solid = all.any { it.isSolid }
        val direct = pick.filter { !it.isCopy && !it.isDirectory }.toSet()
        val needed = { h: FileHeader -> h in direct || (!h.isDirectory && !h.isCopy && !h.isLink && h.path in copies) }
        val last = all.indexOfLast(needed)
        // В непрерывном архиве до нужного файла приходится распаковать всё, что перед ним.
        val work = all.take(last + 1).filter { !it.isDirectory && !it.isCopy && !it.isLink && (solid || needed(it)) }
        val total = work.sumOf { it.fullUnpackSize.coerceAtLeast(0) }.coerceAtLeast(1)
        var done = 0L
        var n = 0
        if (dest != null) pick.filter { it.isDirectory }.forEach { Archives.safe(dest, it.path).mkdirs() }
        for (h in work) {
            stop()
            val vol = where.getValue(h)
            if ((a.volume as FileVolume).file != vol) a.setVolume(FileVolume(a, vol))
            // После смены части библиотека читает заголовки заново и принимает только новые.
            val cur = a.fileHeaders.first { it.positionInFile == h.positionInFile }
            val bytes = { k: Int -> done += k; progress((done * 100 / total).toInt().coerceIn(0, 100), h.path) }
            val targets = (if (h in direct) listOf(h) else emptyList()) + copies[h.path].orEmpty()
            if (dest == null || targets.isEmpty()) a.extractFile(cur, Sink(null, bytes, stop))
            else {
                val out = targets.map { Archives.safe(dest, it.path) to it.time }
                val first = out.first().first
                first.parentFile?.mkdirs()
                // Сначала во временный файл: при ошибке прежний файл с этим именем останется целым.
                val tmp = File.createTempFile(".fm_", ".part", first.parentFile)
                try {
                    tmp.outputStream().buffered(131072).use { a.extractFile(cur, Sink(it, bytes, stop)) }
                    // Файлы, которые уже лежат в папке, не трогаем: новый получит номер.
                    val to = if (replace) first else Fs.uniqueTarget(first.parentFile!!, first.name)
                    out.first().second.let { if (it > 0) tmp.setLastModified(it) }
                    check(tmp.renameTo(to)) { "Не удалось записать ${to.name}" }
                    out.drop(1).forEach { (x, t) -> x.parentFile?.mkdirs(); Fs.write(x, t, replace = replace) { o -> to.inputStream().use { it.copyTo(o) } } }
                } finally { tmp.delete() }
            }
            n += targets.size
        }
        check(n == pick.count { !it.isDirectory }) { "broken" }
        n
    }
}
