package com.dayscanner.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import com.caverock.androidsvg.SVG
import com.dayscanner.app.data.ScanDocument
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min

enum class FileFormatKind(val label: String, val ext: String, val accentHex: String) {
    SVG("SVG Vector", "svg", "#0D9488"),
    DOCX("Word Doc", "docx", "#2563EB"),
    DOC("Word .doc", "doc", "#2563EB"),
    XLSX("Excel Sheet", "xlsx", "#059669"),
    XLS("Excel .xls", "xls", "#059669"),
    CSV("CSV Table", "csv", "#10B981"),
    PPTX("PowerPoint", "pptx", "#EA580C"),
    PPT("PowerPoint .ppt", "ppt", "#EA580C"),
    TEXT("Text / MD", "txt", "#4F46E5"),
    PDF("PDF", "pdf", "#DC2626"),
    UNKNOWN("File", "bin", "#64748B")
}

data class ParsedSheet(
    val name: String,
    val rows: List<List<String>>,
    val cellStyles: Map<Pair<Int, Int>, CellStyleInfo> = emptyMap(),
    val colWidths: List<Float> = emptyList(),
    val mergedRanges: List<MergedCellRange> = emptyList()
)

data class ParsedSlide(
    val index: Int,
    val title: String,
    val bullets: List<String>,
    val embeddedImagePaths: List<String> = emptyList()
) {
    val embeddedImagePath: String? get() = embeddedImagePaths.firstOrNull()
}

data class ParsedFilePreview(
    val kind: FileFormatKind,
    val fileName: String,
    val cachedPath: String,
    val summary: String,
    val plainText: String = "",
    val paragraphs: List<Pair<String, Boolean>> = emptyList(), // (text, isHeading)
    val sheets: List<ParsedSheet> = emptyList(),
    val slides: List<ParsedSlide> = emptyList(),
    val svgPreviewPath: String? = null,
    val renderedPagePaths: List<String> = emptyList()
)

/**
 * 100% offline Universal File Engine — zero internet, zero bloated POI jars.
 * Supports reading, previewing, converting, and exporting:
 *   - SVG vector -> ultra-crisp 2400px+ raster pages / PNG / PDF
 *   - Word (.docx) -> paginated A4 document pages / extracted text
 *   - Excel (.xlsx) & CSV/TSV -> interactive table preview / PDF tables / CSV export
 *   - PowerPoint (.pptx) -> crisp 16:9 slide pages (text + embedded images) / text
 *   - Plain Text & Markdown (.txt, .md, .log, .json) -> formatted A4 pages
 *   - Export ANY Dayscanner document -> genuine Word .docx file (opens in MS Word / Google Docs)
 */
object UniversalFileEngine {

