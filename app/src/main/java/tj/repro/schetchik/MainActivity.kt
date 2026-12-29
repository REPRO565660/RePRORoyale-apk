package tj.repro.schetchik

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.ui.PlayerView

private val Ink = Color(0xFF16242B)
private val Panel = Color(0xFF24363F)
private val Carton = Color(0xFFE0A458)
private val Paper = Color(0xFFF4F3EE)
private val Mint = Color(0xFF7FE0C3)
private val Alarm = Color(0xFFFF8A7A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Carton, onPrimary = Ink,
                    background = Ink, onBackground = Paper,
                    surface = Ink, onSurface = Paper,
                    surfaceContainer = Panel, onSurfaceVariant = Color(0xFFCFD9D8),
                    secondaryContainer = Color(0xFF33474F), onSecondaryContainer = Paper,
                ),
            ) { App() }
        }
    }
}

@Composable
private fun App() {
    val context = LocalContext.current
    val store = remember { CameraStore(context.applicationContext) }
    var config by remember { mutableStateOf(store.load()) }
    var tab by remember { mutableIntStateOf(if (config.problem() == null) 0 else 1) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Filled.PlayArrow, null) }, label = { Text("Видео") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Filled.Settings, null) }, label = { Text("Камера") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Filled.Info, null) }, label = { Text("О программе") })
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> LiveScreen(config) { tab = 1 }
                1 -> SettingsScreen(config) { store.save(it); config = it; tab = 0 }
                else -> AboutScreen()
            }
        }
    }
}

@Composable
private fun LiveScreen(config: CameraConfig, openSettings: () -> Unit) {
    if (config.problem() != null) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text("Камера ещё не добавлена", style = MaterialTheme.typography.headlineSmall)
            Button(onClick = openSettings) { Text("Добавить камеру") }
        }
        return
    }
    val context = LocalContext.current
    val camera = remember(config) { LiveCamera(context.applicationContext, config) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(camera, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) camera.start()
            if (event == Lifecycle.Event.ON_STOP) camera.stop()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            camera.release()
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        AndroidView(
            factory = { PlayerView(it).apply { useController = false } },
            update = { it.player = camera.player },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black),
        )
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val (title, color) = when (camera.link) {
                Link.CONNECTING -> "Подключаюсь…" to Carton
                Link.LIVE -> "Видео идёт" to Mint
                Link.LOST -> (if (camera.willRetry) "Нет видео, подключусь снова сам" else "Вход не выполнен") to Alarm
            }
            Text(title, color = color, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (camera.message.isNotEmpty()) Text(camera.message)
            if (camera.size.isNotEmpty()) Text("Размер видео: ${camera.size}")
            Text("Обрывов связи: ${camera.drops}")
            Text(config.safeUrl(), style = MaterialTheme.typography.bodySmall)
            if (camera.link == Link.LOST) {
                Button(onClick = camera::retryNow) { Text("Подключиться сейчас") }
            }
        }
    }
}

@Composable
private fun SettingsScreen(start: CameraConfig, onSave: (CameraConfig) -> Unit) {
    var host by remember { mutableStateOf(start.host) }
    var port by remember { mutableStateOf(start.port.toString()) }
    var user by remember { mutableStateOf(start.user) }
    var password by remember { mutableStateOf(start.password) }
    var showPassword by remember { mutableStateOf(false) }
    var channel by remember { mutableStateOf(start.channel.toString()) }
    var light by remember { mutableStateOf(start.lightStream) }
    var path by remember { mutableStateOf(start.customPath) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Подключение камеры", style = MaterialTheme.typography.headlineSmall)
        Field("IP-адрес, например 192.168.1.64", host, KeyboardType.Uri) { host = it }
        Field("Логин", user, KeyboardType.Ascii) { user = it }
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Пароль") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { showPassword = !showPassword }) {
                    Text(if (showPassword) "Скрыть" else "Показать")
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f)) { Field("Порт", port, KeyboardType.Number) { port = it } }
            Box(Modifier.weight(1f)) { Field("Канал", channel, KeyboardType.Number) { channel = it } }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Облегчённое видео")
                Text("Меньше нагрузка на Wi-Fi и телефон", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = light, onCheckedChange = { light = it })
        }
        Field("Свой путь, если камера не Hikvision", path, KeyboardType.Uri) { path = it }
        error?.let { Text(it, color = Alarm) }
        Button(
            onClick = {
                val next = CameraConfig(
                    host.trim(), port.trim().toIntOrNull() ?: 0, user.trim(), password,
                    channel.trim().toIntOrNull() ?: 0, light, path.trim(),
                )
                error = next.problem()
                if (error == null) onSave(next)
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Сохранить и открыть видео") }
        Text("Пароль хранится на телефоне в зашифрованном виде.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Field(label: String, value: String, type: KeyboardType, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun AboutScreen() {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Счётчик Pro", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Автор: REPRO5656", color = Carton, style = MaterialTheme.typography.titleMedium)
        Text("Версия 0.1, этап 1: подключение к камере и живое видео.")
        Text("Дальше: подсчёт людей, затем коробок и мешков.")
    }
}
