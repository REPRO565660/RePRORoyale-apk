package tj.repro.schetchik

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PinScreen(pin: String, onOpen: () -> Unit) = Page("Настройки") {
    var typed by remember { mutableStateOf("") }
    Panel("Введите PIN-код") {
        Input("PIN-код", typed, KeyboardType.NumberPassword, hidden = true) { typed = it.take(8); if (typed == pin) onOpen() }
    }
}

@Composable
fun SettingsScreen(core: Core, texture: () -> TextureView?, onSaved: () -> Unit) {
    var training by remember { mutableStateOf(false) }
    if (training) TrainScreen(texture) { training = false } else SettingsPage(core, onSaved) { training = true }
}

@Composable
private fun SettingsPage(core: Core, onSaved: () -> Unit, onTrain: () -> Unit) = Page("Настройки") {
    val p = LocalPalette.current
    val o = core.store.options
    val cam = core.store.camera
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    CameraPanel(core, onSaved)

    Panel("Оформление") { Choice(listOf("Как в системе", "Белая", "Чёрная"), o.theme) { i -> core.store.change { it.copy(theme = i) } } }

    Panel("Подсчёт") {
        Toggle("Считать людей", on = o.countPeople) { v -> core.store.change { it.copy(countPeople = v) } }
        Toggle("Считать коробки и мешки", "Если телефон греется или видео тормозит, выключите", o.countCargo) { v -> core.store.change { it.copy(countCargo = v) } }
        Label("Как смотрит камера")
        Choice(listOf("Под углом", "Строго вниз"), if (cam.overhead) 1 else 0) { i -> core.store.saveCamera(cam.copy(overhead = i == 1)) }
        Note(
            if (cam.overhead) "Приложение считает всё, что движется через линию. Груз и тележки тоже могут попасть в счёт людей."
            else "Приложение узнаёт человека по фигуре. Так точнее, люди должны быть видны в полный рост.",
        )
        var level by remember { mutableFloatStateOf(o.sensitivity) }
        Label("Чувствительность: ${(level * 100).toInt()}%")
        Slider(level, { level = it }, onValueChangeFinished = { core.store.change { it.copy(sensitivity = level) } })
        Note("Пропускает людей: прибавьте. Считает лишнее: убавьте.")
    }

    TrainingPanel(core, onTrain)

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun needNotifications(on: Boolean) { if (on && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
    Panel("Тревоги") {
        Toggle("Вывезли больше накладной", on = o.alarmExcess) { v -> core.store.change { it.copy(alarmExcess = v) }; needNotifications(v) }
        Toggle("Камера недоступна", "Дольше 30 секунд", o.alarmCamera) { v -> core.store.change { it.copy(alarmCamera = v) }; needNotifications(v) }
        Toggle("Движение в нерабочее время", on = o.alarmHours) { v -> core.store.change { it.copy(alarmHours = v) }; needNotifications(v) }
        if (o.alarmHours) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Input("Открытие, час", "${o.workFrom}", KeyboardType.Number, modifier = Modifier.weight(1f)) { s -> core.store.change { it.copy(workFrom = (s.filter(Char::isDigit).takeLast(2).toIntOrNull() ?: 0).coerceIn(0, 23)) } }
            Input("Закрытие, час", "${o.workTo}", KeyboardType.Number, modifier = Modifier.weight(1f)) { s -> core.store.change { it.copy(workTo = (s.filter(Char::isDigit).takeLast(2).toIntOrNull() ?: 0).coerceIn(0, 23)) } }
        }
        Toggle("Видео тревоги", "10 секунд до и 5 после, сохраняется в Галерею. На видео могут быть люди", o.clips) { v -> core.store.change { it.copy(clips = v) } }
        Action("Проверить уведомление", Modifier.fillMaxWidth()) { needNotifications(true); core.alarm("Проверка", "Уведомления работают", clip = true) }
    }

    Panel("WhatsApp") {
        var phone by remember { mutableStateOf(o.whatsapp) }
        var status by remember { mutableStateOf("") }
        Note("В тревоге появится кнопка «Отправить в WhatsApp». Она откроет чат с готовым текстом.")
        Input("Номер с кодом страны, например 992…", phone, KeyboardType.Phone) { v ->
            phone = v
            val clean = WhatsApp.digits(v)
            core.store.change { it.copy(whatsapp = if (clean.length in 10..15) clean else "") }
        }
        Action("Проверить", Modifier.fillMaxWidth()) {
            status = if (o.whatsapp.isEmpty()) "Введите номер полностью, вместе с кодом страны" else ""
            if (o.whatsapp.isNotEmpty()) runCatching { context.startActivity(WhatsApp.intent(o.whatsapp, "Проверка: Счётчик Pro подключён")) }
                .onFailure { status = "Не удалось открыть WhatsApp" }
        }
        if (status.isNotEmpty()) Note(status)
    }

    Panel("Работа и просмотр") {
        Toggle("Маленькое окно", "Подсчёт продолжается, когда открыто другое приложение", o.pip) { v -> core.store.change { it.copy(pip = v) } }
        Toggle("Показывать счёт другому телефону", "В той же сети Wi-Fi, только цифры", o.web) { v -> core.store.change { it.copy(web = v) }; core.serve() }
        if (o.web) SelectionContainer { Label(core.webProblem.ifEmpty { WebView.address()?.let { "Откройте в браузере:\nhttp://$it:${WebView.PORT}/?k=${o.webKey}" } ?: "Нет подключения к Wi-Fi" }, 15) }
    }

    Panel("Данные") {
        var status by remember { mutableStateOf("") }
        var chosen by remember { mutableStateOf<Uri?>(null) }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen = it }
        fun work(text: String, action: () -> Unit) { status = "Подождите…"; scope.launch { status = runCatching { withContext(Dispatchers.IO) { action() }; text }.getOrElse { if (it is IllegalArgumentException) it.message.orEmpty() else "Не получилось. Данные не изменены" } } }
        Toggle("Отчёт Excel за каждый день", "Сохраняется в Загрузки, папка SchetchikPro", o.dailyReport) { v -> core.store.change { it.copy(dailyReport = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Создать копию", Modifier.weight(1f)) {
                status = "Подождите…"
                scope.launch { runCatching { withContext(Dispatchers.IO) { Export.backup(core) } }.onSuccess { status = ""; Export.share(context, it) }.onFailure { status = "Не удалось создать копию" } }
            }
            Action("Восстановить", Modifier.weight(1f)) { pick.launch(arrayOf("application/zip", "application/octet-stream")) }
        }
        chosen?.let { uri ->
            Label("Журнал и накладные будут заменены данными из копии.", color = p.red)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action("Отмена", Modifier.weight(1f)) { chosen = null }
                Action("Заменить", Modifier.weight(1f), main = true) { chosen = null; work("Данные восстановлены") { Export.restore(core, uri) } }
            }
        }
        if (status.isNotEmpty()) Note(status)
    }

    Panel("Защита") {
        var pin by remember { mutableStateOf("") }
        var saved by remember { mutableStateOf("") }
        Input(if (o.pin.isEmpty()) "Новый PIN-код, от 4 цифр" else "Сменить PIN-код", pin, KeyboardType.NumberPassword, hidden = true) { pin = it.filter(Char::isDigit).take(8) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (o.pin.isNotEmpty()) Action("Убрать PIN", Modifier.weight(1f)) { core.store.change { it.copy(pin = "") }; saved = "PIN-код убран" }
            Action("Сохранить PIN", Modifier.weight(1f)) {
                saved = if (pin.length < 4) "Нужно не меньше 4 цифр" else { core.store.change { it.copy(pin = pin) }; pin = ""; "PIN-код сохранён" }
            }
        }
        if (saved.isNotEmpty()) Note(saved)
    }

    Panel("Чтобы Android не закрывал приложение") {
        Note("На Xiaomi и Redmi: Настройки, Приложения, Счётчик Pro. Включите «Автозапуск», в «Контроль активности» выберите «Нет ограничений». Телефон держите на зарядке.")
        Action("Открыть настройки приложения", Modifier.fillMaxWidth()) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        }
    }

    Panel("О программе") {
        Label("Счётчик Pro 1.3", bold = true)
        Label("Автор: REPRO5656", color = p.blue)
        Note("Считает людей, коробки и мешки. Лица не распознаёт, людей не фотографирует.")
        Note("Использует MediaPipe, EfficientDet-Lite0 и AndroidX, лицензия Apache 2.0.")
    }
}

