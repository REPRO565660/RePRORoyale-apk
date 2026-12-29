package tj.repro.schetchik

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource

enum class Link { CONNECTING, LIVE, LOST }

/** Живое видео с автоматическим переподключением. */
@OptIn(UnstableApi::class)
class LiveCamera(context: Context, private val config: CameraConfig) {
    var link by mutableStateOf(Link.CONNECTING)
        private set
    var message by mutableStateOf("")
        private set
    var size by mutableStateOf("")
        private set
    var aspect by mutableStateOf(16f / 9f)
        private set
    /** Когда пропало видео. Ноль: видео есть. */
    var lostSince = 0L
        private set
    var willRetry by mutableStateOf(true)
        private set
    var drops by mutableStateOf(0)
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var attempts = 0
    private var lastPosition = -1L
    private var stillSeconds = 0

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setLoadControl(
            DefaultLoadControl.Builder().setBufferDurationsMs(1000, 3000, 300, 500).build(),
        )
        .build()

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY) {
                link = Link.LIVE
                message = ""
                attempts = 0
                lostSince = 0L
            } else if (state == Player.STATE_ENDED && running) {
                lost("Камера закончила передачу видео.")
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val details = generateSequence<Throwable>(error) { it.cause }
                .take(6).joinToString(" ") { "${it.javaClass.simpleName} ${it.message.orEmpty()}" }
            lost(explainError(details, config.password), retry = !isLoginError(details))
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                size = "${videoSize.width}×${videoSize.height}"
                aspect = (videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height).coerceIn(0.5f, 3f)
            }
        }
    }

    /** Раз в секунду проверяет, не замерла ли картинка без сообщения об ошибке. */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!running) return
            if (link != Link.LOST) {
                val position = player.currentPosition
                stillSeconds = if (position == lastPosition) stillSeconds + 1 else 0
                lastPosition = position
                // Если телефон отстал от камеры, догоняем её и не копим видео в памяти.
                val behind = player.totalBufferedDuration
                if (config.file.isNotEmpty()) Unit
                else if (behind > 20_000) { player.setPlaybackSpeed(1f); connect() }
                else if (behind > 4000 && player.playbackParameters.speed == 1f) player.setPlaybackSpeed(1.5f)
                else if (behind < 1500 && player.playbackParameters.speed != 1f) player.setPlaybackSpeed(1f)
                if (stillSeconds >= 15) lost(explainError("timeout", config.password))
            }
            handler.postDelayed(this, 1000)
        }
    }

    init {
        player.volume = 0f
        player.addListener(listener)
    }

    fun start() {
        if (running) return
        running = true
        attempts = 0
        connect()
        handler.postDelayed(watchdog, 1000)
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        link = Link.CONNECTING
        lostSince = 0L
        player.stop()
    }

    fun release() {
        stop()
        player.release()
    }

    fun retryNow() {
        if (!running) return
        handler.removeCallbacks(reconnect)
        attempts = 0
        connect()
    }

    private val reconnect = Runnable { if (running) connect() }

    private fun connect() {
        link = Link.CONNECTING
        stillSeconds = 0
        lastPosition = -1L
        if (config.file.isNotEmpty()) {
            player.repeatMode = Player.REPEAT_MODE_ONE
            player.setMediaItem(MediaItem.fromUri(config.file))
            player.playWhenReady = true
            player.prepare()
            return
        }
        val source = RtspMediaSource.Factory()
            .setForceUseRtpTcp(true) // По Wi-Fi TCP теряет меньше кадров.
            .setTimeoutMs(8000)
            .createMediaSource(MediaItem.fromUri(config.rtspUrl()))
        player.setMediaSource(source)
        player.playWhenReady = true
        player.prepare()
    }

    private fun lost(reason: String, retry: Boolean = true) {
        if (!running) return
        if (link == Link.LIVE) drops++
        if (lostSince == 0L) lostSince = SystemClock.elapsedRealtime()
        link = Link.LOST
        message = reason
        willRetry = retry
        // Неверный пароль сам не повторяем: Hikvision блокирует вход после нескольких попыток.
        if (!retry) return
        attempts++
        // 3, 6, 12, 24, 30 секунд. Паузы между попытками растут.
        val delay = minOf(3000L shl minOf(attempts - 1, 4), 30_000L)
        handler.removeCallbacks(reconnect)
        handler.postDelayed(reconnect, delay)
    }
}
