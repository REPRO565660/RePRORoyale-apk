package tj.files.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/** Свои иконки для папок и типов файлов: из картинки, ZIP или темы MIUI/HyperOS (.mtz). */
object Icons {
    private const val SIZE = 192
    /** Какие имена картинок подходят каждому типу. В темах Xiaomi иконки названы по программам. */
    internal val NAMES = linkedMapOf(
        "folder" to listOf("folder", "com.android.fileexplorer", "com.mi.android.globalfileexplorer", "com.android.documentsui", "com.google.android.apps.nbu.files"),
        "image" to listOf("image", "photo", "com.miui.gallery", "com.google.android.apps.photos", "com.android.gallery3d"),
        "video" to listOf("video", "com.miui.videoplayer", "com.miui.video", "com.mi.global.videoplayer"),
        "audio" to listOf("audio", "music", "com.miui.player", "com.android.music"),
        "doc" to listOf("doc", "document", "cn.wps.moffice_eng.xiaomi.lite", "cn.wps.moffice_eng", "com.google.android.apps.docs"),
        "archive" to listOf("archive", "zip", "rar"),
        "apk" to listOf("apk", "com.xiaomi.mipicks", "com.xiaomi.market", "com.android.vending"),
        "text" to listOf("text", "txt", "com.miui.notes"),
        "other" to listOf("other", "file"),
    )

    private fun dir(c: Context) = File(c.filesDir, "icons").apply { mkdirs() }
    fun file(c: Context, k: String): File { require(k in NAMES); return File(dir(c), "$k.png") }
    /** Тип → отметка времени: по ней интерфейс узнаёт, что картинка новая. */
    fun all(c: Context) = JSONObject().also { o -> NAMES.keys.forEach { k -> file(c, k).let { if (it.exists()) o.put(k, it.lastModified()) } } }
    fun reset(c: Context, k: String?) = (if (k == null) NAMES.keys else setOf(k)).forEach { file(c, it).delete() }

    /** Картинка любого размера → квадрат 192×192 без искажения. */
    fun decode(b: ByteArray): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        check(o.outWidth > 0 && o.outHeight > 0) { "notImage" }
        o.inJustDecodeBounds = false
        o.inSampleSize = 1
        while (maxOf(o.outWidth, o.outHeight) / o.inSampleSize > SIZE * 4) o.inSampleSize *= 2
        val s = BitmapFactory.decodeByteArray(b, 0, b.size, o) ?: error("notImage")
        val k = SIZE.toFloat() / maxOf(s.width, s.height)
        val w = (s.width * k).toInt().coerceAtLeast(1)
        val h = (s.height * k).toInt().coerceAtLeast(1)
        return Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawBitmap(s, null, Rect((SIZE - w) / 2, (SIZE - h) / 2, (SIZE + w) / 2, (SIZE + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
    }

    fun set(c: Context, k: String, b: ByteArray) {
        val bmp = decode(b)
        val t = File(dir(c), "$k.tmp")
        t.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        check(t.renameTo(file(c, k))) { "Не удалось сохранить" }
    }

    /** Возвращает, сколько типов получили новую иконку. */
    fun importPack(c: Context, f: File): Int {
        val found = pick(f, c.cacheDir)
        var n = 0
        found.forEach { (k, b) -> if (runCatching { set(c, k, b) }.isSuccess) n++ }
        check(n > 0) { "noIcons" }
        return n
    }

    internal fun pick(f: File, tmp: File): Map<String, ByteArray> {
        val zip = try { ZipFile(f) } catch (e: java.io.IOException) { throw IllegalStateException("noIcons", e) }
        zip.use { z ->
            val all = z.entries().asSequence().filter { !it.isDirectory }.toList()
            // В теме .mtz картинки лежат во вложенном архиве «icons» без расширения.
            all.firstOrNull { it.name.trimStart('/') == "icons" }?.let { e ->
                val t = File.createTempFile("icons", ".zip", tmp)
                try {
                    z.getInputStream(e).use { i -> t.outputStream().use { o -> var left = 300L shl 20; val b = ByteArray(65536); while (true) { val r = i.read(b); if (r < 0) break; left -= r; check(left > 0) { "big" }; o.write(b, 0, r) } } }
                    return pick(t, tmp)
                } finally { t.delete() }
            }
            val pics = all.filter { Regex("\\.(png|webp|jpe?g)$", RegexOption.IGNORE_CASE).containsMatchIn(it.name) && it.size in 1..(8L shl 20) }
                .groupBy { it.name.substringAfterLast('/').substringBeforeLast('.').lowercase() }
            return buildMap {
                // Одна и та же иконка бывает в нескольких размерах: берём самую большую.
                for ((k, names) in NAMES) names.firstNotNullOfOrNull { pics[it] }?.maxByOrNull { it.size }?.let { e -> put(k, z.getInputStream(e).use { it.readBytes() }) }
            }
        }
    }
}
