package tj.repro.schetchik

import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.hypot

@Composable
fun LiveScreen(core: Core, camera: LiveCamera?, engine: Engine?, onTexture: (TextureView) -> Unit, onGone: (TextureView) -> Unit, onFull: () -> Unit, openSettings: () -> Unit) = Page("Видео") {
    val p = LocalPalette.current
    if (camera == null) {
        Panel("Камера ещё не добавлена") {
            Note("Укажите IP-адрес, логин и пароль камеры. Телефон должен быть в том же Wi-Fi.")
            Action("Добавить камеру", Modifier.fillMaxWidth(), main = true, onClick = openSettings)
        }
        return@Page
    }
    val config = core.store.camera
    val cameras = core.store.cameras
    if (cameras.size > 1) Choice(cameras.map { it.name }, core.store.active) { core.store.choose(it) }
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(config.line) }
    val line = if (editing) draft else config.line

    Box(Modifier.fillMaxWidth().aspectRatio(camera.aspect).clip(RoundedCornerShape(22.dp)).background(Color.Black)) {
        Picture(camera, onTexture, onGone)
        Overlay(line, engine?.marks.orEmpty(), editing) { draft = it }
    }

    if (editing) {
        Panel("Линия на двери") {
            Note("Двигайте линию пальцем. За кружок двигается один конец. Стрелка показывает, куда выходят.")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action("Горизонтально", Modifier.weight(1f)) { draft = GateLine(0.05f, 0.5f, 0.95f, 0.5f, draft.flipped) }
                Action("Вертикально", Modifier.weight(1f)) { draft = GateLine(0.5f, 0.05f, 0.5f, 0.95f, draft.flipped) }
            }
            Action("Поменять сторону выхода", Modifier.fillMaxWidth()) { draft = draft.copy(flipped = !draft.flipped) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action("Отмена", Modifier.weight(1f)) { editing = false }
                Action("Сохранить", Modifier.weight(1f), main = true) { core.store.saveCamera(config.copy(line = draft)); editing = false }
            }
        }
    } else {
        core.db.version // Обновлять числа после каждого события.
        val came = core.db.today(Kind.PERSON, false)
        val left = core.db.today(Kind.PERSON, true)
        Panel {
            Row(Modifier.fillMaxWidth()) {
                Number("Вошли", came, p.blue, Modifier.weight(1f))
                Number("Вышли", left, p.text, Modifier.weight(1f))
                Number("Внутри", maxOf(0, came - left), p.green, Modifier.weight(1f))
            }
        }
        Panel {
            Row(Modifier.fillMaxWidth()) {
                Number("Коробок вывезли", core.db.today(Kind.BOX, true), p.text, Modifier.weight(1f))
                Number("Мешков вывезли", core.db.today(Kind.SACK, true), p.text, Modifier.weight(1f))
            }
        }
        Panel {
            val (title, color) = when (camera.link) {
                Link.CONNECTING -> "Подключаюсь…" to p.blue
                Link.LIVE -> "Видео идёт" to p.green
                Link.LOST -> (if (camera.willRetry) "Нет видео, подключусь снова сам" else "Вход не выполнен") to p.red
            }
            Label(title, 18, color, bold = true)
            if (camera.message.isNotEmpty()) Label(camera.message)
            engine?.warning?.takeIf { it.isNotEmpty() }?.let { Label(it, color = p.red) }
            Label(Kind.entries.joinToString(", ", "Вижу: ") { k -> "${k.many.lowercase()} ${engine?.marks?.count { it.kind == k } ?: 0}" })
            Note("Размер ${camera.size.ifEmpty { "неизвестен" }}, кадров в секунду: ${engine?.fps ?: 0}, обрывов: ${camera.drops}")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (camera.link == Link.LOST) Action("Подключить", Modifier.weight(1f), onClick = camera::retryNow)
                Action("Настроить линию", Modifier.weight(1f), main = true) { draft = config.line; editing = true }
            }
            Action("Видео на весь экран", Modifier.fillMaxWidth(), onClick = onFull)
        }
        Note(if (core.store.options.pip) "Если свернуть приложение, видео останется в маленьком окне и подсчёт продолжится. При выключенном экране счёт останавливается." else "Подсчёт идёт, пока приложение открыто на экране.")
        if (cameras.size > 1) Note("Считается только выбранная камера.")
    }
}

