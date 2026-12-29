package tj.repro.schetchik

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Простая запись файла Excel без лишних библиотек. */
object Xlsx {
    class Sheet(val name: String, val rows: List<List<Any>>, val widths: List<Int>)

    fun write(out: OutputStream, sheets: List<Sheet>) {
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        val main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val pack = "http://schemas.openxmlformats.org/package/2006"
        val type = "application/vnd.openxmlformats-officedocument.spreadsheetml"
        ZipOutputStream(out).use { zip ->
            fun file(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write((head + text).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            file("[Content_Types].xml", buildString {
                append("<Types xmlns=\"$pack/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>")
                append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"$type.sheet.main+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"$type.styles+xml\"/>")
                sheets.indices.forEach { append("<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"$type.worksheet+xml\"/>") }
                append("</Types>")
            })
            file("_rels/.rels", "<Relationships xmlns=\"$pack/relationships\"><Relationship Id=\"rId1\" Type=\"$rel/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
            file("xl/workbook.xml", buildString {
                append("<workbook xmlns=\"$main\" xmlns:r=\"$rel\"><sheets>")
                sheets.forEachIndexed { i, s -> append("<sheet name=\"${esc(s.name)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>") }
                append("</sheets></workbook>")
            })
            file("xl/_rels/workbook.xml.rels", buildString {
                append("<Relationships xmlns=\"$pack/relationships\">")
                sheets.indices.forEach { append("<Relationship Id=\"rId${it + 1}\" Type=\"$rel/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>") }
                append("<Relationship Id=\"rId${sheets.size + 1}\" Type=\"$rel/styles\" Target=\"styles.xml\"/></Relationships>")
            })
            file("xl/styles.xml", "<styleSheet xmlns=\"$main\"><fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts><fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"1\"><border/></borders><cellStyleXfs count=\"1\"><xf/></cellStyleXfs><cellXfs count=\"2\"><xf fontId=\"0\"/><xf fontId=\"1\" applyFont=\"1\"/></cellXfs></styleSheet>")
            sheets.forEachIndexed { i, s ->
                file("xl/worksheets/sheet${i + 1}.xml", buildString {
                    append("<worksheet xmlns=\"$main\"><cols>")
                    s.widths.forEachIndexed { c, w -> append("<col min=\"${c + 1}\" max=\"${c + 1}\" width=\"$w\" customWidth=\"1\"/>") }
                    append("</cols><sheetData>")
                    s.rows.forEachIndexed { r, row ->
                        append("<row r=\"${r + 1}\">")
                        row.forEachIndexed { c, v ->
                            val at = "${'A' + c}${r + 1}"
                            val style = if (r == 0) " s=\"1\"" else ""
                            if (v is Number) append("<c r=\"$at\"$style><v>$v</v></c>")
                            else append("<c r=\"$at\"$style t=\"inlineStr\"><is><t>${esc(v.toString())}</t></is></c>")
                        }
                        append("</row>")
                    }
                    append("</sheetData></worksheet>")
                })
            }
        }
    }

    private fun esc(s: String) = s.filter { it >= ' ' || it == '\n' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
