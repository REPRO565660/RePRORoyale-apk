package tj.files.app

import android.content.Context
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** Анализ памяти: временные файлы, пустые папки, старые APK, большие файлы и дубликаты. */
object Cleaner {
    private val JUNK = setOf("tmp", "temp", "log", "bak", "dmp", "thumbdata")
    /** Копии, журналы и пустые файлы могут быть нужны: показываем, но заранее не отмечаем. */
    private val ASK = setOf("bak", "log")

    private fun j(f: File, x: String? = null): JSONObject = JSONObject().put("n", f.name).put("p", f.absolutePath)
        .put("s", if (f.isDirectory) Fs.totalSize(f) else f.length()).put("m", f.lastModified()).put("d", f.isDirectory).apply { if (x != null) put("x", x) }

    private fun media(c: Context, min: Long): List<Pair<File, Long>> {
        val out = ArrayList<Pair<File, Long>>()
        c.contentResolver.query(MediaStore.Files.getContentUri("external"), arrayOf("_data", "_size"), "_size>=?", arrayOf(min.toString()), null)?.use {
            while (it.moveToNext()) {
                val p = it.getString(0) ?: continue
                if ("/.FMTrash/" !in p) File(p).takeIf(File::isFile)?.let { f -> out.add(f to it.getLong(1)) }
            }
        }
        return out
    }

    fun scan(c: Context, progress: Progress, cancelled: () -> Boolean): JSONObject {
        val stop = { if (cancelled()) throw InterruptedException("cancelled") }
        val junk = JSONArray()
        val empty = JSONArray()
        progress(5, "")
        fun walk(d: File, depth: Int) {
            stop()
            if (depth > 12 || d.name == ".FMTrash" || (depth == 1 && d.name == "Android")) return
            val l = d.listFiles() ?: return
            if (l.isEmpty() && depth > 1) { empty.put(j(d)); return }
            for (f in l) {
                if (f.isDirectory) {
                    if (f.name.lowercase() == ".thumbnails" || f.name == "LOST.DIR") { if (Fs.totalSize(f) > 0) junk.put(j(f, "thumbs")) } else walk(f, depth + 1)
                } else if (Fs.ext(f.name) in JUNK || (f.length() == 0L && f.name != ".nomedia")) junk.put(j(f, if (f.length() == 0L || Fs.ext(f.name) in ASK) "ask" else "tmp"))
            }
        }
        // Уровень 0 — корень памяти: пустые папки верхнего уровня (Music, Movies…) не трогаем.
        walk(Fs.ROOT, 0)
        progress(35, "")
        val apk = JSONArray()
        val pm = c.packageManager
        for ((f, _) in media(c, 1).filter { it.first.name.endsWith(".apk", true) }) {
            stop()
            val i = runCatching { pm.getPackageArchiveInfo(f.path, 0) }.getOrNull()
            if (i == null) { apk.put(j(f, "broken")); continue }
            val cur = runCatching { pm.getPackageInfo(i.packageName, 0).longVersionCode }.getOrNull() ?: continue
            if (cur >= i.longVersionCode) apk.put(j(f, "installed"))
        }
        progress(55, "")
        val large = JSONArray()
        media(c, 50L shl 20).sortedByDescending { it.second }.take(200).forEach { large.put(j(it.first)) }
        progress(70, "")
        val dupes = dupes(media(c, 10240), cancelled)
        progress(100, "")
        return JSONObject().put("junk", junk).put("empty", empty).put("apk", apk).put("large", large).put("dupes", dupes).put("trash", Trash.size())
    }

    private fun hex(m: MessageDigest) = m.digest().joinToString("") { "%02x".format(it) }

    private fun partial(f: File): String = RandomAccessFile(f, "r").use { r ->
        val m = MessageDigest.getInstance("MD5")
        val b = ByteArray(65536)
        r.read(b).let { if (it > 0) m.update(b, 0, it) }
        if (r.length() > 131072) { r.seek(r.length() - 65536); r.read(b).let { if (it > 0) m.update(b, 0, it) } }
        hex(m)
    }

    private fun full(f: File): String = f.inputStream().use { i ->
        val m = MessageDigest.getInstance("SHA-256")
        val b = ByteArray(131072)
        while (true) { val n = i.read(b); if (n < 0) break; m.update(b, 0, n) }
        hex(m)
    }

    /** Группы одинаковых файлов; первый в группе самый старый. Файл, который не читается, дубликатом не считается. */
    fun dupes(files: List<Pair<File, Long>>, cancelled: () -> Boolean): JSONArray {
        val out = JSONArray()
        fun same(l: List<File>, h: (File) -> String) = l.groupBy { runCatching { h(it) }.getOrDefault(it.path) }.values.filter { it.size > 1 }
        files.map { it.first }.distinctBy { it.path }.groupBy { it.length() }.values.filter { it.size > 1 }.forEach { g ->
            if (cancelled()) throw InterruptedException("cancelled")
            same(g, ::partial).flatMap { same(it, ::full) }.forEach { d ->
                out.put(JSONArray().apply { d.sortedBy { it.lastModified() }.forEach { put(j(it)) } })
            }
        }
        return out
    }
}