@Composable
private fun Picture(camera: LiveCamera, onTexture: (TextureView) -> Unit, onGone: (TextureView) -> Unit) = AndroidView(
    factory = { TextureView(it).also(onTexture) },
    update = { if (it.tag !== camera) { it.tag = camera; camera.player.setVideoTextureView(it) } },
    onRelease = { onGone(it) },
    modifier = Modifier.fillMaxSize(),
)

/** Только видео: на весь экран или в маленьком окне. */
@Composable
fun VideoOnly(core: Core, camera: LiveCamera, engine: Engine?, small: Boolean, onTexture: (TextureView) -> Unit, onGone: (TextureView) -> Unit, onClose: () -> Unit) =
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val wide = maxWidth / maxHeight > camera.aspect
            Box((if (wide) Modifier.fillMaxHeight() else Modifier.fillMaxWidth()).aspectRatio(camera.aspect, wide)) {
                Picture(camera, onTexture, onGone)
                if (!small) Overlay(core.store.camera.line, engine?.marks.orEmpty(), false) {}
            }
        }
        core.db.version
        val text = "Вошли ${core.db.today(Kind.PERSON, false)}, вышли ${core.db.today(Kind.PERSON, true)}" + if (camera.link == Link.LIVE) "" else ". Нет видео"
        Label(text, if (small) 12 else 18, Color.White, bold = true, modifier = Modifier.align(Alignment.BottomStart).background(Color(0xB3000000)).padding(6.dp))
        if (!small) Action("Закрыть", Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp), onClick = onClose)
    }

@Composable
private fun Number(title: String, value: Int, color: Color, modifier: Modifier) = Column(modifier) {
    Label("$value", 34, color, bold = true)
    Note(title)
}

@Composable
private fun Overlay(line: GateLine, marks: List<Mark>, editing: Boolean, onChange: (GateLine) -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(Color.White, 13.sp, FontWeight.SemiBold, background = Color(0xB3000000))
    val now by rememberUpdatedState(line)
    val change by rememberUpdatedState(onChange)
    val touch = if (!editing) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume() // Сразу забираем касание, чтобы экран не прокручивался.
            val start = now
            fun far(x: Float, y: Float) = hypot(down.position.x - x * size.width, down.position.y - y * size.height)
            val toA = far(start.ax, start.ay)
            val toB = far(start.bx, start.by)
            val near = 48.dp.toPx()
            // У кружка двигаем конец линии, в любом другом месте всю линию.
            val part = if (minOf(toA, toB) > near) 0 else if (toA < toB) 1 else 2
            drag(down.id) { p ->
                p.consume()
                val dx = (p.position.x - down.position.x) / size.width
                val dy = (p.position.y - down.position.y) / size.height
                change(start.moved(part, dx, dy))
            }
        }
    }
    Canvas(Modifier.fillMaxSize().then(touch)) {
        for (m in marks) {
            val at = Offset(m.box.left * size.width, m.box.top * size.height)
            drawRect(m.kind.color, at, Size((m.box.right - m.box.left) * size.width, (m.box.bottom - m.box.top) * size.height), style = Stroke(2.5.dp.toPx()))
        }
        val a = Offset(line.ax * size.width, line.ay * size.height)
        val b = Offset(line.bx * size.width, line.by * size.height)
        val red = Color(0xFFFF4D3D)
        drawLine(red, a, b, 4.dp.toPx())
        val length = hypot(b.x - a.x, b.y - a.y).coerceAtLeast(1f)
        val sign = if (line.flipped) -1 else 1
        val n = Offset(-(b.y - a.y) / length * sign, (b.x - a.x) / length * sign)
        val mid = (a + b) / 2f
        val tip = mid + n * 34.dp.toPx()
        val side = Offset(-n.y, n.x) * 8.dp.toPx()
        drawLine(red, mid, tip, 3.dp.toPx())
        drawLine(red, tip, tip - n * 10.dp.toPx() + side, 3.dp.toPx())
        drawLine(red, tip, tip - n * 10.dp.toPx() - side, 3.dp.toPx())
        val text = measurer.measure(" Выход ", style)
        val place = tip + n * 14.dp.toPx() - Offset(text.size.width / 2f, text.size.height / 2f)
        drawText(text, topLeft = Offset(place.x.coerceIn(0f, maxOf(0f, size.width - text.size.width)), place.y.coerceIn(0f, maxOf(0f, size.height - text.size.height))))
        if (editing) for (o in listOf(a, b)) {
            drawCircle(Color.White, 15.dp.toPx(), o)
            drawCircle(red, 11.dp.toPx(), o)
        }
    }
}
