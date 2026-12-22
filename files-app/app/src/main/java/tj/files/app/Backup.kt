package tj.files.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** Автокопирование фото на сервер. Только добавляет: ни в телефоне, ни на сервере ничего не удаляет и не заменяет. */
object Backup {
    private const val JOB = 41
    private const val JOB_NOW = 42
    private val busy = AtomicBoolean(false)
    private val halt = AtomicBoolean(false)
    @Volatile private var live: JSONObject? = null

    private fun prefs(c: Context) = c.getSharedPreferences("backup", 0)
    private fun ledger(c: Context) = File(c.filesDir, "backup.done")
    fun config(c: Context) = JSONObject(prefs(c).getString("cfg", null) ?: """{"on":false,"src":"camera","video":false,"charge":false,"since":0}""")

    fun save(c: Context, o: JSONObject) {
        val old = config(c)
        // Другой сервер или папка: там ещё ничего нет, список скопированного начинаем заново.
        if (old.optString("id") != o.optString("id") || old.optString("dir") != o.optString("dir")) { stop(); ledger(c).delete(); prefs(c).edit().remove("last").apply() }
        prefs(c).edit().putString("cfg", o.toString()).apply()
        schedule(c)
    }

    fun state(c: Context) = JSONObject().put("cfg", config(c)).put("run", live ?: JSONObject.NULL).put("last", prefs(c).getString("last", null)?.let(::JSONObject) ?: JSONObject.NULL)
        .put("total", runCatching { ledger(c).useLines { l -> l.count() } }.getOrDefault(0))

