package tj.files.app

import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Чтение и запись текста в редакторе: кодировка, метка BOM и концы строк остаются прежними. */
object Texts {
    private fun strict(b: ByteArray, from: Int, cs: Charset): String? = runCatching {
        cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b, from, b.size - from)).toString()
    }.getOrNull()

    private fun starts(b: ByteArray, vararg x: Int) = b.size >= x.size && x.indices.all { b[it] == x[it].toByte() }
    private fun bom(b: ByteArray): Pair<String, Int> = when {
        starts(b, 0xEF, 0xBB, 0xBF) -> "UTF-8" to 3
        starts(b, 0xFF, 0xFE) -> "UTF-16LE" to 2
        starts(b, 0xFE, 0xFF) -> "UTF-16BE" to 2
        else -> "" to 0
    }

    fun read(f: File): JSONObject {
        check(f.length() <= 2000000) { "big" }
        val b = f.readBytes()
        val (mark, skip) = bom(b)
        check(mark.startsWith("UTF-16") || b.none { it == 0.toByte() }) { "binary" }
        // Как в читалке: 1251 или DOS 866 различаем по тому, где лежат строчные русские буквы.
        val dos = b.take(20000).let { l -> l.count { (it.toInt() and 255) in 0x80..0xAF } > l.count { (it.toInt() and 255) >= 0xF0 } }
        val cs = mark.ifEmpty { if (strict(b, 0, Charsets.UTF_8) != null) "UTF-8" else if (dos) "IBM866" else "windows-1251" }
        // Если текст не превращается обратно в те же байты, править его нельзя: файл испортится.
        val t = strict(b, skip, Charset.forName(cs))
        check(t != null && t.toByteArray(Charset.forName(cs)).contentEquals(b.copyOfRange(skip, b.size))) { "binary" }
        val crlf = Regex("\r\n").findAll(t).count() * 2 > t.count { it == '\n' }
        return JSONObject().put("t", t).put("cs", cs).put("bom", skip > 0).put("crlf", crlf)
    }

    fun write(f: File, text: String, cs: String, bom: Boolean, crlf: Boolean) {
        val s = text.replace("\r\n", "\n").let { if (crlf) it.replace("\n", "\r\n") else it }
        // Например, таджикских букв в 1251 нет: чтобы они не стали знаками вопроса, сохраняем в UTF-8.
        val c = Charset.forName(cs).let { if (it.newEncoder().canEncode(s)) it else Charsets.UTF_8 }
        Fs.write(f, sync = true, replace = true) { o ->
            if (bom && c.name().startsWith("UTF")) o.write("\uFEFF".toByteArray(c))
            o.write(s.toByteArray(c))
        }
    }
}
