package tj.files.app

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.io.File

/** Встроенный проигрыватель видео; умеет уменьшаться в окно поверх других программ. Музыку играет PlayerService. */
class PlayerActivity : Activity() {
    private lateinit var video: VideoView
    private lateinit var title: TextView
    private lateinit var bar: LinearLayout
    private lateinit var mc: MediaController
    private lateinit var file: File
    private var pos = 0
    private var playing = true
    private var ratio = Rational(16, 9)
    private var small = false
    private var ready = false
    private var hidden = false
    private val canPip by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }
    private val keys = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (video.isPlaying) video.pause() else video.start(); params() } }

    @Suppress("UnspecifiedRegisterReceiverFlag")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        file = File(intent.getStringExtra("p") ?: return finish())
        pos = b?.getInt("pos") ?: 0
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val dp = resources.displayMetrics.density
        fun px(n: Int) = (n * dp).toInt()
        val box = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        video = VideoView(this)
        box.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        title = TextView(this).apply { setTextColor(Color.WHITE); textSize = 16f; maxLines = 2 }
        bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(20), px(40), px(8), px(8)); setBackgroundColor(0x66000000); addView(title, LinearLayout.LayoutParams(0, -2, 1f)) }
        if (canPip) bar.addView(ImageButton(this).apply { setImageResource(R.drawable.ic_pip); setBackgroundColor(Color.TRANSPARENT); contentDescription = "В маленькое окно"; setOnClickListener { shrink() } }, LinearLayout.LayoutParams(px(56), px(56)))
        box.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(box)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        // Название и кнопка окна видны вместе с кнопками проигрывателя.
        mc = object : MediaController(this) {
            override fun show(ms: Int) { if (small || !ready) return; super.show(ms); bar.visibility = View.VISIBLE }
            override fun hide() { super.hide(); bar.visibility = View.GONE }
        }.apply { setAnchorView(video) }
        video.setMediaController(mc)
        video.setOnPreparedListener { m ->
            ready = true
            if (m.videoWidth > 0 && m.videoHeight > 0) ratio = shape(m.videoWidth, m.videoHeight)
            if (pos > 0) video.seekTo(pos)
            if (playing) video.start()
            params()
            mc.show(3000)
        }
        video.setOnCompletionListener { finish() }
        video.setOnErrorListener { _, _, _ ->
            Toast.makeText(this, "Формат не поддерживается, выберите другую программу", Toast.LENGTH_LONG).show()
            Opener.open(this, file.path, true)
            finish()
            true
        }
        val f = IntentFilter(KEY)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(keys, f, RECEIVER_NOT_EXPORTED) else registerReceiver(keys, f)
        load()
    }

    private fun load() { ready = false; title.text = file.name; video.setVideoPath(file.path) }

    /** Новое видео, пока старое ещё в маленьком окне: играем в этом же окне программы. */
    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        file = File(i.getStringExtra("p") ?: return)
        pos = 0; playing = true
        load()
    }

    private fun params(): PictureInPictureParams {
        val on = video.isPlaying
        val act = RemoteAction(Icon.createWithResource(this, if (on) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play), if (on) "Пауза" else "Играть", "Играть или пауза",
            PendingIntent.getBroadcast(this, 1, Intent(KEY).setPackage(packageName), PendingIntent.FLAG_IMMUTABLE))
        val p = PictureInPictureParams.Builder().setAspectRatio(ratio).setActions(listOf(act)).apply { if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(on) }.build()
        if (canPip) runCatching { setPictureInPictureParams(p) }
        return p
    }

    private fun shrink() {
        val ok = runCatching { enterPictureInPictureMode(params()) }.getOrDefault(false)
        if (!ok) Toast.makeText(this, "Разрешите «Картинка в картинке» в настройках приложения", Toast.LENGTH_LONG).show()
    }

    /** Кнопка «Домой»: на Android 12 и новее окно появляется само, на 11 просим сами. */
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (canPip && Build.VERSION.SDK_INT < 31 && video.isPlaying) runCatching { enterPictureInPictureMode(params()) } }

    override fun onPictureInPictureModeChanged(on: Boolean, c: Configuration) {
        super.onPictureInPictureModeChanged(on, c)
        small = on
        if (on) mc.hide() else if (hidden) finish() else mc.show(3000) // hidden: окно закрыли крестиком
    }

    override fun onPause() { super.onPause(); if (::video.isInitialized) { pos = video.currentPosition; playing = video.isPlaying } }
    override fun onStart() { super.onStart(); hidden = false }

    override fun onStop() {
        super.onStop()
        hidden = true
        if (!::video.isInitialized) return
        if (video.currentPosition > 0) pos = video.currentPosition
        // Маленькое окно ставят на паузу и его кнопкой, поэтому берём последнее состояние.
        if (small) playing = video.isPlaying
        video.pause()
        if (small && !isInPictureInPictureMode) finish()
    }

    override fun onDestroy() { runCatching { unregisterReceiver(keys) }; if (::video.isInitialized) video.stopPlayback(); super.onDestroy() }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("pos", pos) }

    companion object {
        private const val KEY = "tj.files.app.PLAY_PAUSE"
        /** Android принимает только пропорции от 1:2,39 до 2,39:1, иначе падает. */
        internal fun shape(w: Int, h: Int): Rational = when { w > h * 2.35 -> Rational(235, 100); h > w * 2.35 -> Rational(100, 235); else -> Rational(w, h) }
    }
}