@Composable
private fun CameraPanel(core: Core, onSaved: () -> Unit) = Panel("Камеры") {
    val p = LocalPalette.current
    val store = core.store
    val context = LocalContext.current
    var adding by remember { mutableStateOf(store.cameras.isEmpty()) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            store.addCamera(CameraConfig(name = "Проверка", file = "$uri"))
            onSaved()
        }
    }
    if (store.cameras.isNotEmpty() && !adding) {
        if (store.cameras.size > 1) Choice(store.cameras.map { it.name }, store.active) { store.choose(it) }
        if (store.cameras.size < 4) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Добавить камеру", Modifier.weight(1f)) { adding = true }
            Action("Проверить на записи", Modifier.weight(1f)) { pick.launch(arrayOf("video/*")) }
        }
    }
    key(adding, store.active, store.cameras.size) {
        val start = if (adding) CameraConfig(name = "Камера ${store.cameras.size + 1}") else store.camera
        var name by remember { mutableStateOf(start.name) }
        var host by remember { mutableStateOf(start.host) }
        var port by remember { mutableStateOf("${start.port}") }
        var user by remember { mutableStateOf(start.user) }
        var password by remember { mutableStateOf(start.password) }
        var channel by remember { mutableStateOf("${start.channel}") }
        var light by remember { mutableStateOf(start.lightStream) }
        var path by remember { mutableStateOf(start.customPath) }
        var error by remember { mutableStateOf<String?>(null) }
        Input("Название", name) { name = it.take(16) }
        if (start.file.isEmpty()) {
            Input("IP-адрес, например 192.168.1.64", host, KeyboardType.Uri) { host = it }
            Input("Логин", user, KeyboardType.Ascii) { user = it }
            Input("Пароль", password, KeyboardType.Password, hidden = true) { password = it }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Input("Порт", port, KeyboardType.Number, modifier = Modifier.weight(1f)) { port = it }
                Input("Канал", channel, KeyboardType.Number, modifier = Modifier.weight(1f)) { channel = it }
            }
            Toggle("Облегчённое видео", "Меньше нагрузка на Wi-Fi и телефон", light) { light = it }
            Input("Свой путь, если не Hikvision", path, KeyboardType.Uri) { path = it }
        } else Note("Запись повторяется по кругу, счёт с неё попадает в журнал. После проверки удалите её.")
        error?.let { Label(it, color = p.red) }
        Action("Сохранить и открыть видео", Modifier.fillMaxWidth(), main = true) {
            val next = start.copy(
                name = name.trim().ifEmpty { "Камера" }, host = host.trim(), port = port.trim().toIntOrNull() ?: 0, user = user.trim(), password = password,
                channel = channel.trim().toIntOrNull() ?: 0, lightStream = light, customPath = path.trim(),
            )
            error = next.problem()
            if (error == null) { if (adding) store.addCamera(next) else store.saveCamera(next); adding = false; onSaved() }
        }
        if (adding && store.cameras.isNotEmpty()) Action("Отмена", Modifier.fillMaxWidth()) { adding = false }
        if (!adding) {
            var sure by remember { mutableStateOf(false) }
            Action(if (sure) "Точно удалить «${start.name}»?" else "Удалить камеру", Modifier.fillMaxWidth(), color = p.red) { if (sure) { store.removeCamera(); adding = store.cameras.isEmpty() } else sure = true }
        }
    }
}