    fun queryDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0) ?: "document"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "document"
    }

    fun detectFormat(fileName: String, mimeType: String?): FileFormatKind {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val mime = mimeType.orEmpty().lowercase()
        return when {
            ext == "svg" || mime.contains("svg") -> FileFormatKind.SVG
            ext in listOf("docx", "docm") || mime.contains("wordprocessingml") -> FileFormatKind.DOCX
            ext in listOf("doc", "rtf", "odt") || mime == "application/msword" || mime.contains("rtf") || mime.contains("opendocument.text") -> FileFormatKind.DOC
            ext in listOf("xlsx", "xlsm") || mime.contains("spreadsheetml") -> FileFormatKind.XLSX
            ext in listOf("xls", "ods") || mime.contains("ms-excel") || mime.contains("vnd.ms-excel") || mime.contains("opendocument.spreadsheet") -> FileFormatKind.XLS
            ext in listOf("csv", "tsv") || mime.contains("csv") || mime.contains("tab-separated") -> FileFormatKind.CSV
            ext in listOf("pptx", "pptm", "ppsx") || mime.contains("presentationml") -> FileFormatKind.PPTX
            ext in listOf("ppt", "pps", "odp") || mime.contains("ms-powerpoint") || mime.contains("opendocument.presentation") -> FileFormatKind.PPT
            ext in listOf(
                "txt", "md", "log", "json", "xml", "html", "htm",
                "yaml", "yml", "ini", "conf", "kt", "java", "py", "js", "ts", "c", "cpp", "sql"
            ) || mime.startsWith("text/") || mime == "application/json" -> FileFormatKind.TEXT
            ext == "pdf" || mime.contains("pdf") -> FileFormatKind.PDF
            else -> FileFormatKind.UNKNOWN
        }
    }

    /**
     * Sniffs magic bytes & container structure when Android gives a generic MIME or
     * extension-less content:// URI (common from Telegram, WhatsApp, Drive, etc.).
     */
    fun detectFormatFromFile(file: File, initial: FileFormatKind): FileFormatKind {
        if (initial != FileFormatKind.UNKNOWN) return initial
        return runCatching {
            val head = ByteArray(1024)
            val n = file.inputStream().use { it.read(head) }.coerceAtLeast(0)
            if (n >= 4 && head[0] == '%'.code.toByte() && head[1] == 'P'.code.toByte() &&
                head[2] == 'D'.code.toByte() && head[3] == 'F'.code.toByte()
            ) return FileFormatKind.PDF

            if (LegacyOfficeParser.isOle2(head)) {
                val oleKind = LegacyOfficeParser.sniffOleFormat(file)
                if (oleKind != FileFormatKind.UNKNOWN) return oleKind
            }

            if (n >= 4 && LegacyOfficeParser.isZip(head)) {
                ZipFile(file).use { z ->
                    if (z.getEntry("word/document.xml") != null) return FileFormatKind.DOCX
                    if (z.getEntry("xl/workbook.xml") != null) return FileFormatKind.XLSX
                    if (z.getEntry("ppt/presentation.xml") != null) return FileFormatKind.PPTX
                    if (z.getEntry("content.xml") != null) {
                        val mt = z.getEntry("mimetype")?.let { e ->
                            z.getInputStream(e).bufferedReader().use { it.readText().lowercase() }
                        }.orEmpty()
                        return when {
                            mt.contains("spreadsheet") -> FileFormatKind.XLS
                            mt.contains("presentation") -> FileFormatKind.PPT
                            else -> FileFormatKind.DOC
                        }
                    }
                }
            }

            val text = String(head, 0, n, Charsets.UTF_8).lowercase()
            when {
                text.contains("<svg") -> FileFormatKind.SVG
                text.contains("<table") || text.contains("<workbook") || text.contains("<worksheet") -> FileFormatKind.XLS
                text.startsWith("{\\rtf") -> FileFormatKind.DOC
                n > 0 && head.take(n).count { it in 9..13 || (it.toInt() and 0xFF) in 32..126 } > n * 0.90 -> FileFormatKind.TEXT
                else -> FileFormatKind.UNKNOWN
            }
        }.getOrDefault(initial)
    }

    fun copyUriToCache(context: Context, uri: Uri, cacheDir: File, fileName: String): File {
        cacheDir.mkdirs()
        val safe = fileName.replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "import.bin" }
        val dest = File(cacheDir, "uni_${System.currentTimeMillis()}_$safe")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { out -> input.copyTo(out) }
        } ?: error("Cannot read selected file")
        return dest
    }

    fun parseFile(file: File, displayName: String, kind: FileFormatKind, workDir: File): ParsedFilePreview {
        workDir.mkdirs()
        // Check if ZIP is actually OpenDocument (.odt / .ods / .odp)
        if (isOpenDocument(file)) {
            return parseOpenDocument(file, displayName, kind)
        }
        return when (kind) {
            FileFormatKind.SVG -> parseSvg(file, displayName, workDir)
            FileFormatKind.DOCX -> parseDocx(file, displayName, workDir)
            FileFormatKind.DOC -> LegacyOfficeParser.parseDoc(file, displayName)
            FileFormatKind.XLSX -> parseXlsx(file, displayName)
            FileFormatKind.XLS -> LegacyOfficeParser.parseXls(file, displayName)
            FileFormatKind.CSV -> parseCsv(file, displayName)
            FileFormatKind.PPTX -> parsePptx(file, displayName, workDir)
            FileFormatKind.PPT -> LegacyOfficeParser.parsePpt(file, displayName, workDir)
            FileFormatKind.TEXT -> parseText(file, displayName)
            else -> error("Unsupported file format: $displayName")
        }
    }

    private fun isOpenDocument(file: File): Boolean = runCatching {
        val head = ByteArray(4)
        if (file.inputStream().use { it.read(head) } < 4 || !LegacyOfficeParser.isZip(head)) return false
        ZipFile(file).use { it.getEntry("content.xml") != null && it.getEntry("mimetype") != null }
    }.getOrDefault(false)

    private fun parseOpenDocument(file: File, displayName: String, kindHint: FileFormatKind): ParsedFilePreview {
        ZipFile(file).use { zip ->
            val mt = zip.getEntry("mimetype")?.let { e ->
                zip.getInputStream(e).bufferedReader().use { it.readText().lowercase() }
            }.orEmpty()
            val xmlEntry = zip.getEntry("content.xml") ?: error("Invalid OpenDocument file")
            val isSheet = mt.contains("spreadsheet") || kindHint == FileFormatKind.XLS || kindHint == FileFormatKind.XLSX
            val isPres = mt.contains("presentation") || kindHint == FileFormatKind.PPT || kindHint == FileFormatKind.PPTX

            if (isSheet) {
                val sheets = mutableListOf<ParsedSheet>()
                zip.getInputStream(xmlEntry).use { ins ->
                    val parser = newXmlParser(ins)
                    var curRows = mutableListOf<List<String>>()
                    var curSheetName = "Sheet 1"
                    var curRow = mutableListOf<String>()
                    val buf = StringBuilder()
                    var inP = false
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        val name = parser.name?.substringAfter(':') ?: ""
                        when (event) {
                            XmlPullParser.START_TAG -> when (name) {
                                "table" -> {
                                    curRows = mutableListOf()
                                    curSheetName = parser.getAttributeValue(null, "table:name")
                                        ?: parser.getAttributeValue(null, "name") ?: "Sheet ${sheets.size + 1}"
                                }
                                "table-row" -> curRow = mutableListOf()
                                "p" -> { inP = true; buf.clear() }
                            }
                            XmlPullParser.TEXT -> if (inP) buf.append(parser.text)
                            XmlPullParser.END_TAG -> when (name) {
                                "p" -> { inP = false; curRow.add(buf.toString().trim()) }
                                "table-row" -> if (curRow.any { it.isNotBlank() }) curRows.add(curRow)
                                "table" -> sheets.add(ParsedSheet(curSheetName, curRows))
                            }
                        }
                        event = parser.next()
                    }
                }
                val totalRows = sheets.sumOf { it.rows.size }
                return ParsedFilePreview(
                    kind = FileFormatKind.XLS,
                    fileName = displayName,
                    cachedPath = file.absolutePath,
                    summary = "${sheets.size} sheet(s) · $totalRows row(s)",
                    plainText = sheets.joinToString("\n\n") { s -> "=== ${s.name} ===\n" + s.rows.joinToString("\n") { it.joinToString(", ") } },
                    sheets = sheets
                )
            }

            if (isPres) {
                val slides = mutableListOf<ParsedSlide>()
                zip.getInputStream(xmlEntry).use { ins ->
                    val parser = newXmlParser(ins)
                    var inPage = false
                    var inP = false
                    var curLines = mutableListOf<String>()
                    val buf = StringBuilder()
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        val name = parser.name?.substringAfter(':') ?: ""
                        when (event) {
                            XmlPullParser.START_TAG -> when (name) {
                                "page" -> { inPage = true; curLines = mutableListOf() }
                                "p" -> if (inPage) { inP = true; buf.clear() }
                            }
                            XmlPullParser.TEXT -> if (inP) buf.append(parser.text)
                            XmlPullParser.END_TAG -> when (name) {
                                "p" -> if (inP) {
                                    inP = false
                                    buf.toString().trim().takeIf { it.isNotEmpty() }?.let { curLines.add(it) }
                                }
                                "page" -> {
                                    inPage = false
                                    val t = curLines.firstOrNull() ?: "Slide ${slides.size + 1}"
                                    slides.add(ParsedSlide(slides.size + 1, t, curLines.drop(1)))
                                }
                            }
                        }
                        event = parser.next()
                    }
                }
                return ParsedFilePreview(
                    kind = FileFormatKind.PPT,
                    fileName = displayName,
                    cachedPath = file.absolutePath,
                    summary = "${slides.size} slide(s)",
                    plainText = slides.joinToString("\n\n") { s -> "--- Slide ${s.index}: ${s.title} ---\n" + s.bullets.joinToString("\n") { "• $it" } },
                    slides = slides
                )
            }

            // ODT document
            val paras = mutableListOf<Pair<String, Boolean>>()
            zip.getInputStream(xmlEntry).use { ins ->
                val parser = newXmlParser(ins)
                var inText = false
                var isH = false
                val buf = StringBuilder()
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    val name = parser.name?.substringAfter(':') ?: ""
                    when (event) {
                        XmlPullParser.START_TAG -> if (name == "p" || name == "h") {
                            inText = true; isH = name == "h"; buf.clear()
                        }
                        XmlPullParser.TEXT -> if (inText) buf.append(parser.text)
                        XmlPullParser.END_TAG -> if ((name == "p" || name == "h") && inText) {
                            inText = false
                            buf.toString().trim().takeIf { it.isNotEmpty() }?.let { paras.add(it to isH) }
                        }
                    }
                    event = parser.next()
                }
            }
            val plain = paras.joinToString("\n\n") { it.first }
            return ParsedFilePreview(
                kind = FileFormatKind.DOC,
                fileName = displayName,
                cachedPath = file.absolutePath,
                summary = "${paras.size} paragraph(s)",
                plainText = plain,
                paragraphs = paras
            )
        }
    }

    // ---------------------------------------------------------------------
    // SVG Vector -> crisp raster PNG / JPG / A4
    // ---------------------------------------------------------------------
    private fun parseSvg(file: File, displayName: String, workDir: File): ParsedFilePreview {
        val svgText = file.readText()
        val svg = SVG.getFromInputStream(ByteArrayInputStream(svgText.toByteArray(Charsets.UTF_8)))
        val vw = svg.documentWidth.takeIf { it > 0 } ?: svg.documentViewBox?.width() ?: 1200f
        val vh = svg.documentHeight.takeIf { it > 0 } ?: svg.documentViewBox?.height() ?: 1200f
        val previewMax = 1000f
        val scale = previewMax / max(vw, vh)
        val pw = (vw * scale).toInt().coerceIn(200, 1400)
        val ph = (vh * scale).toInt().coerceIn(200, 1400)
        svg.setDocumentWidth(pw.toFloat())
        svg.setDocumentHeight(ph.toFloat())
        val bmp = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        svg.renderToCanvas(canvas)
        val prevFile = File(workDir, "svg_prev_${System.currentTimeMillis()}.png")
        ImageProcessor.savePng(bmp, prevFile)
        bmp.recycle()
        return ParsedFilePreview(
            kind = FileFormatKind.SVG,
            fileName = displayName,
            cachedPath = file.absolutePath,
            summary = "Vector SVG · ${vw.toInt()}×${vh.toInt()} base units",
            svgPreviewPath = prevFile.absolutePath
        )
    }

    fun renderSvgHighRes(svgPath: String, maxDim: Int = 2800, transparentBg: Boolean = false): Bitmap {
        val svgText = File(svgPath).readText()
        val svg = SVG.getFromInputStream(ByteArrayInputStream(svgText.toByteArray(Charsets.UTF_8)))
        val vw = svg.documentWidth.takeIf { it > 0 } ?: svg.documentViewBox?.width() ?: 1200f
        val vh = svg.documentHeight.takeIf { it > 0 } ?: svg.documentViewBox?.height() ?: 1200f
        val scale = maxDim.toFloat() / max(vw, vh)
        val w = (vw * scale).toInt().coerceIn(400, maxDim)
        val h = (vh * scale).toInt().coerceIn(400, maxDim)
        svg.setDocumentWidth(w.toFloat())
        svg.setDocumentHeight(h.toFloat())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        if (!transparentBg) canvas.drawColor(Color.WHITE)
        svg.renderToCanvas(canvas)
        return bmp
    }

    // ---------------------------------------------------------------------
    // Word (.docx) — TRUE styled A4 page canvas renderer!
    // ---------------------------------------------------------------------
    private fun parseDocx(file: File, displayName: String, workDir: File): ParsedFilePreview {
        val rendered = DocxCanvasRenderer.renderDocument(file, workDir)
        val words = rendered.plainText.split(Regex("\\s+")).count { it.isNotBlank() }
        return ParsedFilePreview(
            kind = FileFormatKind.DOCX,
            fileName = displayName,
            cachedPath = file.absolutePath,
            summary = "${rendered.pagePaths.size} page(s) · $words words",
            plainText = rendered.plainText,
            paragraphs = rendered.paragraphs,
            renderedPagePaths = rendered.pagePaths
        )
    }

    // ---------------------------------------------------------------------
    // Excel (.xlsx) OOXML reader (multi-sheet + TRUE styles/widths/merges!)
    // ---------------------------------------------------------------------
    private fun parseXlsx(file: File, displayName: String): ParsedFilePreview {
        val sheets = mutableListOf<ParsedSheet>()
        ZipFile(file).use { zip ->
            val sharedStrings = readSharedStrings(zip)
            val cellXfs = XlsxStyleParser.loadCellXfs(zip)
            val wbRels = readRelsMap(zip, "xl/_rels/workbook.xml.rels", "xl/")
            val sheetDefs = readWorkbookSheetDefs(zip, wbRels)
            val sheetEntries = if (sheetDefs.isNotEmpty()) {
                sheetDefs.mapNotNull { (sName, path) ->
                    zip.getEntry(path)?.let { sName to it }
                }
            } else {
                val names = readWorkbookSheetNames(zip)
                zip.entries().asSequence()
                    .filter { it.name.lowercase().matches(Regex("xl/worksheets/sheet\\d+\\.xml")) }
                    .sortedBy { it.name.filter(Char::isDigit).toIntOrNull() ?: 0 }
                    .mapIndexed { idx, e -> (names.getOrNull(idx) ?: "Sheet ${idx + 1}") to e }
                    .toList()
            }

            sheetEntries.forEach { (sName, entry) ->
                val rawRowsByIdx = sortedMapOf<Int, MutableList<Triple<Int, String, Int?>>>()
                val colWidthMap = mutableMapOf<Int, Float>()
                val mergedRanges = mutableListOf<MergedCellRange>()

                zip.getInputStream(entry).use { ins ->
                    val parser = newXmlParser(ins)
                    var inCell = false
                    var cellType = ""
                    var cellRef = ""
                    var cellStyleIdx: Int? = null
                    var curRowIdx = 0
                    var nextAutoRow = 0
                    var fallbackCol = 0
                    var inVal = false
                    val valBuf = StringBuilder()
                    var currentRow = mutableListOf<Triple<Int, String, Int?>>()
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        val name = parser.name?.substringAfter(':') ?: ""
                        when (event) {
                            XmlPullParser.START_TAG -> {
                                when (name) {
                                    "col" -> {
                                        val cMin = (OoxmlTheme.attr(parser, "min")?.toIntOrNull() ?: 1) - 1
                                        val cMax = (OoxmlTheme.attr(parser, "max")?.toIntOrNull() ?: cMin + 1) - 1
                                        val w = OoxmlTheme.attr(parser, "width")?.toFloatOrNull()
                                        if (w != null && w > 0f) {
                                            for (ci in cMin.coerceAtLeast(0)..cMax.coerceAtMost(24)) {
                                                colWidthMap[ci] = w.coerceIn(5f, 45f)
                                            }
                                        }
                                    }
                                    "mergeCell" -> {
                                        OoxmlTheme.attr(parser, "ref")?.let { ref ->
                                            XlsxStyleParser.parseMergeRef(ref)?.let { mergedRanges.add(it) }
                                        }
                                    }
                                    "row" -> {
                                        currentRow = mutableListOf()
                                        fallbackCol = 0
                                        curRowIdx = (OoxmlTheme.attr(parser, "r")?.toIntOrNull()?.minus(1)) ?: nextAutoRow
                                        nextAutoRow = curRowIdx + 1
                                    }
                                    "c" -> {
                                        inCell = true
                                        cellType = OoxmlTheme.attr(parser, "t") ?: ""
                                        cellRef = OoxmlTheme.attr(parser, "r") ?: ""
                                        cellStyleIdx = OoxmlTheme.attr(parser, "s")?.toIntOrNull()
                                        valBuf.clear()
                                    }
                                    "v", "t" -> if (inCell) inVal = true
                                }
                            }
                            XmlPullParser.TEXT -> if (inCell && inVal) valBuf.append(parser.text)
                            XmlPullParser.END_TAG -> {
                                when (name) {
                                    "v", "t" -> inVal = false
                                    "c" -> {
                                        val raw = valBuf.toString().trim()
                                        val resolved = when (cellType) {
                                            "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                                            "b" -> if (raw == "1") "TRUE" else if (raw == "0") "FALSE" else raw
                                            else -> raw
                                        }
                                        val colIdx = if (cellRef.isNotBlank()) colLettersToIndex(cellRef) else fallbackCol
                                        fallbackCol = colIdx + 1
                                        currentRow.add(Triple(colIdx, resolved, cellStyleIdx))
                                        inCell = false
                                    }
                                    "row" -> {
                                        if (currentRow.any { it.second.isNotBlank() || (it.third != null && cellXfs.getOrNull(it.third!!)?.bgColor != null) }) {
                                            rawRowsByIdx[curRowIdx] = currentRow
                                        }
                                    }
                                }
                            }
                        }
                        event = parser.next()
                    }
                }

                // Compact rows while keeping style & merged-range indices exact!
                val maxCol = rawRowsByIdx.values.flatMap { it.map { t -> t.first } }.maxOrNull()?.coerceAtMost(24) ?: 0
                val rows = mutableListOf<List<String>>()
                val styleMap = mutableMapOf<Pair<Int, Int>, CellStyleInfo>()
                val rowRemap = mutableMapOf<Int, Int>()

                rawRowsByIdx.entries.take(600).forEachIndexed { compactR, (origR, cells) ->
                    rowRemap[origR] = compactR
                    val arr = MutableList(maxCol + 1) { "" }
                    cells.forEach { (ci, v, sIdx) ->
                        if (ci in arr.indices) {
                            arr[ci] = v
                            sIdx?.let { cellXfs.getOrNull(it) }?.let { st ->
                                styleMap[compactR to ci] = st
                            }
                        }
                    }
                    rows.add(arr)
                }
                val remappedMerges = mergedRanges.mapNotNull { mr ->
                    val nr1 = rowRemap[mr.r1] ?: return@mapNotNull null
                    val nr2 = rowRemap[mr.r2] ?: nr1
                    MergedCellRange(nr1, mr.c1, nr2, mr.c2)
                }
                val colWidths = List(maxCol + 1) { c -> colWidthMap[c] ?: 13f }
                sheets.add(ParsedSheet(sName, rows, styleMap, colWidths, remappedMerges))
            }
        }
        val totalRows = sheets.sumOf { it.rows.size }
        val plain = sheets.joinToString("\n\n") { s ->
            "=== ${s.name} ===\n" + s.rows.joinToString("\n") { it.joinToString(", ") }
        }
        return ParsedFilePreview(
            kind = FileFormatKind.XLSX,
            fileName = displayName,
            cachedPath = file.absolutePath,
            summary = "${sheets.size} sheet(s) · $totalRows row(s)",
            plainText = plain,
            sheets = sheets
        )
    }

    private fun readSharedStrings(zip: ZipFile): List<String> {
        val entry = zip.getEntry("xl/sharedStrings.xml") ?: return emptyList()
        val list = mutableListOf<String>()
        zip.getInputStream(entry).use { ins ->
            val parser = newXmlParser(ins)
            var inSi = false
            var inT = false
            val buf = StringBuilder()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                val name = parser.name?.substringAfter(':') ?: ""
                when (event) {
                    XmlPullParser.START_TAG -> {
                        if (name == "si") { inSi = true; buf.clear() }
                        else if (name == "t" && inSi) inT = true
                    }
                    XmlPullParser.TEXT -> if (inSi && inT) buf.append(parser.text)
                    XmlPullParser.END_TAG -> {
                        if (name == "t") inT = false
                        else if (name == "si") { list.add(buf.toString()); inSi = false }
                    }
                }
                event = parser.next()
            }
        }
        return list
    }

    private fun readWorkbookSheetDefs(zip: ZipFile, relsMap: Map<String, String>): List<Pair<String, String>> {
        val entry = zip.getEntry("xl/workbook.xml") ?: return emptyList()
        val defs = mutableListOf<Pair<String, String>>()
        runCatching {
            zip.getInputStream(entry).use { ins ->
                val parser = newXmlParser(ins)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && (parser.name?.substringAfter(':') == "sheet")) {
                        val sName = parser.getAttributeValue(null, "name") ?: "Sheet ${defs.size + 1}"
                        val rId = parser.getAttributeValue(null, "r:id") ?: parser.getAttributeValue(null, "id")
                        val target = rId?.let { relsMap[it] }
                        if (target != null && target.lowercase().contains("worksheet")) {
                            defs.add(sName to target)
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return defs
    }

    private fun readRelsMap(zip: ZipFile, relsEntryPath: String, baseDir: String): Map<String, String> {
        val entry = zip.getEntry(relsEntryPath) ?: return emptyMap()
        val map = mutableMapOf<String, String>()
        runCatching {
            zip.getInputStream(entry).use { ins ->
                val parser = newXmlParser(ins)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && (parser.name?.substringAfter(':') == "Relationship")) {
                        val id = parser.getAttributeValue(null, "Id")
                        val rawTarget = parser.getAttributeValue(null, "Target").orEmpty()
                            .replace("\\", "/")
                            .replace("%20", " ")
                        if (id != null && rawTarget.isNotBlank()) {
                            val resolved = when {
                                rawTarget.startsWith("/") -> rawTarget.removePrefix("/")
                                rawTarget.startsWith("../") -> {
                                    val parent = baseDir.trimEnd('/').substringBeforeLast('/', "")
                                    val rel = rawTarget.removePrefix("../").removePrefix("./")
                                    if (parent.isEmpty()) rel else "$parent/$rel"
                                }
                                else -> baseDir + rawTarget.removePrefix("./")
                            }
                            map[id] = resolved
                        }
                    }
                    event = parser.next()
                }
            }
        }
        return map
    }

    private fun readWorkbookSheetNames(zip: ZipFile): List<String> {
        val entry = zip.getEntry("xl/workbook.xml") ?: return emptyList()
        val names = mutableListOf<String>()
        zip.getInputStream(entry).use { ins ->
            val parser = newXmlParser(ins)
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && (parser.name?.substringAfter(':') == "sheet")) {
                    parser.getAttributeValue(null, "name")?.let { names.add(it) }
                }
                event = parser.next()
            }
        }
        return names
    }

    private fun colLettersToIndex(ref: String): Int {
        var idx = 0
        for (ch in ref) {
            if (ch.isLetter()) {
                idx = idx * 26 + (ch.uppercaseChar() - 'A' + 1)
            } else break
        }
        return (idx - 1).coerceAtLeast(0)
    }

    // ---------------------------------------------------------------------
    // CSV / TSV reader
    // ---------------------------------------------------------------------
    private fun parseCsv(file: File, displayName: String): ParsedFilePreview {
        val text = file.readText()
        val delim = if (displayName.endsWith(".tsv", ignoreCase = true)) '\t' else ','
        val rows = text.lines()
            .filter { it.isNotBlank() }
            .take(500)
            .map { parseCsvLine(it, delim) }
        val sheet = ParsedSheet(displayName.substringBeforeLast('.'), rows)
        return ParsedFilePreview(
            kind = FileFormatKind.CSV,
            fileName = displayName,
            cachedPath = file.absolutePath,
            summary = "${rows.size} row(s) · ${rows.maxOfOrNull { it.size } ?: 0} col(s)",
            plainText = text,
            sheets = listOf(sheet)
        )
    }

    private fun parseCsvLine(line: String, delim: Char): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"'); i++
                    } else inQuotes = !inQuotes
                }
                ch == delim && !inQuotes -> {
                    out.add(cur.toString().trim()); cur.clear()
                }
                else -> cur.append(ch)
            }
            i++
        }
        out.add(cur.toString().trim())
        return out
    }

    // ---------------------------------------------------------------------
    // PowerPoint (.pptx) — TRUE coordinate DrawingML canvas renderer!
    // ---------------------------------------------------------------------
    private fun parsePptx(file: File, displayName: String, workDir: File): ParsedFilePreview {
        val rendered = PptxCanvasRenderer.renderPresentation(file, workDir, outWidthPx = 1600)
        val slides = rendered.map { rs ->
            ParsedSlide(
                index = rs.index,
                title = rs.title,
                bullets = rs.plainText.lines().drop(1).filter { it.isNotBlank() },
                embeddedImagePaths = listOf(rs.imagePath)
            )
        }
        val plain = rendered.joinToString("\n\n") { rs ->
            "--- Slide ${rs.index}: ${rs.title} ---\n${rs.plainText}"
        }
        return ParsedFilePreview(
            kind = FileFormatKind.PPTX,
            fileName = displayName,
            cachedPath = file.absolutePath,
            summary = "${rendered.size} slide(s) · True Layout",
            plainText = plain,
            slides = slides,
            renderedPagePaths = rendered.map { it.imagePath }
        )
    }

    // ---------------------------------------------------------------------
    // Plain Text / Markdown reader
    // ---------------------------------------------------------------------
    private fun parseText(file: File, displayName: String): ParsedFilePreview {
        val raw = file.readText()
        val text = if (displayName.endsWith(".html", true) || displayName.endsWith(".htm", true)) {
            LegacyOfficeParser.stripHtml(raw)
        } else raw
        val paras = text.lines()
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }
            .map { line ->
                val isH = line.startsWith("#") || (line.length < 48 && line.endsWith(":"))
                line.removePrefix("#").removePrefix("#").removePrefix("#").trim() to isH
            }
        return ParsedFilePreview(
            kind = FileFormatKind.TEXT,
            fileName = displayName,
            cachedPath = file.absolutePath,
            summary = "${text.lines().size} line(s) · ${text.length} chars",
            plainText = text,
            paragraphs = paras
        )
    }

    // ---------------------------------------------------------------------
    // Renderers -> High-Res Crisp Bitmaps (for Dayscanner Documents & PDF!)
    // ---------------------------------------------------------------------
    fun renderParagraphPages(paragraphs: List<Pair<String, Boolean>>, docTitle: String): List<Bitmap> {
        val w = 1654
        val h = 2339
        val margin = 120f
        val maxW = w - margin * 2
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#083344")
            textSize = 46f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#007E8F")
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 29f
        }
        val pages = mutableListOf<Bitmap>()
        var bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        var canvas = Canvas(bmp).also { it.drawColor(Color.WHITE) }
        var y = margin + 40f

        canvas.drawText(docTitle.take(44), margin, y, titlePaint)
        y += 30f
        canvas.drawLine(margin, y, w - margin, y, Paint().apply { color = Color.parseColor("#00C2D1"); strokeWidth = 4f })
        y += 60f

        fun newPage() {
            pages.add(bmp)
            bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            canvas = Canvas(bmp).also { it.drawColor(Color.WHITE) }
            y = margin + 30f
        }

        paragraphs.forEach { (text, isH) ->
            val p = if (isH) headingPaint else bodyPaint
            val lineH = if (isH) 50f else 42f
            val wrapped = wrapText(text, p, maxW)
            if (isH && y + lineH * 2 > h - margin) newPage()
            wrapped.forEach { line ->
                if (y + lineH > h - margin) newPage()
                canvas.drawText(line, margin, y, p)
                y += lineH
            }
            y += if (isH) 14f else 22f
        }
        pages.add(bmp)
        return pages
    }

    fun renderSheetToPages(sheet: ParsedSheet): List<Bitmap> {
        if (sheet.rows.isEmpty()) return emptyList()
        val w = 2339 // Landscape A4 crisp!
        val h = 1654
        val margin = 72f
        val cols = sheet.rows.maxOf { it.size }.coerceIn(1, 14)
        val weights = if (sheet.colWidths.size >= cols) sheet.colWidths.take(cols)
        else List(cols) { 13f }
        val wSum = weights.sum().takeIf { it > 0f } ?: (cols * 13f)
        val tableW = w - margin * 2
        val colPx = weights.map { (it / wSum) * tableW }
        val rowH = 54f
        val rowsPerPage = ((h - margin * 2 - 90f) / rowH).toInt().coerceAtLeast(1)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#083344"); textSize = 36f; isFakeBoldText = true
        }
        val linePaint = Paint().apply { color = Color.parseColor("#CBD5E1"); strokeWidth = 1.6f }
        val cellText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B"); textSize = 21f
        }
        val hasStyles = sheet.cellStyles.isNotEmpty()
        val chunks = sheet.rows.chunked(rowsPerPage)

        return chunks.mapIndexed { pageIdx, chunk ->
            val rowOffset = pageIdx * rowsPerPage
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp).also { it.drawColor(Color.WHITE) }
            canvas.drawText("${sheet.name}  (Page ${pageIdx + 1}/${chunks.size})", margin, margin + 28f, titlePaint)
            var y = margin + 62f

            chunk.forEachIndexed { localR, row ->
                val absR = rowOffset + localR
                var x = margin
                for (c in 0 until cols) {
                    val cw = colPx[c]
                    val st = sheet.cellStyles[absR to c]
                    val bg = st?.bgColor ?: when {
                        !hasStyles && absR == 0 -> Color.parseColor("#00899D")
                        !hasStyles && localR % 2 == 1 -> Color.parseColor("#F0FAFC")
                        else -> Color.WHITE
                    }
                    canvas.drawRect(x, y, x + cw, y + rowH, Paint().apply { color = bg })
                    val fg = st?.textColor ?: if (!hasStyles && absR == 0) Color.WHITE else Color.parseColor("#1E293B")
                    cellText.color = fg
                    cellText.isFakeBoldText = st?.bold ?: (!hasStyles && absR == 0)
                    val txt = clipText(row.getOrNull(c).orEmpty(), cellText, cw - 16f)
                    val tx = when (st?.alignH) {
                        "center" -> x + (cw - cellText.measureText(txt)) / 2f
                        "right" -> x + cw - cellText.measureText(txt) - 8f
                        else -> x + 8f
                    }
                    canvas.drawText(txt, tx, y + 35f, cellText)
                    canvas.drawLine(x, y, x, y + rowH, linePaint)
                    x += cw
                }
                canvas.drawLine(margin, y + rowH, w - margin, y + rowH, linePaint)
                y += rowH
            }
            canvas.drawRect(margin, margin + 62f, w - margin, y, Paint().apply {
                color = Color.parseColor("#94A3B8"); style = Paint.Style.STROKE; strokeWidth = 2f
            })
            bmp
        }
    }

    fun renderSlidesToPages(slides: List<ParsedSlide>): List<Bitmap> {
        val w = 1920
        val h = 1080 // crisp 16:9 slide!
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#083344"); textSize = 54f; isFakeBoldText = true
        }
        val bulletPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B"); textSize = 32f
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00899D"); textSize = 24f; isFakeBoldText = true
        }

        return slides.map { s ->
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp).also { it.drawColor(Color.WHITE) }
            // Crisp cyan top accent bar
            canvas.drawRect(0f, 0f, w.toFloat(), 14f, Paint().apply { color = Color.parseColor("#00B4CC") })
            canvas.drawText("Slide ${s.index}", 84f, 80f, badgePaint)

            val validImgs = s.embeddedImagePaths.filter { File(it).exists() }.take(4)
            val textMaxW = if (validImgs.isNotEmpty()) w * 0.48f else (w - 168f)

            var y = 160f
            wrapText(s.title, titlePaint, textMaxW).take(3).forEach { line ->
                canvas.drawText(line, 84f, y, titlePaint)
                y += 68f
            }
            y += 28f
            s.bullets.forEach { b ->
                wrapText("• $b", bulletPaint, textMaxW).forEach { line ->
                    if (y < h - 70f) {
                        canvas.drawText(line, 96f, y, bulletPaint)
                        y += 46f
                    }
                }
                y += 12f
            }

            if (validImgs.isNotEmpty()) {
                val area = RectF(w * 0.54f, 110f, w - 70f, h - 70f)
                val cols = if (validImgs.size > 1) 2 else 1
                val rows = if (validImgs.size > 2) 2 else 1
                val gap = 22f
                val cellW = (area.width() - gap * (cols - 1)) / cols
                val cellH = (area.height() - gap * (rows - 1)) / rows
                validImgs.forEachIndexed { idx, path ->
                    val r = idx / cols
                    val c = idx % cols
                    val dst = RectF(
                        area.left + c * (cellW + gap),
                        area.top + r * (cellH + gap),
                        area.left + c * (cellW + gap) + cellW,
                        area.top + r * (cellH + gap) + cellH
                    )
                    BitmapFactory.decodeFile(path)?.let { img ->
                        val sc = min(dst.width() / img.width, dst.height() / img.height)
                        val dw = img.width * sc
                        val dh = img.height * sc
                        canvas.drawBitmap(
                            img, null,
                            RectF(dst.centerX() - dw / 2f, dst.centerY() - dh / 2f, dst.centerX() + dw / 2f, dst.centerY() + dh / 2f),
                            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        )
                        img.recycle()
                    }
                }
            }
            bmp
        }
    }

    /**
     * Exports ANY Dayscanner ScanDocument into a genuine, valid Microsoft Word (.docx)
     * file containing its title, extracted OCR text, and embedded page images!
     */
    fun exportDocumentToDocx(doc: ScanDocument, outputFile: File): File {
        outputFile.parentFile?.mkdirs()
        val imgFiles = doc.pages.mapIndexedNotNull { idx, p ->
            File(p.processedPath).takeIf { it.exists() }?.let { f -> "image${idx + 1}.jpg" to f }
        }
        ZipOutputStream(FileOutputStream(outputFile)).use { zip ->
            fun putText(entryName: String, content: String) {
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            putText(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Default Extension="jpg" ContentType="image/jpeg"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""
            )
            putText(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""
            )
            val relsBody = buildString {
                imgFiles.forEachIndexed { i, (name, _) ->
                    append("""  <Relationship Id="rImg${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/$name"/>""" + "\n")
                }
            }
            putText(
                "word/_rels/document.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
$relsBody</Relationships>"""
            )

            // Embed JPEG images into word/media/
            imgFiles.forEach { (name, f) ->
                zip.putNextEntry(ZipEntry("word/media/$name"))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }

            // Build word/document.xml with title + OCR text + page images
            val docBody = buildString {
                append(docxPara(doc.title, bold = true, sizeHalfPt = 36))
                doc.pages.forEachIndexed { idx, p ->
                    append(docxPara("Page ${idx + 1}", bold = true, sizeHalfPt = 24))
                    val imgName = "image${idx + 1}.jpg"
                    if (imgFiles.any { it.first == imgName }) {
                        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(p.processedPath, b)
                        val cx = 5400000L // ~5.9 in wide in EMUs
                        val cy = if (b.outWidth > 0) (cx * b.outHeight / b.outWidth).coerceIn(1000000L, 7600000L) else 7000000L
                        append(docxImagePara("rImg${idx + 1}", idx + 1, imgName, cx, cy))
                    }
                    if (p.ocrText.isNotBlank()) {
                        p.ocrText.lines().filter { it.isNotBlank() }.forEach { line ->
                            append(docxPara(line, bold = false, sizeHalfPt = 22))
                        }
                    }
                }
            }
            putText(
                "word/document.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
            xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
            xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
            xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">
  <w:body>
$docBody
    <w:sectPr><w:pgSz w:w="11906" w:h="16838"/></w:sectPr>
  </w:body>
</w:document>"""
            )
        }
        return outputFile
    }

    private fun xmlEscape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun docxPara(text: String, bold: Boolean, sizeHalfPt: Int): String {
        val bTag = if (bold) "<w:b/>" else ""
        return """    <w:p><w:r><w:rPr>$bTag<w:sz w:val="$sizeHalfPt"/></w:rPr><w:t xml:space="preserve">${xmlEscape(text)}</w:t></w:r></w:p>""" + "\n"
    }

    private fun docxImagePara(rId: String, docPrId: Int, name: String, cx: Long, cy: Long): String =
        """    <w:p><w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0">
      <wp:extent cx="$cx" cy="$cy"/><wp:docPr id="$docPrId" name="$name"/>
      <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
        <pic:pic><pic:nvPicPr><pic:cNvPr id="$docPrId" name="$name"/><pic:cNvPicPr/></pic:nvPicPr>
        <pic:blipFill><a:blip r:embed="$rId"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>
        <pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
        <a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>
      </a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>""" + "\n"

    private fun newXmlParser(ins: InputStream): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        return factory.newPullParser().apply { setInput(ins, "UTF-8") }
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.split(" ")
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = candidate
            } else {
                if (current.isNotEmpty()) lines.add(current)
                current = word
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        return if (lines.isEmpty()) listOf("") else lines
    }

    private fun clipText(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) end--
        return text.substring(0, end) + "…"
    }
}
