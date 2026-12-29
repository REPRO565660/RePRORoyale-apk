package tj.repro.schetchik

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Общие папки телефона: файлы видны в «Проводнике» и «Галерее». */
object Shared {
    fun save(context: Context, name: String, type: String, video: Boolean, write: (Uri) -> Unit) {
        val root = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val folder = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_DOWNLOADS
        val r = context.contentResolver
        val uri = r.insert(root, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/SchetchikPro"); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: error("Нет доступа к памяти")
        try {
            write(uri)
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) { r.delete(uri, null, null); throw e }
    }
}

/** Последние секунды видео. При тревоге из них собирается ролик MP4. */
class Clips(private val context: Context) {
    private val frames = ArrayDeque<Pair<Long, ByteArray>>()

    fun add(time: Long, jpeg: ByteArray) = synchronized(frames) {
        frames.addLast(time to jpeg)
        while (frames.isNotEmpty() && time - frames.first().first > 16_000) frames.removeFirst()
    }

    fun clear() = synchronized(frames) { frames.clear() }

    /** Ждёт 5 секунд и сохраняет ролик: 10 секунд до тревоги и 5 после. */
    fun save(name: String) = Thread {
        Thread.sleep(5000)
        val copy = synchronized(frames) { frames.toList() }
        if (copy.size < 3) return@Thread
        runCatching {
            Shared.save(context, "$name.mp4", "video/mp4", video = true) { uri ->
                context.contentResolver.openFileDescriptor(uri, "rw")!!.use { encode(copy, it.fileDescriptor) }
            }
        }.onFailure { Log.e("Schetchik", "Видео тревоги", it) }
    }.start()

    private fun encode(list: List<Pair<Long, ByteArray>>, out: java.io.FileDescriptor) {
        val first = BitmapFactory.decodeByteArray(list[0].second, 0, list[0].second.size)
        val w = first.width / 16 * 16
        val h = first.height / 16 * 16
        val format = MediaFormat.createVideoFormat("video/avc", w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 1_500_000); setInteger(MediaFormat.KEY_FRAME_RATE, 5); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType("video/avc")
        val muxer = MediaMuxer(out, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var written = 0
        val info = MediaCodec.BufferInfo()
        fun drain(end: Boolean) {
            var idle = 0
            while (true) {
                val i = codec.dequeueOutputBuffer(info, 10_000)
                if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end || ++idle > 200) return }
                else if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = muxer.addTrack(codec.outputFormat); muxer.start() }
                else if (i >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && track >= 0) {
                        info.presentationTimeUs = (list[minOf(written, list.size - 1)].first - list[0].first) * 1000 + if (written >= list.size) written else 0
                        muxer.writeSampleData(track, codec.getOutputBuffer(i)!!, info)
                        written++
                    }
                    codec.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            for ((_, jpeg) in list) {
                val b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: continue
                val c = surface.lockHardwareCanvas()
                c.drawBitmap(b, null, Rect(0, 0, w, h), null)
                surface.unlockCanvasAndPost(c)
                drain(false)
            }
            codec.signalEndOfInputStream()
            drain(true)
            check(written > 0) { "Кодировщик не дал кадров" }
            muxer.stop()
            surface.release()
        } finally { runCatching { codec.stop() }; codec.release(); muxer.release() }
    }
}

/** Страница со счётом для другого телефона в той же сети. Показывает только цифры. */
class WebView(private val key: String, private val body: () -> String) {
    private val pool = Executors.newFixedThreadPool(3)
    private val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(PORT)) }

    init {
        Thread { while (!server.isClosed) runCatching { server.accept() }.getOrNull()?.let { s -> runCatching { pool.execute { runCatching { answer(s) }; runCatching { s.close() } } } } }
            .apply { isDaemon = true }.start()
    }

    private fun answer(s: Socket) {
        s.soTimeout = 5000
        val input = s.getInputStream()
        // Запрос читаем до конца, иначе браузер увидит обрыв связи.
        val all = StringBuilder()
        while (all.length < 16_000 && !all.endsWith("\r\n\r\n")) { val c = input.read(); if (c < 0) break; all.append(c.toChar()) }
        val line = all.lineSequence().first()
        val given = Regex("[?&]k=([^&\\s]*)").find(line)?.groupValues?.get(1)?.let { URLDecoder.decode(it, "UTF-8") }.orEmpty()
        val ok = line.startsWith("GET ") && MessageDigest.isEqual(given.toByteArray(), key.toByteArray())
        val data = (if (ok) body() else "Нет доступа").toByteArray()
        s.getOutputStream().apply {
            write("HTTP/1.1 ${if (ok) "200 OK" else "403 Forbidden"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${data.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n".toByteArray())
            write(data); flush()
        }
    }

    fun close() { runCatching { server.close() }; pool.shutdownNow() }

    companion object {
        const val PORT = 8765
        fun address(): String? = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback && (it.name.startsWith("wlan") || it.name.startsWith("ap") || it.name.startsWith("eth")) }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address }?.hostAddress
    }
}