    private fun job(c: Context, id: Int) = JobInfo.Builder(id, ComponentName(c, BackupJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresCharging(config(c).optBoolean("charge"))

    fun schedule(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java)
        if (!config(c).optBoolean("on")) { js.cancel(JOB); js.cancel(JOB_NOW); return }
        js.schedule(job(c, JOB).setPeriodic(3600_000).setPersisted(true).build())
        kick(c)
    }

    /** Проверить новые фото при первой возможности, а не через час. */
    fun kick(c: Context) {
        val last = prefs(c).getString("last", null)?.let { JSONObject(it).optLong("time") } ?: 0
        if (config(c).optBoolean("on") && !busy.get() && System.currentTimeMillis() - last > 10 * 60_000) c.getSystemService(JobScheduler::class.java).schedule(job(c, JOB_NOW).setMinimumLatency(1000).build())
    }

    fun stop() = halt.set(true)

    class Result(var done: Int = 0, var failed: Int = 0)

    /** Один проход. Второй одновременно не запускается. */
    fun run(c: Context, progress: Progress = { _, _ -> }, stopped: () -> Boolean = { false }) {
        if (!busy.compareAndSet(false, true)) return
        halt.set(false)
        val res = Result()
        var err: String? = null
        try {
            live = JSONObject().put("i", 0).put("n", 0).put("name", "")
            val o = config(c)
            val seen = runCatching { ledger(c).readLines().toHashSet() }.getOrDefault(HashSet())
            val l = Fs.photos(c, o.optString("src"), o.optBoolean("video"), o.optLong("since")).filter { key(it) !in seen }
            if (l.isNotEmpty()) Net.remote(o.getString("id")).use { r ->
                copy(r, o.getString("dir").trimEnd('/') + "/" + Net.local(Build.MODEL ?: "Android"), l, { f -> ledger(c).appendText(key(f) + "\n") }, res, { i, n ->
                    live = JSONObject().put("i", i).put("n", l.size).put("name", n)
                    progress(i * 100 / l.size, n)
                }) { halt.get() || stopped() }
            }
        } catch (e: InterruptedException) { err = "cancelled" } catch (e: Throwable) { err = e.message ?: e.javaClass.simpleName } finally {
            live = null
            prefs(c).edit().putString("last", JSONObject().put("time", System.currentTimeMillis()).put("done", res.done).put("failed", res.failed).put("err", err ?: JSONObject.NULL).toString()).apply()
            busy.set(false)
        }
    }

    /** По имени, размеру и времени: если фото перенести в другую папку телефона, оно не скопируется второй раз. */
    internal fun key(f: File) = "${f.name.replace('\n', ' ')}|${f.length()}|${f.lastModified() / 1000}"

    internal fun copy(r: Remote, root: String, files: List<File>, mark: (File) -> Unit, res: Result, progress: Progress, stop: () -> Boolean) {
        val dirs = HashMap<String, HashMap<String, Long>>()
        /** Содержимое папки на сервере; если её нет, создаём вместе с верхними. */
        fun dir(p: String): HashMap<String, Long> = dirs.getOrPut(p) {
            val up = p.substringBeforeLast('/')
            // Верхние папки выбрал пользователь, они уже есть; создаём только свои: папку телефона и месяц.
            if (p.length >= root.length && Net.guard { r.list(up.ifEmpty { "/" }) }.none { it.name.equals(p.substringAfterLast('/'), true) }) Net.guard { r.mkdir(p) }
            Net.guard { r.list(p) }.associateTo(HashMap()) { it.name.lowercase() to it.size }
        }
        dir(root)
        val month = SimpleDateFormat("yyyy-MM", Locale.ROOT)
        var row = 0
        for ((i, f) in files.withIndex()) {
            if (stop()) throw InterruptedException("cancelled")
            progress(i, f.name)
            val size = f.length()
            val time = f.lastModified()
            // Ещё пишется (идёт съёмка) или уже удалён: разберёмся в следующий раз.
            if (!f.canRead() || size == 0L || System.currentTimeMillis() - time < 20_000) continue
            try {
                val d = "$root/${month.format(Date(time))}"
                val there = dir(d)
                val name = Net.local(f.name)
                val e = if (name.lastIndexOf('.') > 0) "." + name.substringAfterLast('.') else ""
                var n = name
                var k = 1
                while (there[n.lowercase()].let { it != null && it != size }) n = "${name.removeSuffix(e)} (${k++})$e"
                if (n.lowercase() !in there) {
                    // Пока фото не передано целиком, у него временное имя: обрывок нельзя принять за готовое фото.
                    val part = "$name.fmpart"
                    if (part.lowercase() in there) Net.guard { r.delete("$d/$part", false) }
                    there.remove(part.lowercase())
                    try {
                        Net.guard { r.write("$d/$part") { o -> f.inputStream().use { Fs.copyStream(it, o, {}, stop) } } }
                        if (f.length() != size) { r.delete("$d/$part", false); continue }
                        Net.guard { r.rename("$d/$part", "$d/$n") }
                    } catch (x: Throwable) { runCatching { r.delete("$d/$part", false) }; throw x }
                    there[n.lowercase()] = size
                    res.done++
                }
                mark(f)
                row = 0
            } catch (x: InterruptedException) { throw x } catch (x: Exception) {
                // Один плохой файл не мешает остальным, но если не идёт ничего, дело в связи.
                res.failed++
                if (++row >= 3 || x.message in listOf("netHost", "netAuth", "noSpace")) throw x
            }
        }
    }
}

/** Проверка новых фото по расписанию: раз в час, по Wi-Fi, и после перезагрузки телефона тоже. */
class BackupJob : JobService() {
    @Volatile private var stop = false
    override fun onStartJob(p: JobParameters): Boolean {
        stop = false
        Net.init(this)
        Thread { Backup.run(applicationContext, stopped = { stop }); if (!stop) jobFinished(p, false) }.start()
        return true
    }
    /** Система даёт около 10 минут; остальное продолжим в следующий раз с того же места. */
    override fun onStopJob(p: JobParameters): Boolean { stop = true; return true }
}

/** «Скопировать сейчас»: с уведомлением, чтобы первое большое копирование не прервалось при выходе из программы. */
class BackupService : Service() {
    private var lock: PowerManager.WakeLock? = null
    override fun onBind(i: Intent?) = null
    private fun note(pct: Int, s: String): Notification = Notification.Builder(this, "backup").setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle("Копирование фото").setContentText(s)
        .setProgress(100, pct.coerceAtLeast(0), pct < 0).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("backup", "Копирование фото", NotificationManager.IMPORTANCE_LOW))
        startForeground(9, note(-1, ""), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (lock != null) return START_NOT_STICKY
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "files:backup").apply { acquire(6 * 3600_000L) }
        Net.init(this)
        var t = 0L
        Thread {
            Backup.run(applicationContext, { p, s -> val now = System.currentTimeMillis(); if (now - t > 1000) { t = now; nm.notify(9, note(p, s)) } })
            stopSelf()
        }.start()
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, type: Int) { Backup.stop(); stopSelf() }
    override fun onDestroy() { Backup.stop(); lock?.let { if (it.isHeld) it.release() }; stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy() }
}
