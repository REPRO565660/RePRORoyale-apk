package tj.files.app

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/** Отдаёт файлы другим программам: доступ только по временному разрешению на конкретный адрес. */
class FilesProvider : ContentProvider() {
    companion object {
        const val AUTH = BuildConfig.APPLICATION_ID + ".provider"
        fun uri(f: File): Uri = Uri.Builder().scheme("content").authority(AUTH).path("f" + f.absolutePath).build()
        fun file(u: Uri) = File(u.path!!.removePrefix("/f"))
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = Fs.mime(file(uri).name)
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode))
    override fun query(uri: Uri, projection: Array<String>?, s: String?, a: Array<String>?, o: String?) = file(uri).let { f ->
        val cols = projection ?: arrayOf("_display_name", "_size")
        MatrixCursor(cols, 1).apply { addRow(cols.map { when (it) { "_display_name" -> f.name; "_size" -> f.length(); else -> null } }) }
    }
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
}
