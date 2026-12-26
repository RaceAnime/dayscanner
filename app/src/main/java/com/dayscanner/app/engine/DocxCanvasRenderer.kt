package com.dayscanner.app.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import org.w3c.dom.Element
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile
import kotlin.math.roundToInt

/**
 * DOM-backed OOXML Word (.docx) A4 Page Canvas Renderer.
 * Built on Android's native DocumentBuilderFactory — ZERO XmlPullParser depth bugs possible!
 * Renders real formatted A4 pages with styles, per-run font sizes, bold/italic/underline,
 * colors, highlights, alignment, shading, bullets, embedded images, tables, and page breaks.
 */
object DocxCanvasRenderer {

    private const val PAGE_W = 1240
    private const val PAGE_H = 1754
    private const val MARGIN_X = 86f
    private const val MARGIN_Y = 82f
    private const val PT_TO_PX = 150f / 72f

    private data class StyleDef(
        val sizePt: Float? = null,
        val bold: Boolean? = null,
        val italic: Boolean? = null,
        val color: Int? = null,
        val spaceAfterPt: Float? = null,
        val spaceBeforePt: Float? = null
    )

    private data class WRun(
        val text: String,
        val sizePt: Float,
        val bold: Boolean,
        val italic: Boolean,
        val underline: Boolean,
        val color: Int,
        val highlight: Int? = null
    )

    private sealed class DocBlock {
        data class Para(
            val align: String = "left",
            val spaceBeforePt: Float = 0f,
            val spaceAfterPt: Float = 6f,
            val shadingBg: Int? = null,
            val isBullet: Boolean = false,
            val indentLevel: Int = 0,
            val pageBreakBefore: Boolean = false,
            val runs: List<WRun> = emptyList(),
            val imageZipPaths: List<Pair<String, Float>> = emptyList()
        ) : DocBlock()

        data class Table(
            val colWeights: List<Float>,
            val rows: List<List<TableCell>>
        ) : DocBlock()
    }

    private data class TableCell(
        val text: String,
        val bgColor: Int? = null,
        val bold: Boolean = false,
        val textColor: Int = Color.parseColor("#1E293B")
    )

    data class RenderedDoc(
        val pagePaths: List<String>,
        val plainText: String,
        val paragraphs: List<Pair<String, Boolean>>
    )

    fun renderDocument(docxFile: File, workDir: File): RenderedDoc {
        workDir.mkdirs()
        val stamp = System.currentTimeMillis()
        val blocks = mutableListOf<DocBlock>()
        val textParas = mutableListOf<Pair<String, Boolean>>()

        ZipFile(docxFile).use { zip ->
            val scheme = OoxmlTheme.loadThemeColors(zip, "word/theme/theme1.xml")
            val rels = OoxmlTheme.readRels(zip, "word/_rels/document.xml.rels", "word")
            val styles = readStyles(zip, scheme)
            val docDom = OoxmlTheme.parseDom(zip, "word/document.xml") ?: error("Invalid DOCX file")
            val body = OoxmlTheme.firstDescendant(docDom.documentElement, "body") ?: docDom.documentElement

            OoxmlTheme.childElements(body).forEach { el ->
                when (OoxmlTheme.localName(el)) {
                    "p" -> {
                        val blk = parseParagraph(el, styles, rels, scheme)
                        if (blk != null) {
                            blocks.add(blk)
                            val txt = blk.runs.joinToString("") { it.text }.trim()
                            if (txt.isNotEmpty()) {
                                val isH = blk.runs.any { it.sizePt >= 14f || (it.bold && txt.length < 72) }
                                textParas.add(txt to isH)
                            }
                        }
                    }
                    "tbl" -> {
                        val tbl = parseTable(el, styles, rels, scheme)
                        if (tbl.rows.isNotEmpty()) {
                            blocks.add(tbl)
                            tbl.rows.forEach { row ->
                                val line = row.joinToString(" | ") { it.text.replace('\n', ' ').trim() }
                                if (line.isNotBlank()) textParas.add(line to false)
                            }
                        }
                    }
                }
            }

            val pagePaths = paginateAndDraw(zip, blocks, workDir, stamp)
            val plain = textParas.joinToString("\n\n") { it.first }
            return RenderedDoc(pagePaths, plain, textParas)
        }
    }

