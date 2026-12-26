package com.dayscanner.app.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * True-coordinate OOXML DrawingML PowerPoint (.pptx) Canvas Renderer.
 * Renders slides at their exact presentation dimensions with:
 *  - Exact theme colors (theme1.xml + lumMod/lumOff/tint/shade)
 *  - Slide / Layout / Master background (solid, gradient, or image)
 *  - Placeholder geometry inheritance from slideLayout / slideMaster
 *  - Grouped shapes (p:grpSp) with proper chOff/chExt -> off/ext transforms
 *  - Preset geometries (rect, roundRect, ellipse, arrows, triangle, diamond, chevron, line)
 *  - Rich multi-run text (bold, italic, underline, inline run colors, align, anchor, bullets)
 *  - Exact positioned & cropped foreground images (p:pic + srcRect)
 *  - Tables (a:tbl) & SmartArt diagrams (ppt/diagrams/drawing*.xml)
 */
object PptxCanvasRenderer {

    private const val DEFAULT_SLD_W = 12192000f // 16:9 widescreen in EMUs
    private const val DEFAULT_SLD_H = 6858000f

    private data class Box(val x: Float, val y: Float, val w: Float, val h: Float, val rotDeg: Float = 0f)

    private data class RunStyle(
        val text: String,
        val color: Int,
        val sizePt: Float,
        val bold: Boolean,
        val italic: Boolean,
        val underline: Boolean
    )

    private data class ParaData(
        val align: String = "l",
        val bullet: String = "",
        val spaceBeforePt: Float = 0f,
        val spaceAfterPt: Float = 0f,
        val runs: MutableList<RunStyle> = mutableListOf()
    )

    private data class ShapeFill(
        val isNone: Boolean = false,
        val solidColor: Int? = null,
        val gradColors: IntArray? = null,
        val imageRelId: String? = null
    )

    private data class LineStyle(
        val isNone: Boolean = false,
        val color: Int = Color.TRANSPARENT,
        val widthEmu: Float = 0f
    )

    private data class TextBodyData(
        val anchor: String = "t",
        val lIns: Float = 91440f,
        val tIns: Float = 45720f,
        val rIns: Float = 91440f,
        val bIns: Float = 45720f,
        val paras: MutableList<ParaData> = mutableListOf()
    )

    private data class PhInfo(val type: String?, val idx: String?)

    private data class RenderContext(
        val zip: ZipFile,
        val scheme: Map<String, Int>,
        val sldW: Float,
        val sldH: Float,
        val pxPerEmu: Float,
        val mediaCache: MutableMap<String, Bitmap?>,
        val layoutPlaceholders: Map<String, Box> = emptyMap(),
        val masterPlaceholders: Map<String, Box> = emptyMap(),
        val collectedText: MutableList<String> = mutableListOf()
    )

    data class RenderedSlide(
        val index: Int,
        val title: String,
        val plainText: String,
        val imagePath: String
    )

