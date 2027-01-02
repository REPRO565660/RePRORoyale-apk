package tj.repro.schetchik

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

data class Options(
    val theme: Int = 0, // 0 как в системе, 1 белая, 2 чёрная
    val countPeople: Boolean = true,
    val countCargo: Boolean = true,
    val sensitivity: Float = 0.5f,
    val alarmExcess: Boolean = true,
    val alarmHours: Boolean = false,
    val alarmCamera: Boolean = true,
    val workFrom: Int = 8,
    val workTo: Int = 20,
    val whatsapp: String = "",
    val pin: String = "",
    val collect: Boolean = false,
    val clips: Boolean = false,
    val web: Boolean = false,
    val webKey: String = "",
    val dailyReport: Boolean = true,
    val lastReport: String = "",
    val pip: Boolean = true,
    val activeInvoice: Long = 0,
    val modelName: String = "",
)

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("camera", Context.MODE_PRIVATE)

    var cameras by mutableStateOf(loadCameras())
        private set
    var active by mutableIntStateOf(prefs.getInt("active", 0).coerceIn(0, maxOf(0, cameras.size - 1)))
        private set
    val camera: CameraConfig get() = cameras.getOrElse(active) { CameraConfig() }
    var options by mutableStateOf(loadOptions())
        private set

    private fun loadCameras(): List<CameraConfig> {
        val text = prefs.getString("cameras", null)
        if (text != null) return runCatching {
            val a = JSONArray(text)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                CameraConfig(
                    o.getString("host"), o.getInt("port"), o.getString("user"), Secret.decrypt(o.getString("password")), o.getInt("channel"),
                    o.getBoolean("light"), o.getString("path"), o.getString("name"), o.getString("file"),
                    GateLine(o.getDouble("ax").toFloat(), o.getDouble("ay").toFloat(), o.getDouble("bx").toFloat(), o.getDouble("by").toFloat(), o.getBoolean("flipped")),
                    o.getBoolean("overhead"),
                )
            }
        }.getOrDefault(emptyList())
        // Настройки прежних версий, где камера была одна.
        val host = prefs.getString("host", "").orEmpty()
        if (host.isEmpty()) return emptyList()
        val d = GateLine()
        return listOf(CameraConfig(
            host, prefs.getInt("port", 554), prefs.getString("user", "admin").orEmpty(), Secret.decrypt(prefs.getString("password", "").orEmpty()),
            prefs.getInt("channel", 1), prefs.getBoolean("light", true), prefs.getString("path", "").orEmpty(),
            line = GateLine(prefs.getFloat("ax", d.ax), prefs.getFloat("ay", d.ay), prefs.getFloat("bx", d.bx), prefs.getFloat("by", d.by), prefs.getBoolean("flipped", false)),
            overhead = prefs.getBoolean("overhead", false),
        ))
    }

    private fun put(list: List<CameraConfig>, index: Int) {
        val a = JSONArray()
        for (c in list) a.put(JSONObject().apply {
            put("host", c.host); put("port", c.port); put("user", c.user); put("password", Secret.encrypt(c.password)); put("channel", c.channel)
            put("light", c.lightStream); put("path", c.customPath); put("name", c.name); put("file", c.file)
            put("ax", c.line.ax.toDouble()); put("ay", c.line.ay.toDouble()); put("bx", c.line.bx.toDouble()); put("by", c.line.by.toDouble())
            put("flipped", c.line.flipped); put("overhead", c.overhead)
        })
        val i = index.coerceIn(0, maxOf(0, list.size - 1))
        prefs.edit().putString("cameras", a.toString()).putInt("active", i).remove("password").apply()
        cameras = list
        active = i
    }

    fun saveCamera(c: CameraConfig) = if (cameras.isEmpty()) put(listOf(c), 0) else put(cameras.toMutableList().also { it[active] = c }, active)
    fun addCamera(c: CameraConfig) = put(cameras + c, cameras.size)
    fun removeCamera() = put(cameras.filterIndexed { i, _ -> i != active }, 0)
    fun choose(i: Int) = put(cameras, i)

    private fun loadOptions(): Options {
        val d = Options()
        return Options(
            theme = prefs.getInt("theme", d.theme),
            countPeople = prefs.getBoolean("people", d.countPeople),
            countCargo = prefs.getBoolean("cargo", d.countCargo),
            sensitivity = prefs.getFloat("sensitivity", d.sensitivity),
            alarmExcess = prefs.getBoolean("alarmExcess", d.alarmExcess),
            alarmHours = prefs.getBoolean("alarmHours", d.alarmHours),
            alarmCamera = prefs.getBoolean("alarmCamera", d.alarmCamera),
            workFrom = prefs.getInt("workFrom", d.workFrom),
            workTo = prefs.getInt("workTo", d.workTo),
            whatsapp = prefs.getString("whatsapp", "").orEmpty(),
            pin = Secret.decrypt(prefs.getString("pin", "").orEmpty()),
            collect = prefs.getBoolean("collect", false),
            clips = prefs.getBoolean("clips", false),
            web = prefs.getBoolean("web", false),
            webKey = prefs.getString("webKey", "").orEmpty().ifEmpty { (1..12).map { KEYS[SecureRandom().nextInt(KEYS.length)] }.joinToString("") },
            dailyReport = prefs.getBoolean("dailyReport", true),
            lastReport = prefs.getString("lastReport", "").orEmpty(),
            pip = prefs.getBoolean("pip", true),
            activeInvoice = prefs.getLong("invoice", 0),
            modelName = prefs.getString("model", "").orEmpty(),
        )
    }

    fun change(edit: (Options) -> Options) {
        val old = options
        val o = edit(old)
        options = o
        val e = prefs.edit()
            .putInt("theme", o.theme).putBoolean("people", o.countPeople).putBoolean("cargo", o.countCargo)
            .putFloat("sensitivity", o.sensitivity)
            .putBoolean("alarmExcess", o.alarmExcess).putBoolean("alarmHours", o.alarmHours)
            .putBoolean("alarmCamera", o.alarmCamera).putInt("workFrom", o.workFrom).putInt("workTo", o.workTo)
            .putString("whatsapp", o.whatsapp).remove("telegram").remove("tgChat").remove("tgToken")
            .putBoolean("clips", o.clips).putBoolean("web", o.web).putString("webKey", o.webKey).putBoolean("pip", o.pip)
            .putBoolean("dailyReport", o.dailyReport).putString("lastReport", o.lastReport)
            .putBoolean("collect", o.collect).putLong("invoice", o.activeInvoice).putString("model", o.modelName)
        if (o.pin != old.pin) e.putString("pin", Secret.encrypt(o.pin))
        e.apply()
    }

    fun checks(day: String) = prefs.getInt("checks|$day", 0)
    fun setChecks(day: String, n: Int) = prefs.edit().putInt("checks|$day", n).apply()
}

private const val KEYS = "abcdefghjkmnpqrstuvwxyz23456789"
