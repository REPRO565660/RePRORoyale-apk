package tj.repro.schetchik

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class Options(
    val theme: Int = 0, // 0 как в системе, 1 белая, 2 чёрная
    val countPeople: Boolean = true,
    val overhead: Boolean = false,
    val sensitivity: Float = 0.5f,
    val line: GateLine = GateLine(),
    val alarmExcess: Boolean = true,
    val alarmHours: Boolean = false,
    val alarmCamera: Boolean = true,
    val workFrom: Int = 8,
    val workTo: Int = 20,
    val telegram: Boolean = false,
    val telegramToken: String = "",
    val telegramChat: String = "",
    val pin: String = "",
    val collect: Boolean = false,
    val activeInvoice: Long = 0,
    val modelName: String = "",
)

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("camera", Context.MODE_PRIVATE)

    var camera by mutableStateOf(loadCamera())
        private set
    var options by mutableStateOf(loadOptions())
        private set

    private fun loadCamera() = CameraConfig(
        host = prefs.getString("host", "").orEmpty(),
        port = prefs.getInt("port", 554),
        user = prefs.getString("user", "admin").orEmpty(),
        password = Secret.decrypt(prefs.getString("password", "").orEmpty()),
        channel = prefs.getInt("channel", 1),
        lightStream = prefs.getBoolean("light", true),
        customPath = prefs.getString("path", "").orEmpty(),
    )

    fun saveCamera(c: CameraConfig) {
        prefs.edit()
            .putString("host", c.host.trim()).putInt("port", c.port).putString("user", c.user.trim())
            .putString("password", Secret.encrypt(c.password)).putInt("channel", c.channel)
            .putBoolean("light", c.lightStream).putString("path", c.customPath.trim())
            .apply()
        camera = c
    }

    private fun loadOptions(): Options {
        val d = Options()
        return Options(
            theme = prefs.getInt("theme", d.theme),
            countPeople = prefs.getBoolean("people", d.countPeople),
            overhead = prefs.getBoolean("overhead", d.overhead),
            sensitivity = prefs.getFloat("sensitivity", d.sensitivity),
            line = GateLine(
                prefs.getFloat("ax", d.line.ax), prefs.getFloat("ay", d.line.ay),
                prefs.getFloat("bx", d.line.bx), prefs.getFloat("by", d.line.by),
                prefs.getBoolean("flipped", false),
            ),
            alarmExcess = prefs.getBoolean("alarmExcess", d.alarmExcess),
            alarmHours = prefs.getBoolean("alarmHours", d.alarmHours),
            alarmCamera = prefs.getBoolean("alarmCamera", d.alarmCamera),
            workFrom = prefs.getInt("workFrom", d.workFrom),
            workTo = prefs.getInt("workTo", d.workTo),
            telegram = prefs.getBoolean("telegram", d.telegram),
            telegramToken = Secret.decrypt(prefs.getString("tgToken", "").orEmpty()),
            telegramChat = prefs.getString("tgChat", "").orEmpty(),
            pin = Secret.decrypt(prefs.getString("pin", "").orEmpty()),
            collect = prefs.getBoolean("collect", false),
            activeInvoice = prefs.getLong("invoice", 0),
            modelName = prefs.getString("model", "").orEmpty(),
        )
    }

    fun change(edit: (Options) -> Options) {
        val old = options
        val o = edit(old)
        options = o
        val e = prefs.edit()
            .putInt("theme", o.theme).putBoolean("people", o.countPeople).putBoolean("overhead", o.overhead)
            .putFloat("sensitivity", o.sensitivity)
            .putFloat("ax", o.line.ax).putFloat("ay", o.line.ay).putFloat("bx", o.line.bx).putFloat("by", o.line.by)
            .putBoolean("flipped", o.line.flipped)
            .putBoolean("alarmExcess", o.alarmExcess).putBoolean("alarmHours", o.alarmHours)
            .putBoolean("alarmCamera", o.alarmCamera).putInt("workFrom", o.workFrom).putInt("workTo", o.workTo)
            .putBoolean("telegram", o.telegram).putString("tgChat", o.telegramChat)
            .putBoolean("collect", o.collect).putLong("invoice", o.activeInvoice).putString("model", o.modelName)
        if (o.telegramToken != old.telegramToken) e.putString("tgToken", Secret.encrypt(o.telegramToken))
        if (o.pin != old.pin) e.putString("pin", Secret.encrypt(o.pin))
        e.apply()
    }

    fun checks(day: String) = prefs.getInt("checks|$day", 0)
    fun setChecks(day: String, n: Int) = prefs.edit().putInt("checks|$day", n).apply()
}
