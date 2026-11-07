package app.aks.journal

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object DocumentExports {
    fun safeName(raw: String, fallback: String = "aks-journal"): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9 _-]"), "")
            .replace(Regex("\\s+"), "-").trim('-', '_').take(48)
        return cleaned.ifBlank { fallback }
    }

    fun entryText(entry: JSONObject): String {
        val title = entry.optString("title", "").ifBlank { "Untitled entry" }
        val created = entry.optLong("created_at", System.currentTimeMillis())
        val date = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, Locale.getDefault())
            .format(Date(created))
        val body = entry.optString("body", "").trim()
        val tags = entry.optJSONArray("tags")?.let { array ->
            (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
        }.orEmpty()
        return buildString {
            append(title).append('\n')
            append(date).append('\n')
            if (tags.isNotEmpty()) append("Tags: ").append(tags.joinToString(", ")).append('\n')
            append('\n')
            append(body.ifBlank { if (entry.optString("audio_file").isNotBlank()) "Voice note attached." else "(No written text)" })
            append("\n")
        }
    }

    fun writeTxt(entries: JSONArray, output: OutputStream) {
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write("AKS Journal\nA private record of your days\n")
            writer.write("Exported: ${DateFormat.getDateTimeInstance().format(Date())}\n")
            writer.write("Entries: ${entries.length()}\n\n")
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                writer.write(entryText(entry))
                writer.write("\n────────────────────────────────────────\n\n")
            }
        }
    }

    fun writePdf(entries: JSONArray, output: OutputStream) {
        val document = PdfDocument()
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(22, 26, 24)
            textSize = 11.5f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(22, 26, 24)
            textSize = 19f
            typeface = Typeface.create("serif", Typeface.NORMAL)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(86, 94, 89)
            textSize = 8.5f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val pageWidth = 595
        val pageHeight = 842
        val left = 48f
        val top = 74f
        val contentWidth = 499
        val contentHeight = 700
        var pageNumber = 0

        fun beginPage(): PdfDocument.Page {
            pageNumber++
            return document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        }
        fun drawPageChrome(page: PdfDocument.Page) {
            page.canvas.drawColor(android.graphics.Color.rgb(246, 247, 245))
            page.canvas.drawText("AKS", left, 38f, headerPaint)
            page.canvas.drawText("Personal journal export", left + 58f, 37f, metaPaint)
            page.canvas.drawLine(left, 51f, pageWidth - left, 51f, metaPaint)
            page.canvas.drawLine(left, 813f, pageWidth - left, 813f, metaPaint)
            page.canvas.drawText("AKS Journal", left, 829f, metaPaint)
            page.canvas.drawText("$pageNumber", pageWidth - left - 10f, 829f, metaPaint)
        }

        try {
            if (entries.length() == 0) {
                val page = beginPage()
                drawPageChrome(page)
                page.canvas.drawText("No journal entries yet.", left, top + 24f, bodyPaint)
                document.finishPage(page)
            } else {
                for (i in 0 until entries.length()) {
                    val entry = entries.optJSONObject(i) ?: continue
                    val title = entry.optString("title", "").ifBlank { "Untitled entry" }
                    val date = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, Locale.getDefault())
                        .format(Date(entry.optLong("created_at", System.currentTimeMillis())))
                    val tags = entry.optJSONArray("tags")?.let { array ->
                        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
                    }.orEmpty()
                    val body = entry.optString("body", "").ifBlank {
                        if (entry.optString("audio_file").isNotBlank()) "Original voice note is included only in a full backup." else "(No written text)"
                    }
                    val content = buildString {
                        append(title).append('\n').append(date).append("\n")
                        if (tags.isNotEmpty()) append("Tags: ").append(tags.joinToString(", ")).append("\n")
                        append('\n').append(body).append("\n\n")
                    }
                    val layout = StaticLayout.Builder.obtain(content, 0, content.length, bodyPaint, contentWidth)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(5f, 1.18f)
                        .setIncludePad(false)
                        .build()
                    // Break pages between lines, never through one.
                    var first = 0
                    while (first < layout.lineCount) {
                        val from = layout.getLineTop(first)
                        var last = layout.getLineForVertical(from + contentHeight)
                        if (layout.getLineBottom(last) > from + contentHeight && last > first) last--
                        val page = beginPage()
                        drawPageChrome(page)
                        val canvas = page.canvas
                        canvas.save()
                        canvas.clipRect(left, top, left + contentWidth, top + (layout.getLineBottom(last) - from))
                        canvas.translate(left, top - from.toFloat())
                        layout.draw(canvas)
                        canvas.restore()
                        document.finishPage(page)
                        first = last + 1
                    }
                }
            }
            document.writeTo(output)
        } finally {
            document.close()
            output.flush()
        }
    }

    fun writeDocx(entries: JSONArray, output: OutputStream) {
        val xml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>")
            append(paragraph("AKS Journal", "Title"))
            append(paragraph("A private record of your days", "Subtitle"))
            append(paragraph("Exported ${DateFormat.getDateTimeInstance().format(Date())}", "Subtitle"))
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                val title = entry.optString("title", "").ifBlank { "Untitled entry" }
                val date = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, Locale.getDefault())
                    .format(Date(entry.optLong("created_at", System.currentTimeMillis())))
                append(paragraph(title, "Heading1"))
                append(paragraph(date, "Subtitle"))
                val tags = entry.optJSONArray("tags")?.let { array ->
                    (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
                }.orEmpty()
                if (tags.isNotEmpty()) append(paragraph("Tags: ${tags.joinToString(", ")}", "Subtitle"))
                val body = entry.optString("body", "").ifBlank {
                    if (entry.optString("audio_file").isNotBlank()) "Original voice note is included only in a full backup." else "(No written text)"
                }
                body.split('\n').forEach { append(paragraph(it, null)) }
                append(paragraph("", null))
            }
            append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr>")
            append("</w:body></w:document>")
        }
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("[Content_Types].xml"))
            zip.write("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/><Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/></Types>".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("_rels/.rels"))
            zip.write("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(xml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("word/styles.xml"))
            zip.write(("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:rPr><w:rFonts w:ascii="Aptos" w:hAnsi="Aptos"/><w:sz w:val="22"/><w:color w:val="161A18"/></w:rPr><w:pPr><w:spacing w:after="160" w:line="300" w:lineRule="auto"/></w:pPr></w:style>
                  <w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:rPr><w:rFonts w:ascii="Georgia" w:hAnsi="Georgia"/><w:b/><w:sz w:val="40"/><w:color w:val="161A18"/></w:rPr><w:pPr><w:spacing w:after="180"/></w:pPr></w:style>
                  <w:style w:type="paragraph" w:styleId="Subtitle"><w:name w:val="Subtitle"/><w:basedOn w:val="Normal"/><w:rPr><w:sz w:val="18"/><w:color w:val="565E59"/></w:rPr></w:style>
                  <w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/><w:rPr><w:rFonts w:ascii="Georgia" w:hAnsi="Georgia"/><w:b/><w:sz w:val="30"/><w:color w:val="161A18"/></w:rPr><w:pPr><w:spacing w:before="260" w:after="100"/></w:pPr></w:style>
                </w:styles>""").trimIndent().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("word/_rels/document.xml.rels"))
            zip.write("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rIdStyles\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    private fun paragraph(text: String, style: String?): String {
        val pPr = style?.let { "<w:pPr><w:pStyle w:val=\"$it\"/></w:pPr>" }.orEmpty()
        val clean = buildString {
            var i = 0
            while (i < text.length) {
                val ch = text[i]
                when {
                    ch == '\t' || ch == '\n' || ch == '\r' -> append(ch)
                    Character.isHighSurrogate(ch) && i + 1 < text.length && Character.isLowSurrogate(text[i + 1]) -> {
                        append(ch).append(text[i + 1]); i++
                    }
                    ch.code >= 0x20 && !Character.isSurrogate(ch) -> append(ch)
                }
                i++
            }
        }
        val escaped = clean.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&apos;")
        return "<w:p>$pPr<w:r><w:t xml:space=\"preserve\">$escaped</w:t></w:r></w:p>"
    }
}