    private fun readStyles(zip: ZipFile, scheme: Map<String, Int>): Map<String, StyleDef> {
        val map = mutableMapOf(
            "Title" to StyleDef(sizePt = 24f, bold = true, color = Color.parseColor("#0F172A"), spaceAfterPt = 10f),
            "Subtitle" to StyleDef(sizePt = 15f, italic = true, color = Color.parseColor("#475569"), spaceAfterPt = 8f),
            "Heading1" to StyleDef(sizePt = 18f, bold = true, color = Color.parseColor("#007E8F"), spaceBeforePt = 10f, spaceAfterPt = 5f),
            "Heading2" to StyleDef(sizePt = 15f, bold = true, color = Color.parseColor("#0F4C5C"), spaceBeforePt = 8f, spaceAfterPt = 4f),
            "Heading3" to StyleDef(sizePt = 13f, bold = true, color = Color.parseColor("#1E293B"), spaceBeforePt = 6f, spaceAfterPt = 3f)
        )
        val dom = OoxmlTheme.parseDom(zip, "word/styles.xml") ?: return map
        OoxmlTheme.childElements(dom.documentElement, "style").forEach { st ->
            val id = OoxmlTheme.attrLocal(st, "styleId") ?: return@forEach
            val base = map[id]
            val rPr = OoxmlTheme.firstChild(st, "rPr")
            val pPr = OoxmlTheme.firstChild(st, "pPr")
            val sz = rPr?.let { OoxmlTheme.firstChild(it, "sz") }?.let { OoxmlTheme.attrLocal(it, "val")?.toFloatOrNull()?.div(2f) }
            val b = rPr?.let { OoxmlTheme.firstChild(it, "b") }?.let { OoxmlTheme.attrLocal(it, "val") != "0" && OoxmlTheme.attrLocal(it, "val") != "false" }
            val it = rPr?.let { OoxmlTheme.firstChild(it, "i") }?.let { OoxmlTheme.attrLocal(it, "val") != "0" && OoxmlTheme.attrLocal(it, "val") != "false" }
            val col = rPr?.let { OoxmlTheme.firstChild(it, "color") }?.let { c ->
                OoxmlTheme.attrLocal(c, "val")?.takeIf { !it.equals("auto", true) }?.let { OoxmlTheme.parseHexColor(it) }
                    ?: OoxmlTheme.attrLocal(c, "themeColor")?.let { scheme[it] }
            }
            val sp = pPr?.let { OoxmlTheme.firstChild(it, "spacing") }
            val spA = sp?.let { OoxmlTheme.attrLocal(it, "after")?.toFloatOrNull()?.div(20f) }
            val spB = sp?.let { OoxmlTheme.attrLocal(it, "before")?.toFloatOrNull()?.div(20f) }
            map[id] = StyleDef(
                sizePt = sz ?: base?.sizePt,
                bold = b ?: base?.bold,
                italic = it ?: base?.italic,
                color = col ?: base?.color,
                spaceAfterPt = spA ?: base?.spaceAfterPt,
                spaceBeforePt = spB ?: base?.spaceBeforePt
            )
        }
        return map
    }

