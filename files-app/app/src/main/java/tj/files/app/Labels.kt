package tj.files.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Цветные метки: путь → номер цвета (1..COUNT). Метка идёт за файлом при переносе, переименовании и через корзину. */
object Labels {
    const val COUNT = 6
    private var file: File? = null
    private val map = LinkedHashMap<String, Int>()

    @Synchronized fun init(c: Context) {
        val f = File(c.filesDir, "labels.json")
        if (f == file) return
        file = f
        map.clear()
        runCatching { JSONObject(f.readText()) }.getOrNull()?.let { o -> o.keys().forEach { k -> o.optInt(k).let { if (it in 1..COUNT) map[k] = it } } }
    }

    private fun save() {
        val f = file ?: return
        // Через временный файл: при сбое старые метки не пропадут.
        val t = File(f.path + ".tmp")
        runCatching { t.writeText(all().toString()); t.renameTo(f) }
    }

    private fun under(root: String) = map.keys.filter { it == root || it.startsWith("$root/") }

    @Synchronized fun all(): JSONObject = JSONObject().also { o -> map.forEach { (k, v) -> o.put(k, v) } }

    /** Цвет 0 снимает метку. */
    @Synchronized fun set(paths: List<String>, color: Int) {
        require(color in 0..COUNT) { "Нет такой метки" }
        paths.forEach { if (color == 0) map.remove(it) else map[it] = color }
        save()
    }

    @Synchronized fun moved(from: File, to: File) {
        val a = from.absolutePath
        val b = to.absolutePath
        if (map.isEmpty() || a == b) return
        val old = under(a).map { it to map.getValue(it) }
        val stale = under(b)
        if (old.isEmpty() && stale.isEmpty()) return
        (stale + old.map { it.first }).forEach(map::remove)
        old.forEach { (k, v) -> map[b + k.removePrefix(a)] = v }
        save()
    }

    @Synchronized fun removed(f: File) {
        val l = under(f.absolutePath)
        if (l.isEmpty()) return
        l.forEach(map::remove)
        save()
    }

    /** Помеченные файлы, которые сейчас на месте. Недоступные (например, на вынутой карте) не забываем. */
    @Synchronized private fun files(): List<Pair<File, Int>> = map.filterKeys { "/.FMTrash/" !in it }.map { File(it.key) to it.value }.filter { it.first.exists() }

    fun items(color: Int): JSONArray = JSONArray().also { o -> files().filter { it.second == color }.forEach { o.put(Fs.item(it.first)) } }
    fun counts(): JSONArray = files().let { l -> JSONArray((1..COUNT).map { c -> l.count { it.second == c } }) }
}
