package tj.repro.schetchik

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

data class Event(
    val id: Long, val time: Long, val kind: Kind, val out: Boolean, val qty: Int,
    val auto: Boolean, val photo: String?, val invoice: Long, val edited: Boolean, val camera: String, val title: String,
) {
    val at: LocalDateTime get() = LocalDateTime.ofInstant(Instant.ofEpochMilli(time), ZoneId.systemDefault())
}

data class Invoice(val id: Long, val time: Long, val title: String, val boxes: Int, val sacks: Int, val closed: Boolean) {
    fun plan(kind: Kind) = when (kind) { Kind.BOX -> boxes; Kind.SACK -> sacks; else -> 0 }
}

data class Slot(val label: String, val out: Int, val back: Int)

/** Журнал событий и накладные. */
class Db(private val context: Context, name: String? = "counter.db") : SQLiteOpenHelper(context, name, null, 2) {
    /** Меняется после каждой записи, чтобы экраны обновились. */
    var version by mutableIntStateOf(0)
        private set

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE events(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, day TEXT, hour INTEGER, kind TEXT, out INTEGER, qty INTEGER, auto INTEGER, photo TEXT, invoice INTEGER, edited INTEGER DEFAULT 0, camera TEXT DEFAULT '')")
        db.execSQL("CREATE INDEX events_day ON events(day, kind)")
        db.execSQL("CREATE TABLE invoices(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, title TEXT, boxes INTEGER, sacks INTEGER, closed INTEGER DEFAULT 0)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) db.execSQL("ALTER TABLE events ADD COLUMN camera TEXT DEFAULT ''")
    }

