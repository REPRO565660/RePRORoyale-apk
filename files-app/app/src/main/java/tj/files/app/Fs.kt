package tj.files.app

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream

typealias Progress = (Int, String) -> Unit

/** Работа с файлами: списки, категории, копирование, переименование. */
object Fs {
    val ROOT: File = Environment.getExternalStorageDirectory()
    private val DOCS = listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "ods", "odp", "csv", "epub", "fb2", "md", "djvu")
    private val ARCH = listOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst")
    private val TEXT = setOf("xml", "srt", "log", "ini", "csv", "cfg", "py", "md", "kt", "js", "json", "java")
    private val FILES = MediaStore.Files.getContentUri("external")

    fun ext(name: String) = name.substringAfterLast('.', "").lowercase()

    fun mime(name: String): String = when (val e = ext(name)) {
        "7z" -> "application/x-7z-compressed"
        "apk" -> "application/vnd.android.package-archive"
        "rar" -> "application/vnd.rar"
        "fb2" -> "application/x-fictionbook+xml"
        "epub" -> "application/epub+zip"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        in TEXT -> "text/plain"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(e) ?: "application/octet-stream"
    }

    fun item(f: File): JSONObject = JSONObject().put("n", f.name).put("p", f.absolutePath).put("d", f.isDirectory).put("m", f.lastModified()).apply {
        if (f.isDirectory) put("c", f.list()?.size ?: 0) else put("s", f.length())
    }

    fun list(path: String, hidden: Boolean): JSONObject {
        val dir = File(path)
        val out = JSONArray()
        dir.listFiles()?.filter { hidden || !it.isHidden }?.forEach { out.put(item(it)) }
        return JSONObject().put("path", dir.absolutePath).put("items", out).put("ok", dir.canRead())
    }

    fun roots(c: Context): JSONArray {
        val out = JSONArray()
        for (v in c.getSystemService(StorageManager::class.java).storageVolumes) {
            val d = v.directory ?: continue
            val s = runCatching { StatFs(d.path) }.getOrNull() ?: continue
            out.put(JSONObject().put("name", if (v.isPrimary) "internal" else v.getDescription(c) ?: "SD").put("path", d.absolutePath)
                .put("total", s.totalBytes).put("free", s.availableBytes).put("primary", v.isPrimary))
        }
        return out
    }

    private fun byExt(l: List<String>) = l.joinToString(" OR ") { "_data LIKE ?" } to l.map { "%.$it" }.toTypedArray()

    private fun selection(cat: String): Pair<String, Array<String>> = when (cat) {
        "image" -> "media_type=1" to emptyArray()
        "audio" -> "media_type=2" to emptyArray()
        "video" -> "media_type=3" to emptyArray()
        "doc" -> byExt(DOCS)
        "archive" -> byExt(ARCH)
        "apk" -> byExt(listOf("apk", "apks", "xapk"))
        "download" -> "_data LIKE ?" to arrayOf(File(ROOT, "Download").absolutePath + "/%")
        else -> "1=1" to emptyArray()
    }

    private fun media(c: Context, where: String, args: Array<String>, limit: Int, ok: (File) -> Boolean = { true }): JSONArray {
        val out = JSONArray()
        c.contentResolver.query(FILES, arrayOf("_data", "_size", "date_modified"), where, args, "date_modified DESC")?.use {
            while (it.moveToNext() && out.length() < limit) {
                val p = it.getString(0) ?: continue
                val f = File(p)
                // База MediaStore может отставать, поэтому удалённые файлы пропускаем.
                if (ok(f) && f.isFile) out.put(JSONObject().put("n", f.name).put("p", p).put("d", false).put("s", it.getLong(1)).put("m", it.getLong(2) * 1000))
            }
        }
        return out
    }

    fun category(c: Context, cat: String): JSONArray {
        val (w, a) = selection(cat)
        return media(c, "($w) AND _size>0 AND _data NOT LIKE ?", a + "%/.FMTrash/%", 3000)
    }

    /** Умная папка: файлы со всего телефона по правилу (тип, возраст, размер, слово в имени или папке). */
    fun smart(c: Context, o: JSONObject, now: Long = System.currentTimeMillis()): JSONArray {
        val w = ArrayList<String>()
        val a = ArrayList<String>()
        val kinds = o.optJSONArray("kinds")?.let { k -> (0 until k.length()).map { k.getString(it) } }.orEmpty()
        if (kinds.isNotEmpty()) w += kinds.joinToString(" OR ", "(", ")") { k -> val (s, x) = if (k == "pdf") byExt(listOf("pdf")) else selection(k); a += x; "($s)" }
        val days = o.optInt("days")
        if (days > 0) { w += "date_modified>?"; a += (now / 1000 - days * 86400L).toString() }
        w += "_size>?"
        a += (o.optLong("min") shl 20).toString()
        // Русские буквы без учёта регистра база не ищет, поэтому слово проверяем сами.
        val text = o.optString("text").trim().lowercase()
        return media(c, w.joinToString(" AND ") + " AND _data NOT LIKE ?", (a + "%/.FMTrash/%").toTypedArray(), 3000) { text.isEmpty() || text in it.path.removePrefix(ROOT.path).lowercase() }
    }

    /** Фото для автокопирования, старые первыми. src: camera — камера, shots — ещё и снимки экрана, all — все. */
    fun photos(c: Context, src: String, video: Boolean, since: Long): List<File> {
        val l = media(c, "media_type IN (1${if (video) ",3" else ""}) AND _size>0 AND date_modified>=? AND _data NOT LIKE ?", arrayOf((since / 1000).toString(), "%/.FMTrash/%"), Int.MAX_VALUE) { f ->
            val shot = "screenshot" in f.path.lowercase()
            when (src) { "all" -> true; "shots" -> shot || "/DCIM/" in f.path; else -> !shot && "/DCIM/" in f.path }
        }
        return (l.length() - 1 downTo 0).map { File(l.getJSONObject(it).getString("p")) }
    }

    fun recent(c: Context): JSONArray =
        media(c, "date_modified>? AND _size>0 AND _data NOT LIKE ?", arrayOf((System.currentTimeMillis() / 1000 - 30L * 86400).toString(), "%/.%"), 300)

    fun stats(c: Context): JSONObject {
        val out = JSONObject()
        for (cat in listOf("image", "video", "audio", "doc", "archive", "apk")) {
            val (w, a) = selection(cat)
            var size = 0L
            var n = 0
            c.contentResolver.query(FILES, arrayOf("_size"), "($w) AND _size>0 AND _data NOT LIKE ?", a + "%/.FMTrash/%", null)?.use {
                while (it.moveToNext()) { size += it.getLong(0); n++ }
            }
            out.put(cat, JSONObject().put("size", size).put("count", n))
        }
        return out
    }

    fun uniqueTarget(dir: File, name: String): File {
        var f = File(dir, name)
        val e = if (name.lastIndexOf('.') > 0) "." + name.substringAfterLast('.') else ""
        val b = name.removeSuffix(e)
        var i = 1
        while (f.exists()) f = File(dir, "$b (${i++})$e")
        return f
    }

    fun totalSize(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf { totalSize(it) } ?: 0L else f.length()
    fun countFiles(f: File): Int = if (f.isDirectory) f.listFiles()?.sumOf { countFiles(it) } ?: 0 else 1

    fun copyStream(i: InputStream, o: OutputStream, onBytes: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }) {
        val b = ByteArray(131072)
        while (true) {
            if (cancelled()) throw InterruptedException("cancelled")
            val n = i.read(b)
            if (n < 0) return
            o.write(b, 0, n)
            onBytes(n.toLong())
        }
    }

    fun copy(src: File, dstDir: File, move: Boolean, onBytes: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }, sync: Boolean = move): File {
        val s = src.canonicalPath
        val d = dstDir.canonicalPath
        check(d != s && !d.startsWith("$s/")) { "Нельзя скопировать папку в саму себя" }
        if (move && src.canonicalFile.parentFile?.path == d) return src // уже на месте
        val target = uniqueTarget(dstDir, src.name)
        if (move && src.renameTo(target)) { Labels.moved(src, target); onBytes(totalSize(target)); return target }
        if (src.isDirectory) {
            val inside = checkNotNull(src.listFiles()) { "Не удалось прочитать папку ${src.name}" }
            check(target.mkdirs()) { "Не удалось создать папку ${target.name}" }
            inside.forEach { copy(it, target, move, onBytes, cancelled, sync) }
            if (move) src.delete()
            if (move) Labels.moved(src, target)
            return target
        }
        // Пишем во временный файл, сверяем размер и только потом даём имя и убираем оригинал.
        val done = write(target, src.lastModified(), sync) { o ->
            var n = 0L
            src.inputStream().use { i -> copyStream(i, o, { n += it; onBytes(it) }, cancelled) }
            check(!sync || n == src.length()) { "Файл изменился во время копирования" }
        }
        if (move) { src.delete(); Labels.moved(src, done) }
        return done
    }

    /** Записать файл целиком или никак. replace — заменить прежний файл, иначе новый получит номер. */
    fun write(to: File, time: Long = 0, sync: Boolean = false, replace: Boolean = false, body: (OutputStream) -> Unit): File {
        val tmp = File.createTempFile(".fm_", ".part", to.parentFile)
        try {
            var n = 0L
            java.io.FileOutputStream(tmp).use { f ->
                val b = f.buffered(131072)
                body(object : OutputStream() {
                    override fun write(x: Int) { b.write(x); n++ }
                    override fun write(x: ByteArray, off: Int, len: Int) { b.write(x, off, len); n += len }
                })
                b.flush()
                if (sync) f.fd.sync()
            }
            check(tmp.length() == n) { "Файл записан не полностью" }
            if (time > 0) tmp.setLastModified(time)
            val t = if (replace) to else uniqueTarget(to.parentFile!!, to.name)
            check(!t.isDirectory && tmp.renameTo(t)) { "Не удалось записать ${to.name}" }
            return t
        } finally { tmp.delete() }
    }

    private fun del(f: File): Boolean {
        if (f.isDirectory) f.listFiles()?.forEach { del(it) }
        return f.delete()
    }

    fun deleteRec(f: File): Boolean = del(f).also { if (it) Labels.removed(f) }

    /** Переименовать один или несколько файлов. При любой ошибке все имена возвращаются назад. */
    fun rename(items: List<Pair<File, String>>): List<File> {
        val moves = items.map { (f, n) ->
            check(n.isNotBlank() && '/' !in n && n != "." && n != "..") { "Недопустимое имя: $n" }
            f to File(f.parentFile, n)
        }
        val from = moves.map { it.first.path.lowercase() }.toSet()
        check(moves.map { it.second.path.lowercase() }.toSet().size == moves.size) { "exists" }
        moves.forEach { (_, t) -> check(!t.exists() || t.path.lowercase() in from) { "exists" } }
        // Через временные имена: так «1→2, 2→3» и смена регистра букв не конфликтуют.
        val tag = System.nanoTime().toString(36)
        val temps = moves.mapIndexed { i, (f, _) -> File(f.parentFile, ".fm_${tag}_$i") }
        val done = ArrayList<Pair<File, File>>()
        fun step(a: File, b: File) {
            if (!a.renameTo(b)) {
                done.asReversed().forEach { (x, y) -> y.renameTo(x) }
                error("Не удалось переименовать ${a.name}")
            }
            done.add(a to b)
        }
        moves.forEachIndexed { i, m -> step(m.first, temps[i]) }
        moves.forEachIndexed { i, m -> step(temps[i], m.second) }
        moves.forEachIndexed { i, m -> Labels.moved(m.first, temps[i]) }
        moves.forEachIndexed { i, m -> Labels.moved(temps[i], m.second) }
        return moves.map { it.second }
    }

    /** Разложить файлы папки по вложенным папкам. Возвращает, что куда попало, чтобы это можно было отменить. */
    fun organize(dir: File, groups: List<Pair<String, List<String>>>, progress: Progress, stop: () -> Boolean): JSONObject {
        val moves = JSONArray()
        val made = JSONArray()
        val all = groups.sumOf { it.second.size }.coerceAtLeast(1)
        for ((name, ps) in groups) {
            check(name.isNotBlank() && '/' !in name && !name.startsWith(".")) { "Недопустимое имя: $name" }
            // Если такое имя уже занято файлом, папка получит номер.
            val d = File(dir, name).let { if (it.isFile) uniqueTarget(dir, name) else it }
            for (p in ps) {
                if (stop()) return JSONObject().put("moves", moves).put("made", made) // уже перенесённое можно отменить
                val f = File(p)
                if (!f.isFile || f.parentFile?.path != dir.path) continue
                if (!d.isDirectory) { check(d.mkdirs()) { "Не удалось создать папку ${d.name}" }; made.put(d.path) }
                val t = uniqueTarget(d, f.name)
                if (!f.renameTo(t)) continue
                Labels.moved(f, t)
                moves.put(JSONArray().put(p).put(t.path))
                progress(moves.length() * 100 / all, f.name)
            }
        }
        return JSONObject().put("moves", moves).put("made", made)
    }

    fun organizeUndo(moves: List<Pair<File, File>>, made: List<File>): List<File> {
        val back = moves.mapNotNull { (from, now) ->
            if (!now.isFile) return@mapNotNull null
            val t = uniqueTarget(from.parentFile!!, from.name)
            if (now.renameTo(t)) { Labels.moved(now, t); t } else null
        }
        made.forEach { it.delete() } // непустая папка не удалится
        return back
    }

    fun scan(c: Context, paths: List<String>) {
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(c, paths.toTypedArray(), null, null)
    }

    /** Для папки MediaStore надо сообщить о каждом файле внутри. */
    fun tree(f: File): List<String> = f.walkTopDown().take(3000).map { it.path }.toList()
}
