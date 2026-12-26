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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * DOM-backed true-coordinate OOXML PowerPoint (.pptx) Canvas Renderer.
 * Built on Android's native DocumentBuilderFactory — ZERO XmlPullParser depth bugs possible!
 * Renders slides with exact shapes, backgrounds, SmartArt diagrams, tables, cropped images,
 * inline run colors, font sizes (per-run!), bold/italic/underline, alignment, and bullets.
 */
object PptxCanvasRenderer {

    private const val DEFAULT_SLD_W = 12192000f
    private const val DEFAULT_SLD_H = 6858000f

    private data class Box(val x: Float, val y: Float, val w: Float, val h: Float, val rotDeg: Float = 0f)
    private data class ShapeFill(val isNone: Boolean = false, val solidColor: Int? = null, val gradColors: IntArray? = null, val imageRelId: String? = null)
    private data class LineStyle(val isNone: Boolean = false, val color: Int = Color.TRANSPARENT, val widthEmu: Float = 0f)
    private data class PhInfo(val type: String?, val idx: String?)

    private data class RenderCtx(
        val zip: ZipFile,
        val scheme: Map<String, Int>,
        val pxPerEmu: Float,
        val mediaCache: MutableMap<String, Bitmap?>,
        val layoutPh: Map<String, Box>,
        val masterPh: Map<String, Box>,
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

                    val ctx = RenderCtx(
                        zip = zip,
                        scheme = scheme,
                        pxPerEmu = pxPerEmu,
                        mediaCache = mediaCache,
                        layoutPh = layoutDoc?.let { readPlaceholders(it.documentElement) }.orEmpty(),
                        masterPh = masterDoc?.let { readPlaceholders(it.documentElement) }.orEmpty(),
                        collectedText = mutableListOf()
                    )

                    val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    canvas.drawColor(Color.WHITE)

                    val drewBg = (slideDoc != null && drawBg(canvas, ctx, slideDoc.documentElement, sRels)) ||
                        (layoutDoc != null && drawBg(canvas, ctx, layoutDoc.documentElement, lRels)) ||
                        (masterDoc != null && drawBg(canvas, ctx, masterDoc.documentElement, mRels))
                    if (!drewBg) canvas.drawColor(Color.WHITE)

                    // Draw decorative non-placeholder shapes from layout (if any)
                    if (layoutDoc != null) {
                        OoxmlTheme.firstDescendant(layoutDoc.documentElement, "spTree")?.let { tree ->
                            drawSpTree(canvas, ctx, tree, lRels, decorOnly = true)
                        }
                    }

                    // Draw full slide shape tree at EXACT coordinates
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

    private fun readPlaceholders(root: Element): Map<String, Box> {
        val map = mutableMapOf<String, Box>()
        val tree = OoxmlTheme.firstDescendant(root, "spTree") ?: return map
        OoxmlTheme.childElements(tree, "sp").forEach { sp ->
            val phEl = OoxmlTheme.firstDescendant(sp, "ph") ?: return@forEach
            val spPr = OoxmlTheme.firstChild(sp, "spPr") ?: return@forEach
            val box = OoxmlTheme.firstChild(spPr, "xfrm")?.let { parseXfrm(it) } ?: return@forEach
            OoxmlTheme.attrLocal(phEl, "type")?.let { map["type:$it"] = box }
            OoxmlTheme.attrLocal(phEl, "idx")?.let { map["idx:$it"] = box }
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
                    if (choice != null) drawSpTree(canvas, ctx, choice, rels, decorOnly)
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

        if (fill != null && !fill.isNone) {
            drawFill(canvas, ctx, fill, dst, prstGeom, rels, adjVal)
        }
        if (line != null && !line.isNone && line.color != Color.TRANSPARENT) {
            drawStroke(canvas, line, dst, prstGeom, ctx.pxPerEmu, adjVal)
        }

        if (!decorOnly) {
            val txBody = OoxmlTheme.firstChild(sp, "txBody")
            if (txBody != null) {
                drawTextBody(canvas, ctx, txBody, dst, ph, styleFontColor, fill?.solidColor)
            }
        }
        canvas.restore()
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
        canvas.drawLine(dst.left, dst.top, dst.right, dst.bottom, p)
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

        // 1) SmartArt Diagram (ppt/diagrams/drawing*.xml)
        val relIds = OoxmlTheme.firstDescendant(gf, "relIds")
        if (relIds != null) {
            val dmId = OoxmlTheme.attrLocal(relIds, "dm")
            val dmTarget = dmId?.let { rels[it]?.second }
            val candidates = ctx.zip.entries().asSequence()
                .filter { it.name.startsWith("ppt/diagrams/drawing") && it.name.endsWith(".xml") }
                .sortedBy { it.name }.map { it.name }.toList()
            val chosen = dmTarget?.let { dt ->
                val num = dt.filter(Char::isDigit)
                candidates.firstOrNull { it.filter(Char::isDigit) == num }
            } ?: candidates.firstOrNull()
            if (chosen != null) {
                val drawDoc = OoxmlTheme.parseDom(ctx.zip, chosen)
                val dTree = drawDoc?.let { OoxmlTheme.firstDescendant(it.documentElement, "spTree") }
                if (dTree != null) {
                    val dRels = OoxmlTheme.readRels(
                        ctx.zip,
                        "${chosen.substringBeforeLast('/')}/_rels/${chosen.substringAfterLast('/')}.rels",
                        chosen.substringBeforeLast('/')
                    )
                    canvas.save()
                    canvas.translate(dst.left, dst.top)
                    drawSpTree(canvas, ctx, dTree, dRels, decorOnly = false)
                    canvas.restore()
                    return
                }
            }
        }

        // 2) PowerPoint Table (a:tbl)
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
            tcs.forEachIndexed { cIdx, tc ->
                val cw = (colW.getOrNull(cIdx) ?: (totalW / max(1, tcs.size))) * sx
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
                x += cw
            }
            y += rh
        }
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
        val lIns = ((bodyPr?.let { OoxmlTheme.attrLocal(it, "lIns")?.toFloatOrNull() } ?: 91440f) * ctx.pxPerEmu).coerceAtLeast(2f)
        val tIns = ((bodyPr?.let { OoxmlTheme.attrLocal(it, "tIns")?.toFloatOrNull() } ?: 45720f) * ctx.pxPerEmu).coerceAtLeast(2f)
        val rIns = ((bodyPr?.let { OoxmlTheme.attrLocal(it, "rIns")?.toFloatOrNull() } ?: 91440f) * ctx.pxPerEmu).coerceAtLeast(2f)
        val bIns = ((bodyPr?.let { OoxmlTheme.attrLocal(it, "bIns")?.toFloatOrNull() } ?: 45720f) * ctx.pxPerEmu).coerceAtLeast(2f)
        val availW = (dst.width() - lIns - rIns).toInt().coerceAtLeast(16)

        val defaultSizePt = when (ph?.type) {
            "ctrTitle", "title" -> 32f
            "subTitle" -> 22f
            else -> 18f
        }
        val defaultBold = ph?.type == "ctrTitle" || ph?.type == "title"
        val autoTextColor = if (bgColor != null && Color.alpha(bgColor) > 120) {
            val lum = Color.red(bgColor) * 0.299 + Color.green(bgColor) * 0.587 + Color.blue(bgColor) * 0.114
            if (lum < 128) Color.WHITE else Color.parseColor("#111827")
        } else styleFontColor ?: Color.parseColor("#111827")

        val pEls = OoxmlTheme.childElements(txBody, "p")
        if (pEls.isEmpty()) return

        val layouts = mutableListOf<Pair<StaticLayout, Float>>()
        var totalH = 0f

        pEls.forEach { pEl ->
            val pPr = OoxmlTheme.firstChild(pEl, "pPr")
            val algn = pPr?.let { OoxmlTheme.attrLocal(it, "algn") } ?: "l"
            val bullet = when {
                pPr == null -> ""
                OoxmlTheme.firstChild(pPr, "buNone") != null -> ""
                OoxmlTheme.firstChild(pPr, "buChar") != null -> OoxmlTheme.attrLocal(OoxmlTheme.firstChild(pPr, "buChar")!!, "char") ?: "•"
                OoxmlTheme.firstChild(pPr, "buAutoNum") != null -> "•"
                else -> ""
            }
            val spcAfterPt = pPr?.let { OoxmlTheme.firstChild(it, "spcAft") }
                ?.let { OoxmlTheme.firstChild(it, "spcPts") }
                ?.let { OoxmlTheme.attrLocal(it, "val")?.toFloatOrNull()?.div(100f) } ?: 0f

            val sb = SpannableStringBuilder()
            var maxPx = (defaultSizePt * 12700f * ctx.pxPerEmu).coerceIn(10f, 160f)
            val rawPlain = StringBuilder()

            val runEls = OoxmlTheme.childElements(pEl).filter {
                val n = OoxmlTheme.localName(it)
                n == "r" || n == "fld" || n == "br"
            }

            if (bullet.isNotEmpty() && runEls.any { OoxmlTheme.localName(it) != "br" }) {
                val st = sb.length
                sb.append("$bullet  ")
                sb.setSpan(ForegroundColorSpan(autoTextColor), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

            runEls.forEach { rEl ->
                val rn = OoxmlTheme.localName(rEl)
                if (rn == "br") {
                    sb.append("\n")
                    rawPlain.append(" ")
                    return@forEach
                }
                val tEl = OoxmlTheme.firstChild(rEl, "t") ?: return@forEach
                val txt = tEl.textContent.orEmpty()
                if (txt.isEmpty()) return@forEach

                val rPr = OoxmlTheme.firstChild(rEl, "rPr")
                val szPt = rPr?.let { OoxmlTheme.attrLocal(it, "sz")?.toFloatOrNull()?.div(100f) } ?: defaultSizePt
                val px = (szPt * 12700f * ctx.pxPerEmu).coerceIn(10f, 160f)
                if (px > maxPx) maxPx = px

                val bold = rPr?.let { OoxmlTheme.attrLocal(it, "b") }?.let { it == "1" || it == "true" } ?: defaultBold
                val italic = rPr?.let { OoxmlTheme.attrLocal(it, "i") }?.let { it == "1" || it == "true" } ?: false
                val underline = rPr?.let { OoxmlTheme.attrLocal(it, "u") }?.let { it != "none" && it.isNotBlank() } ?: false
                val runColor = rPr?.let { OoxmlTheme.firstChild(it, "solidFill") }
                    ?.let { OoxmlTheme.readFirstColorIn(it, ctx.scheme) }
                    ?: autoTextColor

                val start = sb.length
                sb.append(txt)
                rawPlain.append(txt)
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

            val cleanPlain = rawPlain.toString().trim()
            if (cleanPlain.isNotEmpty()) ctx.collectedText.add(cleanPlain)

            if (sb.isEmpty()) {
                totalH += maxPx * 0.55f
                return@forEach
            }
            val align = when (algn) {
                "ctr" -> Layout.Alignment.ALIGN_CENTER
                "r" -> Layout.Alignment.ALIGN_OPPOSITE
                else -> Layout.Alignment.ALIGN_NORMAL
            }
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = maxPx; color = autoTextColor }
            val sl = StaticLayout.Builder.obtain(sb, 0, sb.length, tp, availW)
                .setAlignment(align)
                .setLineSpacing(0f, 1.12f)
                .setIncludePad(false)
                .build()
            val afterPx = (spcAfterPt * 12700f * ctx.pxPerEmu).coerceAtLeast(maxPx * 0.14f)
            layouts.add(sl to afterPx)
            totalH += sl.height + afterPx
        }

        val innerH = (dst.height() - tIns - bIns).coerceAtLeast(0f)
        var y = when (anchor) {
            "ctr" -> dst.top + tIns + (innerH - totalH) / 2f
            "b" -> dst.bottom - bIns - totalH
            else -> dst.top + tIns
        }.coerceAtLeast(dst.top + 2f)

        layouts.forEach { (sl, afterPx) ->
            canvas.save()
            canvas.translate(dst.left + lIns, y)
            sl.draw(canvas)
            canvas.restore()
            y += sl.height + afterPx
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
        return if (w > 0f && h > 0f) Box(x, y, w, h, rot) else null
    }

    private fun parseFillFromContainer(container: Element, scheme: Map<String, Int>): ShapeFill? {
        OoxmlTheme.firstChild(container, "noFill")?.let { return ShapeFill(isNone = true) }
        OoxmlTheme.firstChild(container, "solidFill")?.let { sf ->
            return ShapeFill(solidColor = OoxmlTheme.readFirstColorIn(sf, scheme))
        }
        OoxmlTheme.firstChild(container, "gradFill")?.let { gf ->
            val gsLst = OoxmlTheme.firstChild(gf, "gsLst")
            val stops = gsLst?.let { OoxmlTheme.childElements(it, "gs").mapNotNull { gs -> OoxmlTheme.readFirstColorIn(gs, scheme) } }.orEmpty()
            return when {
                stops.size >= 2 -> ShapeFill(gradColors = stops.toIntArray())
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
            fill.gradColors != null && fill.gradColors.size >= 2 -> paint.shader = LinearGradient(
                dst.left, dst.top, dst.right, dst.bottom, fill.gradColors, null, Shader.TileMode.CLAMP
            )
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