    @Synchronized
    fun add(kind: Kind, out: Boolean, qty: Int, auto: Boolean, photo: String?, invoice: Long, time: Long = System.currentTimeMillis(), camera: String = ""): Long {
        val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(time), ZoneId.systemDefault())
        val id = writableDatabase.insert("events", null, ContentValues().apply {
            put("time", time); put("day", at.toLocalDate().toString()); put("hour", at.hour)
            put("kind", kind.name); put("out", if (out) 1 else 0); put("qty", qty)
            put("auto", if (auto) 1 else 0); put("photo", photo); put("invoice", invoice); put("camera", camera)
        })
        version++
        return id
    }

    /** Правка количества. Ноль означает, что событие было ошибкой, но в журнале оно остаётся. */
    fun correct(id: Long, qty: Int, out: Boolean) {
        writableDatabase.update("events", ContentValues().apply {
            put("qty", qty); put("out", if (out) 1 else 0); put("edited", 1)
        }, "id=?", arrayOf("$id"))
        version++
    }

    private fun <T> query(sql: String, vararg args: String, read: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(read(c)) } }

    fun total(from: LocalDate, to: LocalDate, kind: Kind, out: Boolean): Int = query(
        "SELECT COALESCE(SUM(qty),0) FROM events WHERE day>=? AND day<=? AND kind=? AND out=?",
        "$from", "$to", kind.name, if (out) "1" else "0",
    ) { it.getInt(0) }.first()

    fun today(kind: Kind, out: Boolean) = LocalDate.now().let { total(it, it, kind, out) }

    fun events(from: LocalDate, to: LocalDate, kind: Kind?, limit: Int = 300): List<Event> = query(
        "SELECT e.id,e.time,e.kind,e.out,e.qty,e.auto,e.photo,e.invoice,e.edited,COALESCE(e.camera,''),COALESCE(i.title,'') FROM events e LEFT JOIN invoices i ON i.id=e.invoice WHERE e.day>=? AND e.day<=? AND e.kind LIKE ? ORDER BY e.time DESC, e.id DESC LIMIT $limit",
        "$from", "$to", kind?.name ?: "%",
    ) {
        Event(
            it.getLong(0), it.getLong(1), Kind.valueOf(it.getString(2)), it.getInt(3) == 1, it.getInt(4),
            it.getInt(5) == 1, it.getString(6), it.getLong(7), it.getInt(8) == 1, it.getString(9), it.getString(10),
        )
    }

    fun byHour(day: LocalDate, kind: Kind): List<Slot> {
        val sums = query("SELECT hour,out,SUM(qty) FROM events WHERE day=? AND kind=? GROUP BY hour,out", "$day", kind.name) {
            Triple(it.getInt(0), it.getInt(1) == 1, it.getInt(2))
        }
        if (sums.isEmpty()) return emptyList()
        return (sums.minOf { it.first }..sums.maxOf { it.first }).map { h ->
            Slot("%02d:00".format(h), sums.find { it.first == h && it.second }?.third ?: 0, sums.find { it.first == h && !it.second }?.third ?: 0)
        }
    }

    fun byDay(from: LocalDate, to: LocalDate, kind: Kind): List<Slot> {
        val sums = query("SELECT day,out,SUM(qty) FROM events WHERE day>=? AND day<=? AND kind=? GROUP BY day,out", "$from", "$to", kind.name) {
            Triple(it.getString(0), it.getInt(1) == 1, it.getInt(2))
        }
        return generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.map { d ->
            Slot("%02d.%02d".format(d.dayOfMonth, d.monthValue), sums.find { it.first == "$d" && it.second }?.third ?: 0, sums.find { it.first == "$d" && !it.second }?.third ?: 0)
        }.toList()
    }

    fun addInvoice(title: String, boxes: Int, sacks: Int): Long {
        val id = writableDatabase.insert("invoices", null, ContentValues().apply {
            put("time", System.currentTimeMillis()); put("title", title); put("boxes", boxes); put("sacks", sacks)
        })
        version++
        return id
    }

    fun closeInvoice(id: Long, closed: Boolean) {
        writableDatabase.update("invoices", ContentValues().apply { put("closed", if (closed) 1 else 0) }, "id=?", arrayOf("$id"))
        version++
    }

    fun invoices(): List<Invoice> = query("SELECT id,time,title,boxes,sacks,closed FROM invoices ORDER BY closed, id DESC LIMIT 100") {
        Invoice(it.getLong(0), it.getLong(1), it.getString(2), it.getInt(3), it.getInt(4), it.getInt(5) == 1)
    }

    fun invoice(id: Long) = if (id == 0L) null else invoices().find { it.id == id && !it.closed }

    /** Вывезено минус возвращено по накладной. */
    fun shipped(invoice: Long, kind: Kind): Int = query(
        "SELECT COALESCE(SUM(CASE WHEN out=1 THEN qty ELSE -qty END),0) FROM events WHERE invoice=? AND kind=?", "$invoice", kind.name,
    ) { it.getInt(0) }.first()

    /** Чистый вывоз по каждому товару из накладных: название, коробки, мешки. */
    fun byTitle(from: LocalDate, to: LocalDate): List<Triple<String, Int, Int>> = query(
        "SELECT i.title, SUM(CASE WHEN e.kind='BOX' THEN CASE WHEN e.out=1 THEN e.qty ELSE -e.qty END ELSE 0 END), SUM(CASE WHEN e.kind='SACK' THEN CASE WHEN e.out=1 THEN e.qty ELSE -e.qty END ELSE 0 END) FROM events e JOIN invoices i ON i.id=e.invoice WHERE e.day>=? AND e.day<=? GROUP BY i.title ORDER BY i.title",
        "$from", "$to",
    ) { Triple(it.getString(0), it.getInt(1), it.getInt(2)) }

    private val path get() = context.getDatabasePath("counter.db")

    @Synchronized
    fun copyTo(target: File) {
        writableDatabase.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        close() // Файл копируем закрытым, следующее обращение откроет его снова.
        path.copyTo(target, overwrite = true)
    }

    /** Сначала проверяет копию и только потом заменяет данные. */
    @Synchronized
    fun replaceWith(source: File) {
        SQLiteDatabase.openDatabase(source.path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
            require(d.version in 1..2) { "Это копия не из приложения для Android" }
            d.rawQuery("PRAGMA integrity_check", null).use { require(it.moveToFirst() && it.getString(0) == "ok") { "Файл копии повреждён" } }
            d.rawQuery("SELECT time,day,hour,kind,out,qty FROM events LIMIT 1", null).close()
            d.rawQuery("SELECT title,boxes,sacks,closed FROM invoices LIMIT 1", null).close()
        }
        close()
        for (end in listOf("-wal", "-shm", "-journal")) File(path.path + end).delete()
        source.copyTo(path, overwrite = true)
        version++
    }
}
