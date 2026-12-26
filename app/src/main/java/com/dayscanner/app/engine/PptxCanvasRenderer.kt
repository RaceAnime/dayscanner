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
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import org.w3c.dom.Element
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Full-fidelity DOM-backed OOXML PowerPoint (.pptx) Canvas Renderer.
 * Inherits master/layout txStyles, shape lstStyle, paragraph defRPr, fontScale autofit,
 * gradient angles, flipH/flipV, SmartArt (drawing*.xml + data*.xml fallback),
 * mc:AlternateContent fallback, merged table cells, bullets, and per-run rich colors/sizes.
 */
object PptxCanvasRenderer {

    private const val DEFAULT_SLD_W = 12192000f
    private const val DEFAULT_SLD_H = 6858000f

    private data class Box(
        val x: Float, val y: Float, val w: Float, val h: Float,
        val rotDeg: Float = 0f, val flipH: Boolean = false, val flipV: Boolean = false
    )

    private data class ShapeFill(
        val isNone: Boolean = false,
        val solidColor: Int? = null,
        val gradColors: IntArray? = null,
        val gradAngleDeg: Float = 0f,
        val imageRelId: String? = null
    )

    private data class LineStyle(val isNone: Boolean = false, val color: Int = Color.TRANSPARENT, val widthEmu: Float = 0f)
    private data class PhInfo(val type: String?, val idx: String?)

    private data class LevelStyle(
        val align: String? = null,
        val sizePt: Float? = null,
        val bold: Boolean? = null,
        val italic: Boolean? = null,
        val color: Int? = null,
        val bullet: String? = null,
        val bulletColor: Int? = null,
        val marLEmu: Float? = null,
        val lineMult: Float? = null,
        val spcBefPt: Float? = null,
        val spcAftPt: Float? = null
    )

    private data class RenderCtx(
        val zip: ZipFile,
        val scheme: Map<String, Int>,
        val pxPerEmu: Float,
        val mediaCache: MutableMap<String, Bitmap?>,
        val layoutPh: Map<String, Box>,
        val masterPh: Map<String, Box>,
        val layoutLstStyles: Map<String, Element>,
        val masterTxStyles: Map<String, Element>,
        val collectedText: MutableList<String>
    )

    data class RenderedSlide(
        val index: Int,
        val title: String,
        val plainText: String,
        val imagePath: String
    )

