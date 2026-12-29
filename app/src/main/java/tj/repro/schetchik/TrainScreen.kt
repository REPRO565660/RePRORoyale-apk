package tj.repro.schetchik

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Фото для обучения и рамки на них. Рамки лежат рядом с фото в текстовом файле. */
class TrainingSet(private val dir: File) {
    fun photos(): List<File> = dir.listFiles { f -> f.extension == "jpg" }?.sortedBy { it.name }.orEmpty()
    private fun notes(photo: File) = File(dir, photo.nameWithoutExtension + ".txt")
    fun done(photo: File) = notes(photo).exists()
    fun save(photo: File, marks: List<Pair<Kind, Box>>) = notes(photo).writeText(marks.joinToString("\n") { (k, b) ->
        String.format(Locale.US, "%s %.4f %.4f %.4f %.4f", k.name, b.left, b.top, b.right, b.bottom)
    })
    fun delete(photo: File) { notes(photo).delete(); photo.delete() }
}

@Composable
fun TrainScreen(texture: () -> TextureView?, onClose: () -> Unit) = Page("Обучение") {
    BackHandler(onBack = onClose)
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val set = remember { TrainingSet(framesDir(context)) }
    var refresh by remember { mutableIntStateOf(0) }
    val photos = remember(refresh) { set.photos() }
    val ready = remember(refresh) { photos.count(set::done) }
    val photo = remember(refresh) { photos.firstOrNull { !set.done(it) } }
    var kind by remember { mutableStateOf(Kind.BOX) }
    var marks by remember(photo) { mutableStateOf<List<Pair<Kind, Box>>>(emptyList()) }
    var drawing by remember(photo) { mutableStateOf<Box?>(null) }
    var status by remember { mutableStateOf("") }

    Panel("Готово фото: $ready") {
        Note("Для первого обучения нужно около 200 фото: коробки и мешки разные, днём и вечером, в руках и на тележке.")
        Action("Снять фото с камеры", Modifier.fillMaxWidth(), main = photo == null) {
            val shot = texture()?.takeIf { it.isAvailable }?.let { v -> v.getBitmap(640, (640f * v.height / v.width).toInt().coerceAtLeast(120)) }
            if (shot == null) status = "Нет видео с камеры"
            else {
                File(framesDir(context), "${System.currentTimeMillis()}.jpg").outputStream().use { shot.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                status = ""
                refresh++
            }
        }
        if (status.isNotEmpty()) Label(status, color = p.red)
    }

    val bitmap = remember(photo) { photo?.let { BitmapFactory.decodeFile(it.path) } }
    if (photo != null && bitmap != null) Panel("Обведите груз пальцем") {
        Choice(listOf("Коробка", "Мешок"), if (kind == Kind.BOX) 0 else 1) { kind = if (it == 0) Kind.BOX else Kind.SACK }
        val chosen by rememberUpdatedState(kind)
        Box(Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height).clip(RoundedCornerShape(14.dp))) {
            Image(bitmap.asImageBitmap(), "Фото для разметки", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Canvas(
                Modifier.fillMaxSize().pointerInput(photo) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val x0 = down.position.x / size.width
                        val y0 = down.position.y / size.height
                        drag(down.id) { c ->
                            c.consume()
                            val x = (c.position.x / size.width).coerceIn(0f, 1f)
                            val y = (c.position.y / size.height).coerceIn(0f, 1f)
                            drawing = Box(minOf(x0, x), minOf(y0, y), maxOf(x0, x), maxOf(y0, y))
                        }
                        drawing?.let { if (it.right - it.left > 0.02f && it.bottom - it.top > 0.02f) marks = marks + (chosen to it) }
                        drawing = null
                    }
                },
            ) {
                for ((k, b) in marks + listOfNotNull(drawing?.let { kind to it })) drawRect(
                    k.color, Offset(b.left * size.width, b.top * size.height),
                    Size((b.right - b.left) * size.width, (b.bottom - b.top) * size.height), style = Stroke(3.dp.toPx()),
                )
            }
        }
        Note("Рамка должна плотно охватывать груз. Обведите каждую коробку отдельно. Осталось фото: ${photos.size - ready}")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Стереть рамку", Modifier.weight(1f)) { marks = marks.dropLast(1) }
            Action("Удалить фото", Modifier.weight(1f)) { set.delete(photo); refresh++ }
        }
        Action(if (marks.isEmpty()) "Здесь нет груза, дальше" else "Готово, дальше", Modifier.fillMaxWidth(), main = true) { set.save(photo, marks); refresh++ }
    }

    Panel("Отправить на обучение") {
        Note("Архив отправьте в чат, где делали приложение. На фото могут быть люди, не выкладывайте его в открытый доступ.")
        Action("Отправить архив", Modifier.fillMaxWidth(), main = photo == null && ready > 0) {
            if (ready == 0) status = "Сначала разметьте фото"
            else scope.launch {
                runCatching { withContext(Dispatchers.IO) { Export.frames(context) } }
                    .onSuccess { Export.share(context, it) }.onFailure { status = "Не удалось собрать архив" }
            }
        }
        Action("Назад в настройки", Modifier.fillMaxWidth(), onClick = onClose)
    }
}
