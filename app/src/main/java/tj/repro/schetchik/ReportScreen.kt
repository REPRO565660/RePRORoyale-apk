package tj.repro.schetchik

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@Composable
fun ReportScreen(core: Core) = Page("Отчёты") {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    core.db.version
    var period by remember { mutableIntStateOf(0) }
    var kindIndex by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf("") }
    val to = LocalDate.now()
    val from = to.minusDays(listOf(0L, 6L, 29L)[period])
    val kind = Kind.entries[kindIndex]
    val people = kind == Kind.PERSON

    Choice(listOf("Сегодня", "7 дней", "30 дней"), period) { period = it }
    Choice(Kind.entries.map { it.many }, kindIndex) { kindIndex = it }

    // У людей главное число — вошедшие, у груза — вывезенное.
    val main = core.db.total(from, to, kind, out = !people)
    val other = core.db.total(from, to, kind, out = people)
    val slots = if (period == 0) core.db.byHour(to, kind) else core.db.byDay(from, to, kind)
    fun value(s: Slot) = if (people) s.back else s.out
    val peak = slots.maxByOrNull(::value)?.takeIf { value(it) > 0 }

    Panel {
        Label("$main", 44, kind.color, bold = true)
        Label((if (people) "вошли, вышли " else "вывезли, вернули ") + other)
        val n = listOf(1L, 7L, 30L)[period]
        Note((if (period == 0) "Вчера за весь день: " else "Прошлые $n дней: ") + core.db.total(from.minusDays(n), to.minusDays(n), kind, out = !people))
        if (peak != null) Note((if (period == 0) "Больше всего в " else "Больше всего ") + "${peak.label}: ${value(peak)}")
        if (peak == null) Note("За этот период записей нет")
        else slots.forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Label(s.label, 14, p.sub, modifier = Modifier.width(48.dp))
                Box(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth(value(s).toFloat() / value(peak)).height(18.dp).clip(RoundedCornerShape(6.dp)).background(kind.color))
                }
                Label("${value(s)}", 15, bold = true)
            }
        }
    }

    val goods = core.db.byTitle(from, to)
    if (goods.isNotEmpty()) Panel("По товарам") {
        goods.forEach { (t, b, s) -> Label(t, bold = true); Note("Коробок $b, мешков $s") }
    }

    if (people) Panel("Сколько людей купили") {
        var checks by remember { mutableStateOf(core.store.checks("$to").takeIf { it > 0 }?.toString().orEmpty()) }
        Input("Чеков сегодня", checks, KeyboardType.Number) {
            checks = it.filter(Char::isDigit).take(6)
            core.store.setChecks("$to", checks.toIntOrNull() ?: 0)
        }
        val came = core.db.today(Kind.PERSON, false)
        val n = checks.toIntOrNull() ?: 0
        if (came > 0 && n > 0) Label("Купили ${n * 100 / came}% вошедших")
        else Note("Введите число чеков, и приложение сравнит его с вошедшими.")
    }

    fun export(make: () -> File) {
        problem = ""
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { make() } }
                .onSuccess { Export.share(context, it) }.onFailure { problem = "Не удалось создать файл" }
        }
    }
    Panel("Сохранить отчёт") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Excel", Modifier.weight(1f), main = true) { export { Export.excel(core, from, to) } }
            Action("PDF", Modifier.weight(1f)) { export { Export.pdf(core, from, to) } }
        }
        val phone = core.store.options.whatsapp
        Action("Итог дня в WhatsApp", Modifier.fillMaxWidth()) {
            fun n(k: Kind, out: Boolean) = core.db.today(k, out)
            val text = "Итог за ${"%02d.%02d.%d".format(to.dayOfMonth, to.monthValue, to.year)}\n" +
                "Вошли: ${n(Kind.PERSON, false)}, вышли: ${n(Kind.PERSON, true)}\n" +
                "Коробки: вывезли ${n(Kind.BOX, true)}, вернули ${n(Kind.BOX, false)}\n" +
                "Мешки: вывезли ${n(Kind.SACK, true)}, вернули ${n(Kind.SACK, false)}"
            problem = if (phone.isEmpty()) "Сначала введите номер WhatsApp в настройках" else ""
            if (phone.isNotEmpty()) runCatching { context.startActivity(WhatsApp.intent(phone, text)) }.onFailure { problem = "Не удалось открыть WhatsApp" }
        }
        if (problem.isNotEmpty()) Label(problem, color = p.red)
    }
}
