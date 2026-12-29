package tj.repro.schetchik

import org.w3c.dom.Element
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Читает накладные из Excel: название, коробки, мешки. */
object XlsxReader {
    fun rows(input: InputStream): List<List<String>> {
        val files = HashMap<String, ByteArray>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == "xl/sharedStrings.xml" || e.name.startsWith("xl/worksheets/sheet")) files[e.name] = limited(zip)
            }
        }
        val texts = files["xl/sharedStrings.xml"]?.let { d -> parse(d).all("si").map { si -> si.all("t").joinToString("") { it.textContent } } }.orEmpty()
        val sheet = files.keys.filter { it.startsWith("xl/worksheets/") }.minWithOrNull(compareBy({ it.length }, { it })) ?: return emptyList()
        return parse(files.getValue(sheet)).all("row").map { row ->
            val cells = sortedMapOf<Int, String>()
            row.all("c").forEachIndexed { i, c ->
                val col = c.getAttribute("r").takeWhile { it.isLetter() }.fold(0) { a, ch -> a * 26 + (ch.uppercaseChar() - 'A' + 1) }.let { if (it == 0) i else it - 1 }
                val v = c.all("v").firstOrNull()?.textContent.orEmpty()
                if (col < 200) cells[col] = when (c.getAttribute("t")) { "s" -> v.toIntOrNull()?.let(texts::getOrNull).orEmpty(); "inlineStr" -> c.all("t").joinToString("") { it.textContent }; else -> v }
            }
            List((cells.keys.maxOrNull() ?: -1) + 1) { cells[it].orEmpty().trim() }
        }.filter { r -> r.any { it.isNotEmpty() } }
    }

    fun invoices(rows: List<List<String>>): List<Triple<String, Int, Int>> {
        val head = rows.firstOrNull()?.map { it.lowercase() } ?: return emptyList()
        fun find(vararg w: String) = head.indexOfFirst { h -> w.any { it in h } }
        var t = find("накладн", "товар", "назван", "наимен")
        var b = find("короб")
        var s = find("меш")
        val named = t >= 0 || b >= 0 || s >= 0
        if (named) t = maxOf(t, 0) else { t = 0; b = 1; s = 2 }
        fun number(r: List<String>, i: Int) = r.getOrNull(i)?.replace(" ", "")?.replace(',', '.')?.toDoubleOrNull()?.toInt()?.coerceIn(0, 999_999) ?: 0
        return rows.drop(if (named) 1 else 0).map { Triple(it.getOrElse(t) { "" }, number(it, b), number(it, s)) }.filter { it.first.isNotEmpty() && it.second + it.third > 0 }
    }

    private fun limited(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val part = ByteArray(16384)
        while (true) { val n = input.read(part); if (n < 0) break; out.write(part, 0, n); require(out.size() < 20_000_000) { "Файл слишком большой" } }
        return out.toByteArray()
    }

    private fun parse(data: ByteArray): Element {
        require("<!DOCTYPE" !in String(data, 0, minOf(data.size, 2000))) { "Файл не похож на Excel" }
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(data.inputStream()).documentElement
    }

    private fun Element.all(name: String): List<Element> = getElementsByTagNameNS("*", name).let { l -> (0 until l.length).map { l.item(it) as Element } }
}