    private fun parseParagraph(
        pEl: Element,
        styles: Map<String, StyleDef>,
        rels: Map<String, Pair<String, String>>,
        scheme: Map<String, Int>
    ): DocBlock.Para? {
        val pPr = OoxmlTheme.firstChild(pEl, "pPr")
        val styleId = pPr?.let { OoxmlTheme.firstChild(it, "pStyle") }?.let { OoxmlTheme.attrLocal(it, "val") } ?: "Normal"
        val baseDef = styles[styleId] ?: StyleDef(sizePt = 11f, bold = false, italic = false, color = Color.parseColor("#1E293B"))

        val align = pPr?.let { OoxmlTheme.firstChild(it, "jc") }?.let { OoxmlTheme.attrLocal(it, "val") } ?: "left"
        val spacing = pPr?.let { OoxmlTheme.firstChild(it, "spacing") }
        val spaceBefore = spacing?.let { OoxmlTheme.attrLocal(it, "before")?.toFloatOrNull()?.div(20f) } ?: baseDef.spaceBeforePt ?: 0f
        val spaceAfter = spacing?.let { OoxmlTheme.attrLocal(it, "after")?.toFloatOrNull()?.div(20f) } ?: baseDef.spaceAfterPt ?: 6f
        val shadingBg = pPr?.let { OoxmlTheme.firstChild(it, "shd") }
            ?.let { OoxmlTheme.attrLocal(it, "fill") }
            ?.takeIf { !it.equals("auto", true) && !it.equals("FFFFFF", true) }
            ?.let { OoxmlTheme.parseHexColor(it) }
        val numPr = pPr?.let { OoxmlTheme.firstChild(it, "numPr") }
        val isBullet = numPr != null
        val indentLvl = numPr?.let { OoxmlTheme.firstChild(it, "ilvl") }?.let { OoxmlTheme.attrLocal(it, "val")?.toIntOrNull()?.coerceIn(0, 4) } ?: 0
        var pageBreakBefore = pPr?.let { OoxmlTheme.firstChild(it, "pageBreakBefore") }
            ?.let { OoxmlTheme.attrLocal(it, "val") != "0" && OoxmlTheme.attrLocal(it, "val") != "false" } ?: false

        val runs = mutableListOf<WRun>()
        val images = mutableListOf<Pair<String, Float>>()

        fun collectRun(rEl: Element) {
            val rPr = OoxmlTheme.firstChild(rEl, "rPr")
            val sz = rPr?.let { OoxmlTheme.firstChild(it, "sz") }?.let { OoxmlTheme.attrLocal(it, "val")?.toFloatOrNull()?.div(2f) } ?: baseDef.sizePt ?: 11f
            val bold = rPr?.let { OoxmlTheme.firstChild(it, "b") }?.let { OoxmlTheme.attrLocal(it, "val") != "0" && OoxmlTheme.attrLocal(it, "val") != "false" } ?: baseDef.bold ?: false
            val italic = rPr?.let { OoxmlTheme.firstChild(it, "i") }?.let { OoxmlTheme.attrLocal(it, "val") != "0" && OoxmlTheme.attrLocal(it, "val") != "false" } ?: baseDef.italic ?: false
            val underline = rPr?.let { OoxmlTheme.firstChild(it, "u") }?.let { OoxmlTheme.attrLocal(it, "val") != "none" } ?: false
            val color = rPr?.let { OoxmlTheme.firstChild(it, "color") }?.let { c ->
                OoxmlTheme.attrLocal(c, "val")?.takeIf { !it.equals("auto", true) }?.let { OoxmlTheme.parseHexColor(it) }
                    ?: OoxmlTheme.attrLocal(c, "themeColor")?.let { scheme[it] }
            } ?: baseDef.color ?: Color.parseColor("#1E293B")
            val highlight = rPr?.let { OoxmlTheme.firstChild(it, "highlight") }
                ?.let { mapHighlight(OoxmlTheme.attrLocal(it, "val").orEmpty()) }

            val buf = StringBuilder()
            OoxmlTheme.childElements(rEl).forEach { child ->
                when (OoxmlTheme.localName(child)) {
                    "t" -> buf.append(child.textContent.orEmpty())
                    "tab" -> buf.append("    ")
                    "br" -> if (OoxmlTheme.attrLocal(child, "type") == "page") pageBreakBefore = true else buf.append("\n")
                    "drawing", "pict" -> {
                        val blip = OoxmlTheme.firstDescendant(child, "blip")
                        if (blip != null) {
                            val attrs = blip.attributes
                            for (i in 0 until attrs.length) {
                                val an = attrs.item(i).nodeName.substringAfter(':').lowercase()
                                if (an == "embed" || an == "link") {
                                    rels[attrs.item(i).nodeValue]?.second?.let { images.add(it to 0.90f) }
                                }
                            }
                        }
                    }
                }
            }
            if (buf.isNotEmpty()) runs.add(WRun(buf.toString(), sz, bold, italic, underline, color, highlight))
        }

        // Handle normal runs, hyperlinks, smart tags, and inserted tracked changes
        OoxmlTheme.childElements(pEl).forEach { ch ->
            when (OoxmlTheme.localName(ch)) {
                "r" -> collectRun(ch)
                "hyperlink", "ins", "smartTag", "sdtContent" -> {
                    OoxmlTheme.childElements(ch, "r").forEach { collectRun(it) }
                }
                "sdt" -> {
                    OoxmlTheme.firstChild(ch, "sdtContent")?.let { sc ->
                        OoxmlTheme.childElements(sc, "r").forEach { collectRun(it) }
                    }
                }
            }
        }

        if (runs.isEmpty() && images.isEmpty() && !pageBreakBefore) return null
        return DocBlock.Para(align, spaceBefore, spaceAfter, shadingBg, isBullet, indentLvl, pageBreakBefore, runs, images)
    }

