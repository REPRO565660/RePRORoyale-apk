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
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalTime

/** Общая часть приложения: запись событий, накладные и тревоги. */
class Core private constructor(val context: Context) {
    val store = Store(context)
    val db = Db(context)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lastHoursAlarm = 0L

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
        db.add(kind, out, qty, auto, photo, invoice?.id ?: 0, now)

        if (o.alarmExcess && out && invoice != null) {
            val shipped = db.shipped(invoice.id, kind)
            val extra = shipped - invoice.plan(kind)
            if (extra > 0) alarm("Лишний груз: $extra", "${kind.many}: вывезли $shipped, в накладной «${invoice.title}» ${invoice.plan(kind)}", photo)
        }
        if (o.alarmHours && !isWorkHour(LocalTime.now().hour, o.workFrom, o.workTo) && now - lastHoursAlarm > 5 * 60_000) {
            lastHoursAlarm = now
            alarm("Движение в нерабочее время", "${kind.title}: ${if (out) "наружу" else "внутрь"}", photo)
        }
    }

    fun alarm(title: String, text: String, photo: String? = null) {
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
            if (file != null) {
                n.setStyle(NotificationCompat.BigPictureStyle().bigPicture(BitmapFactory.decodeFile(file.path)).setSummaryText(text))
            } else n.setStyle(NotificationCompat.BigTextStyle().bigText(text))
            manager.notify((System.currentTimeMillis() % 100_000).toInt(), n.build())
        }
        val o = store.options
        if (o.telegram && o.telegramToken.isNotBlank() && o.telegramChat.isNotBlank()) {
            scope.launch { runCatching { Telegram.send(o.telegramToken, o.telegramChat, "$title\n$text", file) } }
        }
    }

    companion object {
        @Volatile private var instance: Core? = null
        fun get(context: Context): Core = instance ?: synchronized(this) {
            instance ?: Core(context.applicationContext).also { instance = it }
        }
    }
}

object Telegram {
    private fun open(token: String, method: String) =
        (URL("https://api.telegram.org/bot${token.trim()}/$method").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
        }

    private fun answer(c: HttpURLConnection): JSONObject {
        val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
        val json = JSONObject(stream.bufferedReader().readText())
        if (!json.optBoolean("ok")) error(json.optString("description", "Telegram не ответил"))
        return json
    }

    /** Находит чат: пользователь перед этим пишет своему боту любое сообщение. */
    suspend fun findChat(token: String): String = withContext(Dispatchers.IO) {
        val updates = answer(open(token, "getUpdates")).getJSONArray("result")
        for (i in updates.length() - 1 downTo 0) {
            val chat = updates.getJSONObject(i).optJSONObject("message")?.optJSONObject("chat") ?: continue
            return@withContext chat.getLong("id").toString()
        }
        error("Сначала напишите вашему боту любое сообщение")
    }

    suspend fun send(token: String, chat: String, text: String, photo: File?): Unit = withContext(Dispatchers.IO) {
        val mark = "----schetchik${System.nanoTime()}"
        val c = open(token, if (photo == null) "sendMessage" else "sendPhoto")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$mark")
        c.outputStream.use { o ->
            fun part(name: String, value: String) =
                o.write("--$mark\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
            part("chat_id", chat)
            part(if (photo == null) "text" else "caption", text)
            if (photo != null) {
                o.write("--$mark\r\nContent-Disposition: form-data; name=\"photo\"; filename=\"photo.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
                photo.inputStream().use { it.copyTo(o) }
                o.write("\r\n".toByteArray())
            }
            o.write("--$mark--\r\n".toByteArray())
        }
        answer(c)
    }
}
