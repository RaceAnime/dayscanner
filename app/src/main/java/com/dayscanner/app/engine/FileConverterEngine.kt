package com.dayscanner.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ConvertTarget(
    val id: String,
    val label: String,
    val ext: String,
    val mime: String,
    val accentHex: String
) {
    PDF("pdf", "PDF", "pdf", "application/pdf", "#DC2626"),
    JPG("jpg", "JPG", "jpg", "image/jpeg", "#EA580C"),
    PNG("png", "PNG", "png", "image/png", "#0D9488"),
    WEBP("webp", "WEBP", "webp", "image/webp", "#0284C7"),
    DOCX("docx", "Word (.docx)", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "#2563EB"),
    XLSX("xlsx", "Excel (.xlsx)", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "#059669"),
    PPTX("pptx", "Slides (.pptx)", "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", "#D97706"),
    CSV("csv", "CSV", "csv", "text/csv", "#10B981"),
    TSV("tsv", "TSV", "tsv", "text/tab-separated-values", "#0F766E"),
    JSON("json", "JSON", "json", "application/json", "#4F46E5"),
    HTML("html", "HTML", "html", "text/html", "#E11D48"),
    MD("md", "Markdown", "md", "text/markdown", "#6366F1"),
    TXT("txt", "TXT", "txt", "text/plain", "#475569"),
    EPUB("epub", "EPUB", "epub", "application/epub+zip", "#7C3AED")
}

data class ConverterSource(
    val uris: List<Uri>,
    val primaryName: String,
    val primaryExt: String,
    val mime: String,
    val totalBytes: Long,
    val availableTargets: List<ConvertTarget>
)

data class ConversionOutput(
    val files: List<File>,
    val target: ConvertTarget,
    val sourceBytes: Long,
    val outputBytes: Long,
    val note: String = ""
)