    private fun parseTable(
        tblEl: Element,
        styles: Map<String, StyleDef>,
        rels: Map<String, Pair<String, String>>,
        scheme: Map<String, Int>
    ): DocBlock.Table {
        val grid = OoxmlTheme.firstChild(tblEl, "tblGrid")
        val colWidths = grid?.let {
            OoxmlTheme.childElements(it, "gridCol").mapNotNull { c -> OoxmlTheme.attrLocal(c, "w")?.toFloatOrNull() }
        }.orEmpty()
        val rows = OoxmlTheme.childElements(tblEl, "tr").mapNotNull { tr ->
            val cells = OoxmlTheme.childElements(tr, "tc").map { tc ->
                val tcPr = OoxmlTheme.firstChild(tc, "tcPr")
                val bg = tcPr?.let { OoxmlTheme.firstChild(it, "shd") }
                    ?.let { OoxmlTheme.attrLocal(it, "fill") }
                    ?.takeIf { !it.equals("auto", true) }
                    ?.let { OoxmlTheme.parseHexColor(it) }
                val paras = OoxmlTheme.childElements(tc, "p").mapNotNull { parseParagraph(it, styles, rels, scheme) }
                val txt = paras.joinToString("\n") { p -> p.runs.joinToString("") { it.text }.trim() }.trim()
                val bold = paras.any { p -> p.runs.any { it.bold } }
                val col = paras.firstNotNullOfOrNull { p -> p.runs.firstOrNull()?.color } ?: Color.parseColor("#1E293B")
                TableCell(txt, bg, bold, col)
            }
            cells.takeIf { it.isNotEmpty() }
        }
        return DocBlock.Table(colWidths, rows)
    }

    private fun paginateAndDraw(
        zip: ZipFile,
        blocks: List<DocBlock>,
        workDir: File,
        stamp: Long
    ): List<String> {
        val outPaths = mutableListOf<String>()
        val maxW = PAGE_W - MARGIN_X * 2f
        val maxY = PAGE_H - MARGIN_Y
        var pageIdx = 1
        var bmp = Bitmap.createBitmap(PAGE_W, PAGE_H, Bitmap.Config.ARGB_8888)
        var canvas = Canvas(bmp).also { it.drawColor(Color.WHITE) }
        var y = MARGIN_Y

        fun flushPage() {
            val f = File(workDir, "docx_p_${stamp}_${pageIdx}.jpg")
            FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            bmp.recycle()
            outPaths.add(f.absolutePath)
            pageIdx++
            bmp = Bitmap.createBitmap(PAGE_W, PAGE_H, Bitmap.Config.ARGB_8888)
            canvas = Canvas(bmp).also { it.drawColor(Color.WHITE) }
            y = MARGIN_Y
        }

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1"); style = Paint.Style.STROKE; strokeWidth = 1.4f
        }

