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
        val id = System.currentTimeMillis().toString(36) + "_" + (1000..9999).random()
        val to = File(dir, id)
        if (!f.renameTo(to)) {
            val ok = runCatching { Fs.copy(f, dir, false).renameTo(to) }.getOrDefault(false)
            if (!ok) return false
            Labels.moved(f, to)
            Fs.deleteRec(f)
        } else Labels.moved(f, to)
        File(dir, "$id.json").writeText(JSONObject().put("id", id).put("name", f.name).put("from", f.absolutePath)
            .put("time", System.currentTimeMillis()).put("d", to.isDirectory).put("s", Fs.totalSize(to)).toString())
        return true
    }

    fun list(): JSONArray {
        val out = JSONArray()
        dir.listFiles { f -> f.name.endsWith(".json") }?.sortedByDescending { it.lastModified() }?.forEach { j ->
            val o = runCatching { JSONObject(j.readText()) }.getOrNull() ?: return@forEach
            val f = File(dir, o.getString("id"))
            if (f.exists()) out.put(o.put("left", DAYS - (System.currentTimeMillis() - o.getLong("time")) / 86400000L).put("p", f.absolutePath)) else j.delete()
        }
        return out
    }

    fun restore(id: String): String {
        val meta = File(dir, "$id.json")
        val from = File(JSONObject(meta.readText()).getString("from"))
        val parent = from.parentFile ?: Fs.ROOT
        parent.mkdirs()
        val target = Fs.uniqueTarget(parent, from.name)
        val f = File(dir, id)
        if (f.renameTo(target)) Labels.moved(f, target)
        else {
            val x = Fs.copy(f, parent, true)
            check(x.renameTo(target)) { "Не удалось восстановить ${from.name}" }
            Labels.moved(x, target)
        }
        meta.delete()
        return target.absolutePath
    }

    fun remove(id: String) {
        Fs.deleteRec(File(dir, id))
        File(dir, "$id.json").delete()
    }

    private fun items() = list().let { l -> (0 until l.length()).map { l.getJSONObject(it) } }
    fun empty() = items().forEach { remove(it.getString("id")) }
    fun purgeOld() { runCatching { items().filter { it.getLong("left") < 0 }.forEach { remove(it.getString("id")) } } }
    fun size(): Long = runCatching { Fs.totalSize(dir) }.getOrDefault(0L)
}