object FileConverterEngine {

    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "heic")
    private val DOC_EXTS = setOf("docx", "doc", "rtf", "odt")
    private val SHEET_EXTS = setOf("xlsx", "xls", "xlsm", "ods", "csv", "tsv")
    private val SLIDE_EXTS = setOf("pptx", "ppt", "ppsx", "odp")
    private val TEXT_EXTS = setOf("txt", "md", "log", "xml", "yaml", "yml", "ini", "py", "c", "cpp", "java", "js", "kt", "sql", "sh")
    private val EBOOK_EXTS = setOf("epub", "mobi", "prc", "azw")

    fun inspectSelection(context: Context, uris: List<Uri>): ConverterSource {
        val names = uris.map { UniversalFileEngine.queryDisplayName(context, it) }
        val primaryName = names.firstOrNull().orEmpty().ifBlank { "file" }
        val ext = primaryName.substringAfterLast('.', "").lowercase()
        val mime = uris.firstOrNull()?.let {
            runCatching { context.contentResolver.getType(it) }.getOrNull()
        }.orEmpty().lowercase()

        var bytes = 0L
        uris.forEach { u ->
            runCatching {
                context.contentResolver.openAssetFileDescriptor(u, "r")?.use { afd ->
                    if (afd.length > 0) bytes += afd.length
                }
            }
        }

        val targets = when {
            ext == "svg" || mime == "image/svg+xml" ->
                listOf(ConvertTarget.PNG, ConvertTarget.JPG, ConvertTarget.WEBP, ConvertTarget.PDF)
            ext in IMAGE_EXTS || mime.startsWith("image/") -> {
                if (uris.size > 1) listOf(ConvertTarget.PDF, ConvertTarget.JPG, ConvertTarget.PNG, ConvertTarget.WEBP)
                else listOf(ConvertTarget.PDF, ConvertTarget.PNG, ConvertTarget.JPG, ConvertTarget.WEBP)
            }
            ext == "pdf" || mime == "application/pdf" ->
                listOf(ConvertTarget.JPG, ConvertTarget.PNG, ConvertTarget.WEBP)
            ext in SHEET_EXTS ->
                listOf(ConvertTarget.PDF, ConvertTarget.XLSX, ConvertTarget.CSV, ConvertTarget.TSV, ConvertTarget.JSON, ConvertTarget.HTML, ConvertTarget.TXT)
            ext in DOC_EXTS ->
                listOf(ConvertTarget.PDF, ConvertTarget.DOCX, ConvertTarget.TXT, ConvertTarget.HTML, ConvertTarget.MD, ConvertTarget.EPUB)
            ext in SLIDE_EXTS ->
                listOf(ConvertTarget.PDF, ConvertTarget.JPG, ConvertTarget.PNG, ConvertTarget.TXT, ConvertTarget.MD, ConvertTarget.HTML)
            ext == "json" ->
                listOf(ConvertTarget.CSV, ConvertTarget.XLSX, ConvertTarget.TXT, ConvertTarget.HTML)
            ext == "html" || ext == "htm" ->
                listOf(ConvertTarget.PDF, ConvertTarget.DOCX, ConvertTarget.TXT, ConvertTarget.MD, ConvertTarget.EPUB)
            ext in EBOOK_EXTS ->
                listOf(ConvertTarget.TXT, ConvertTarget.HTML, ConvertTarget.EPUB, ConvertTarget.DOCX)
            ext in TEXT_EXTS || mime.startsWith("text/") ->
                listOf(ConvertTarget.PDF, ConvertTarget.DOCX, ConvertTarget.HTML, ConvertTarget.EPUB, ConvertTarget.MD, ConvertTarget.TXT)
            else ->
                listOf(ConvertTarget.TXT, ConvertTarget.PDF)
        }

        return ConverterSource(
            uris = uris,
            primaryName = primaryName,
            primaryExt = ext,
            mime = mime,
            totalBytes = bytes,
            availableTargets = targets
        )
    }

    fun convert(
        context: Context,
        source: ConverterSource,
        target: ConvertTarget,
        workDir: File,
        outDir: File,
        quality: Int = 90,
        transparentSvg: Boolean = true
    ): ConversionOutput {
        workDir.mkdirs()
        outDir.mkdirs()
        val stem = source.primaryName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "converted" }
        val stamp = System.currentTimeMillis()
        val ext = source.primaryExt
        val isImg = ext in IMAGE_EXTS || source.mime.startsWith("image/") && ext != "svg"
        val isSvg = ext == "svg" || source.mime == "image/svg+xml"
        val isPdf = ext == "pdf" || source.mime == "application/pdf"
        val isEbook = ext in EBOOK_EXTS

        val results = mutableListOf<File>()
        var note = ""

        when {
            // 1) Images -> PDF / JPG / PNG / WEBP
            isImg -> {
                if (target == ConvertTarget.PDF) {
                    val out = File(outDir, "${stem}_$stamp.pdf")
                    val pdf = PdfDocument()
                    try {
                        source.uris.forEachIndexed { idx, uri ->
                            val tmp = File(workDir, "conv_img_${stamp}_$idx.bin")
                            context.contentResolver.openInputStream(uri)?.use { ins -> FileOutputStream(tmp).use { ins.copyTo(it) } }
                            val bmp = ImageProcessor.decodeSampled(tmp.absolutePath, maxDim = 2600)
                            tmp.delete()
                            if (bmp != null) {
                                val pi = PdfDocument.PageInfo.Builder(bmp.width, bmp.height, idx + 1).create()
                                val page = pdf.startPage(pi)
                                page.canvas.drawBitmap(bmp, 0f, 0f, null)
                                pdf.finishPage(page)
                                bmp.recycle()
                            }
                        }
                        FileOutputStream(out).use { pdf.writeTo(it) }
                    } finally { pdf.close() }
                    results.add(out)
                } else {
                    source.uris.forEachIndexed { idx, uri ->
                        val tmp = File(workDir, "conv_img_${stamp}_$idx.bin")
                        context.contentResolver.openInputStream(uri)?.use { ins -> FileOutputStream(tmp).use { ins.copyTo(it) } }
                        val bmp = ImageProcessor.decodeSampled(tmp.absolutePath, maxDim = 3200) ?: error("Could not decode image")
                        tmp.delete()
                        val suffix = if (source.uris.size > 1) "_${idx + 1}" else ""
                        val f = File(outDir, "${stem}${suffix}_${stamp}.${target.ext}")
                        saveBitmapAs(bmp, f, target, quality)
                        bmp.recycle()
                        results.add(f)
                    }
                }
            }

            // 2) SVG -> PNG / JPG / WEBP / PDF
            isSvg -> {
                val cached = UniversalFileEngine.copyUriToCache(context, source.uris.first(), workDir, source.primaryName)
                val bmp = UniversalFileEngine.renderSvgHighRes(
                    cached.absolutePath,
                    maxDim = 2800,
                    transparentBg = transparentSvg && target != ConvertTarget.JPG
                )
                val out = File(outDir, "${stem}_${stamp}.${target.ext}")
                if (target == ConvertTarget.PDF) writeBitmapsToPdf(listOf(bmp), out)
                else saveBitmapAs(bmp, out, target, quality)
                bmp.recycle()
                results.add(out)
            }

            // 3) PDF -> JPG / PNG / WEBP
            isPdf -> {
                val pageFiles = PdfEngine.renderPdfPages(context, source.uris.first(), workDir, maxPages = 60, scale = 2.0f)
                if (pageFiles.isEmpty()) error("No readable pages in PDF")
                pageFiles.forEachIndexed { idx, pf ->
                    val bmp = BitmapFactory.decodeFile(pf.absolutePath) ?: return@forEachIndexed
                    val out = File(outDir, "${stem}_p${idx + 1}_${stamp}.${target.ext}")
                    saveBitmapAs(bmp, out, target, quality)
                    bmp.recycle()
                    pf.delete()
                    results.add(out)
                }
                note = "Exported ${results.size} page image(s)"
            }

            // 4) eBooks (EPUB/MOBI/PRC/AZW) -> TXT / HTML / EPUB / DOCX
            isEbook -> {
                val repo = EbookRepository(context)
                val meta = repo.importFromUri(context, source.uris.first(), source.primaryName)
                try {
                    val sections = meta.chapters.map { ch ->
                        val f = File(meta.rootDir, ch.relativePath)
                        val html = if (f.exists()) f.readText(Charsets.UTF_8) else ""
                        ch.title to LegacyOfficeParser.stripHtml(html)
                    }
                    when (target) {
                        ConvertTarget.TXT -> {
                            val out = File(outDir, "${stem}_${stamp}.txt")
                            val txt = sections.joinToString("\n\n") { (t, b) -> "=== $t ===\n\n$b" }
                            out.writeText(txt, Charsets.UTF_8)
                            results.add(out)
                        }
                        ConvertTarget.HTML -> {
                            val out = File(outDir, "${stem}_${stamp}.html")
                            out.writeText(wrapSimpleHtml(meta.title, sections.map { (t, b) -> "<h2>${escHtml(t)}</h2><p>${escHtml(b).replace("\n", "<br>")}</p>" }.joinToString("\n")), Charsets.UTF_8)
                            results.add(out)
                        }
                        ConvertTarget.EPUB -> {
                            val out = File(outDir, "${stem}_${stamp}.epub")
                            writeSimpleEpub(meta.title, meta.author, sections, out)
                            results.add(out)
                        }
                        ConvertTarget.DOCX -> {
                            val paras = sections.flatMap { (t, b) -> listOf(t to true) + b.lines().filter { it.isNotBlank() }.map { it to false } }
                            val out = File(outDir, "${stem}_${stamp}.docx")
                            OfficeWriters.writeDocx(paras, out)
                            results.add(out)
                        }
                        else -> error("Unsupported conversion target")
                    }
                } finally {
                    repo.deleteBookFiles(meta)
                }
            }

            // 5) JSON -> CSV / XLSX / TXT / HTML
            ext == "json" -> {
                val raw = context.contentResolver.openInputStream(source.uris.first())?.bufferedReader()?.use { it.readText() }.orEmpty()
                val rows = jsonToTableRows(raw)
                val sheet = ParsedSheet(stem.take(31), rows)
                when (target) {
                    ConvertTarget.CSV -> {
                        val out = File(outDir, "${stem}_${stamp}.csv")
                        out.writeText(toDelimited(rows, ","), Charsets.UTF_8)
                        results.add(out)
                    }
                    ConvertTarget.XLSX -> {
                        val out = File(outDir, "${stem}_${stamp}.xlsx")
                        OfficeWriters.writeXlsx(listOf(sheet), out)
                        results.add(out)
                    }
                    ConvertTarget.HTML -> {
                        val out = File(outDir, "${stem}_${stamp}.html")
                        out.writeText(wrapSimpleHtml(stem, sheetToHtmlTable(sheet)), Charsets.UTF_8)
                        results.add(out)
                    }
                    ConvertTarget.TXT -> {
                        val out = File(outDir, "${stem}_${stamp}.txt")
                        val pretty = runCatching {
                            val tr = raw.trim()
                            if (tr.startsWith("[")) JSONArray(tr).toString(2) else JSONObject(tr).toString(2)
                        }.getOrDefault(raw)
                        out.writeText(pretty, Charsets.UTF_8)
                        results.add(out)
                    }
                    else -> error("Unsupported JSON target")
                }
            }

            // 6) Office, HTML, Markdown & Text formats
            else -> {
                val cached = UniversalFileEngine.copyUriToCache(context, source.uris.first(), workDir, source.primaryName)
                val initialKind = UniversalFileEngine.detectFormat(source.primaryName, source.mime)
                val kind = UniversalFileEngine.detectFormatFromFile(cached, initialKind).let {
                    if (it == FileFormatKind.UNKNOWN) FileFormatKind.TEXT else it
                }
                val preview = UniversalFileEngine.parseFile(cached, source.primaryName, kind, workDir)
                when (target) {
                    ConvertTarget.PDF -> {
                        val out = File(outDir, "${stem}_${stamp}.pdf")
                        val bmps = when {
                            preview.renderedPagePaths.isNotEmpty() -> preview.renderedPagePaths.mapNotNull { BitmapFactory.decodeFile(it) }
                            preview.sheets.isNotEmpty() -> preview.sheets.flatMap { UniversalFileEngine.renderSheetToPages(it) }
                            preview.slides.isNotEmpty() -> UniversalFileEngine.renderSlidesToPages(preview.slides)
                            else -> UniversalFileEngine.renderParagraphPages(preview.paragraphs.ifEmpty { preview.plainText.lines().map { it to false } }, stem)
                        }
                        if (bmps.isEmpty()) error("Nothing to convert to PDF")
                        writeBitmapsToPdf(bmps, out)
                        bmps.forEach { it.recycle() }
                        results.add(out)
                    }
                    ConvertTarget.JPG, ConvertTarget.PNG, ConvertTarget.WEBP -> {
                        val paths = preview.renderedPagePaths.filter { File(it).exists() }
                        val bmps = if (paths.isNotEmpty()) paths.mapNotNull { BitmapFactory.decodeFile(it) }
                        else if (preview.slides.isNotEmpty()) UniversalFileEngine.renderSlidesToPages(preview.slides)
                        else UniversalFileEngine.renderParagraphPages(preview.paragraphs.ifEmpty { listOf(preview.plainText to false) }, stem)
                        bmps.forEachIndexed { idx, bmp ->
                            val out = File(outDir, "${stem}_s${idx + 1}_${stamp}.${target.ext}")
                            saveBitmapAs(bmp, out, target, quality)
                            bmp.recycle()
                            results.add(out)
                        }
                    }
                    ConvertTarget.DOCX -> {
                        val paras = preview.paragraphs.ifEmpty {
                            preview.plainText.lines().filter { it.isNotBlank() }.map { it to false }
                        }
                        val out = File(outDir, "${stem}_${stamp}.docx")
                        OfficeWriters.writeDocx(paras, out)
                        results.add(out)
                    }
                    ConvertTarget.XLSX -> {
                        val out = File(outDir, "${stem}_${stamp}.xlsx")
                        OfficeWriters.writeXlsx(preview.sheets, out)
                        results.add(out)
                    }
                    ConvertTarget.CSV -> {
                        val rows = preview.sheets.firstOrNull()?.rows ?: emptyList()
                        val out = File(outDir, "${stem}_${stamp}.csv")
                        out.writeText(toDelimited(rows, ","), Charsets.UTF_8)
                        results.add(out)
                    }
                    ConvertTarget.TSV -> {
                        val rows = preview.sheets.firstOrNull()?.rows ?: emptyList()
                        val out = File(outDir, "${stem}_${stamp}.tsv")
                        out.writeText(toDelimited(rows, "\t"), Charsets.UTF_8)
                        results.add(out)
                    }
                    ConvertTarget.JSON -> {
                        val rows = preview.sheets.firstOrNull()?.rows ?: emptyList()
                        val arr = JSONArray()
                        if (rows.size >= 2) {
                            val headers = rows.first()
                            rows.drop(1).forEach { r ->
                                val obj = JSONObject()
                                headers.forEachIndexed { i, h ->
                                    obj.put(h.ifBlank { "col_${i + 1}" }, r.getOrNull(i).orEmpty())
                                }
                                arr.put(obj)
                            }
                        } else {
                            rows.forEach { r -> arr.put(JSONArray(r)) }
                        }
                        val out = File(outDir, "${stem}_${stamp}.json")
                        out.writeText(arr.toString(2), Charsets.UTF_8)
                        results.add(out)
                    }
                    ConvertTarget.HTML -> {
                        val body = when {
                            preview.sheets.isNotEmpty() -> preview.sheets.joinToString("<hr>") { "<h2>${escHtml(it.name)}</h2>" + sheetToHtmlTable(it) }
                            preview.slides.isNotEmpty() -> preview.slides.joinToString("<hr>") { s ->
                                "<h2>Slide ${s.index}: ${escHtml(s.title)}</h2><ul>" + s.bullets.joinToString("") { "<li>${escHtml(it)}</li>" } + "</ul>"
                            }
                            preview.paragraphs.isNotEmpty() -> preview.paragraphs.joinToString("\n") { (t, h) ->
                                if (h) "<h2>${escHtml(t)}</h2>" else "<p>${escHtml(t)}</p>"
                            }
                            else -> "<pre>${escHtml(preview.plainText)}</pre>"
                        }
                        val out = File(outDir, "${stem}_${stamp}.html")
                        out.writeText(wrapSimpleHtml(stem, body), Charsets.UTF_8)
                        results.add(out)
                    }
                    ConvertTarget.MD -> {
                        val md = when {
                            preview.slides.isNotEmpty() -> preview.slides.joinToString("\n\n") { s ->
                                "## Slide ${s.index}: ${s.title}\n" + s.bullets.joinToString("\n") { "- $it" }
                            }
                            preview.paragraphs.isNotEmpty() -> preview.paragraphs.joinToString("\n\n") { (t, h) ->
                                if (h) "## $t" else t
                            }
                            else -> preview.plainText
                        }
                        val out = File(outDir, "${stem}_${stamp}.md")
                        out.writeText(md, Charsets.UTF_8)
                        results.add(out)
                    }
                    ConvertTarget.TXT -> {
                        val out = File(outDir, "${stem}_${stamp}.txt")
                        out.writeText(preview.plainText, Charsets.UTF_8)
                        results.add(out)
                    }
                    ConvertTarget.EPUB -> {
                        val paras = preview.paragraphs.ifEmpty { preview.plainText.lines().map { it to false } }
                        val body = paras.joinToString("\n\n") { it.first }
                        val out = File(outDir, "${stem}_${stamp}.epub")
                        writeSimpleEpub(stem, "Dayscanner", listOf(stem to body), out)
                        results.add(out)
                    }
                    else -> error("Unsupported conversion target")
                }
            }
        }

        if (results.isEmpty()) error("Conversion produced no output")

        // Save all converted outputs to Downloads (or Pictures for images)
        results.forEach { file ->
            if (target == ConvertTarget.JPG || target == ConvertTarget.PNG || target == ConvertTarget.WEBP) {
                PdfEngine.saveToGallery(context, file, file.name, target.mime)
            } else {
                PdfEngine.saveToDownloads(context, file, file.name, target.mime)
            }
        }
        val outBytes = results.sumOf { it.length() }
        return ConversionOutput(results, target, source.totalBytes, outBytes, note)
    }

    private fun saveBitmapAs(bmp: Bitmap, dest: File, target: ConvertTarget, quality: Int) {
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { out ->
            when (target) {
                ConvertTarget.PNG -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                ConvertTarget.WEBP -> {
                    val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                    bmp.compress(fmt, quality.coerceIn(40, 100), out)
                }
                else -> bmp.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(40, 100), out)
            }
        }
    }

    private fun writeBitmapsToPdf(bmps: List<Bitmap>, out: File) {
        val pdf = PdfDocument()
        try {
            bmps.forEachIndexed { idx, bmp ->
                val pi = PdfDocument.PageInfo.Builder(bmp.width, bmp.height, idx + 1).create()
                val p = pdf.startPage(pi)
                p.canvas.drawBitmap(bmp, 0f, 0f, null)
                pdf.finishPage(p)
            }
            FileOutputStream(out).use { pdf.writeTo(it) }
        } finally { pdf.close() }
    }

    private fun toDelimited(rows: List<List<String>>, sep: String): String =
        rows.joinToString("\n") { row ->
            row.joinToString(sep) { c ->
                if (c.contains(sep) || c.contains("\"") || c.contains("\n")) {
                    "\"${c.replace("\"", "\"\"")}\""
                } else c
            }
        }

    private fun jsonToTableRows(raw: String): List<List<String>> {
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            val keys = linkedSetOf<String>()
            val objs = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                objs.add(o)
                o.keys().forEach { keys.add(it) }
            }
            if (objs.isNotEmpty() && keys.isNotEmpty()) {
                val header = keys.toList()
                val out = mutableListOf(header)
                objs.forEach { o -> out.add(header.map { k -> o.opt(k)?.toString().orEmpty() }) }
                return out
            }
        }
        if (trimmed.startsWith("{")) {
            val o = JSONObject(trimmed)
            val out = mutableListOf(listOf("Key", "Value"))
            o.keys().forEach { k -> out.add(listOf(k, o.opt(k)?.toString().orEmpty())) }
            return out
        }
        return listOf(listOf("Value"), listOf(trimmed))
    }

    private fun escHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun sheetToHtmlTable(sheet: ParsedSheet): String = buildString {
        append("<table>")
        sheet.rows.forEachIndexed { rIdx, row ->
            append("<tr>")
            val tag = if (rIdx == 0) "th" else "td"
            row.forEach { cell -> append("<$tag>${escHtml(cell)}</$tag>") }
            append("</tr>")
        }
        append("</table>")
    }

    private fun wrapSimpleHtml(title: String, body: String): String = """<!DOCTYPE html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${escHtml(title)}</title>
<style>
  body { font-family: -apple-system, Roboto, sans-serif; max-width: 820px; margin: 24px auto; padding: 0 18px; color: #0f172a; line-height: 1.6; }
  h1, h2 { color: #083344; }
  table { border-collapse: collapse; width: 100%; margin: 14px 0; }
  th, td { border: 1px solid #cbd5e1; padding: 6px 10px; text-align: left; }
  th { background: #d7f4f8; color: #083344; }
</style></head><body><h1>${escHtml(title)}</h1>$body</body></html>"""

    private fun writeSimpleEpub(title: String, author: String, chapters: List<Pair<String, String>>, outFile: File) {
        val safeCh = chapters.ifEmpty { listOf(title to "") }
        ZipOutputStream(FileOutputStream(outFile)).use { z ->
            z.putNextEntry(ZipEntry("mimetype"))
            z.write("application/epub+zip".toByteArray(Charsets.US_ASCII))
            z.closeEntry()

            fun put(name: String, text: String) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }

            put(
                "META-INF/container.xml",
                """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""
            )
            val manifestItems = safeCh.indices.joinToString("\n") { i ->
                """<item id="ch${i + 1}" href="ch${i + 1}.xhtml" media-type="application/xhtml+xml"/>"""
            }
            val spineItems = safeCh.indices.joinToString("\n") { i -> """<itemref idref="ch${i + 1}"/>""" }
            put(
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="utf-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="uid">dayscanner-${System.currentTimeMillis()}</dc:identifier><dc:title>${escHtml(title)}</dc:title><dc:creator>${escHtml(author)}</dc:creator><dc:language>en</dc:language></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>$manifestItems</manifest><spine>$spineItems</spine></package>"""
            )
            val navLinks = safeCh.mapIndexed { i, (t, _) -> """<li><a href="ch${i + 1}.xhtml">${escHtml(t)}</a></li>""" }.joinToString("\n")
            put(
                "OEBPS/nav.xhtml",
                """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><ol>$navLinks</ol></nav></body></html>"""
            )
            safeCh.forEachIndexed { i, (t, b) ->
                val pHtml = b.lines().filter { it.isNotBlank() }.joinToString("\n") { "<p>${escHtml(it)}</p>" }
                put(
                    "OEBPS/ch${i + 1}.xhtml",
                    """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>${escHtml(t)}</title></head><body><h1>${escHtml(t)}</h1>$pHtml</body></html>"""
                )
            }
        }
    }
}
