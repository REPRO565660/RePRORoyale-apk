package tj.files.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Корзина в папке .FMTrash: удалённое хранится 30 дней. Формат общий с версией 1.0. */
object Trash {
    private const val DAYS = 30L

    val dir: File
        get() = File(Fs.ROOT, ".FMTrash").also { if (!it.exists()) { it.mkdirs(); File(it, ".nomedia").createNewFile() } }

    fun put(f: File): Boolean {
        if (!f.exists()) return false
        val id = System.currentTimeMillis().toString(36) + "_" + (100000..999999).random()
        val to = File(dir, id)
        val meta = File(dir, "$id.tmp")
        // Описание пишем до переноса: если места нет или программу закроют, файл не останется без имени.
        val ok = runCatching {
            meta.writeText(JSONObject().put("id", id).put("name", f.name).put("from", f.absolutePath)
                .put("time", System.currentTimeMillis()).put("d", f.isDirectory).put("s", Fs.totalSize(f)).toString())
            if (f.renameTo(to)) Labels.moved(f, to)
            else {
                // Другая память (SD): сначала полная копия, и только потом удаляем оригинал.
                val part = File(dir, "$id.part").apply { mkdirs() }
                try {
                    val x = Fs.copy(f, part, false, sync = true)
                    check(Fs.totalSize(x) == Fs.totalSize(f) && Fs.countFiles(x) == Fs.countFiles(f) && x.renameTo(to)) { "copy" }
                } finally { Fs.deleteRec(part) }
                Labels.moved(f, to)
                Fs.deleteRec(f)
            }
        }.isSuccess
        if (ok || to.exists()) { meta.renameTo(File(dir, "$id.json")); return !f.exists() }
        meta.delete()
        return false
    }

    private fun meta(id: String): JSONObject? = listOf("json", "tmp").firstNotNullOfOrNull { e -> runCatching { JSONObject(File(dir, "$id.$e").readText()).takeIf { it.has("name") && it.has("from") && it.has("time") } }.getOrNull() }

    fun list(): JSONArray {
        val out = ArrayList<JSONObject>()
        val now = System.currentTimeMillis()
        dir.listFiles()?.forEach { f ->
            val n = f.name
            if (n.startsWith(".") || n.endsWith(".tmp") || n.endsWith(".part")) return@forEach
            if (n.endsWith(".json")) { if (!File(dir, n.removeSuffix(".json")).exists()) f.delete(); return@forEach }
            // Файл без описания показываем и сам по себе не удаляем: срок для него не считается.
            val o = meta(n) ?: JSONObject().put("name", "").put("from", File(Fs.ROOT, "Download/$n").path).put("time", now).put("d", f.isDirectory).put("s", Fs.totalSize(f))
            out += o.put("id", n).put("left", DAYS - (now - o.getLong("time")) / 86400000L).put("p", f.absolutePath)
        }
        return JSONArray(out.sortedByDescending { it.getLong("time") })
    }

    fun restore(id: String): String {
        val f = File(dir, id)
        val from = File(meta(id)?.getString("from") ?: File(Fs.ROOT, "Download/$id").path)
        val parent = from.parentFile ?: Fs.ROOT
        parent.mkdirs()
        val target = Fs.uniqueTarget(parent, from.name)
        if (f.renameTo(target)) Labels.moved(f, target)
        else {
            val x = Fs.copy(f, parent, true)
            check(x.renameTo(target)) { "Не удалось восстановить ${from.name}" }
            Labels.moved(x, target)
        }
        drop(id)
        return target.absolutePath
    }

    private fun drop(id: String) { File(dir, "$id.json").delete(); File(dir, "$id.tmp").delete() }

    fun remove(id: String) {
        Fs.deleteRec(File(dir, id))
        if (!File(dir, id).exists()) drop(id)
    }

    private fun items() = list().let { l -> (0 until l.length()).map { l.getJSONObject(it) } }
    fun empty() = items().forEach { remove(it.getString("id")) }
    fun purgeOld() { runCatching { items().filter { it.getLong("left") < 0 }.forEach { remove(it.getString("id")) } }
        // Недописанные копии, оставшиеся после сбоя: оригиналы в этом случае не удалялись.
        runCatching { dir.listFiles { x -> (x.name.endsWith(".part") || (x.name.endsWith(".tmp") && !File(dir, x.name.removeSuffix(".tmp")).exists())) && System.currentTimeMillis() - x.lastModified() > 86400000L }?.forEach { Fs.deleteRec(it) } } }
    fun size(): Long = runCatching { Fs.totalSize(dir) }.getOrDefault(0L)
}
