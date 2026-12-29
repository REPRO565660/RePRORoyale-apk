package tj.repro.schetchik

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.os.SystemClock
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val core = Core.get(this)
        setContent {
            val dark = when (core.store.options.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            SideEffect {
                val bars = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT) else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            AppTheme(dark) { App(core) }
        }
    }
}

/** Только те настройки, от которых зависит подсчёт. */
private fun Options.forEngine() = Options(countPeople = countPeople, overhead = overhead, sensitivity = sensitivity, line = line, collect = collect, modelName = modelName)

@Composable
private fun App(core: Core) {
    val p = LocalPalette.current
    val store = core.store
    var tab by remember { mutableIntStateOf(if (store.camera.problem() == null) 0 else 3) }
    var unlocked by remember { mutableStateOf(false) }
    val config = store.camera
    val context = LocalContext.current
    val camera = remember(config) { if (config.problem() == null) LiveCamera(context.applicationContext, config) else null }
    val engineOptions = store.options.forEngine()
    val engine = remember(camera, engineOptions) { camera?.let { Engine(core, it, engineOptions) } }
    var texture by remember { mutableStateOf<TextureView?>(null) }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(camera, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) camera?.start()
            if (event == Lifecycle.Event.ON_STOP) { camera?.stop(); unlocked = false }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); camera?.release() }
    }
    LaunchedEffect(engine) { engine?.run { texture } }
    LaunchedEffect(camera) {
        var told = false
        while (camera != null) {
            val lost = camera.lostSince
            if (lost == 0L) told = false
            else if (!told && store.options.alarmCamera && SystemClock.elapsedRealtime() - lost > 30_000) {
                told = true
                core.alarm("Камера недоступна", "Подсчёт остановлен. Проверьте питание камеры и Wi-Fi")
            }
            delay(1000)
        }
    }

    Scaffold(
        containerColor = p.screen,
        bottomBar = {
            NavigationBar(containerColor = p.card) {
                val colors = NavigationBarItemDefaults.colors(selectedIconColor = p.blue, selectedTextColor = p.blue, indicatorColor = p.card, unselectedIconColor = p.sub, unselectedTextColor = p.sub)
                listOf("Видео" to Icons.Filled.PlayArrow, "Груз" to Icons.Filled.ShoppingCart, "Отчёты" to Icons.AutoMirrored.Filled.List, "Настройки" to Icons.Filled.Settings)
                    .forEachIndexed { i, (name, icon) ->
                        NavigationBarItem(tab == i, { tab = i }, { Icon(icon, null) }, label = { Label(name, 13, if (tab == i) p.blue else p.sub) }, colors = colors)
                    }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            // Видео всегда остаётся под другими экранами, поэтому подсчёт не прерывается.
            LiveScreen(core, camera, engine, onTexture = { texture = it }, openSettings = { tab = 3 })
            if (tab != 0) Box(Modifier.fillMaxSize().background(p.screen).pointerInput(Unit) {}) {
                when (tab) {
                    1 -> CargoScreen(core, texture = { texture })
                    2 -> ReportScreen(core)
                    else -> if (store.options.pin.isEmpty() || unlocked) SettingsScreen(core, texture = { texture }, onSaved = { tab = 0 })
                    else PinScreen(store.options.pin) { unlocked = true }
                }
            }
        }
    }
}