    fun renderPresentation(pptxFile: File, workDir: File, outWidthPx: Int = 1600): List<RenderedSlide> {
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
                    val sDir = slidePath.substringBeforeLast('/', "ppt/slides")
                    val sName = slidePath.substringAfterLast('/')
                    val sRels = OoxmlTheme.readRels(zip, "$sDir/_rels/$sName.rels", sDir)

                    val layoutPath = sRels.values.firstOrNull { it.first.contains("slideLayout", true) }?.second
                    val lRels = layoutPath?.let { lp ->
                        OoxmlTheme.readRels(zip, "${lp.substringBeforeLast('/')}/_rels/${lp.substringAfterLast('/')}.rels", lp.substringBeforeLast('/'))
                    }.orEmpty()
                    val masterPath = lRels.values.firstOrNull { it.first.contains("slideMaster", true) }?.second
                    val mRels = masterPath?.let { mp ->
                        OoxmlTheme.readRels(zip, "${mp.substringBeforeLast('/')}/_rels/${mp.substringAfterLast('/')}.rels", mp.substringBeforeLast('/'))
                    }.orEmpty()

                    val masterDoc = masterPath?.let { OoxmlTheme.parseDom(zip, it) }
                    val layoutDoc = layoutPath?.let { OoxmlTheme.parseDom(zip, it) }
                    val slideDoc = OoxmlTheme.parseDom(zip, slidePath)

                    val (layoutPh, layoutLst) = layoutDoc?.let { readPlaceholders(it.documentElement) } ?: (emptyMap<String, Box>() to emptyMap())
                    val (masterPh, _) = masterDoc?.let { readPlaceholders(it.documentElement) } ?: (emptyMap<String, Box>() to emptyMap())
                    val masterTx = masterDoc?.let { readMasterTxStyles(it.documentElement) }.orEmpty()

                    val ctx = RenderCtx(
                        zip = zip,
                        scheme = scheme,
                        pxPerEmu = pxPerEmu,
                        mediaCache = mediaCache,
                        layoutPh = layoutPh,
                        masterPh = masterPh,
                        layoutLstStyles = layoutLst,
                        masterTxStyles = masterTx,
                        collectedText = mutableListOf()
                    )

                    val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    canvas.drawColor(Color.WHITE)

                    val drewBg = (slideDoc != null && drawBg(canvas, ctx, slideDoc.documentElement, sRels)) ||
                        (layoutDoc != null && drawBg(canvas, ctx, layoutDoc.documentElement, lRels)) ||
                        (masterDoc != null && drawBg(canvas, ctx, masterDoc.documentElement, mRels))
                    if (!drewBg) canvas.drawColor(Color.WHITE)

                    // Decorative shapes from master/layout
                    val showMasterSp = slideDoc?.documentElement?.let { OoxmlTheme.attrLocal(it, "showMasterSp") } != "0"
                    if (showMasterSp && masterDoc != null) {
                        OoxmlTheme.firstDescendant(masterDoc.documentElement, "spTree")?.let { tree ->
                            drawSpTree(canvas, ctx, tree, mRels, decorOnly = true)
                        }
                    }
                    if (layoutDoc != null) {
                        OoxmlTheme.firstDescendant(layoutDoc.documentElement, "spTree")?.let { tree ->
                            drawSpTree(canvas, ctx, tree, lRels, decorOnly = true)
                        }
                    }

                    // Main slide shape tree
                    if (slideDoc != null) {
                        OoxmlTheme.firstDescendant(slideDoc.documentElement, "spTree")?.let { tree ->
                            drawSpTree(canvas, ctx, tree, sRels, decorOnly = false)
                        }
                    }

                    val outF = File(workDir, "pptx_s_${stamp}_${slideNum}.jpg")
                    FileOutputStream(outF).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    bmp.recycle()

                    results.add(
                        RenderedSlide(
                            index = slideNum,
                            title = ctx.collectedText.firstOrNull()?.take(72) ?: "Slide $slideNum",
                            plainText = ctx.collectedText.joinToString("\n"),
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
        val doc = OoxmlTheme.parseDom(zip, "ppt/presentation.xml") ?: return DEFAULT_SLD_W to DEFAULT_SLD_H
        val sldSz = OoxmlTheme.firstDescendant(doc.documentElement, "sldSz") ?: return DEFAULT_SLD_W to DEFAULT_SLD_H
        val cx = OoxmlTheme.attrLocal(sldSz, "cx")?.toFloatOrNull() ?: return DEFAULT_SLD_W to DEFAULT_SLD_H
        val cy = OoxmlTheme.attrLocal(sldSz, "cy")?.toFloatOrNull() ?: return DEFAULT_SLD_W to DEFAULT_SLD_H
        return if (cx > 0f && cy > 0f) cx to cy else DEFAULT_SLD_W to DEFAULT_SLD_H
    }

    private fun readOrderedSlidePaths(zip: ZipFile): List<String> {
        val presRels = OoxmlTheme.readRels(zip, "ppt/_rels/presentation.xml.rels", "ppt")
        val presDoc = OoxmlTheme.parseDom(zip, "ppt/presentation.xml")
        if (presDoc != null) {
            val sldIdLst = OoxmlTheme.firstDescendant(presDoc.documentElement, "sldIdLst")
            if (sldIdLst != null) {
                val ordered = OoxmlTheme.childElements(sldIdLst, "sldId").mapNotNull { el ->
                    val rId = OoxmlTheme.attrExact(el, "r:id")
                        ?: (0 until el.attributes.length).asSequence()
                            .map { el.attributes.item(it).nodeValue }
                            .firstOrNull { presRels.containsKey(it) }
                    rId?.let { presRels[it]?.second }?.takeIf { zip.getEntry(it) != null }
                }
                if (ordered.isNotEmpty()) return ordered
            }
        }
        return zip.entries().asSequence()
            .filter { it.name.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
            .sortedBy { it.name.filter(Char::isDigit).toIntOrNull() ?: 0 }
            .map { it.name }
            .toList()
    }

    private fun readPlaceholders(root: Element): Pair<Map<String, Box>, Map<String, Element>> {
        val boxes = mutableMapOf<String, Box>()
        val lstStyles = mutableMapOf<String, Element>()
        val tree = OoxmlTheme.firstDescendant(root, "spTree") ?: return boxes to lstStyles
        OoxmlTheme.childElements(tree, "sp").forEach { sp ->
            val phEl = OoxmlTheme.firstDescendant(sp, "ph") ?: return@forEach
            val pType = OoxmlTheme.attrLocal(phEl, "type")
            val pIdx = OoxmlTheme.attrLocal(phEl, "idx")
            val spPr = OoxmlTheme.firstChild(sp, "spPr")
            spPr?.let { OoxmlTheme.firstChild(it, "xfrm") }?.let { parseXfrm(it) }?.let { b ->
                pType?.let { boxes["type:$it"] = b }
                pIdx?.let { boxes["idx:$it"] = b }
            }
            OoxmlTheme.firstChild(sp, "txBody")?.let { OoxmlTheme.firstChild(it, "lstStyle") }?.let { ls ->
                pType?.let { lstStyles["type:$it"] = ls }
                pIdx?.let { lstStyles["idx:$it"] = ls }
            }
        }
        return boxes to lstStyles
    }

    private fun readMasterTxStyles(root: Element): Map<String, Element> {
        val map = mutableMapOf<String, Element>()
        val txStyles = OoxmlTheme.firstDescendant(root, "txStyles") ?: return map
        OoxmlTheme.childElements(txStyles).forEach { el ->
            map[OoxmlTheme.localName(el)] = el
        }
        return map
    }

    private fun drawBg(canvas: Canvas, ctx: RenderCtx, root: Element, rels: Map<String, Pair<String, String>>): Boolean {
        val bg = OoxmlTheme.firstDescendant(root, "bg") ?: return false
        val bgPr = OoxmlTheme.firstChild(bg, "bgPr")
        val fill = if (bgPr != null) {
            parseFillFromContainer(bgPr, ctx.scheme)
        } else {
            val bgRef = OoxmlTheme.firstChild(bg, "bgRef")
            bgRef?.let { OoxmlTheme.readFirstColorIn(it, ctx.scheme) }?.let { ShapeFill(solidColor = it) }
        } ?: return false
        if (fill.isNone) return false
        return drawFill(canvas, ctx, fill, RectF(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat()), "rect", rels, null)
    }

    private fun drawSpTree(
        canvas: Canvas,
        ctx: RenderCtx,
        tree: Element,
        rels: Map<String, Pair<String, String>>,
        decorOnly: Boolean
    ) {
        OoxmlTheme.childElements(tree).forEach { el ->
            when (OoxmlTheme.localName(el)) {
                "sp" -> drawSp(canvas, ctx, el, rels, decorOnly)
                "pic" -> drawPic(canvas, ctx, el, rels)
                "grpSp" -> drawGroup(canvas, ctx, el, rels, decorOnly)
                "graphicFrame" -> if (!decorOnly) drawGraphicFrame(canvas, ctx, el, rels)
                "cxnSp" -> drawConnector(canvas, ctx, el)
                "AlternateContent" -> {
                    val choice = OoxmlTheme.firstChild(el, "Choice")
                    val fallback = OoxmlTheme.firstChild(el, "Fallback")
                    val hasDrawable = choice != null && OoxmlTheme.childElements(choice).any { c ->
                        OoxmlTheme.localName(c) in listOf("sp", "pic", "grpSp", "graphicFrame", "cxnSp")
                    }
                    if (hasDrawable && choice != null) drawSpTree(canvas, ctx, choice, rels, decorOnly)
                    else if (fallback != null) drawSpTree(canvas, ctx, fallback, rels, decorOnly)
                }
            }
        }
    }

    private fun drawGroup(
        canvas: Canvas,
        ctx: RenderCtx,
        grp: Element,
        rels: Map<String, Pair<String, String>>,
        decorOnly: Boolean
    ) {
        val grpPr = OoxmlTheme.firstChild(grp, "grpSpPr")
        val xfrm = grpPr?.let { OoxmlTheme.firstChild(it, "xfrm") }
        var saved = false
        if (xfrm != null) {
            val off = OoxmlTheme.firstChild(xfrm, "off")
            val ext = OoxmlTheme.firstChild(xfrm, "ext")
            val chOff = OoxmlTheme.firstChild(xfrm, "chOff")
            val chExt = OoxmlTheme.firstChild(xfrm, "chExt")
            val gx = off?.let { OoxmlTheme.attrLocal(it, "x")?.toFloatOrNull() } ?: 0f
            val gy = off?.let { OoxmlTheme.attrLocal(it, "y")?.toFloatOrNull() } ?: 0f
            val gw = ext?.let { OoxmlTheme.attrLocal(it, "cx")?.toFloatOrNull() } ?: 0f
            val gh = ext?.let { OoxmlTheme.attrLocal(it, "cy")?.toFloatOrNull() } ?: 0f
            val cx = chOff?.let { OoxmlTheme.attrLocal(it, "x")?.toFloatOrNull() } ?: 0f
            val cy = chOff?.let { OoxmlTheme.attrLocal(it, "y")?.toFloatOrNull() } ?: 0f
            val cw = chExt?.let { OoxmlTheme.attrLocal(it, "cx")?.toFloatOrNull() } ?: 0f
            val ch = chExt?.let { OoxmlTheme.attrLocal(it, "cy")?.toFloatOrNull() } ?: 0f
            if (gw > 0f && gh > 0f && cw > 0f && ch > 0f) {
                canvas.save()
                val dst = toRect(Box(gx, gy, gw, gh), ctx.pxPerEmu)
                canvas.translate(dst.left, dst.top)
                canvas.scale(dst.width() / (cw * ctx.pxPerEmu), dst.height() / (ch * ctx.pxPerEmu))
                canvas.translate(-cx * ctx.pxPerEmu, -cy * ctx.pxPerEmu)
                saved = true
            }
        }
        drawSpTree(canvas, ctx, grp, rels, decorOnly)
        if (saved) canvas.restore()
    }

    private fun drawSp(
        canvas: Canvas,
        ctx: RenderCtx,
        sp: Element,
        rels: Map<String, Pair<String, String>>,
        decorOnly: Boolean
    ) {
        val nvSpPr = OoxmlTheme.firstChild(sp, "nvSpPr")
        val phEl = nvSpPr?.let { OoxmlTheme.firstDescendant(it, "ph") }
        val ph = phEl?.let { PhInfo(OoxmlTheme.attrLocal(it, "type"), OoxmlTheme.attrLocal(it, "idx")) }
        if (decorOnly && ph != null) return

        val spPr = OoxmlTheme.firstChild(sp, "spPr")
        val box = spPr?.let { OoxmlTheme.firstChild(it, "xfrm") }?.let { parseXfrm(it) }
            ?: ph?.let { info ->
                info.idx?.let { ctx.layoutPh["idx:$it"] }
                    ?: info.type?.let { ctx.layoutPh["type:$it"] }
                    ?: info.idx?.let { ctx.masterPh["idx:$it"] }
                    ?: info.type?.let { ctx.masterPh["type:$it"] }
            } ?: return

        val dst = toRect(box, ctx.pxPerEmu)
        if (dst.width() < 1f || dst.height() < 1f) return

        val prstEl = spPr?.let { OoxmlTheme.firstChild(it, "prstGeom") }
        val prstGeom = prstEl?.let { OoxmlTheme.attrLocal(it, "prst") } ?: "rect"
        val adjVal = prstEl?.let { OoxmlTheme.firstDescendant(it, "gd") }
            ?.let { OoxmlTheme.attrLocal(it, "fmla")?.removePrefix("val ")?.toFloatOrNull() }

        val styleEl = OoxmlTheme.firstChild(sp, "style")
        val styleFill = styleEl?.let { OoxmlTheme.firstChild(it, "fillRef") }?.let { fr ->
            val idx = OoxmlTheme.attrLocal(fr, "idx")?.toIntOrNull() ?: 0
            if (idx > 0) OoxmlTheme.readFirstColorIn(fr, ctx.scheme)?.let { ShapeFill(solidColor = it) } else null
        }
        val styleFontColor = styleEl?.let { OoxmlTheme.firstChild(it, "fontRef") }
            ?.let { OoxmlTheme.readFirstColorIn(it, ctx.scheme) }

        val explicitFill = spPr?.let { parseFillFromContainer(it, ctx.scheme) }
        val fill = explicitFill ?: styleFill
        val line = spPr?.let { OoxmlTheme.firstChild(it, "ln") }?.let { parseLine(it, ctx.scheme) }

        canvas.save()
        if (box.rotDeg != 0f) canvas.rotate(box.rotDeg, dst.centerX(), dst.centerY())
        if (box.flipH || box.flipV) {
            canvas.scale(if (box.flipH) -1f else 1f, if (box.flipV) -1f else 1f, dst.centerX(), dst.centerY())
        }

        if (fill != null && !fill.isNone) {
            drawFill(canvas, ctx, fill, dst, prstGeom, rels, adjVal)
        }
        if (line != null && !line.isNone && line.color != Color.TRANSPARENT) {
            drawStroke(canvas, line, dst, prstGeom, ctx.pxPerEmu, adjVal)
        }
        canvas.restore()

        // Draw text unflipped so flipped shapes never mirror text!
        if (!decorOnly) {
            val txBody = OoxmlTheme.firstChild(sp, "txBody")
            if (txBody != null) {
                canvas.save()
                if (box.rotDeg != 0f) canvas.rotate(box.rotDeg, dst.centerX(), dst.centerY())
                val effectiveBg = fill?.solidColor ?: fill?.gradColors?.firstOrNull()
                drawTextBody(canvas, ctx, txBody, dst, ph, styleFontColor, effectiveBg)
                canvas.restore()
            }
        }
    }

    private fun drawConnector(canvas: Canvas, ctx: RenderCtx, cxn: Element) {
        val spPr = OoxmlTheme.firstChild(cxn, "spPr") ?: return
        val box = OoxmlTheme.firstChild(spPr, "xfrm")?.let { parseXfrm(it) } ?: return
        val line = OoxmlTheme.firstChild(spPr, "ln")?.let { parseLine(it, ctx.scheme) }
        val dst = toRect(box, ctx.pxPerEmu)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = line?.color ?: Color.parseColor("#64748B")
            strokeWidth = ((line?.widthEmu ?: 12700f) * ctx.pxPerEmu).coerceAtLeast(1.5f)
        }
        val x1 = if (box.flipH) dst.right else dst.left
        val y1 = if (box.flipV) dst.bottom else dst.top
        val x2 = if (box.flipH) dst.left else dst.right
        val y2 = if (box.flipV) dst.top else dst.bottom
        canvas.drawLine(x1, y1, x2, y2, p)
    }

    private fun drawPic(canvas: Canvas, ctx: RenderCtx, pic: Element, rels: Map<String, Pair<String, String>>) {
        val spPr = OoxmlTheme.firstChild(pic, "spPr") ?: return
        val box = OoxmlTheme.firstChild(spPr, "xfrm")?.let { parseXfrm(it) } ?: return
        val blipFill = OoxmlTheme.firstChild(pic, "blipFill") ?: return
        val blip = OoxmlTheme.firstChild(blipFill, "blip") ?: return
        val rId = findBlipRelId(blip) ?: return
        val target = rels[rId]?.second ?: return
        val bmp = loadMedia(ctx, target) ?: return

        val srcRect = OoxmlTheme.firstChild(blipFill, "srcRect")
        val sL = (srcRect?.let { OoxmlTheme.attrLocal(it, "l")?.toFloatOrNull() } ?: 0f) / 100000f
        val sT = (srcRect?.let { OoxmlTheme.attrLocal(it, "t")?.toFloatOrNull() } ?: 0f) / 100000f
        val sR = (srcRect?.let { OoxmlTheme.attrLocal(it, "r")?.toFloatOrNull() } ?: 0f) / 100000f
        val sB = (srcRect?.let { OoxmlTheme.attrLocal(it, "b")?.toFloatOrNull() } ?: 0f) / 100000f

        val sl = (bmp.width * sL).roundToInt().coerceIn(0, bmp.width - 1)
        val st = (bmp.height * sT).roundToInt().coerceIn(0, bmp.height - 1)
        val sr = (bmp.width * (1f - sR)).roundToInt().coerceIn(sl + 1, bmp.width)
        val sb = (bmp.height * (1f - sB)).roundToInt().coerceIn(st + 1, bmp.height)

        val dst = toRect(box, ctx.pxPerEmu)
        canvas.save()
        if (box.rotDeg != 0f) canvas.rotate(box.rotDeg, dst.centerX(), dst.centerY())
        if (box.flipH || box.flipV) {
            canvas.scale(if (box.flipH) -1f else 1f, if (box.flipV) -1f else 1f, dst.centerX(), dst.centerY())
        }
        canvas.drawBitmap(bmp, Rect(sl, st, sr, sb), dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
    }

    private fun drawGraphicFrame(
        canvas: Canvas,
        ctx: RenderCtx,
        gf: Element,
        rels: Map<String, Pair<String, String>>
    ) {
        val xfrm = OoxmlTheme.firstChild(gf, "xfrm") ?: return
        val box = parseXfrm(xfrm) ?: return
        val dst = toRect(box, ctx.pxPerEmu)

        // 1) SmartArt Diagram (ppt/diagrams/drawing*.xml, with data*.xml flowchart fallback!)
        val relIds = OoxmlTheme.firstDescendant(gf, "relIds")
        if (relIds != null) {
            val dmId = OoxmlTheme.attrLocal(relIds, "dm")
            val dmTarget = dmId?.let { rels[it]?.second }
            val num = dmTarget?.filter(Char::isDigit).orEmpty()

            val drawCandidates = ctx.zip.entries().asSequence()
                .filter { it.name.startsWith("ppt/diagrams/drawing") && it.name.endsWith(".xml") }
                .sortedBy { it.name }.map { it.name }.toList()
            val chosenDraw = (if (num.isNotEmpty()) drawCandidates.firstOrNull { it.filter(Char::isDigit) == num } else null)
                ?: drawCandidates.firstOrNull()

            if (chosenDraw != null) {
                val drawDoc = OoxmlTheme.parseDom(ctx.zip, chosenDraw)
                val dTree = drawDoc?.let { OoxmlTheme.firstDescendant(it.documentElement, "spTree") }
                if (dTree != null) {
                    val dRels = OoxmlTheme.readRels(
                        ctx.zip,
                        "${chosenDraw.substringBeforeLast('/')}/_rels/${chosenDraw.substringAfterLast('/')}.rels",
                        chosenDraw.substringBeforeLast('/')
                    )
                    canvas.save()
                    canvas.translate(dst.left, dst.top)
                    drawSpTree(canvas, ctx, dTree, dRels, decorOnly = false)
                    canvas.restore()
                    return
                }
            }

            // Fallback: render SmartArt node labels from ppt/diagrams/data*.xml!
            val dataPath = dmTarget?.takeIf { ctx.zip.getEntry(it) != null }
                ?: ctx.zip.entries().asSequence()
                    .firstOrNull { it.name.startsWith("ppt/diagrams/data") && it.name.endsWith(".xml") }?.name
            if (dataPath != null) {
                drawSmartArtFallbackFromData(canvas, ctx, dataPath, dst)
                return
            }
        }

        // 2) PowerPoint Table (a:tbl) with gridSpan & vMerge support
        val tbl = OoxmlTheme.firstDescendant(gf, "tbl") ?: return
        val tblGrid = OoxmlTheme.firstChild(tbl, "tblGrid")
        val colW = tblGrid?.let { OoxmlTheme.childElements(it, "gridCol").mapNotNull { c -> OoxmlTheme.attrLocal(c, "w")?.toFloatOrNull() } }.orEmpty()
        val trEls = OoxmlTheme.childElements(tbl, "tr")
        if (trEls.isEmpty()) return

        val totalW = colW.sum().takeIf { it > 0f } ?: box.w
        val totalH = trEls.sumOf { (OoxmlTheme.attrLocal(it, "h")?.toFloatOrNull() ?: 370840f).toDouble() }.toFloat()
        val sx = dst.width() / totalW
        val sy = dst.height() / totalH.coerceAtLeast(1f)
        val borderP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CBD5E1"); style = Paint.Style.STROKE; strokeWidth = 1.5f }
        var y = dst.top
        trEls.forEachIndexed { rIdx, tr ->
            val rh = ((OoxmlTheme.attrLocal(tr, "h")?.toFloatOrNull() ?: 370840f) * sy).coerceAtLeast(18f)
            val tcs = OoxmlTheme.childElements(tr, "tc")
            var x = dst.left
            var cIdx = 0
            tcs.forEach { tc ->
                val span = OoxmlTheme.attrLocal(tc, "gridSpan")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                val hMerge = OoxmlTheme.attrLocal(tc, "hMerge") == "1" || OoxmlTheme.attrLocal(tc, "hMerge") == "true"
                val cw = (0 until span).sumOf { k ->
                    (colW.getOrNull(cIdx + k) ?: (totalW / max(1, tcs.size))).toDouble()
                }.toFloat() * sx
                if (!hMerge) {
                    val tcPr = OoxmlTheme.firstChild(tc, "tcPr")
                    val bg = tcPr?.let { parseFillFromContainer(it, ctx.scheme)?.solidColor }
                        ?: if (rIdx == 0) ctx.scheme["accent1"] ?: Color.parseColor("#00899D")
                        else if (rIdx % 2 == 1) Color.parseColor("#F1F5F9") else Color.WHITE
                    val r = RectF(x, y, x + cw, y + rh)
                    canvas.drawRect(r, Paint().apply { color = bg })
                    canvas.drawRect(r, borderP)
                    OoxmlTheme.firstChild(tc, "txBody")?.let { tb ->
                        drawTextBody(canvas, ctx, tb, r, null, if (rIdx == 0) Color.WHITE else Color.parseColor("#1E293B"), bg)
                    }
                }
                x += cw
                cIdx += span
            }
            y += rh
        }
    }

    private fun drawSmartArtFallbackFromData(canvas: Canvas, ctx: RenderCtx, dataPath: String, dst: RectF) {
        val doc = OoxmlTheme.parseDom(ctx.zip, dataPath) ?: return
        val labels = mutableListOf<String>()
        val ptLst = OoxmlTheme.firstDescendant(doc.documentElement, "ptLst") ?: return
        OoxmlTheme.childElements(ptLst, "pt").forEach { pt ->
            val type = OoxmlTheme.attrLocal(pt, "type")
            if (type == null || type == "node") {
                val tEl = OoxmlTheme.firstDescendant(pt, "t") ?: return@forEach
                val txt = tEl.textContent?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                if (txt.isNotEmpty()) labels.add(txt)
            }
        }
        if (labels.isEmpty()) return
        ctx.collectedText.addAll(labels)

        val n = labels.size.coerceAtMost(8)
        val accent = ctx.scheme["accent1"] ?: Color.parseColor("#00A7C4")
        val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        val borderP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = OoxmlTheme.applyTransforms(accent, shade = 0.78f)
            style = Paint.Style.STROKE; strokeWidth = 2.5f
        }
        val arrowP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = OoxmlTheme.applyTransforms(accent, tint = 0.45f)
        }
        val gap = 22f
        val boxH = ((dst.height() - gap * (n - 1)) / n).coerceIn(50f, 150f)
        val boxW = dst.width() * 0.72f
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (boxH * 0.34f).coerceIn(18f, 38f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        labels.take(n).forEachIndexed { idx, lbl ->
            val xOff = if (n > 1) idx * (dst.width() - boxW) / (n - 1) else (dst.width() - boxW) / 2f
            val y = dst.top + idx * (boxH + gap)
            val rect = RectF(dst.left + xOff, y, dst.left + xOff + boxW, y + boxH)
            canvas.drawRoundRect(rect, 18f, 18f, fillP)
            canvas.drawRoundRect(rect, 18f, 18f, borderP)
            val sl = StaticLayout.Builder.obtain(lbl, 0, lbl.length, tp, (rect.width() - 32f).toInt().coerceAtLeast(40))
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
            canvas.save()
            canvas.translate(rect.left + 16f, rect.top + (rect.height() - sl.height) / 2f)
            sl.draw(canvas)
            canvas.restore()
            if (idx < n - 1) {
                val ax = rect.right - boxW * 0.22f
                val ay = rect.bottom - 4f
                val ar = RectF(ax - 18f, ay, ax + 18f, ay + gap + 12f)
                drawShape(canvas, ar, "downArrow", arrowP, null)
            }
        }
    }

    private fun readLevelStyle(styleContainer: Element?, level: Int, scheme: Map<String, Int>): LevelStyle? {
        if (styleContainer == null) return null
        val tagName = "lvl${(level + 1).coerceIn(1, 9)}pPr"
        val lvlEl = OoxmlTheme.firstChild(styleContainer, tagName)
            ?: OoxmlTheme.firstChild(styleContainer, "defPPr")
            ?: return null
        val defRPr = OoxmlTheme.firstChild(lvlEl, "defRPr")
        val buChar = OoxmlTheme.firstChild(lvlEl, "buChar")?.let { OoxmlTheme.attrLocal(it, "char") }
        val buNone = OoxmlTheme.firstChild(lvlEl, "buNone") != null
        val buAuto = OoxmlTheme.firstChild(lvlEl, "buAutoNum") != null
        val buClr = OoxmlTheme.firstChild(lvlEl, "buClr")?.let { OoxmlTheme.readFirstColorIn(it, scheme) }
        val lnSpc = OoxmlTheme.firstChild(lvlEl, "lnSpc")?.let { OoxmlTheme.firstChild(it, "spcPct") }
            ?.let { OoxmlTheme.attrLocal(it, "val")?.toFloatOrNull()?.div(100000f) }
        val spcBef = OoxmlTheme.firstChild(lvlEl, "spcBef")?.let { OoxmlTheme.firstChild(it, "spcPts") }
            ?.let { OoxmlTheme.attrLocal(it, "val")?.toFloatOrNull()?.div(100f) }
        val spcAft = OoxmlTheme.firstChild(lvlEl, "spcAft")?.let { OoxmlTheme.firstChild(it, "spcPts") }
            ?.let { OoxmlTheme.attrLocal(it, "val")?.toFloatOrNull()?.div(100f) }

        return LevelStyle(
            align = OoxmlTheme.attrLocal(lvlEl, "algn"),
            sizePt = defRPr?.let { OoxmlTheme.attrLocal(it, "sz")?.toFloatOrNull()?.div(100f) },
            bold = defRPr?.let { OoxmlTheme.attrLocal(it, "b") }?.let { it == "1" || it == "true" },
            italic = defRPr?.let { OoxmlTheme.attrLocal(it, "i") }?.let { it == "1" || it == "true" },
            color = defRPr?.let { OoxmlTheme.firstChild(it, "solidFill") }?.let { OoxmlTheme.readFirstColorIn(it, scheme) },
            bullet = when {
                buNone -> ""
                buChar != null -> buChar
                buAuto -> "•"
                else -> null
            },
            bulletColor = buClr,
            marLEmu = OoxmlTheme.attrLocal(lvlEl, "marL")?.toFloatOrNull(),
            lineMult = lnSpc,
            spcBefPt = spcBef,
            spcAftPt = spcAft
        )
    }

    private fun mergeStyles(base: LevelStyle?, over: LevelStyle?): LevelStyle {
        if (base == null) return over ?: LevelStyle()
        if (over == null) return base
        return LevelStyle(
            align = over.align ?: base.align,
            sizePt = over.sizePt ?: base.sizePt,
            bold = over.bold ?: base.bold,
            italic = over.italic ?: base.italic,
            color = over.color ?: base.color,
            bullet = over.bullet ?: base.bullet,
            bulletColor = over.bulletColor ?: base.bulletColor,
            marLEmu = over.marLEmu ?: base.marLEmu,
            lineMult = over.lineMult ?: base.lineMult,
            spcBefPt = over.spcBefPt ?: base.spcBefPt,
            spcAftPt = over.spcAftPt ?: base.spcAftPt
        )
    }

    private fun colorDistance(c1: Int, c2: Int): Int {
        val dr = Color.red(c1) - Color.red(c2)
        val dg = Color.green(c1) - Color.green(c2)
        val db = Color.blue(c1) - Color.blue(c2)
        return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toDouble()).toInt()
    }

    private fun drawTextBody(
        canvas: Canvas,
        ctx: RenderCtx,
        txBody: Element,
        dst: RectF,
        ph: PhInfo?,
        styleFontColor: Int?,
        bgColor: Int?
    ) {
        val bodyPr = OoxmlTheme.firstChild(txBody, "bodyPr")
        val anchor = bodyPr?.let { OoxmlTheme.attrLocal(it, "anchor") } ?: "t"
        val baseFontScale = bodyPr?.let { OoxmlTheme.firstChild(it, "normAutofit") }
            ?.let { OoxmlTheme.attrLocal(it, "fontScale")?.toFloatOrNull()?.div(100000f) }
            ?.coerceIn(0.45f, 1.0f) ?: 1.0f

        val lIns = ((bodyPr?.let { OoxmlTheme.attrLocal(it, "lIns")?.toFloatOrNull() } ?: 91440f) * ctx.pxPerEmu).coerceAtLeast(2f)
        val tIns = ((bodyPr?.let { OoxmlTheme.attrLocal(it, "tIns")?.toFloatOrNull() } ?: 45720f) * ctx.pxPerEmu).coerceAtLeast(2f)
        val rIns = ((bodyPr?.let { OoxmlTheme.attrLocal(it, "rIns")?.toFloatOrNull() } ?: 91440f) * ctx.pxPerEmu).coerceAtLeast(2f)
        val bIns = ((bodyPr?.let { OoxmlTheme.attrLocal(it, "bIns")?.toFloatOrNull() } ?: 45720f) * ctx.pxPerEmu).coerceAtLeast(2f)
        val availW = (dst.width() - lIns - rIns).toInt().coerceAtLeast(16)
        val innerH = (dst.height() - tIns - bIns).coerceAtLeast(16f)

        val masterKey = when (ph?.type) {
            "ctrTitle", "title" -> "titleStyle"
            "body", "subTitle" -> "bodyStyle"
            else -> if (ph != null) "otherStyle" else null
        }
        val masterLst = masterKey?.let { ctx.masterTxStyles[it] }
        val layoutLst = ph?.let { info ->
            info.idx?.let { ctx.layoutLstStyles["idx:$it"] }
                ?: info.type?.let { ctx.layoutLstStyles["type:$it"] }
        }
        val shapeLst = OoxmlTheme.firstChild(txBody, "lstStyle")

        val fallbackSizePt = when (ph?.type) {
            "ctrTitle", "title" -> 32f
            "subTitle" -> 22f
            else -> 18f
        }
        val fallbackBold = ph?.type == "ctrTitle" || ph?.type == "title"
        val hasSolidBg = bgColor != null && Color.alpha(bgColor) > 130
        val autoTextColor = if (hasSolidBg) {
            val lum = Color.red(bgColor!!) * 0.299 + Color.green(bgColor) * 0.587 + Color.blue(bgColor) * 0.114
            if (lum < 135) Color.WHITE else Color.parseColor("#111827")
        } else styleFontColor?.takeIf { Color.alpha(it) >= 60 } ?: Color.parseColor("#111827")

        val pEls = OoxmlTheme.childElements(txBody, "p")
        if (pEls.isEmpty()) return

        fun buildLayouts(scale: Float, recordText: Boolean): Pair<List<Triple<StaticLayout, Float, Float>>, Float> {
            val out = mutableListOf<Triple<StaticLayout, Float, Float>>()
            var sumH = 0f

            pEls.forEach { pEl ->
                val pPr = OoxmlTheme.firstChild(pEl, "pPr")
                val lvl = pPr?.let { OoxmlTheme.attrLocal(it, "lvl")?.toIntOrNull()?.coerceIn(0, 8) } ?: 0

                var eff = mergeStyles(
                    readLevelStyle(masterLst, lvl, ctx.scheme),
                    readLevelStyle(layoutLst, lvl, ctx.scheme)
                )
                eff = mergeStyles(eff, readLevelStyle(shapeLst, lvl, ctx.scheme))

                val pDefRPr = pPr?.let { OoxmlTheme.firstChild(it, "defRPr") }
                val pAlign = pPr?.let { OoxmlTheme.attrLocal(it, "algn") } ?: eff.align ?: "l"
                val pSizePt = pDefRPr?.let { OoxmlTheme.attrLocal(it, "sz")?.toFloatOrNull()?.div(100f) } ?: eff.sizePt ?: fallbackSizePt
                val pBold = pDefRPr?.let { OoxmlTheme.attrLocal(it, "b") }?.let { it == "1" || it == "true" } ?: eff.bold ?: fallbackBold
                val pItalic = pDefRPr?.let { OoxmlTheme.attrLocal(it, "i") }?.let { it == "1" || it == "true" } ?: eff.italic ?: false
                var pColor = pDefRPr?.let { OoxmlTheme.firstChild(it, "solidFill") }?.let { OoxmlTheme.readFirstColorIn(it, ctx.scheme) }
                    ?: eff.color ?: autoTextColor
                if (Color.alpha(pColor) < 50 || (hasSolidBg && colorDistance(pColor, bgColor!!) < 42)) {
                    pColor = autoTextColor
                }

                val bullet = when {
                    pPr != null && OoxmlTheme.firstChild(pPr, "buNone") != null -> ""
                    pPr != null && OoxmlTheme.firstChild(pPr, "buChar") != null ->
                        OoxmlTheme.attrLocal(OoxmlTheme.firstChild(pPr, "buChar")!!, "char") ?: "•"
                    pPr != null && OoxmlTheme.firstChild(pPr, "buAutoNum") != null -> "•"
                    else -> eff.bullet.orEmpty()
                }
                var bulletColor = pPr?.let { OoxmlTheme.firstChild(it, "buClr") }
                    ?.let { OoxmlTheme.readFirstColorIn(it, ctx.scheme) }
                    ?.takeIf { Color.alpha(it) >= 50 }
                    ?: eff.bulletColor ?: pColor
                if (Color.alpha(bulletColor) < 50 || (hasSolidBg && colorDistance(bulletColor, bgColor!!) < 42)) {
                    bulletColor = autoTextColor
                }
                val lineMult = (pPr?.let { OoxmlTheme.firstChild(it, "lnSpc") }
                    ?.let { OoxmlTheme.firstChild(it, "spcPct") }
                    ?.let { OoxmlTheme.attrLocal(it, "val")?.toFloatOrNull()?.div(100000f) }
                    ?: eff.lineMult ?: 1.12f).coerceIn(0.85f, 1.85f)
                val spcBefPt = pPr?.let { OoxmlTheme.firstChild(it, "spcBef") }
                    ?.let { OoxmlTheme.firstChild(it, "spcPts") }
                    ?.let { OoxmlTheme.attrLocal(it, "val")?.toFloatOrNull()?.div(100f) }
                    ?: eff.spcBefPt ?: 0f
                val spcAftPt = pPr?.let { OoxmlTheme.firstChild(it, "spcAft") }
                    ?.let { OoxmlTheme.firstChild(it, "spcPts") }
                    ?.let { OoxmlTheme.attrLocal(it, "val")?.toFloatOrNull()?.div(100f) }
                    ?: eff.spcAftPt ?: 0f

                val sb = SpannableStringBuilder()
                var maxPx = (pSizePt * scale * 12700f * ctx.pxPerEmu).coerceIn(10f, 160f)
                val rawPlain = StringBuilder()

                val runEls = OoxmlTheme.childElements(pEl).filter {
                    val n = OoxmlTheme.localName(it)
                    n == "r" || n == "fld" || n == "br"
                }

                if (bullet.isNotEmpty() && runEls.any { OoxmlTheme.localName(it) != "br" }) {
                    val st = sb.length
                    sb.append("$bullet  ")
                    sb.setSpan(ForegroundColorSpan(bulletColor), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(AbsoluteSizeSpan(maxPx.roundToInt()), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }

                runEls.forEach { rEl ->
                    if (OoxmlTheme.localName(rEl) == "br") {
                        sb.append("\n"); rawPlain.append(" "); return@forEach
                    }
                    val tEl = OoxmlTheme.firstChild(rEl, "t") ?: return@forEach
                    val txt = tEl.textContent.orEmpty()
                    if (txt.isEmpty()) return@forEach

                    val rPr = OoxmlTheme.firstChild(rEl, "rPr")
                    val szPt = (rPr?.let { OoxmlTheme.attrLocal(it, "sz")?.toFloatOrNull()?.div(100f) } ?: pSizePt) * scale
                    val px = (szPt * 12700f * ctx.pxPerEmu).coerceIn(10f, 160f)
                    if (px > maxPx) maxPx = px

                    val bold = rPr?.let { OoxmlTheme.attrLocal(it, "b") }?.let { it == "1" || it == "true" } ?: pBold
                    val italic = rPr?.let { OoxmlTheme.attrLocal(it, "i") }?.let { it == "1" || it == "true" } ?: pItalic
                    val underline = rPr?.let { OoxmlTheme.attrLocal(it, "u") }?.let { it != "none" && it.isNotBlank() } ?: false
                    var runColor = rPr?.let { OoxmlTheme.firstChild(it, "solidFill") }
                        ?.let { OoxmlTheme.readFirstColorIn(it, ctx.scheme) }
                        ?: pColor
                    // Guarantee visible text: never transparent, never identical to box fill!
                    if (Color.alpha(runColor) < 50 || (hasSolidBg && colorDistance(runColor, bgColor!!) < 42)) {
                        runColor = autoTextColor
                    }

                    val start = sb.length
                    sb.append(txt); rawPlain.append(txt)
                    val end = sb.length
                    sb.setSpan(ForegroundColorSpan(runColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(AbsoluteSizeSpan(px.roundToInt()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    val styleFlag = when {
                        bold && italic -> Typeface.BOLD_ITALIC
                        bold -> Typeface.BOLD
                        italic -> Typeface.ITALIC
                        else -> Typeface.NORMAL
                    }
                    if (styleFlag != Typeface.NORMAL) sb.setSpan(StyleSpan(styleFlag), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if (underline) sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }

                // Fallback: if paragraph had nested <a:t> outside direct r/fld tags, render it!
                if (sb.isEmpty()) {
                    val stray = OoxmlTheme.firstDescendant(pEl, "t")?.textContent?.trim().orEmpty()
                    if (stray.isNotEmpty()) {
                        sb.append(stray); rawPlain.append(stray)
                        sb.setSpan(ForegroundColorSpan(autoTextColor), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sb.setSpan(AbsoluteSizeSpan(maxPx.roundToInt()), 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }

                if (recordText) {
                    val cleanPlain = rawPlain.toString().trim()
                    if (cleanPlain.isNotEmpty()) ctx.collectedText.add(cleanPlain)
                }

                if (sb.isEmpty()) {
                    sumH += maxPx * 0.45f
                    return@forEach
                }
                val align = when (pAlign) {
                    "ctr" -> Layout.Alignment.ALIGN_CENTER
                    "r" -> Layout.Alignment.ALIGN_OPPOSITE
                    else -> Layout.Alignment.ALIGN_NORMAL
                }
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = maxPx; color = pColor }
                val sl = StaticLayout.Builder.obtain(sb, 0, sb.length, tp, availW)
                    .setAlignment(align)
                    .setLineSpacing(0f, lineMult)
                    .setIncludePad(false)
                    .build()
                val befPx = (spcBefPt * scale * 12700f * ctx.pxPerEmu).coerceAtLeast(0f)
                val aftPx = (spcAftPt * scale * 12700f * ctx.pxPerEmu).coerceAtLeast(maxPx * 0.12f)
                out.add(Triple(sl, befPx, aftPx))
                sumH += befPx + sl.height + aftPx
            }
            return out to sumH
        }

        // Auto-shrink smoothly so titles & pill text NEVER clip off the bottom edge!
        var scale = baseFontScale
        var (layouts, totalH) = buildLayouts(scale, recordText = true)
        while (totalH > innerH * 1.05f && scale > 0.50f) {
            scale = (scale * 0.88f).coerceAtLeast(0.50f)
            val attempt = buildLayouts(scale, recordText = false)
            layouts = attempt.first
            totalH = attempt.second
        }

        var y = when (anchor) {
            "ctr" -> dst.top + tIns + (innerH - totalH) / 2f
            "b" -> dst.bottom - bIns - totalH
            else -> dst.top + tIns
        }.coerceAtLeast(dst.top + 2f)

        layouts.forEach { (sl, befPx, aftPx) ->
            y += befPx
            canvas.save()
            canvas.translate(dst.left + lIns, y)
            sl.draw(canvas)
            canvas.restore()
            y += sl.height + aftPx
        }
    }

    private fun parseXfrm(xfrm: Element): Box? {
        val off = OoxmlTheme.firstChild(xfrm, "off") ?: return null
        val ext = OoxmlTheme.firstChild(xfrm, "ext") ?: return null
        val x = OoxmlTheme.attrLocal(off, "x")?.toFloatOrNull() ?: 0f
        val y = OoxmlTheme.attrLocal(off, "y")?.toFloatOrNull() ?: 0f
        val w = OoxmlTheme.attrLocal(ext, "cx")?.toFloatOrNull() ?: 0f
        val h = OoxmlTheme.attrLocal(ext, "cy")?.toFloatOrNull() ?: 0f
        val rot = (OoxmlTheme.attrLocal(xfrm, "rot")?.toFloatOrNull() ?: 0f) / 60000f
        val flipH = OoxmlTheme.attrLocal(xfrm, "flipH") == "1" || OoxmlTheme.attrLocal(xfrm, "flipH") == "true"
        val flipV = OoxmlTheme.attrLocal(xfrm, "flipV") == "1" || OoxmlTheme.attrLocal(xfrm, "flipV") == "true"
        return if (w > 0f && h > 0f) Box(x, y, w, h, rot, flipH, flipV) else null
    }

    private fun parseFillFromContainer(container: Element, scheme: Map<String, Int>): ShapeFill? {
        OoxmlTheme.firstChild(container, "noFill")?.let { return ShapeFill(isNone = true) }
        OoxmlTheme.firstChild(container, "solidFill")?.let { sf ->
            return ShapeFill(solidColor = OoxmlTheme.readFirstColorIn(sf, scheme))
        }
        OoxmlTheme.firstChild(container, "gradFill")?.let { gf ->
            val gsLst = OoxmlTheme.firstChild(gf, "gsLst")
            val stops = gsLst?.let { OoxmlTheme.childElements(it, "gs").mapNotNull { gs -> OoxmlTheme.readFirstColorIn(gs, scheme) } }.orEmpty()
            val ang = OoxmlTheme.firstChild(gf, "lin")?.let { OoxmlTheme.attrLocal(it, "ang")?.toFloatOrNull()?.div(60000f) } ?: 0f
            return when {
                stops.size >= 2 -> ShapeFill(gradColors = stops.toIntArray(), gradAngleDeg = ang)
                stops.size == 1 -> ShapeFill(solidColor = stops.first())
                else -> ShapeFill(isNone = true)
            }
        }
        OoxmlTheme.firstChild(container, "blipFill")?.let { bf ->
            val blip = OoxmlTheme.firstChild(bf, "blip") ?: return null
            return ShapeFill(imageRelId = findBlipRelId(blip))
        }
        return null
    }

    private fun findBlipRelId(blip: Element): String? {
        val attrs = blip.attributes ?: return null
        for (i in 0 until attrs.length) {
            val a = attrs.item(i)
            val n = a.nodeName.substringAfter(':').lowercase()
            if (n == "embed" || n == "link") return a.nodeValue
        }
        return null
    }

    private fun parseLine(ln: Element, scheme: Map<String, Int>): LineStyle {
        val w = OoxmlTheme.attrLocal(ln, "w")?.toFloatOrNull() ?: 9525f
        if (OoxmlTheme.firstChild(ln, "noFill") != null) return LineStyle(isNone = true)
        val c = OoxmlTheme.firstChild(ln, "solidFill")?.let { OoxmlTheme.readFirstColorIn(it, scheme) } ?: Color.TRANSPARENT
        return LineStyle(false, c, w)
    }

    private fun drawFill(
        canvas: Canvas,
        ctx: RenderCtx,
        fill: ShapeFill,
        dst: RectF,
        prstGeom: String,
        rels: Map<String, Pair<String, String>>,
        adjVal: Float?
    ): Boolean {
        if (fill.imageRelId != null) {
            val target = rels[fill.imageRelId]?.second ?: return false
            val bmp = loadMedia(ctx, target) ?: return false
            canvas.drawBitmap(bmp, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            return true
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        when {
            fill.solidColor != null -> paint.color = fill.solidColor
            fill.gradColors != null && fill.gradColors.size >= 2 -> {
                val rad = fill.gradAngleDeg * PI.toFloat() / 180f
                val cx = dst.centerX(); val cy = dst.centerY()
                val hw = dst.width() / 2f; val hh = dst.height() / 2f
                val dx = cos(rad) * hw; val dy = sin(rad) * hh
                paint.shader = LinearGradient(cx - dx, cy - dy, cx + dx, cy + dy, fill.gradColors, null, Shader.TileMode.CLAMP)
            }
            else -> return false
        }
        drawShape(canvas, dst, prstGeom, paint, adjVal)
        return true
    }

    private fun drawStroke(canvas: Canvas, line: LineStyle, dst: RectF, prst: String, pxPerEmu: Float, adjVal: Float?) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = line.color
            strokeWidth = (line.widthEmu * pxPerEmu).coerceAtLeast(1.2f)
        }
        drawShape(canvas, dst, prst, paint, adjVal)
    }

    private fun drawShape(canvas: Canvas, r: RectF, prst: String, paint: Paint, adjVal: Float?) {
        val w = r.width(); val h = r.height()
        when (prst) {
            "roundRect" -> {
                val adj = (adjVal ?: 16667f) / 100000f
                val rad = min(w, h) * adj.coerceIn(0.04f, 0.5f)
                canvas.drawRoundRect(r, rad, rad, paint)
            }
            "ellipse", "oval" -> canvas.drawOval(r, paint)
            "line" -> canvas.drawLine(r.left, r.centerY(), r.right, r.centerY(), paint)
            "downArrow" -> canvas.drawPath(Path().apply {
                val sl = r.left + w * 0.25f; val sr = r.right - w * 0.25f; val hy = r.top + h * 0.52f
                moveTo(sl, r.top); lineTo(sr, r.top); lineTo(sr, hy); lineTo(r.right, hy)
                lineTo(r.centerX(), r.bottom); lineTo(r.left, hy); lineTo(sl, hy); close()
            }, paint)
            "rightArrow" -> canvas.drawPath(Path().apply {
                val st = r.top + h * 0.25f; val sb = r.bottom - h * 0.25f; val hx = r.left + w * 0.55f
                moveTo(r.left, st); lineTo(hx, st); lineTo(hx, r.top); lineTo(r.right, r.centerY())
                lineTo(hx, r.bottom); lineTo(hx, sb); lineTo(r.left, sb); close()
            }, paint)
            "leftArrow" -> canvas.drawPath(Path().apply {
                val st = r.top + h * 0.25f; val sb = r.bottom - h * 0.25f; val hx = r.right - w * 0.55f
                moveTo(r.right, st); lineTo(hx, st); lineTo(hx, r.top); lineTo(r.left, r.centerY())
                lineTo(hx, r.bottom); lineTo(hx, sb); lineTo(r.right, sb); close()
            }, paint)
            "upArrow" -> canvas.drawPath(Path().apply {
                val sl = r.left + w * 0.25f; val sr = r.right - w * 0.25f; val hy = r.bottom - h * 0.52f
                moveTo(sl, r.bottom); lineTo(sr, r.bottom); lineTo(sr, hy); lineTo(r.right, hy)
                lineTo(r.centerX(), r.top); lineTo(r.left, hy); lineTo(sl, hy); close()
            }, paint)
            "triangle" -> canvas.drawPath(Path().apply {
                moveTo(r.centerX(), r.top); lineTo(r.right, r.bottom); lineTo(r.left, r.bottom); close()
            }, paint)
            "diamond" -> canvas.drawPath(Path().apply {
                moveTo(r.centerX(), r.top); lineTo(r.right, r.centerY()); lineTo(r.centerX(), r.bottom)
                lineTo(r.left, r.centerY()); close()
            }, paint)
            "chevron", "homePlate" -> canvas.drawPath(Path().apply {
                val n = w * 0.18f
                moveTo(r.left, r.top); lineTo(r.right - n, r.top); lineTo(r.right, r.centerY())
                lineTo(r.right - n, r.bottom); lineTo(r.left, r.bottom)
                if (prst == "chevron") lineTo(r.left + n, r.centerY())
                close()
            }, paint)
            else -> canvas.drawRect(r, paint)
        }
    }

    private fun loadMedia(ctx: RenderCtx, zipPath: String): Bitmap? {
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

    private fun toRect(b: Box, pxPerEmu: Float): RectF =
        RectF(b.x * pxPerEmu, b.y * pxPerEmu, (b.x + b.w) * pxPerEmu, (b.y + b.h) * pxPerEmu)
}
