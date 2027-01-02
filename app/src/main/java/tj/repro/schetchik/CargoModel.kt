package tj.repro.schetchik

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.exp

/** Встроенная модель коробок и мешков. Работает на телефоне, кадры никуда не отправляются. */
class CargoModel(context: Context) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val labels: List<String>
    private val input: FloatBuffer = ByteBuffer.allocateDirect(3 * SIDE * SIDE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val pixels = IntArray(SIDE * SIDE)

    init {
        labels = context.assets.open(LABELS).bufferedReader().readLines().map { it.trim() }
        // Файл модели читаем с диска: так не нужна лишняя память под копию.
        val file = File(context.noBackupFilesDir, "cargo-${BuildConfig.VERSION_CODE}.onnx")
        if (!file.exists()) {
            context.noBackupFilesDir.listFiles { f -> f.name.startsWith("cargo-") }?.forEach { it.delete() }
            val part = File(file.path + ".part")
            context.assets.open(MODEL).use { i -> part.outputStream().use { i.copyTo(it) } }
            check(part.renameTo(file))
        }
        session = OrtSession.SessionOptions().use { o ->
            o.setIntraOpNumThreads(4)
            env.createSession(file.path, o)
        }
    }

    fun find(frame: Bitmap, score: Float): List<Pair<Kind, Box>> {
        val small = Bitmap.createScaledBitmap(frame, SIDE, SIDE, true)
        small.getPixels(pixels, 0, SIDE, 0, 0, SIDE, SIDE)
        val n = SIDE * SIDE
        for (i in 0 until n) {
            val p = pixels[i]
            input.put(i, ((p shr 16 and 255) / 255f - 0.485f) / 0.229f)
            input.put(n + i, ((p shr 8 and 255) / 255f - 0.456f) / 0.224f)
            input.put(2 * n + i, ((p and 255) / 255f - 0.406f) / 0.225f)
        }
        input.rewind()
        OnnxTensor.createTensor(env, input, longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())).use { t ->
            session.run(mapOf(session.inputNames.first() to t)).use { r ->
                @Suppress("UNCHECKED_CAST") val boxes = (r.get("dets").get().value as Array<Array<FloatArray>>)[0]
                @Suppress("UNCHECKED_CAST") val logits = (r.get("labels").get().value as Array<Array<FloatArray>>)[0]
                return cargoBoxes(boxes, logits, labels, score)
            }
        }
    }

    override fun close() = session.close()

    companion object {
        const val SIDE = 384
        private const val MODEL = "cargo.onnx"
        private const val LABELS = "cargo.txt"
        fun exists(context: Context) = runCatching { context.assets.open(LABELS).close(); true }.getOrDefault(false)
    }
}

/** Переводит ответ модели в рамки и убирает повторы одного и того же предмета. */
fun cargoBoxes(boxes: Array<FloatArray>, logits: Array<FloatArray>, labels: List<String>, score: Float): List<Pair<Kind, Box>> {
    val all = mutableListOf<Pair<Kind, Box>>()
    for (q in boxes.indices) {
        val row = logits[q]
        var best = -1
        for (c in row.indices) if (c < labels.size && kindOfLabel(labels[c]) != null && (best < 0 || row[c] > row[best])) best = c
        if (best < 0) continue
        val s = 1f / (1f + exp(-row[best]))
        if (s < score) continue
        val (cx, cy, w, h) = boxes[q]
        val b = Box((cx - w / 2).coerceIn(0f, 1f), (cy - h / 2).coerceIn(0f, 1f), (cx + w / 2).coerceIn(0f, 1f), (cy + h / 2).coerceIn(0f, 1f), s)
        if (b.area > 0.0004f) all += kindOfLabel(labels[best])!! to b
    }
    val kept = mutableListOf<Pair<Kind, Box>>()
    for (x in all.sortedByDescending { it.second.score }) if (kept.none { it.second.iou(x.second) > 0.6f }) kept += x
    return kept.take(30)
}