@Composable
private fun TrainingPanel(core: Core, onTrain: () -> Unit) = Panel("Автоматический счёт груза") {
    val o = core.store.options
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    val count = remember(refresh, o.collect) { TrainingSet(framesDir(context)).photos().size }

    Note("Коробки и мешки приложение узнаёт само. Если ошибается на вашем грузе, снимите его здесь: по этим фото модель можно доучить.")
    Action("Обучить на моих коробках", Modifier.fillMaxWidth(), main = true, onClick = onTrain)
    Toggle("Собирать фото самому", "Сохраняет кадр, когда у двери есть движение. На кадрах могут быть люди", o.collect) { v -> core.store.change { it.copy(collect = v) } }
    Label("Фото для обучения: $count")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Action("Обновить", Modifier.weight(1f)) { refresh++ }
        Action("Отправить", Modifier.weight(1f)) {
            if (count == 0) status = "Кадров пока нет"
            else scope.launch {
                status = "Собираю архив…"
                runCatching { withContext(Dispatchers.IO) { Export.frames(context) } }.onSuccess { status = ""; Export.share(context, it) }.onFailure { status = "Не удалось собрать архив" }
            }
        }
    }
    var sure by remember { mutableStateOf(false) }
    if (count > 0) Action(if (sure) "Точно удалить все кадры?" else "Удалить кадры", Modifier.fillMaxWidth(), color = LocalPalette.current.red) {
        if (sure) { framesDir(context).listFiles()?.forEach { it.delete() }; refresh++ }
        sure = !sure
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            status = runCatching {
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "модель"
                require(name.endsWith(".tflite")) { "Нужен файл .tflite" }
                // Сначала выключаем старую модель, потом меняем файл.
                core.store.change { it.copy(modelName = "") }
                withContext(Dispatchers.IO) {
                    val fresh = java.io.File(context.filesDir, "cargo.new")
                    context.contentResolver.openInputStream(uri)!!.use { i -> fresh.outputStream().use { i.copyTo(it) } }
                    check(fresh.renameTo(modelFile(context)))
                }
                core.store.change { it.copy(modelName = name) }
                "Модель загружена. Если она не подойдёт, на экране «Видео» появится сообщение"
            }.getOrElse { if (it is IllegalArgumentException) it.message.orEmpty() else "Не удалось загрузить модель" }
        }
    }
    Label(if (o.modelName.isEmpty()) (if (CargoModel.exists(context)) "Работает встроенная модель" else "Модель не загружена") else "Модель: ${o.modelName}")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (o.modelName.isNotEmpty()) Action("Отключить", Modifier.weight(1f)) { core.store.change { it.copy(modelName = "") } }
        Action("Загрузить модель", Modifier.weight(1f)) { pick.launch(arrayOf("*/*")) }
    }
    if (status.isNotEmpty()) Note(status)
}
