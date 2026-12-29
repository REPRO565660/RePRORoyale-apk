package tj.repro.schetchik

import android.graphics.BitmapFactory
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val clock = DateTimeFormatter.ofPattern("HH:mm")
private val date = DateTimeFormatter.ofPattern("dd.MM.yyyy")

@Composable
fun CargoScreen(core: Core, texture: () -> TextureView?) = Page("Груз") {
    val p = LocalPalette.current
    core.db.version
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Event?>(null) }
    var loaded by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loaded = runCatching {
            val list = core.context.contentResolver.openInputStream(uri)!!.use { XlsxReader.invoices(XlsxReader.rows(it)) }
            list.forEach { (t, b, s) -> core.db.addInvoice(t, b, s) }
            if (list.isEmpty()) "Накладных не нашла. Нужны столбцы: товар, коробки, мешки" else "Загружено накладных: ${list.size}. Выберите нужную"
        }.getOrDefault("Не удалось прочитать файл. Нужен Excel в формате .xlsx")
    }
    val active = core.db.invoice(core.store.options.activeInvoice)

    fun add(kind: Kind, out: Boolean) = core.record(kind, out, 1, false, texture()?.takeIf { it.isAvailable }?.getBitmap(640, 360))

    for (kind in listOf(Kind.BOX, Kind.SACK)) Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(kind.many, 18, bold = true)
                Note("Сегодня вернули: ${core.db.today(kind, false)}")
            }
            Label("${core.db.today(kind, true)}", 40, kind.color, bold = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Возврат −1", Modifier.weight(1f)) { add(kind, false) }
            Action("Вывоз +1", Modifier.weight(1f), main = true, color = kind.color) { add(kind, true) }
        }
    }

    Panel("Накладная") {
        if (active == null) Note("Не выбрана. Груз считается без сверки.")
        else {
            Label(active.title, bold = true)
            for (kind in listOf(Kind.BOX, Kind.SACK)) {
                val plan = active.plan(kind)
                val fact = core.db.shipped(active.id, kind)
                if (plan > 0 || fact != 0) Label("${kind.many}: $fact из $plan" + if (fact > plan) ", лишних ${fact - plan}" else "", color = if (fact > plan) p.red else p.text)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action("Отложить", Modifier.weight(1f)) { core.store.change { it.copy(activeInvoice = 0) } }
                Action("Закрыть", Modifier.weight(1f)) { core.db.closeInvoice(active.id, true); core.store.change { it.copy(activeInvoice = 0) } }
            }
        }
        core.db.invoices().filter { it.id != active?.id }.take(8).forEach { inv ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                    if (inv.closed) core.db.closeInvoice(inv.id, false)
                    core.store.change { it.copy(activeInvoice = inv.id) }
                }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Label(inv.title)
                    Note("Коробок ${inv.boxes}, мешков ${inv.sacks}" + if (inv.closed) ", закрыта" else "")
                }
                Label("Выбрать", 15, p.blue)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Новая", Modifier.weight(1f), main = active == null) { creating = true }
            Action("Из Excel", Modifier.weight(1f)) { pick.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream")) }
        }
        if (loaded.isNotEmpty()) Note(loaded)
    }

    var day by remember { mutableStateOf(LocalDate.now()) }
    var filter by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    val kinds = listOf(null, Kind.BOX, Kind.SACK, Kind.PERSON)
    Panel("Журнал") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Action("‹") { day = day.minusDays(1) }
            Label(day.format(date), modifier = Modifier.weight(1f), align = androidx.compose.ui.text.style.TextAlign.Center)
            Action("›") { if (day < LocalDate.now()) day = day.plusDays(1) }
        }
        Choice(listOf("Всё", "Коробки", "Мешки", "Люди"), filter) { filter = it }
        Input("Поиск: накладная, камера, время", search) { search = it }
        val s = search.trim().lowercase()
        val events = core.db.events(day, day, kinds[filter], if (s.isEmpty()) 60 else 5000)
            .filter { s.isEmpty() || s in "${it.title} ${it.camera} ${it.at.format(clock)}".lowercase() }.take(60)
        if (events.isEmpty()) Note("Записей нет")
        events.forEach { e -> EventRow(core, e) { editing = e } }
        if (events.size == 60) Note("Показаны последние 60 записей. Полный журнал есть в файле Excel.")
    }

    if (creating) InvoiceDialog(onClose = { creating = false }) { title, boxes, sacks ->
        val id = core.db.addInvoice(title, boxes, sacks)
        core.store.change { it.copy(activeInvoice = id) }
        creating = false
    }
    editing?.let { e -> EditDialog(e, onClose = { editing = null }) { qty, out -> core.db.correct(e.id, qty, out); editing = null } }
}

@Composable
private fun EventRow(core: Core, e: Event, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).heightIn(min = 52.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    val p = LocalPalette.current
    val image = remember(e.photo) {
        e.photo?.let { runCatching { BitmapFactory.decodeFile(core.photoFile(it).path, BitmapFactory.Options().apply { inSampleSize = 4 })?.asImageBitmap() }.getOrNull() }
    }
    if (image != null) Image(image, "Фото груза", Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
    else Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp)).background(e.kind.color))
    Column(Modifier.weight(1f)) {
        Label("${e.kind.title}, ${if (e.out) "наружу" else "внутрь"}")
        Note(e.at.format(clock) + (if (e.auto) ", ${e.camera.ifEmpty { "камера" }}" else ", вручную") + (if (e.title.isNotEmpty()) ", ${e.title}" else "") + if (e.edited) ", исправлено" else "")
    }
    Label("${e.qty}", 20, if (e.qty == 0) p.sub else p.text, bold = true)
}

@Composable
private fun InvoiceDialog(onClose: () -> Unit, onDone: (String, Int, Int) -> Unit) {
    var title by remember { mutableStateOf("") }
    var boxes by remember { mutableStateOf("") }
    var sacks by remember { mutableStateOf("") }
    AlertDialog(
        onClose, title = { Label("Новая накладная", 20, bold = true) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Input("Номер или товар", title) { title = it }
                Input("Коробок", boxes, KeyboardType.Number) { boxes = it.filter(Char::isDigit).take(6) }
                Input("Мешков", sacks, KeyboardType.Number) { sacks = it.filter(Char::isDigit).take(6) }
            }
        },
        confirmButton = { TextButton({ if (title.isNotBlank()) onDone(title.trim(), boxes.toIntOrNull() ?: 0, sacks.toIntOrNull() ?: 0) }) { Label("Создать", color = LocalPalette.current.blue) } },
        dismissButton = { TextButton(onClose) { Label("Отмена") } },
    )
}

@Composable
private fun EditDialog(e: Event, onClose: () -> Unit, onDone: (Int, Boolean) -> Unit) {
    var qty by remember { mutableStateOf("${e.qty}") }
    var out by remember { mutableStateOf(e.out) }
    AlertDialog(
        onClose, title = { Label("Исправить запись", 20, bold = true) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Note("Для стопки укажите, сколько в ней штук. Если камера ошиблась, поставьте 0.")
                Input("Количество", qty, KeyboardType.Number) { qty = it.filter(Char::isDigit).take(5) }
                Choice(listOf("Наружу", "Внутрь"), if (out) 0 else 1) { out = it == 0 }
            }
        },
        confirmButton = { TextButton({ qty.toIntOrNull()?.let { onDone(it, out) } }) { Label("Сохранить", color = LocalPalette.current.blue) } },
        dismissButton = { TextButton(onClose) { Label("Отмена") } },
    )
}
