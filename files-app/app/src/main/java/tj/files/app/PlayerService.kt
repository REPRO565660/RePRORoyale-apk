package tj.files.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.ThumbnailUtils
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Size
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Очередь песен: порядок, перемешивание, повтор. Отдельно от службы, чтобы проверять тестами. */
class Queue(val items: List<String>, start: Int) {
    var pos = start.coerceIn(0, (items.size - 1).coerceAtLeast(0)); private set
    /** off — до конца списка, all — по кругу, one — одна песня. */
    var repeat = "off"
    var shuffle = false; private set
    private var order = items.indices.toList()
    val current get() = items.getOrNull(pos)

    fun shuffle(on: Boolean) { shuffle = on; order = if (on) listOf(pos) + (items.indices - pos).shuffled() else items.indices.toList() }
    fun jump(i: Int) { if (i in items.indices) pos = i }

    /** auto — песня кончилась сама; иначе нажали кнопку. false — играть больше нечего. */
    fun next(auto: Boolean): Boolean {
        if (auto && repeat == "one") return true
        val k = order.indexOf(pos) + 1
        if (k >= order.size && auto && repeat == "off") return false
        pos = order[k % order.size]
        return true
    }
    fun prev() { pos = order[(order.indexOf(pos) - 1 + order.size) % order.size] }
}

/** Музыка в фоне: играет без открытого окна, управление — в полоске программы, в шторке и на экране блокировки. */
class PlayerService : Service() {
    companion object {
        @Volatile var state: JSONObject? = null; private set
        @Volatile var onState: ((JSONObject?) -> Unit)? = null
        @Volatile private var next: Queue? = null

        fun play(c: Context, list: List<String>, i: Int) {
            next = Queue(list, i)
            c.startForegroundService(Intent(c, PlayerService::class.java).setAction("start"))
        }
        /** Команды имеют смысл, только пока служба работает. */
        fun send(c: Context, a: String, v: String) { if (state != null) c.startService(Intent(c, PlayerService::class.java).setAction(a).putExtra("v", v)) }
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var q = Queue(emptyList(), 0)
    private var mp: MediaPlayer? = null
    private var ready = false
    private var want = false
    private var fails = 0
    /** Куда перематываем: пока проигрыватель не дошёл, он ещё сообщает старое место. */
    private var target: Int? = null
    private var title = ""
    private var artist = ""
    private var art: Bitmap? = null
    private var resumeAfterCall = false
    private lateinit var session: MediaSession
    private lateinit var audio: AudioManager
    private lateinit var focus: AudioFocusRequest
    private val noisy = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = pause() }

