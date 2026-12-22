package tj.files.app

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.media.ThumbnailUtils
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.MediaController
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.io.File
import kotlin.concurrent.thread

/** Встроенный проигрыватель видео и музыки. */
class PlayerActivity : Activity() {
    private lateinit var video: VideoView
    private var pos = 0
    private var playing = true

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val f = File(intent.getStringExtra("p") ?: return finish())
        val audio = Fs.mime(f.name).startsWith("audio")
        pos = b?.getInt("pos") ?: 0
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val dp = resources.displayMetrics.density
        val box = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        video = VideoView(this)
        box.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        val title = TextView(this).apply { text = f.name; setTextColor(Color.WHITE); textSize = 16f; setPadding((20 * dp).toInt(), (48 * dp).toInt(), (20 * dp).toInt(), 0) }
        box.addView(title, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        if (audio) {
            val art = ImageView(this)
            val s = (240 * dp).toInt()
            box.addView(art, FrameLayout.LayoutParams(s, s, Gravity.CENTER))
            thread { runCatching { ThumbnailUtils.createAudioThumbnail(f, Size(600, 600), null) }.getOrNull()?.let { runOnUiThread { art.setImageDrawable(BitmapDrawable(resources, it)) } } }
        }
        setContentView(box)
        if (!audio) window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val mc = MediaController(this).apply { setAnchorView(video) }
        video.setMediaController(mc)
        video.setOnPreparedListener { if (pos > 0) video.seekTo(pos); if (playing) video.start(); mc.show(if (audio) 0 else 3000); if (!audio) title.animate().alpha(0f).setStartDelay(3000) }
        video.setOnCompletionListener { finish() }
        video.setOnErrorListener { _, _, _ ->
            Toast.makeText(this, "Формат не поддерживается, выберите другую программу", Toast.LENGTH_LONG).show()
            Opener.open(this, f.path, true)
            finish()
            true
        }
        video.setVideoPath(f.path)
    }

    override fun onPause() {
        super.onPause()
        if (::video.isInitialized) { pos = video.currentPosition; playing = video.isPlaying; video.pause() }
    }

    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("pos", pos) }
}
