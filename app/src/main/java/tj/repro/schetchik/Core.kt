package tj.repro.schetchik

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.time.LocalTime

/** Общая часть приложения: запись событий, накладные и тревоги. */
class Core private constructor(val context: Context) {
    val store = Store(context)
    val db = Db(context)
    private var lastHoursAlarm = 0L
    val clips = Clips(context)
    private var web: WebView? = null
    var webProblem = ""
        private set

    /** Включает или выключает страницу со счётом для другого телефона. */
    fun serve() {
        web?.close(); web = null; webProblem = ""
        val o = store.options
        if (o.web) runCatching { web = WebView(o.webKey, ::page) }.onFailure { webProblem = "Не удалось включить просмотр, порт занят" }
    }

    private fun page(): String {
        fun n(k: Kind, out: Boolean) = db.today(k, out)
        val i = n(Kind.PERSON, false); val o = n(Kind.PERSON, true)
        fun card(t: String, v: Int) = "<div><b>$v</b>$t</div>"
        return """<!DOCTYPE html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><meta http-equiv="refresh" content="5"><title>Счётчик Pro</title>
<style>:root{color-scheme:light dark}body{margin:0;padding:22px;font:17px system-ui;background:light-dark(#f5f5f7,#000);color:light-dark(#101012,#f2f2f4)}h1{font-weight:400;font-size:32px}section{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;padding:18px;margin:12px 0;border-radius:22px;background:light-dark(#fff,#1c1c1f)}b{display:block;font-size:36px}</style>
<h1>Сегодня</h1><section>${card("Вошли", i)}${card("Вышли", o)}${card("Внутри", maxOf(0, i - o))}</section><section>${card("Коробок вывезли", n(Kind.BOX, true))}${card("Мешков вывезли", n(Kind.SACK, true))}${card("Вернули", n(Kind.BOX, false) + n(Kind.SACK, false))}</section></html>"""
    }

    /** Один раз в день сохраняет отчёт за вчера в папку «Загрузки». */
    fun dailyReport() {
        val today = java.time.LocalDate.now()
        val last = store.options.lastReport
        if (last == "$today") return
        store.change { it.copy(lastReport = "$today") }
        if (last.isEmpty() || !store.options.dailyReport) return
        val y = today.minusDays(1)
        Thread {
            runCatching {
                val f = Export.excel(this, y, y)
                Shared.save(context, f.name, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", video = false) { uri ->
                    context.contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
                }
            }
        }.start()
    }

    fun photoFile(name: String) = File(File(context.filesDir, "photos").apply { mkdirs() }, name)

    fun record(kind: Kind, out: Boolean, qty: Int, auto: Boolean, picture: Bitmap?) {
        val o = store.options
        val now = System.currentTimeMillis()
        // Людей не фотографируем, только груз.
        val photo = picture?.takeIf { kind != Kind.PERSON }?.let {
            val name = "$now-${kind.name}.jpg"
            runCatching { photoFile(name).outputStream().use { s -> it.compress(Bitmap.CompressFormat.JPEG, 80, s) }; name }.getOrNull()
        }
        val invoice = if (kind == Kind.PERSON) null else db.invoice(o.activeInvoice)
        db.add(kind, out, qty, auto, photo, invoice?.id ?: 0, now, if (auto) store.camera.name else "")

        if (o.alarmExcess && out && invoice != null) {
            val shipped = db.shipped(invoice.id, kind)
            val extra = shipped - invoice.plan(kind)
            if (extra > 0) alarm("Лишний груз: $extra", "${kind.many}: вывезли $shipped, в накладной «${invoice.title}» ${invoice.plan(kind)}", photo)
        }
        if (o.alarmHours && !isWorkHour(LocalTime.now().hour, o.workFrom, o.workTo) && now - lastHoursAlarm > 5 * 60_000) {
            lastHoursAlarm = now
            alarm("Движение в нерабочее время", "${kind.title}: ${if (out) "наружу" else "внутрь"}", photo, clip = true)
        }
    }

    fun alarm(title: String, text: String, photo: String? = null, clip: Boolean = photo != null) {
        if (clip && store.options.clips) clips.save("trevoga_" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")))
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("alarm", "Тревоги", NotificationManager.IMPORTANCE_HIGH))
        val allowed = android.os.Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val file = photo?.let(::photoFile)?.takeIf { it.exists() }
        if (allowed) {
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(context, "alarm")
                .setSmallIcon(R.drawable.ic_alarm).setContentTitle(title).setContentText(text)
                .setContentIntent(open).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH)
            val phone = store.options.whatsapp
            if (phone.isNotEmpty()) {
                val id = (System.currentTimeMillis() % 1_000_000).toInt()
                val chat = PendingIntent.getActivity(context, id, WhatsApp.intent(phone, "$title\n$text"), PendingIntent.FLAG_IMMUTABLE)
                n.addAction(0, "Отправить в WhatsApp", chat)
            }
            if (file != null) {
                n.setStyle(NotificationCompat.BigPictureStyle().bigPicture(BitmapFactory.decodeFile(file.path)).setSummaryText(text))
            } else n.setStyle(NotificationCompat.BigTextStyle().bigText(text))
            manager.notify((System.currentTimeMillis() % 100_000).toInt(), n.build())
        }
    }

    companion object {
        @Volatile private var instance: Core? = null
        fun get(context: Context): Core = instance ?: synchronized(this) {
            instance ?: Core(context.applicationContext).also { instance = it }
        }
    }
}

/** WhatsApp не даёт приложениям отправлять сообщения самим, поэтому открываем чат с готовым текстом. */
object WhatsApp {
    fun digits(phone: String) = phone.filter(Char::isDigit)

    fun intent(phone: String, text: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${digits(phone)}?text=${Uri.encode(text)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
