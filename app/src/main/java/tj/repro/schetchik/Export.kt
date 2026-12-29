package tj.repro.schetchik

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object Export {
    private val day = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val time = DateTimeFormatter.ofPattern("HH:mm:ss")

    private fun file(context: Context, name: String) = File(File(context.cacheDir, "share").apply { mkdirs() }, name)

    private val header = listOf("Дата", "Вошло", "Вышло", "Коробки вывоз", "Коробки возврат", "Мешки вывоз", "Мешки возврат", "Чеки")

    private fun days(core: Core, from: LocalDate, to: LocalDate): List<List<Any>> =
        generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.map { d ->
            fun n(k: Kind, out: Boolean) = core.db.total(d, d, k, out)
            listOf(
                d.format(day), n(Kind.PERSON, false), n(Kind.PERSON, true), n(Kind.BOX, true), n(Kind.BOX, false),
                n(Kind.SACK, true), n(Kind.SACK, false), core.store.checks("$d"),
            )
        }.toList()

    fun excel(core: Core, from: LocalDate, to: LocalDate): File {
        val names = core.db.invoices().associate { it.id to it.title }
        val events = core.db.events(from, to, null, 20_000).map {
            listOf(
                it.at.format(day), it.at.format(time), it.kind.title, if (it.out) "Наружу" else "Внутрь", it.qty,
                if (it.auto) it.camera.ifEmpty { "Камера" } else "Вручную", names[it.invoice].orEmpty(), if (it.edited) "Исправлено" else "",
            )
        }
        return file(core.context, "schetchik_${from}_$to.xlsx").also { f ->
            f.outputStream().use {
                Xlsx.write(it, listOf(
                    Xlsx.Sheet("По дням", listOf(header) + days(core, from, to), listOf(13, 10, 10, 16, 18, 14, 16, 9)),
                    Xlsx.Sheet("Журнал", listOf(listOf("Дата", "Время", "Что", "Куда", "Количество", "Источник", "Накладная", "Правка")) + events, listOf(13, 11, 12, 11, 13, 12, 26, 13)),
                ))
            }
        }
    }

    fun pdf(core: Core, from: LocalDate, to: LocalDate): File {
        val doc = PdfDocument()
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f }
        val bold = Paint(text).apply { typeface = Typeface.DEFAULT_BOLD }
        val title = Paint(bold).apply { textSize = 20f }
        val x = listOf(40f, 125f, 185f, 245f, 305f, 365f, 425f, 485f)
        val rows = days(core, from, to)
        val total = listOf<Any>("Всего") + (1..7).map { c -> rows.sumOf { it[c] as Int } }
        (rows + listOf(total)).chunked(34).forEachIndexed { p, part ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, p + 1).create())
            val c = page.canvas
            c.drawText("Отчёт Счётчик Pro", 40f, 56f, title)
            c.drawText("${from.format(day)} – ${to.format(day)}", 40f, 76f, text)
            listOf("", "Люди", "", "Коробки", "", "Мешки", "", "").forEachIndexed { i, s -> c.drawText(s, x[i], 106f, bold) }
            listOf("Дата", "вошло", "вышло", "вывоз", "возврат", "вывоз", "возврат", "чеки").forEachIndexed { i, s -> c.drawText(s, x[i], 120f, bold) }
            part.forEachIndexed { r, row ->
                val y = 142f + r * 19f
                row.forEachIndexed { i, v -> c.drawText("$v", x[i], y, if (row === total) bold else text) }
            }
            doc.finishPage(page)
        }
        return file(core.context, "schetchik_${from}_$to.pdf").also { f -> f.outputStream().use { doc.writeTo(it) }; doc.close() }
    }

    fun frames(context: Context): File = file(context, "kadry.zip").also { f ->
        ZipOutputStream(f.outputStream()).use { zip ->
            zip.setLevel(0)
            framesDir(context).listFiles()?.sorted()?.forEach { p ->
                zip.putNextEntry(ZipEntry(p.name)); p.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
            }
        }
    }

    /** Резервная копия: журнал, накладные и фото. Пароли камер в неё не входят. */
    fun backup(core: Core): File = file(core.context, "schetchik_kopiya_${LocalDate.now()}.zip").also { f ->
        val db = file(core.context, "copy.db")
        core.db.copyTo(db)
        ZipOutputStream(f.outputStream()).use { zip ->
            fun put(name: String, from: File) { zip.putNextEntry(ZipEntry(name)); from.inputStream().use { it.copyTo(zip) }; zip.closeEntry() }
            put("counter.db", db)
            File(core.context.filesDir, "photos").listFiles { p -> p.extension == "jpg" }?.forEach { put("photos/${it.name}", it) }
        }
        db.delete()
    }

    fun restore(core: Core, uri: android.net.Uri) {
        val fresh = file(core.context, "restore.db")
        val photos = File(core.context.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        try {
            var found = false
            ZipInputStream(core.context.contentResolver.openInputStream(uri)!!).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = File(e.name).name // Только имя, чтобы файл не вышел из папки.
                    if (e.name == "counter.db") { fresh.outputStream().use { zip.copyTo(it) }; found = true }
                    else if (e.name.startsWith("photos/") && name.endsWith(".jpg")) File(photos, name).outputStream().use { zip.copyTo(it) }
                }
            }
            require(found) { "Это не резервная копия Счётчик Pro" }
            core.db.replaceWith(fresh)
            photos.listFiles()?.forEach { it.copyTo(core.photoFile(it.name), overwrite = true) }
        } finally { fresh.delete(); photos.deleteRecursively() }
    }

    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val type = when (file.extension) {
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            else -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        }
        val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Отправить файл"))
    }
}