        blocks.forEach { blk ->
            when (blk) {
                is DocBlock.Para -> {
                    if (blk.pageBreakBefore && y > MARGIN_Y + 20f) flushPage()
                    y += (blk.spaceBeforePt * PT_TO_PX).coerceAtMost(40f)

                    if (blk.runs.isNotEmpty()) {
                        val indent = if (blk.isBullet) 30f + blk.indentLevel * 22f else blk.indentLevel * 22f
                        val availW = (maxW - indent).toInt().coerceAtLeast(80)
                        val maxPt = blk.runs.maxOfOrNull { it.sizePt } ?: 11f
                        val basePx = (maxPt * PT_TO_PX).coerceIn(16f, 64f)

                        val sb = SpannableStringBuilder()
                        if (blk.isBullet) {
                            val st = sb.length
                            sb.append("•  ")
                            sb.setSpan(ForegroundColorSpan(Color.parseColor("#007E8F")), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        blk.runs.forEach { r ->
                            val st = sb.length
                            sb.append(r.text)
                            val en = sb.length
                            if (en > st) {
                                val rPx = (r.sizePt * PT_TO_PX).coerceIn(14f, 64f).roundToInt()
                                sb.setSpan(ForegroundColorSpan(r.color), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                sb.setSpan(AbsoluteSizeSpan(rPx), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                val stCode = when {
                                    r.bold && r.italic -> Typeface.BOLD_ITALIC
                                    r.bold -> Typeface.BOLD
                                    r.italic -> Typeface.ITALIC
                                    else -> Typeface.NORMAL
                                }
                                if (stCode != Typeface.NORMAL) sb.setSpan(StyleSpan(stCode), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                if (r.underline) sb.setSpan(UnderlineSpan(), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                if (r.highlight != null) sb.setSpan(BackgroundColorSpan(r.highlight), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                        }
                        val align = when (blk.align) {
                            "center" -> Layout.Alignment.ALIGN_CENTER
                            "right", "end" -> Layout.Alignment.ALIGN_OPPOSITE
                            else -> Layout.Alignment.ALIGN_NORMAL
                        }
                        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = basePx }
                        val sl = StaticLayout.Builder.obtain(sb, 0, sb.length, tp, availW)
                            .setAlignment(align)
                            .setLineSpacing(0f, 1.18f)
                            .build()

                        if (y + sl.height > maxY && y > MARGIN_Y + 20f) flushPage()
                        if (blk.shadingBg != null) {
                            canvas.drawRect(
                                MARGIN_X + indent - 8f, y - 4f,
                                PAGE_W - MARGIN_X + 8f, y + sl.height + 6f,
                                Paint().apply { color = blk.shadingBg }
                            )
                        }
                        canvas.save()
                        canvas.translate(MARGIN_X + indent, y)
                        sl.draw(canvas)
                        canvas.restore()
                        y += sl.height
                    }

                    blk.imageZipPaths.forEach { (zPath, wFrac) ->
                        val entry = zip.getEntry(zPath) ?: return@forEach
                        val img = runCatching {
                            val bytes = zip.getInputStream(entry).use { it.readBytes() }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        }.getOrNull() ?: return@forEach
                        val drawW = maxW * wFrac.coerceIn(0.25f, 1f)
                        val drawH = (drawW * (img.height.toFloat() / img.width)).coerceAtMost(720f)
                        val finalW = drawH * (img.width.toFloat() / img.height)
                        if (y + drawH > maxY && y > MARGIN_Y + 20f) flushPage()
                        val left = MARGIN_X + (maxW - finalW) / 2f
                        canvas.drawBitmap(img, null, RectF(left, y + 8f, left + finalW, y + 8f + drawH), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                        img.recycle()
                        y += drawH + 18f
                    }
                    y += (blk.spaceAfterPt * PT_TO_PX).coerceIn(6f, 34f)
                }

                is DocBlock.Table -> {
                    val colCount = blk.rows.maxOfOrNull { it.size } ?: return@forEach
                    val weights = if (blk.colWeights.size >= colCount) blk.colWeights.take(colCount) else List(colCount) { 1f }
                    val wSum = weights.sum().takeIf { it > 0f } ?: colCount.toFloat()
                    val colPx = weights.map { (it / wSum) * maxW }
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 19f }

                    blk.rows.forEachIndexed { rIdx, row ->
                        val cellLayouts = List(colCount) { c ->
                            val cell = row.getOrNull(c) ?: TableCell("")
                            val cw = (colPx[c] - 16f).toInt().coerceAtLeast(24)
                            tp.color = cell.textColor
                            tp.isFakeBoldText = cell.bold || rIdx == 0
                            StaticLayout.Builder.obtain(cell.text, 0, cell.text.length, tp, cw).build()
                        }
                        val rowH = (cellLayouts.maxOfOrNull { it.height } ?: 24) + 18f
                        if (y + rowH > maxY && y > MARGIN_Y + 20f) flushPage()
                        var x = MARGIN_X
                        for (c in 0 until colCount) {
                            val cell = row.getOrNull(c) ?: TableCell("")
                            val cw = colPx[c]
                            val rect = RectF(x, y, x + cw, y + rowH)
                            val fillC = cell.bgColor ?: if (rIdx == 0) Color.parseColor("#E6F4F7") else Color.WHITE
                            canvas.drawRect(rect, Paint().apply { color = fillC })
                            canvas.drawRect(rect, borderPaint)
                            canvas.save()
                            canvas.translate(x + 8f, y + 9f)
                            cellLayouts[c].draw(canvas)
                            canvas.restore()
                            x += cw
                        }
                        y += rowH
                    }
                    y += 18f
                }
            }
        }
        val f = File(workDir, "docx_p_${stamp}_${pageIdx}.jpg")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        outPaths.add(f.absolutePath)
        return outPaths
    }

    private fun mapHighlight(name: String): Int? = when (name.lowercase()) {
        "yellow" -> Color.parseColor("#FEF08A")
        "green" -> Color.parseColor("#BBF7D0")
        "cyan" -> Color.parseColor("#A5F3FC")
        "magenta" -> Color.parseColor("#FBCFE8")
        "lightgray" -> Color.parseColor("#E2E8F0")
        else -> null
    }
}