    fun renderPresentation(
        pptxFile: File,
        workDir: File,
        outWidthPx: Int = 1600
    ): List<RenderedSlide> {
        workDir.mkdirs()
        val stamp = System.currentTimeMillis()
        val results = mutableListOf<RenderedSlide>()

        ZipFile(pptxFile).use { zip ->
            val scheme = OoxmlTheme.loadThemeColors(zip, "ppt/theme/theme1.xml")
            val (sldW, sldH) = readSlideSize(zip)
            val outW = outWidthPx.coerceIn(960, 1920)
            val outH = (outW * (sldH / sldW)).roundToInt().coerceIn(540, 1600)
            val pxPerEmu = outW / sldW

            val mediaCache = mutableMapOf<String, Bitmap?>()
            val slidePaths = readOrderedSlidePaths(zip)

            try {
                slidePaths.forEachIndexed { idx, slidePath ->
                    val slideNum = idx + 1
                    val slideDir = slidePath.substringBeforeLast('/', "ppt/slides")
                    val slideName = slidePath.substringAfterLast('/')
                    val slideRels = OoxmlTheme.readRels(zip, "$slideDir/_rels/$slideName.rels", slideDir)

                    // Find slideLayout & slideMaster for backgrounds and placeholder geometry
                    val layoutPath = slideRels.values.firstOrNull { it.first.contains("slideLayout", true) }?.second
                    val layoutRels = layoutPath?.let { lp ->
                        val ld = lp.substringBeforeLast('/')
                        val ln = lp.substringAfterLast('/')
                        OoxmlTheme.readRels(zip, "$ld/_rels/$ln.rels", ld)
                    }.orEmpty()
                    val masterPath = layoutRels.values.firstOrNull { it.first.contains("slideMaster", true) }?.second
                    val masterRels = masterPath?.let { mp ->
                        val md = mp.substringBeforeLast('/')
                        val mn = mp.substringAfterLast('/')
                        OoxmlTheme.readRels(zip, "$md/_rels/$mn.rels", md)
                    }.orEmpty()

                    val masterPh = masterPath?.let { readPlaceholderBoxes(zip, it) }.orEmpty()
                    val layoutPh = layoutPath?.let { readPlaceholderBoxes(zip, it) }.orEmpty()
                    val collected = mutableListOf<String>()
                    val ctx = RenderContext(zip, scheme, sldW, sldH, pxPerEmu, mediaCache, layoutPh, masterPh, collected)

                    val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    canvas.drawColor(Color.WHITE)

                    // Draw background priority: slide -> layout -> master
                    val drewSlideBg = drawBgFromXml(canvas, ctx, slidePath, slideRels)
                    val drewLayoutBg = if (!drewSlideBg && layoutPath != null) drawBgFromXml(canvas, ctx, layoutPath, layoutRels) else drewSlideBg
                    if (!drewLayoutBg && masterPath != null) drawBgFromXml(canvas, ctx, masterPath, masterRels)

                    // Draw non-placeholder decorative shapes from master/layout if slide opts in (best effort: bg decorations only)
                    if (layoutPath != null) drawDecorShapesOnly(canvas, ctx, layoutPath, layoutRels)

                    // Draw main slide shape tree at EXACT coordinates
                    drawSlideTree(canvas, ctx, slidePath, slideRels, null)

                    val outF = File(workDir, "pptx_s_${stamp}_${slideNum}.jpg")
                    FileOutputStream(outF).use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
                    }
                    bmp.recycle()

                    val cleanTitle = collected.firstOrNull()?.take(72) ?: "Slide $slideNum"
                    results.add(
                        RenderedSlide(
                            index = slideNum,
                            title = cleanTitle,
                            plainText = collected.joinToString("\n"),
                            imagePath = outF.absolutePath
                        )
                    )
                }
            } finally {
                mediaCache.values.forEach { it?.recycle() }
                mediaCache.clear()
            }
        }
        return results
    }

    private fun readSlideSize(zip: ZipFile): Pair<Float, Float> {
        val entry = zip.getEntry("ppt/presentation.xml") ?: return DEFAULT_SLD_W to DEFAULT_SLD_H
        runCatching {
            zip.getInputStream(entry).use { ins ->
                val p = OoxmlTheme.newParser(ins)
                var e = p.eventType
                while (e != XmlPullParser.END_DOCUMENT) {
                    if (e == XmlPullParser.START_TAG && (p.name?.substringAfter(':') == "sldSz")) {
                        val cx = OoxmlTheme.attr(p, "cx")?.toFloatOrNull()
                        val cy = OoxmlTheme.attr(p, "cy")?.toFloatOrNull()
                        if (cx != null && cy != null && cx > 0f && cy > 0f) return cx to cy
                    }
                    e = p.next()
                }
            }
        }
        return DEFAULT_SLD_W to DEFAULT_SLD_H
    }

    private fun readOrderedSlidePaths(zip: ZipFile): List<String> {
        val presRels = OoxmlTheme.readRels(zip, "ppt/_rels/presentation.xml.rels", "ppt")
        val presEntry = zip.getEntry("ppt/presentation.xml")
        if (presEntry != null) {
            val ordered = mutableListOf<String>()
            runCatching {
                zip.getInputStream(presEntry).use { ins ->
                    val p = OoxmlTheme.newParser(ins)
                    var e = p.eventType
                    while (e != XmlPullParser.END_DOCUMENT) {
                        if (e == XmlPullParser.START_TAG && (p.name?.substringAfter(':') == "sldId")) {
                            var rId: String? = null
                            for (i in 0 until p.attributeCount) {
                                if (p.getAttributeName(i) == "r:id") { rId = p.getAttributeValue(i); break }
                            }
                            if (rId == null) {
                                for (i in 0 until p.attributeCount) {
                                    val v = p.getAttributeValue(i)
                                    if (v.startsWith("rId") && presRels.containsKey(v)) { rId = v; break }
                                }
                            }
                            val target = rId?.let { presRels[it]?.second }
                            if (target != null && zip.getEntry(target) != null) ordered.add(target)
                        }
                        e = p.next()
                    }
                }
            }
            if (ordered.isNotEmpty()) return ordered
        }
        return zip.entries().asSequence()
            .filter { it.name.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
            .sortedBy { it.name.filter(Char::isDigit).toIntOrNull() ?: 0 }
            .map { it.name }
            .toList()
    }

    private fun readPlaceholderBoxes(zip: ZipFile, xmlPath: String): Map<String, Box> {
        val entry = zip.getEntry(xmlPath) ?: return emptyMap()
        val map = mutableMapOf<String, Box>()
        runCatching {
            zip.getInputStream(entry).use { ins ->
                val p = OoxmlTheme.newParser(ins)
                var e = p.eventType
                while (e != XmlPullParser.END_DOCUMENT) {
                    if (e == XmlPullParser.START_TAG && (p.name?.substringAfter(':') == "sp")) {
                        val (ph, box) = scanSpPhAndBox(p)
                        if (ph != null && box != null) {
                            ph.type?.let { map["type:$it"] = box }
                            ph.idx?.let { map["idx:$it"] = box }
                        }
                    }
                    e = p.next()
                }
            }
        }
        return map
    }

    private fun scanSpPhAndBox(p: XmlPullParser): Pair<PhInfo?, Box?> {
        var ph: PhInfo? = null
        var box: Box? = null
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    if (name == "ph") {
                        ph = PhInfo(OoxmlTheme.attr(p, "type"), OoxmlTheme.attr(p, "idx"))
                    } else if (name == "xfrm") {
                        box = parseXfrm(p)
                        depth--
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return ph to box
    }

    private fun drawBgFromXml(
        canvas: Canvas,
        ctx: RenderContext,
        xmlPath: String,
        rels: Map<String, Pair<String, String>>
    ): Boolean {
        val entry = ctx.zip.getEntry(xmlPath) ?: return false
        var fill: ShapeFill? = null
        runCatching {
            ctx.zip.getInputStream(entry).use { ins ->
                val p = OoxmlTheme.newParser(ins)
                var e = p.eventType
                while (e != XmlPullParser.END_DOCUMENT) {
                    if (e == XmlPullParser.START_TAG && (p.name?.substringAfter(':') == "bgPr")) {
                        fill = parseFillContainer(p, ctx.scheme)
                        break
                    } else if (e == XmlPullParser.START_TAG && (p.name?.substringAfter(':') == "bgRef")) {
                        val idx = OoxmlTheme.attr(p, "idx")?.toIntOrNull() ?: 0
                        val c = parseFirstColor(p, ctx.scheme)
                        if (c != null && idx > 0) fill = ShapeFill(solidColor = c)
                        break
                    }
                    e = p.next()
                }
            }
        }
        val f = fill ?: return false
        if (f.isNone) return false
        val full = RectF(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat())
        return drawFillInRect(canvas, ctx, f, full, null, rels)
    }

    private fun drawDecorShapesOnly(
        canvas: Canvas,
        ctx: RenderContext,
        xmlPath: String,
        rels: Map<String, Pair<String, String>>
    ) {
        val entry = ctx.zip.getEntry(xmlPath) ?: return
        runCatching {
            ctx.zip.getInputStream(entry).use { ins ->
                val p = OoxmlTheme.newParser(ins)
                var e = p.eventType
                while (e != XmlPullParser.END_DOCUMENT) {
                    val name = p.name?.substringAfter(':') ?: ""
                    if (e == XmlPullParser.START_TAG && name == "spTree") {
                        parseSpTree(canvas, ctx, p, rels, null, decorOnly = true)
                        break
                    }
                    e = p.next()
                }
            }
        }
    }

    private fun drawSlideTree(
        canvas: Canvas,
        ctx: RenderContext,
        xmlPath: String,
        rels: Map<String, Pair<String, String>>,
        parentOffset: Box?
    ) {
        val entry = ctx.zip.getEntry(xmlPath) ?: return
        runCatching {
            ctx.zip.getInputStream(entry).use { ins ->
                val p = OoxmlTheme.newParser(ins)
                var e = p.eventType
                while (e != XmlPullParser.END_DOCUMENT) {
                    val name = p.name?.substringAfter(':') ?: ""
                    if (e == XmlPullParser.START_TAG && (name == "spTree" || name == "extLst").not()) {
                        if (name == "spTree") break
                    }
                    if (e == XmlPullParser.START_TAG && name == "spTree") {
                        parseSpTree(canvas, ctx, p, rels, parentOffset, decorOnly = false)
                        return
                    }
                    e = p.next()
                }
            }
        }
    }

    private fun parseSpTree(
        canvas: Canvas,
        ctx: RenderContext,
        p: XmlPullParser,
        rels: Map<String, Pair<String, String>>,
        parentBox: Box?,
        decorOnly: Boolean
    ) {
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> {
                    when (name) {
                        "sp" -> {
                            parseAndDrawSp(canvas, ctx, p, rels, parentBox, decorOnly)
                        }
                        "pic" -> {
                            parseAndDrawPic(canvas, ctx, p, rels, parentBox)
                        }
                        "grpSp" -> {
                            parseAndDrawGroup(canvas, ctx, p, rels, parentBox, decorOnly)
                        }
                        "graphicFrame" -> {
                            if (!decorOnly) parseAndDrawGraphicFrame(canvas, ctx, p, rels, parentBox)
                            else skipElement(p)
                        }
                        "cxnSp" -> {
                            parseAndDrawConnector(canvas, ctx, p, parentBox)
                        }
                        "AlternateContent" -> {
                            // Recurse inside mc:Choice only, skip mc:Fallback
                            parseAlternateContent(canvas, ctx, p, rels, parentBox, decorOnly)
                        }
                        else -> depth++
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
    }

    private fun parseAlternateContent(
        canvas: Canvas,
        ctx: RenderContext,
        p: XmlPullParser,
        rels: Map<String, Pair<String, String>>,
        parentBox: Box?,
        decorOnly: Boolean
    ) {
        var depth = 1
        var didChoice = false
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> {
                    if (name == "Choice" && !didChoice) {
                        didChoice = true
                        depth++
                    } else if (name == "Fallback" && didChoice) {
                        skipElement(p)
                    } else if (name == "sp") {
                        parseAndDrawSp(canvas, ctx, p, rels, parentBox, decorOnly)
                    } else if (name == "pic") {
                        parseAndDrawPic(canvas, ctx, p, rels, parentBox)
                    } else if (name == "grpSp") {
                        parseAndDrawGroup(canvas, ctx, p, rels, parentBox, decorOnly)
                    } else if (name == "graphicFrame" && !decorOnly) {
                        parseAndDrawGraphicFrame(canvas, ctx, p, rels, parentBox)
                    } else {
                        depth++
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
    }

    private fun parseAndDrawGroup(
        canvas: Canvas,
        ctx: RenderContext,
        p: XmlPullParser,
        rels: Map<String, Pair<String, String>>,
        parentBox: Box?,
        decorOnly: Boolean
    ) {
        var grpOff: Box? = null
        var chOff: Box? = null
        var depth = 1
        var saved = false
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> {
                    when (name) {
                        "xfrm" -> {
                            val (o, c) = parseGroupXfrm(p)
                            grpOff = o
                            chOff = c
                        }
                        "sp", "pic", "grpSp", "graphicFrame", "cxnSp" -> {
                            if (!saved && grpOff != null && chOff != null && chOff.w > 0 && chOff.h > 0) {
                                canvas.save()
                                val dst = toCanvasRect(grpOff, ctx.pxPerEmu)
                                val sx = dst.width() / (chOff.w * ctx.pxPerEmu)
                                val sy = dst.height() / (chOff.h * ctx.pxPerEmu)
                                canvas.translate(dst.left, dst.top)
                                canvas.scale(sx, sy)
                                canvas.translate(-chOff.x * ctx.pxPerEmu, -chOff.y * ctx.pxPerEmu)
                                saved = true
                            }
                            when (name) {
                                "sp" -> parseAndDrawSp(canvas, ctx, p, rels, null, decorOnly)
                                "pic" -> parseAndDrawPic(canvas, ctx, p, rels, null)
                                "grpSp" -> parseAndDrawGroup(canvas, ctx, p, rels, null, decorOnly)
                                "graphicFrame" -> if (!decorOnly) parseAndDrawGraphicFrame(canvas, ctx, p, rels, null) else skipElement(p)
                                "cxnSp" -> parseAndDrawConnector(canvas, ctx, p, null)
                            }
                        }
                        else -> depth++
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        if (saved) canvas.restore()
    }

    private fun parseAndDrawSp(
        canvas: Canvas,
        ctx: RenderContext,
        p: XmlPullParser,
        rels: Map<String, Pair<String, String>>,
        parentBox: Box?,
        decorOnly: Boolean
    ) {
        var ph: PhInfo? = null
        var box: Box? = null
        var prstGeom = "rect"
        var adjVal: Float? = null
        var fill: ShapeFill? = null
        var line: LineStyle? = null
        var txBody: TextBodyData? = null
        var styleFillColor: Int? = null
        var styleFontColor: Int? = null
        var depth = 1

        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> {
                    when (name) {
                        "ph" -> {
                            ph = PhInfo(OoxmlTheme.attr(p, "type"), OoxmlTheme.attr(p, "idx"))
                            if (!p.isEmptyElementTag) skipElement(p)
                        }
                        "xfrm" -> box = parseXfrm(p)
                        "prstGeom" -> {
                            prstGeom = OoxmlTheme.attr(p, "prst") ?: "rect"
                            adjVal = readFirstGeomAdj(p)
                        }
                        "solidFill" -> {
                            if (fill == null) {
                                val c = parseFirstColor(p, ctx.scheme)
                                fill = ShapeFill(solidColor = c)
                            } else skipElement(p)
                        }
                        "gradFill" -> {
                            if (fill == null) {
                                fill = parseGradFill(p, ctx.scheme)
                            } else skipElement(p)
                        }
                        "noFill" -> {
                            if (fill == null) fill = ShapeFill(isNone = true)
                            if (!p.isEmptyElementTag) skipElement(p)
                        }
                        "blipFill" -> {
                            val rId = findBlipRelId(p)
                            if (rId != null) fill = ShapeFill(imageRelId = rId)
                        }
                        "ln" -> {
                            line = parseLineStyle(p, ctx.scheme)
                        }
                        "style" -> {
                            val (sf, sfc) = parseShapeStyleRefs(p, ctx.scheme)
                            styleFillColor = sf
                            styleFontColor = sfc
                        }
                        "txBody", "txXfrm" -> {
                            if (name == "txBody") txBody = parseTextBody(p, ctx.scheme, ph, styleFontColor)
                            else skipElement(p)
                        }
                        else -> depth++
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }

        if (decorOnly && ph != null) return

        // Inherit missing geometry from layout/master placeholder!
        val resolvedBox = box ?: ph?.let { info ->
            info.idx?.let { ctx.layoutPlaceholders["idx:$it"] }
                ?: info.type?.let { ctx.layoutPlaceholders["type:$it"] }
                ?: info.idx?.let { ctx.masterPlaceholders["idx:$it"] }
                ?: info.type?.let { ctx.masterPlaceholders["type:$it"] }
        } ?: return

        val dst = toCanvasRect(resolvedBox, ctx.pxPerEmu)
        if (dst.width() < 1f || dst.height() < 1f) return

        val effectiveFill = fill ?: styleFillColor?.let { ShapeFill(solidColor = it) }

        canvas.save()
        if (resolvedBox.rotDeg != 0f) {
            canvas.rotate(resolvedBox.rotDeg, dst.centerX(), dst.centerY())
        }

        if (effectiveFill != null && !effectiveFill.isNone) {
            drawFillInRect(canvas, ctx, effectiveFill, dst, prstGeom, rels, adjVal)
        }
        if (line != null && !line.isNone && line.color != Color.TRANSPARENT) {
            drawStrokeInRect(canvas, line, dst, prstGeom, ctx.pxPerEmu, adjVal)
        }

        if (txBody != null && txBody.paras.isNotEmpty() && !decorOnly) {
            val plainLines = txBody.paras.map { pd ->
                (if (pd.bullet.isNotEmpty()) "${pd.bullet} " else "") + pd.runs.joinToString("") { it.text }
            }.filter { it.isNotBlank() }
            ctx.collectedText.addAll(plainLines)
            drawRichText(canvas, txBody, dst, ctx.pxPerEmu, styleFontColor, effectiveFill?.solidColor)
        }
        canvas.restore()
    }

    private fun parseAndDrawConnector(
        canvas: Canvas,
        ctx: RenderContext,
        p: XmlPullParser,
        parentBox: Box?
    ) {
        var box: Box? = null
        var line: LineStyle? = null
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (name) {
                    "xfrm" -> box = parseXfrm(p)
                    "ln" -> line = parseLineStyle(p, ctx.scheme)
                    else -> depth++
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        val b = box ?: return
        val dst = toCanvasRect(b, ctx.pxPerEmu)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = line?.color ?: Color.parseColor("#64748B")
            strokeWidth = ((line?.widthEmu ?: 12700f) * ctx.pxPerEmu).coerceAtLeast(1.5f)
        }
        canvas.drawLine(dst.left, dst.top, dst.right, dst.bottom, stroke)
    }

    private fun parseAndDrawPic(
        canvas: Canvas,
        ctx: RenderContext,
        p: XmlPullParser,
        rels: Map<String, Pair<String, String>>,
        parentBox: Box?
    ) {
        var box: Box? = null
        var relId: String? = null
        var srcL = 0f; var srcT = 0f; var srcR = 0f; var srcB = 0f
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (name) {
                    "xfrm" -> box = parseXfrm(p)
                    "blip" -> {
                        for (i in 0 until p.attributeCount) {
                            val an = p.getAttributeName(i).substringAfter(':').lowercase()
                            if (an == "embed" || an == "link") relId = p.getAttributeValue(i)
                        }
                        if (!p.isEmptyElementTag) skipElement(p)
                    }
                    "srcRect" -> {
                        srcL = (OoxmlTheme.attr(p, "l")?.toFloatOrNull() ?: 0f) / 100000f
                        srcT = (OoxmlTheme.attr(p, "t")?.toFloatOrNull() ?: 0f) / 100000f
                        srcR = (OoxmlTheme.attr(p, "r")?.toFloatOrNull() ?: 0f) / 100000f
                        srcB = (OoxmlTheme.attr(p, "b")?.toFloatOrNull() ?: 0f) / 100000f
                        if (!p.isEmptyElementTag) skipElement(p)
                    }
                    else -> depth++
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        val b = box ?: return
        val target = relId?.let { rels[it]?.second } ?: return
        val bmp = loadMediaBitmap(ctx, target) ?: return
        val dst = toCanvasRect(b, ctx.pxPerEmu)
        val sl = (bmp.width * srcL).roundToInt().coerceIn(0, bmp.width - 1)
        val st = (bmp.height * srcT).roundToInt().coerceIn(0, bmp.height - 1)
        val sr = (bmp.width * (1f - srcR)).roundToInt().coerceIn(sl + 1, bmp.width)
        val sb = (bmp.height * (1f - srcB)).roundToInt().coerceIn(st + 1, bmp.height)

        canvas.save()
        if (b.rotDeg != 0f) canvas.rotate(b.rotDeg, dst.centerX(), dst.centerY())
        canvas.drawBitmap(bmp, Rect(sl, st, sr, sb), dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
    }

    private fun parseAndDrawGraphicFrame(
        canvas: Canvas,
        ctx: RenderContext,
        p: XmlPullParser,
        rels: Map<String, Pair<String, String>>,
        parentBox: Box?
    ) {
        var box: Box? = null
        var diagramRelId: String? = null
        var hasTable = false
        val colWidths = mutableListOf<Float>()
        val rowsData = mutableListOf<Pair<Float, MutableList<Pair<String, Int?>>>>()
        var depth = 1

        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (name) {
                    "xfrm" -> box = parseXfrm(p)
                    "relIds" -> {
                        // SmartArt reference: find matching diagram drawing*.xml!
                        val dm = OoxmlTheme.attr(p, "dm")
                        diagramRelId = dm
                        if (!p.isEmptyElementTag) skipElement(p)
                    }
                    "tbl" -> {
                        hasTable = true
                        parseTable(p, ctx.scheme, colWidths, rowsData)
                    }
                    else -> depth++
                }
                XmlPullParser.END_TAG -> depth--
            }
        }

        val b = box ?: return
        val dst = toCanvasRect(b, ctx.pxPerEmu)

        // Draw SmartArt Diagram from ppt/diagrams/drawing*.xml!
        if (diagramRelId != null) {
            val dmTarget = rels[diagramRelId]?.second
            val drawingCandidates = ctx.zip.entries().asSequence()
                .filter { it.name.startsWith("ppt/diagrams/drawing") && it.name.endsWith(".xml") }
                .sortedBy { it.name }
                .map { it.name }
                .toList()
            val matchedDrawing = dmTarget?.let { dt ->
                val num = dt.filter(Char::isDigit)
                drawingCandidates.firstOrNull { it.filter(Char::isDigit) == num }
            } ?: drawingCandidates.firstOrNull()

            if (matchedDrawing != null) {
                val drawRelsPath = matchedDrawing.substringBeforeLast('/') + "/_rels/" +
                    matchedDrawing.substringAfterLast('/') + ".rels"
                val dRels = OoxmlTheme.readRels(ctx.zip, drawRelsPath, matchedDrawing.substringBeforeLast('/'))
                canvas.save()
                canvas.translate(dst.left, dst.top)
                drawSlideTree(canvas, ctx, matchedDrawing, dRels, null)
                canvas.restore()
                return
            }
        }

        // Draw PowerPoint Table (a:tbl)
        if (hasTable && rowsData.isNotEmpty()) {
            val totalColW = colWidths.sum().takeIf { it > 0f } ?: b.w
            val totalRowH = rowsData.sumOf { it.first.toDouble() }.toFloat().takeIf { it > 0f } ?: b.h
            val scaleX = dst.width() / totalColW
            val scaleY = dst.height() / totalRowH
            val borderP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#CBD5E1"); style = Paint.Style.STROKE; strokeWidth = 1.5f
            }
            val textP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1E293B"); textSize = (13f * 12700f * ctx.pxPerEmu).coerceIn(11f, 36f)
            }
            var y = dst.top
            rowsData.forEachIndexed { rIdx, (rh, cells) ->
                val cellH = (rh * scaleY).coerceAtLeast(18f)
                var x = dst.left
                cells.forEachIndexed { cIdx, (txt, fillC) ->
                    val cw = (colWidths.getOrNull(cIdx) ?: (totalColW / max(1, cells.size))) * scaleX
                    val r = RectF(x, y, x + cw, y + cellH)
                    canvas.drawRect(r, Paint().apply {
                        color = fillC ?: if (rIdx == 0) ctx.scheme["accent1"] ?: Color.parseColor("#00899D")
                        else if (rIdx % 2 == 1) Color.parseColor("#F1F5F9") else Color.WHITE
                    })
                    canvas.drawRect(r, borderP)
                    if (txt.isNotBlank()) {
                        textP.color = if (rIdx == 0 && fillC == null) Color.WHITE else Color.parseColor("#1E293B")
                        textP.isFakeBoldText = rIdx == 0
                        val sl = StaticLayout.Builder.obtain(txt, 0, txt.length, textP, (cw - 12f).toInt().coerceAtLeast(10))
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
                        canvas.save()
                        canvas.translate(x + 6f, y + max(4f, (cellH - sl.height) / 2f))
                        sl.draw(canvas)
                        canvas.restore()
                        ctx.collectedText.add(txt)
                    }
                    x += cw
                }
                y += cellH
            }
        }
    }

    private fun parseTable(
        p: XmlPullParser,
        scheme: Map<String, Int>,
        colWidths: MutableList<Float>,
        rowsData: MutableList<Pair<Float, MutableList<Pair<String, Int?>>>>
    ) {
        var depth = 1
        var curRow: MutableList<Pair<String, Int?>>? = null
        var curRowH = 370840f
        var inCell = false
        var inT = false
        val cellBuf = StringBuilder()
        var cellFill: Int? = null
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (name) {
                        "gridCol" -> OoxmlTheme.attr(p, "w")?.toFloatOrNull()?.let { colWidths.add(it) }
                        "tr" -> {
                            curRow = mutableListOf()
                            curRowH = OoxmlTheme.attr(p, "h")?.toFloatOrNull() ?: 370840f
                        }
                        "tc" -> { inCell = true; cellBuf.clear(); cellFill = null }
                        "solidFill" -> if (inCell && cellFill == null) {
                            cellFill = parseFirstColor(p, scheme)
                            depth--
                        }
                        "t" -> if (inCell) inT = true
                        "br" -> if (inCell) cellBuf.append(" ")
                    }
                }
                XmlPullParser.TEXT -> if (inCell && inT) cellBuf.append(p.text)
                XmlPullParser.END_TAG -> {
                    depth--
                    when (name) {
                        "t" -> inT = false
                        "tc" -> {
                            curRow?.add(cellBuf.toString().trim() to cellFill)
                            inCell = false
                        }
                        "tr" -> curRow?.let { rowsData.add(curRowH to it) }.also { curRow = null }
                    }
                }
            }
        }
    }

    private fun drawFillInRect(
        canvas: Canvas,
        ctx: RenderContext,
        fill: ShapeFill,
        dst: RectF,
        prstGeom: String?,
        rels: Map<String, Pair<String, String>>,
        adjVal: Float? = null
    ): Boolean {
        if (fill.imageRelId != null) {
            val target = rels[fill.imageRelId]?.second ?: return false
            val bmp = loadMediaBitmap(ctx, target) ?: return false
            canvas.drawBitmap(bmp, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            return true
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        when {
            fill.solidColor != null -> paint.color = fill.solidColor
            fill.gradColors != null && fill.gradColors.size >= 2 -> {
                paint.shader = LinearGradient(
                    dst.left, dst.top, dst.right, dst.bottom,
                    fill.gradColors, null, Shader.TileMode.CLAMP
                )
            }
            else -> return false
        }
        drawShapePath(canvas, dst, prstGeom ?: "rect", paint, adjVal)
        return true
    }

    private fun drawStrokeInRect(
        canvas: Canvas,
        line: LineStyle,
        dst: RectF,
        prstGeom: String,
        pxPerEmu: Float,
        adjVal: Float?
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = line.color
            strokeWidth = (line.widthEmu * pxPerEmu).coerceAtLeast(1.2f)
        }
        drawShapePath(canvas, dst, prstGeom, paint, adjVal)
    }

    private fun drawShapePath(canvas: Canvas, r: RectF, prst: String, paint: Paint, adjVal: Float?) {
        val w = r.width(); val h = r.height()
        when (prst) {
            "roundRect" -> {
                val adj = (adjVal ?: 16667f) / 100000f
                val rad = min(w, h) * adj.coerceIn(0.04f, 0.5f)
                canvas.drawRoundRect(r, rad, rad, paint)
            }
            "ellipse", "oval" -> canvas.drawOval(r, paint)
            "line" -> canvas.drawLine(r.left, r.centerY(), r.right, r.centerY(), paint)
            "downArrow" -> {
                val path = Path().apply {
                    val shaftL = r.left + w * 0.25f; val shaftR = r.right - w * 0.25f
                    val headY = r.top + h * 0.52f
                    moveTo(shaftL, r.top); lineTo(shaftR, r.top); lineTo(shaftR, headY)
                    lineTo(r.right, headY); lineTo(r.centerX(), r.bottom)
                    lineTo(r.left, headY); lineTo(shaftL, headY); close()
                }
                canvas.drawPath(path, paint)
            }
            "rightArrow" -> {
                val path = Path().apply {
                    val shaftT = r.top + h * 0.25f; val shaftB = r.bottom - h * 0.25f
                    val headX = r.left + w * 0.55f
                    moveTo(r.left, shaftT); lineTo(headX, shaftT); lineTo(headX, r.top)
                    lineTo(r.right, r.centerY()); lineTo(headX, r.bottom)
                    lineTo(headX, shaftB); lineTo(r.left, shaftB); close()
                }
                canvas.drawPath(path, paint)
            }
            "leftArrow" -> {
                val path = Path().apply {
                    val shaftT = r.top + h * 0.25f; val shaftB = r.bottom - h * 0.25f
                    val headX = r.right - w * 0.55f
                    moveTo(r.right, shaftT); lineTo(headX, shaftT); lineTo(headX, r.top)
                    lineTo(r.left, r.centerY()); lineTo(headX, r.bottom)
                    lineTo(headX, shaftB); lineTo(r.right, shaftB); close()
                }
                canvas.drawPath(path, paint)
            }
            "upArrow" -> {
                val path = Path().apply {
                    val shaftL = r.left + w * 0.25f; val shaftR = r.right - w * 0.25f
                    val headY = r.bottom - h * 0.52f
                    moveTo(shaftL, r.bottom); lineTo(shaftR, r.bottom); lineTo(shaftR, headY)
                    lineTo(r.right, headY); lineTo(r.centerX(), r.top)
                    lineTo(r.left, headY); lineTo(shaftL, headY); close()
                }
                canvas.drawPath(path, paint)
            }
            "triangle" -> {
                val path = Path().apply {
                    moveTo(r.centerX(), r.top); lineTo(r.right, r.bottom); lineTo(r.left, r.bottom); close()
                }
                canvas.drawPath(path, paint)
            }
            "diamond" -> {
                val path = Path().apply {
                    moveTo(r.centerX(), r.top); lineTo(r.right, r.centerY())
                    lineTo(r.centerX(), r.bottom); lineTo(r.left, r.centerY()); close()
                }
                canvas.drawPath(path, paint)
            }
            "chevron", "homePlate" -> {
                val path = Path().apply {
                    val notch = w * 0.18f
                    moveTo(r.left, r.top); lineTo(r.right - notch, r.top)
                    lineTo(r.right, r.centerY()); lineTo(r.right - notch, r.bottom)
                    lineTo(r.left, r.bottom)
                    if (prst == "chevron") lineTo(r.left + notch, r.centerY())
                    close()
                }
                canvas.drawPath(path, paint)
            }
            else -> canvas.drawRect(r, paint)
        }
    }

    private fun drawRichText(
        canvas: Canvas,
        tb: TextBodyData,
        dst: RectF,
        pxPerEmu: Float,
        styleFontColor: Int?,
        bgColor: Int?
    ) {
        val padL = (tb.lIns * pxPerEmu).coerceAtLeast(2f)
        val padT = (tb.tIns * pxPerEmu).coerceAtLeast(2f)
        val padR = (tb.rIns * pxPerEmu).coerceAtLeast(2f)
        val padB = (tb.bIns * pxPerEmu).coerceAtLeast(2f)
        val availW = (dst.width() - padL - padR).toInt().coerceAtLeast(16)

        // Contrast-aware fallback text color when shape has dark fill & run omitted explicit color
        val defaultAutoColor = if (bgColor != null && Color.alpha(bgColor) > 120) {
            val lum = (Color.red(bgColor) * 0.299 + Color.green(bgColor) * 0.587 + Color.blue(bgColor) * 0.114)
            if (lum < 120) Color.WHITE else Color.parseColor("#111827")
        } else styleFontColor ?: Color.parseColor("#111827")

        val layouts = mutableListOf<Pair<StaticLayout, Float>>()
        var totalH = 0f
        tb.paras.forEach { para ->
            val sb = SpannableStringBuilder()
            val maxSizePt = para.runs.maxOfOrNull { it.sizePt } ?: 18f
            val basePx = (maxSizePt * 12700f * pxPerEmu).coerceIn(10f, 160f)

            if (para.bullet.isNotEmpty() && para.runs.isNotEmpty()) {
                val bStart = sb.length
                sb.append("${para.bullet}  ")
                sb.setSpan(ForegroundColorSpan(para.runs.first().color), bStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            para.runs.forEach { r ->
                val start = sb.length
                sb.append(r.text)
                val end = sb.length
                if (end > start) {
                    val col = if (r.color == Color.TRANSPARENT) defaultAutoColor else r.color
                    sb.setSpan(ForegroundColorSpan(col), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    val style = when {
                        r.bold && r.italic -> Typeface.BOLD_ITALIC
                        r.bold -> Typeface.BOLD
                        r.italic -> Typeface.ITALIC
                        else -> Typeface.NORMAL
                    }
                    if (style != Typeface.NORMAL) sb.setSpan(StyleSpan(style), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if (r.underline) sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            if (sb.isEmpty()) {
                totalH += basePx * 0.55f
                return@forEach
            }
            val align = when (para.align) {
                "ctr" -> Layout.Alignment.ALIGN_CENTER
                "r" -> Layout.Alignment.ALIGN_OPPOSITE
                else -> Layout.Alignment.ALIGN_NORMAL
            }
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = basePx
                color = defaultAutoColor
            }
            val sl = StaticLayout.Builder.obtain(sb, 0, sb.length, tp, availW)
                .setAlignment(align)
                .setLineSpacing(0f, 1.12f)
                .setIncludePad(false)
                .build()
            val afterPx = (para.spaceAfterPt * 12700f * pxPerEmu).coerceAtLeast(basePx * 0.16f)
            layouts.add(sl to afterPx)
            totalH += sl.height + afterPx
        }

        val innerH = (dst.height() - padT - padB).coerceAtLeast(0f)
        var y = when (tb.anchor) {
            "ctr" -> dst.top + padT + (innerH - totalH) / 2f
            "b" -> dst.bottom - padB - totalH
            else -> dst.top + padT
        }.coerceAtLeast(dst.top + 2f)

        layouts.forEach { (sl, afterPx) ->
            canvas.save()
            canvas.translate(dst.left + padL, y)
            sl.draw(canvas)
            canvas.restore()
            y += sl.height + afterPx
        }
    }

    private fun parseTextBody(
        p: XmlPullParser,
        scheme: Map<String, Int>,
        ph: PhInfo?,
        styleFontColor: Int?
    ): TextBodyData {
        val tb = TextBodyData()
        var anchor = "t"
        var lIns = 91440f; var tIns = 45720f; var rIns = 91440f; var bIns = 45720f
        val defaultSizePt = when (ph?.type) {
            "ctrTitle", "title" -> 32f
            "subTitle" -> 22f
            else -> 18f
        }
        val defaultBold = ph?.type == "ctrTitle" || ph?.type == "title"
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (name) {
                    "bodyPr" -> {
                        OoxmlTheme.attr(p, "anchor")?.let { anchor = it }
                        OoxmlTheme.attr(p, "lIns")?.toFloatOrNull()?.let { lIns = it }
                        OoxmlTheme.attr(p, "tIns")?.toFloatOrNull()?.let { tIns = it }
                        OoxmlTheme.attr(p, "rIns")?.toFloatOrNull()?.let { rIns = it }
                        OoxmlTheme.attr(p, "bIns")?.toFloatOrNull()?.let { bIns = it }
                        if (!p.isEmptyElementTag) skipElement(p)
                    }
                    "p" -> tb.paras.add(parseParagraph(p, scheme, defaultSizePt, defaultBold, styleFontColor))
                    else -> depth++
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return TextBodyData(anchor, lIns, tIns, rIns, bIns, tb.paras)
    }

    private fun parseParagraph(
        p: XmlPullParser,
        scheme: Map<String, Int>,
        defaultSizePt: Float,
        defaultBold: Boolean,
        styleFontColor: Int?
    ): ParaData {
        var align = "l"
        var bullet = ""
        var spaceAfter = 0f
        val runs = mutableListOf<RunStyle>()
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (name) {
                    "pPr" -> {
                        OoxmlTheme.attr(p, "algn")?.let { align = it }
                        if (!p.isEmptyElementTag) {
                            var pDepth = 1
                            while (pDepth > 0) {
                                val e2 = p.next()
                                if (e2 == XmlPullParser.END_DOCUMENT) break
                                val n2 = p.name?.substringAfter(':') ?: ""
                                if (e2 == XmlPullParser.START_TAG) {
                                    pDepth++
                                    when (n2) {
                                        "buChar" -> bullet = OoxmlTheme.attr(p, "char") ?: "•"
                                        "buAutoNum" -> bullet = "•"
                                        "buNone" -> bullet = ""
                                        "spcPts" -> OoxmlTheme.attr(p, "val")?.toFloatOrNull()?.let { spaceAfter = it / 100f }
                                    }
                                } else if (e2 == XmlPullParser.END_TAG) pDepth--
                            }
                        }
                    }
                    "r", "fld" -> {
                        var rColor = styleFontColor ?: Color.TRANSPARENT
                        var rSize = defaultSizePt
                        var rBold = defaultBold
                        var rItalic = false
                        var rUnder = false
                        val buf = StringBuilder()
                        if (!p.isEmptyElementTag) {
                            var rDepth = 1
                            while (rDepth > 0) {
                                val e2 = p.next()
                                if (e2 == XmlPullParser.END_DOCUMENT) break
                                val n2 = p.name?.substringAfter(':') ?: ""
                                when (e2) {
                                    XmlPullParser.START_TAG -> {
                                        when (n2) {
                                            "rPr" -> {
                                                OoxmlTheme.attr(p, "sz")?.toFloatOrNull()?.let { rSize = it / 100f }
                                                OoxmlTheme.attr(p, "b")?.let { rBold = it == "1" || it == "true" }
                                                OoxmlTheme.attr(p, "i")?.let { rItalic = it == "1" || it == "true" }
                                                OoxmlTheme.attr(p, "u")?.let { rUnder = it != "none" && it.isNotBlank() }
                                                if (!p.isEmptyElementTag) {
                                                    var rpD = 1
                                                    while (rpD > 0) {
                                                        val e3 = p.next()
                                                        if (e3 == XmlPullParser.END_DOCUMENT) break
                                                        val n3 = p.name?.substringAfter(':') ?: ""
                                                        if (e3 == XmlPullParser.START_TAG) {
                                                            if (n3 == "solidFill") {
                                                                parseFirstColor(p, scheme)?.let { rColor = it }
                                                            } else rpD++
                                                        } else if (e3 == XmlPullParser.END_TAG) rpD--
                                                    }
                                                }
                                            }
                                            "t" -> {
                                                if (!p.isEmptyElementTag) {
                                                    while (true) {
                                                        val e3 = p.next()
                                                        if (e3 == XmlPullParser.TEXT) buf.append(p.text)
                                                        else if (e3 == XmlPullParser.END_TAG || e3 == XmlPullParser.END_DOCUMENT) break
                                                    }
                                                }
                                            }
                                            "br" -> buf.append("\n")
                                            else -> rDepth++
                                        }
                                    }
                                    XmlPullParser.END_TAG -> rDepth--
                                }
                            }
                        }
                        if (buf.isNotEmpty()) runs.add(RunStyle(buf.toString(), rColor, rSize, rBold, rItalic, rUnder))
                    }
                    "br" -> runs.add(RunStyle("\n", Color.TRANSPARENT, defaultSizePt, false, false, false))
                    else -> depth++
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return ParaData(align = align, bullet = bullet, spaceAfterPt = spaceAfter, runs = runs)
    }

    private fun parseXfrm(p: XmlPullParser): Box? {
        var x = 0f; var y = 0f; var w = 0f; var h = 0f
        val rot = (OoxmlTheme.attr(p, "rot")?.toFloatOrNull() ?: 0f) / 60000f
        var hasExt = false
        if (p.isEmptyElementTag) return null
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    if (name == "off") {
                        x = OoxmlTheme.attr(p, "x")?.toFloatOrNull() ?: 0f
                        y = OoxmlTheme.attr(p, "y")?.toFloatOrNull() ?: 0f
                    } else if (name == "ext") {
                        w = OoxmlTheme.attr(p, "cx")?.toFloatOrNull() ?: 0f
                        h = OoxmlTheme.attr(p, "cy")?.toFloatOrNull() ?: 0f
                        hasExt = w > 0f && h > 0f
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return if (hasExt) Box(x, y, w, h, rot) else null
    }

    private fun parseGroupXfrm(p: XmlPullParser): Pair<Box?, Box?> {
        var gx = 0f; var gy = 0f; var gw = 0f; var gh = 0f
        var cx = 0f; var cy = 0f; var cw = 0f; var ch = 0f
        if (p.isEmptyElementTag) return null to null
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (name) {
                        "off" -> { gx = OoxmlTheme.attr(p, "x")?.toFloatOrNull() ?: 0f; gy = OoxmlTheme.attr(p, "y")?.toFloatOrNull() ?: 0f }
                        "ext" -> { gw = OoxmlTheme.attr(p, "cx")?.toFloatOrNull() ?: 0f; gh = OoxmlTheme.attr(p, "cy")?.toFloatOrNull() ?: 0f }
                        "chOff" -> { cx = OoxmlTheme.attr(p, "x")?.toFloatOrNull() ?: 0f; cy = OoxmlTheme.attr(p, "y")?.toFloatOrNull() ?: 0f }
                        "chExt" -> { cw = OoxmlTheme.attr(p, "cx")?.toFloatOrNull() ?: 0f; ch = OoxmlTheme.attr(p, "cy")?.toFloatOrNull() ?: 0f }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        val g = if (gw > 0 && gh > 0) Box(gx, gy, gw, gh) else null
        val c = if (cw > 0 && ch > 0) Box(cx, cy, cw, ch) else null
        return g to c
    }

    private fun readFirstGeomAdj(p: XmlPullParser): Float? {
        if (p.isEmptyElementTag) return null
        var adj: Float? = null
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    if (name == "gd" && adj == null) {
                        OoxmlTheme.attr(p, "fmla")?.removePrefix("val ")?.toFloatOrNull()?.let { adj = it }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return adj
    }

    private fun parseFillContainer(p: XmlPullParser, scheme: Map<String, Int>): ShapeFill? {
        if (p.isEmptyElementTag) return null
        var fill: ShapeFill? = null
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (name) {
                    "solidFill" -> fill = ShapeFill(solidColor = parseFirstColor(p, scheme))
                    "gradFill" -> fill = parseGradFill(p, scheme)
                    "blipFill" -> fill = ShapeFill(imageRelId = findBlipRelId(p))
                    "noFill" -> { fill = ShapeFill(isNone = true); if (!p.isEmptyElementTag) skipElement(p) }
                    else -> depth++
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return fill
    }

    private fun parseGradFill(p: XmlPullParser, scheme: Map<String, Int>): ShapeFill {
        if (p.isEmptyElementTag) return ShapeFill(isNone = true)
        val stops = mutableListOf<Int>()
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (name) {
                    "srgbClr", "schemeClr", "sysClr", "prstClr" ->
                        OoxmlTheme.readColorNode(p, name, scheme)?.let { stops.add(it) }
                    else -> depth++
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return if (stops.size >= 2) ShapeFill(gradColors = stops.toIntArray())
        else if (stops.size == 1) ShapeFill(solidColor = stops.first())
        else ShapeFill(isNone = true)
    }

    private fun parseFirstColor(p: XmlPullParser, scheme: Map<String, Int>): Int? {
        if (p.isEmptyElementTag) return null
        var col: Int? = null
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (name) {
                    "srgbClr", "schemeClr", "sysClr", "prstClr" -> {
                        col = OoxmlTheme.readColorNode(p, name, scheme)
                    }
                    else -> depth++
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return col
    }

    private fun findBlipRelId(p: XmlPullParser): String? {
        if (p.isEmptyElementTag) return null
        var rId: String? = null
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> {
                    depth++
                    if (name == "blip") {
                        for (i in 0 until p.attributeCount) {
                            val an = p.getAttributeName(i).substringAfter(':').lowercase()
                            if (an == "embed" || an == "link") rId = p.getAttributeValue(i)
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return rId
    }

    private fun parseLineStyle(p: XmlPullParser, scheme: Map<String, Int>): LineStyle {
        val w = OoxmlTheme.attr(p, "w")?.toFloatOrNull() ?: 9525f
        if (p.isEmptyElementTag) return LineStyle(false, Color.TRANSPARENT, w)
        var isNone = false
        var color = Color.TRANSPARENT
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (name) {
                    "noFill" -> { isNone = true; if (!p.isEmptyElementTag) skipElement(p) }
                    "solidFill" -> parseFirstColor(p, scheme)?.let { color = it }
                    else -> depth++
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return LineStyle(isNone, color, w)
    }

    private fun parseShapeStyleRefs(p: XmlPullParser, scheme: Map<String, Int>): Pair<Int?, Int?> {
        if (p.isEmptyElementTag) return null to null
        var fillC: Int? = null
        var fontC: Int? = null
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (name) {
                    "fillRef" -> {
                        val idx = OoxmlTheme.attr(p, "idx")?.toIntOrNull() ?: 0
                        val c = parseFirstColor(p, scheme)
                        if (idx > 0 && c != null) fillC = c
                    }
                    "fontRef" -> {
                        fontC = parseFirstColor(p, scheme)
                    }
                    else -> depth++
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        return fillC to fontC
    }

    private fun loadMediaBitmap(ctx: RenderContext, zipPath: String): Bitmap? {
        if (ctx.mediaCache.containsKey(zipPath)) return ctx.mediaCache[zipPath]
        val entry = ctx.zip.getEntry(zipPath) ?: return null
        val low = zipPath.lowercase()
        if (!(low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".png") || low.endsWith(".webp"))) {
            ctx.mediaCache[zipPath] = null
            return null
        }
        val bmp = runCatching {
            val bytes = ctx.zip.getInputStream(entry).use { it.readBytes() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (max(bounds.outWidth / sample, bounds.outHeight / sample) > 1600) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
        ctx.mediaCache[zipPath] = bmp
        return bmp
    }

    private fun toCanvasRect(b: Box, pxPerEmu: Float): RectF =
        RectF(b.x * pxPerEmu, b.y * pxPerEmu, (b.x + b.w) * pxPerEmu, (b.y + b.h) * pxPerEmu)

    private fun skipElement(p: XmlPullParser) {
        if (p.isEmptyElementTag) return
        var depth = 1
        while (depth > 0) {
            val ev = p.next()
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.START_TAG) depth++
            else if (ev == XmlPullParser.END_TAG) depth--
        }
    }
}
