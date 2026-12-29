package tj.repro.schetchik

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

data class Event(
    val id: Long, val time: Long, val kind: Kind, val out: Boolean, val qty: Int,
    val auto: Boolean, val photo: String?, val invoice: Long, val edited: Boolean,
) {
    val at: LocalDateTime get() = LocalDateTime.ofInstant(Instant.ofEpochMilli(time), ZoneId.systemDefault())
}

data class Invoice(val id: Long, val time: Long, val title: String, val boxes: Int, val sacks: Int, val closed: Boolean) {
    fun plan(kind: Kind) = when (kind) { Kind.BOX -> boxes; Kind.SACK -> sacks; else -> 0 }
}

data class Slot(val label: String, val out: Int, val back: Int)

/** Журнал событий и накладные. */
class Db(context: Context, name: String? = "counter.db") : SQLiteOpenHelper(context, name, null, 1) {
    /** Меняется после каждой записи, чтобы экраны обновились. */
    var version by mutableIntStateOf(0)
        private set

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE events(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, day TEXT, hour INTEGER, kind TEXT, out INTEGER, qty INTEGER, auto INTEGER, photo TEXT, invoice INTEGER, edited INTEGER DEFAULT 0)")
        db.execSQL("CREATE INDEX events_day ON events(day, kind)")
        db.execSQL("CREATE TABLE invoices(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, title TEXT, boxes INTEGER, sacks INTEGER, closed INTEGER DEFAULT 0)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    @Synchronized
    fun add(kind: Kind, out: Boolean, qty: Int, auto: Boolean, photo: String?, invoice: Long, time: Long = System.currentTimeMillis()): Long {
        val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(time), ZoneId.systemDefault())
        val id = writableDatabase.insert("events", null, ContentValues().apply {
            put("time", time); put("day", at.toLocalDate().toString()); put("hour", at.hour)
            put("kind", kind.name); put("out", if (out) 1 else 0); put("qty", qty)
            put("auto", if (auto) 1 else 0); put("photo", photo); put("invoice", invoice)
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
        "SELECT id,time,kind,out,qty,auto,photo,invoice,edited FROM events WHERE day>=? AND day<=? AND kind LIKE ? ORDER BY time DESC, id DESC LIMIT $limit",
        "$from", "$to", kind?.name ?: "%",
    ) {
        Event(
            it.getLong(0), it.getLong(1), Kind.valueOf(it.getString(2)), it.getInt(3) == 1, it.getInt(4),
            it.getInt(5) == 1, it.getString(6), it.getLong(7), it.getInt(8) == 1,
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
}