    override fun onBind(i: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("music", "Музыка", NotificationManager.IMPORTANCE_LOW))
        audio = getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs).setOnAudioFocusChangeListener({ f ->
            when (f) {
                AudioManager.AUDIOFOCUS_LOSS -> { resumeAfterCall = false; pause() }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { val was = want; pause(); resumeAfterCall = was }
                AudioManager.AUDIOFOCUS_GAIN -> if (resumeAfterCall) resume()
            }
        }, main).build()
        session = MediaSession(this, "files").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resume()
                override fun onPause() = pause()
                override fun onSkipToNext() = skip(1)
                override fun onSkipToPrevious() = skip(-1)
                override fun onSeekTo(p: Long) = seek(p.toInt())
                override fun onStop() = stopSelf()
            }, main)
            isActive = true
        }
        registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val v = i?.getStringExtra("v").orEmpty()
        when (i?.action) {
            "start" -> { val old = q; q = next ?: q; q.repeat = old.repeat; if (old.shuffle) q.shuffle(true); fails = 0; load() }
            "toggle" -> if (want) pause() else resume()
            "next" -> skip(1)
            "prev" -> skip(-1)
            "seek" -> seek(v.toIntOrNull() ?: 0)
            "jump" -> { q.jump(v.toIntOrNull() ?: 0); load() }
            "repeat" -> { q.repeat = v; push() }
            "stop" -> stopSelf()
            "shuffle" -> { q.shuffle(v == "1"); push() }
            else -> { if (state == null) startForeground(8, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK); stopSelf() }
        }
        return START_NOT_STICKY
    }

    private fun load() {
        val p = q.current ?: return stopSelf()
        mp?.release(); mp = null
        ready = false; want = true; target = null
        title = File(p).nameWithoutExtension; artist = ""; art = null
        if (audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_FAILED) want = false
        val m = MediaPlayer()
        mp = m
        m.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
        m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        m.setOnPreparedListener { if (it === mp) { ready = true; fails = 0; if (want) it.start(); push() } }
        m.setOnCompletionListener { if (it === mp && ready) { if (q.next(true)) load() else { want = false; it.seekTo(0); push() } } }
        m.setOnSeekCompleteListener { if (it === mp) { target = null; push() } }
        m.setOnErrorListener { x, _, _ -> if (x === mp) failed(); true }
        push()
        try { m.setDataSource(p); m.prepareAsync() } catch (e: Exception) { main.post { if (m === mp) failed() } }
        io.execute {
            val r = MediaMetadataRetriever()
            val (t, a) = runCatching { r.setDataSource(p); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) to (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)) }.getOrDefault(null to null)
            runCatching { r.release() }
            val b = runCatching { ThumbnailUtils.createAudioThumbnail(File(p), Size(320, 320), null) }.getOrNull()
            main.post { if (q.current == p) { if (!t.isNullOrBlank()) title = t; artist = a.orEmpty(); art = b; push() } }
        }
    }

    /** Песню не удалось открыть: пробуем следующую, но не ходим по кругу, если не открывается ни одна. */
    private fun failed() {
        ready = false
        if (++fails < q.items.size && q.items.size > 1) { q.next(false); load() } else { state?.put("err", true); onState?.invoke(state); stopSelf() }
    }

    private fun resume() {
        if (audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_FAILED) return
        resumeAfterCall = false; want = true
        if (ready) mp?.start()
        push()
    }
    private fun pause() { want = false; if (ready) mp?.pause(); push() }
    private fun skip(d: Int) { if (d < 0 && ready && (mp?.currentPosition ?: 0) > 4000) { seek(0); return }; if (d > 0) q.next(false) else q.prev(); load() }
    private fun seek(p: Int) { if (ready) { target = p; mp?.seekTo(p.toLong(), MediaPlayer.SEEK_CLOSEST); push() } }

    private fun push() {
        val m = mp ?: return
        val pos = target ?: if (ready) m.currentPosition else 0
        val dur = if (ready) m.duration.coerceAtLeast(0) else 0
        state = JSONObject().put("p", q.current).put("title", title).put("artist", artist).put("play", want).put("pos", pos).put("dur", dur)
            .put("i", q.pos).put("n", q.items.size).put("repeat", q.repeat).put("shuffle", q.shuffle).put("list", JSONArray(q.items.take(500)))
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, artist).putLong(MediaMetadata.METADATA_KEY_DURATION, dur.toLong()).apply { art?.let { putBitmap(MediaMetadata.METADATA_KEY_ART, it) } }.build())
        session.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
            .setState(if (want) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, pos.toLong(), 1f).build())
        // Пока музыка играет, система не закрывает службу; на паузе уведомление можно смахнуть.
        runCatching { startForeground(8, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) }
        if (!want) stopForeground(STOP_FOREGROUND_DETACH)
        onState?.invoke(state)
    }

    private fun act(a: String) = PendingIntent.getService(this, a.hashCode(), Intent(this, PlayerService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
    private fun note(): Notification {
        fun b(i: Int, t: String, a: String) = Notification.Action.Builder(Icon.createWithResource(this, i), t, act(a)).build()
        return Notification.Builder(this, "music").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title).setContentText(artist).setLargeIcon(art)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).setDeleteIntent(act("stop"))
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(want)
            .addAction(b(android.R.drawable.ic_media_previous, "Назад", "prev"))
            .addAction(if (want) b(android.R.drawable.ic_media_pause, "Пауза", "toggle") else b(android.R.drawable.ic_media_play, "Играть", "toggle"))
            .addAction(b(android.R.drawable.ic_media_next, "Дальше", "next"))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2)).build()
    }

    override fun onTaskRemoved(i: Intent?) { if (!want) stopSelf() }

    override fun onDestroy() {
        runCatching { unregisterReceiver(noisy) }
        main.removeCallbacksAndMessages(null)
        mp?.release(); mp = null
        audio.abandonAudioFocusRequest(focus)
        session.release()
        io.shutdown()
        state = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(8)
        onState?.invoke(null)
        super.onDestroy()
    }
}
