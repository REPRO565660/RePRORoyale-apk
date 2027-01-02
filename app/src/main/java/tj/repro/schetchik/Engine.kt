package tj.repro.schetchik

import android.content.Context
import android.graphics.Bitmap
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.util.concurrent.Executors

class Mark(val kind: Kind, val id: Int, val box: Box)

fun modelFile(context: Context) = File(context.filesDir, "cargo.tflite")
fun framesDir(context: Context) = File(context.filesDir, "frames").apply { mkdirs() }

/** Берёт кадры с экрана видео, находит людей и груз, считает переходы через линию. */
class Engine(private val core: Core, private val camera: LiveCamera, private val options: Options, private val overhead: Boolean, private val line: GateLine) {
    var marks by mutableStateOf<List<Mark>>(emptyList())
        private set
    var fps by mutableIntStateOf(0)
        private set
    var warning by mutableStateOf("")
        private set

    private val context = core.context
    private var people: ObjectDetector? = null
    private var cargo: ObjectDetector? = null
    private var builtIn: CargoModel? = null
    private var cargoScore = 0.5f
    private var motion: MotionDetector? = null
    private val collector = MotionDetector(W, H, 0.005f)
    private val trackers = Kind.entries.associateWith { Tracker() }
    private var lastFrameSaved = 0L
    private var lastClipFrame = 0L

    private fun detector(base: BaseOptions, score: Float, only: List<String>?): ObjectDetector {
        val o = ObjectDetector.ObjectDetectorOptions.builder()
            .setBaseOptions(base).setRunningMode(RunningMode.IMAGE).setMaxResults(20).setScoreThreshold(score)
        if (only != null) o.setCategoryAllowlist(only)
        return ObjectDetector.createFromOptions(context, o.build())
    }

    private fun open() {
        val score = 0.55f - 0.45f * options.sensitivity
        if (options.countPeople) {
            if (overhead) motion = MotionDetector(W, H, 0.035f - 0.03f * options.sensitivity)
            else runCatching {
                people = detector(BaseOptions.builder().setModelAssetPath("efficientdet_lite0.tflite").build(), score, listOf("person"))
            }.onFailure { warning = "Не удалось запустить распознавание людей"; Log.e("Schetchik", "Модель людей", it) }
        }
        cargoScore = 0.7f - 0.4f * options.sensitivity
        val file = modelFile(context)
        if (options.modelName.isNotEmpty() && file.exists()) runCatching {
            val data = FileInputStream(file).channel.use { it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()) }
            cargo = detector(BaseOptions.builder().setModelAssetBuffer(data).build(), score, null)
        }.onFailure { warning = "Модель груза не подошла. Нужен TFLite с метаданными" }
        else if (options.countCargo && CargoModel.exists(context)) runCatching { builtIn = CargoModel(context) }
            .onFailure { warning = "Не удалось запустить распознавание коробок"; Log.e("Schetchik", "Модель груза", it) }
    }

    private fun close() {
        people?.close(); cargo?.close(); builtIn?.close()
        people = null; cargo = null; builtIn = null; motion = null
    }

    private fun gray(frame: Bitmap): IntArray {
        // Два уменьшения подряд убирают шум камеры.
        val half = Bitmap.createScaledBitmap(frame, W * 2, H * 2, true)
        val small = Bitmap.createScaledBitmap(half, W, H, true)
        val px = IntArray(W * H)
        small.getPixels(px, 0, W, 0, 0, W, H)
        for (i in px.indices) {
            val p = px[i]
            px[i] = ((p shr 16 and 255) * 77 + (p shr 8 and 255) * 150 + (p and 255) * 29) shr 8
        }
        return px
    }

    private fun find(frame: Bitmap): List<Pair<Kind, Box>> {
        val result = mutableListOf<Pair<Kind, Box>>()
        val time = SystemClock.elapsedRealtime()
        if (options.clips && time - lastClipFrame > 190) {
            lastClipFrame = time
            core.clips.add(time, ByteArrayOutputStream().also { frame.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray())
        }
        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        fun ask(d: ObjectDetector, kindOf: (String) -> Kind?) {
            for (x in d.detect(BitmapImageBuilder(frame).build()).detections()) {
                val c = x.categories().firstOrNull() ?: continue
                val kind = kindOf(c.categoryName()) ?: continue
                val r = x.boundingBox()
                result += kind to Box(r.left / w, r.top / h, r.right / w, r.bottom / h, c.score())
            }
        }
        people?.let { d -> ask(d) { Kind.PERSON } }
        cargo?.let { d -> ask(d, ::kindOfLabel) }
        builtIn?.let { result += it.find(frame, cargoScore) }
        val pixels = if (motion != null || options.collect) gray(frame) else null
        motion?.process(pixels!!)?.forEach { result += Kind.PERSON to it }
        if (options.collect) {
            val now = SystemClock.elapsedRealtime()
            if (collector.process(pixels!!).isNotEmpty() && now - lastFrameSaved > 1500) {
                lastFrameSaved = now
                val dir = framesDir(context)
                if (TrainingSet(dir).photos().size < 1500) {
                    File(dir, "${System.currentTimeMillis()}.jpg").outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                }
            }
        }
        return result
    }

    suspend fun run(texture: () -> TextureView?) {
        val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val power = context.getSystemService(PowerManager::class.java)
        var frame: Bitmap? = null
        try {
            core.clips.clear()
            withContext(worker) { open() }
            var speed = 0f
            var frames = 0
            var busy = 0L
            while (true) {
                val started = SystemClock.elapsedRealtime()
                val view = texture()
                if (camera.link != Link.LIVE || view == null || !view.isAvailable) {
                    trackers.values.forEach { it.reset() }
                    marks = emptyList()
                    fps = 0
                    delay(300)
                    continue
                }
                val height = (640 / camera.aspect).toInt().coerceIn(120, 1200)
                val bitmap = frame?.takeIf { it.height == height }
                    ?: Bitmap.createBitmap(640, height, Bitmap.Config.ARGB_8888).also { frame = it }
                view.getBitmap(bitmap)
                val found = withContext(worker) { runCatching { find(bitmap) }.onFailure { Log.e("Schetchik", "Ошибка распознавания", it) }.getOrDefault(emptyList()) }
                val seen = mutableListOf<Mark>()
                for ((kind, tracker) in trackers) {
                    val boxes = found.filter { it.first == kind }.map { it.second }
                    val crossings = tracker.update(boxes, started, line, camera.aspect)
                    tracker.visible.forEach { seen += Mark(kind, it.first, it.second) }
                    crossings.forEach { core.record(kind, it.out, 1, true, bitmap) }
                }
                marks = seen
                val hot = power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
                if (hot) warning = "Телефон перегрелся, считаю медленнее"
                else if (warning.startsWith("Телефон")) warning = ""
                val spent = SystemClock.elapsedRealtime() - started
                busy += spent
                if (++frames % 20 == 0) { Log.i("Schetchik", "Среднее время кадра: ${busy / 20} мс, найдено ${found.size}"); busy = 0 }
                delay(maxOf(10L, (if (hot) 400L else 100L) - spent))
                speed = speed * 0.9f + 100f / (SystemClock.elapsedRealtime() - started).coerceAtLeast(1)
                fps = Math.round(speed)
            }
        } finally {
            withContext(NonCancellable + worker) { close() }
            worker.close()
        }
    }
}

/** Размер кадра для поиска движения. */
private const val W = 96
private const val H = 54
