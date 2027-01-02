package tj.files.app

import android.app.Activity
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Открытие файлов другими программами и раздел «По умолчанию». */
object Opener {
    class Kind(val id: String, val alias: String, val mime: String, val ext: String)

    val KINDS = listOf(
        Kind("image", "OpenImages", "image/jpeg", "jpg"),
        Kind("video", "OpenVideo", "video/mp4", "mp4"),
        Kind("audio", "OpenAudio", "audio/mpeg", "mp3"),
        Kind("doc", "OpenDocs", "application/pdf", "pdf"),
        Kind("archive", "OpenArchives", "application/zip", "zip"),
    )

    private fun comp(c: Context, k: Kind) = ComponentName(c.packageName, "tj.files.app." + k.alias)
    private fun kind(id: String) = KINDS.first { it.id == id }

    private fun view(f: File, mime: String, edit: Boolean = true) = Intent(Intent.ACTION_VIEW).setDataAndType(FilesProvider.uri(f), mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or if (edit) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)

    private fun chooser(a: Activity, i: Intent, title: String): Intent =
        Intent.createChooser(i, title).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, KINDS.map { comp(a, it) }.toTypedArray())

    fun open(a: Activity, p: String, choose: Boolean, edit: Boolean = true) {
        val f = File(p)
        if (f.name.endsWith(".apk", true) && !a.packageManager.canRequestPackageInstalls()) {
            a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName)))
            return
        }
        val i = view(f, Fs.mime(f.name), edit)
        val cur = a.packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        when {
            cur == null -> a.startActivity(chooser(a, view(f, "*/*", edit), f.name))
            // Если по умолчанию стоим мы сами, открыли бы файл по кругу, поэтому показываем выбор.
            choose || cur == a.packageName -> a.startActivity(chooser(a, i, f.name))
            else -> a.startActivity(i)
        }
    }

    fun share(a: Activity, ps: List<String>) {
        val u = ArrayList(ps.map { FilesProvider.uri(File(it)) })
        val i = if (u.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, u[0]).setType(Fs.mime(ps[0]))
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, u).setType("*/*")
        i.clipData = ClipData.newRawUri("", u[0]).apply { u.drop(1).forEach { addItem(ClipData.Item(it)) } }
        a.startActivity(Intent.createChooser(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }

    private fun sample(c: Context, k: Kind): File = File(c.cacheDir, "default_sample").apply { mkdirs() }.let { File(it, "sample." + k.ext) }.also { if (!it.exists()) it.writeBytes(ByteArray(0)) }
    fun isSample(u: Uri) = u.authority == FilesProvider.AUTH && "/default_sample/" in (u.path ?: "")

    fun defaults(c: Context): JSONArray {
        val pm = c.packageManager
        val out = JSONArray()
        for (k in KINDS) {
            val r = pm.resolveActivity(view(sample(c, k), k.mime), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
            // «android» и похожие пакеты — это окно выбора, то есть программа по умолчанию не назначена.
            val chosen = r != null && r.packageName != "android" && !r.name.contains("Resolver") && !r.name.contains("Chooser")
            out.put(JSONObject().put("k", k.id)
                .put("on", pm.getComponentEnabledSetting(comp(c, k)) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
                .put("us", chosen && r!!.packageName == c.packageName)
                .put("pkg", if (chosen) r!!.packageName else JSONObject.NULL)
                .put("label", if (chosen) r!!.applicationInfo.loadLabel(pm).toString() else JSONObject.NULL))
        }
        return out
    }

    fun enable(c: Context, id: String, on: Boolean) = c.packageManager.setComponentEnabledSetting(comp(c, kind(id)),
        if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)

    /** Показать системное окно «Открыть с помощью», где можно нажать «Всегда». */
    fun ask(a: Activity, id: String) = kind(id).let { a.startActivity(view(sample(a, it), it.mime)) }

    fun appDetails(a: Activity, pkg: String) = a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
}
