package com.dayscanner.app.engine

import android.graphics.Color
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt

/**
 * Shared OOXML Theme, Color, and DOM XML Helper for PowerPoint (.pptx), Word (.docx), and Excel (.xlsx).
 * Uses built-in Android DOM (DocumentBuilderFactory) so self-closing tags can NEVER break tree parsing!
 */
object OoxmlTheme {

    private val DEFAULT_SCHEME = mapOf(
        "dk1" to Color.parseColor("#000000"),
        "lt1" to Color.parseColor("#FFFFFF"),
        "dk2" to Color.parseColor("#1F497D"),
        "lt2" to Color.parseColor("#EEECE1"),
        "accent1" to Color.parseColor("#4F81BD"),
        "accent2" to Color.parseColor("#C0504D"),
        "accent3" to Color.parseColor("#9BBB59"),
        "accent4" to Color.parseColor("#8064A2"),
        "accent5" to Color.parseColor("#4BACC6"),
        "accent6" to Color.parseColor("#F79646"),
        "hlink" to Color.parseColor("#0000FF"),
        "folHlink" to Color.parseColor("#800080")
    )

    fun newParser(ins: InputStream): XmlPullParser =
        XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
            .newPullParser().apply { setInput(ins, "UTF-8") }

    fun parseDom(zip: ZipFile, path: String): Document? {
        val entry = zip.getEntry(path) ?: return null
        return runCatching {
            val dbf = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                isValidating = false
            }
            zip.getInputStream(entry).use { ins -> dbf.newDocumentBuilder().parse(ins) }
        }.getOrNull()
    }

    fun localName(node: Node): String = (node.nodeName ?: "").substringAfter(':')

    fun childElements(parent: Node, local: String? = null): List<Element> {
        val list = mutableListOf<Element>()
        val nl = parent.childNodes
        for (i in 0 until nl.length) {
            val n = nl.item(i)
            if (n is Element && (local == null || localName(n) == local)) list.add(n)
        }
        return list
    }

    fun firstChild(parent: Node, local: String): Element? {
        val nl = parent.childNodes
        for (i in 0 until nl.length) {
            val n = nl.item(i)
            if (n is Element && localName(n) == local) return n
        }
        return null
    }

    fun firstDescendant(parent: Node, local: String): Element? {
        val nl = parent.childNodes
        for (i in 0 until nl.length) {
            val n = nl.item(i)
            if (n is Element) {
                if (localName(n) == local) return n
                firstDescendant(n, local)?.let { return it }
            }
        }
        return null
    }

    fun attrLocal(el: Element, local: String): String? {
        val attrs = el.attributes ?: return null
        for (i in 0 until attrs.length) {
            val a = attrs.item(i)
            val n = a.nodeName
            if (n == local || n.substringAfter(':') == local) return a.nodeValue
        }
        return null
    }

    fun attrExact(el: Element, exact: String): String? {
        val attrs = el.attributes ?: return null
        for (i in 0 until attrs.length) {
            val a = attrs.item(i)
            if (a.nodeName == exact) return a.nodeValue
        }
        return null
    }

    fun attr(p: XmlPullParser, localName: String): String? {
        for (i in 0 until p.attributeCount) {
            val n = p.getAttributeName(i)
            if (n == localName || n.substringAfter(':') == localName) return p.getAttributeValue(i)
        }
        return null
    }

    fun loadThemeColors(zip: ZipFile, themePath: String = "ppt/theme/theme1.xml"): Map<String, Int> {
        val map = DEFAULT_SCHEME.toMutableMap()
        val entryPath = if (zip.getEntry(themePath) != null) themePath
        else zip.entries().asSequence().firstOrNull {
            val n = it.name.lowercase()
            n.contains("theme/theme") && n.endsWith(".xml")
        }?.name ?: return finalizeAliases(map)

        val doc = parseDom(zip, entryPath) ?: return finalizeAliases(map)
        val clrScheme = firstDescendant(doc.documentElement, "clrScheme") ?: return finalizeAliases(map)
        childElements(clrScheme).forEach { slotEl ->
            val slot = localName(slotEl)
            if (slot in DEFAULT_SCHEME.keys) {
                firstChild(slotEl, "srgbClr")?.let { attrLocal(it, "val") }?.let { parseHexColor(it) }?.let { map[slot] = it }
                    ?: firstChild(slotEl, "sysClr")?.let { attrLocal(it, "lastClr") ?: attrLocal(it, "val") }?.let { parseHexColor(it) }?.let { map[slot] = it }
            }
        }
        return finalizeAliases(map)
    }

    private fun finalizeAliases(map: MutableMap<String, Int>): Map<String, Int> {
        map["tx1"] = map["dk1"] ?: Color.BLACK
        map["bg1"] = map["lt1"] ?: Color.WHITE
        map["tx2"] = map["dk2"] ?: Color.DKGRAY
        map["bg2"] = map["lt2"] ?: Color.LTGRAY
        map["phClr"] = map["accent1"] ?: Color.parseColor("#00899D")
        return map
    }

    fun parseHexColor(raw: String): Int? {
        val clean = raw.trim().removePrefix("#")
        return runCatching {
            when (clean.length) {
                6, 8 -> Color.parseColor("#$clean")
                else -> null
            }
        }.getOrNull()
    }

    fun resolveColorElement(colorEl: Element, scheme: Map<String, Int>): Int? {
        val tag = localName(colorEl)
        val base = when (tag) {
            "srgbClr" -> attrLocal(colorEl, "val")?.let { parseHexColor(it) }
            "schemeClr" -> attrLocal(colorEl, "val")?.let { scheme[it] }
            "sysClr" -> (attrLocal(colorEl, "lastClr") ?: attrLocal(colorEl, "val"))?.let { parseHexColor(it) }
            "prstClr" -> presetColor(attrLocal(colorEl, "val").orEmpty())
            else -> null
        } ?: return null

        var lumMod = 1f
        var lumOff = 0f
        var tint: Float? = null
        var shade: Float? = null
        var alpha = 1f
        childElements(colorEl).forEach { mod ->
            val v = attrLocal(mod, "val")?.toFloatOrNull()?.div(100000f) ?: return@forEach
            when (localName(mod)) {
                "lumMod" -> lumMod = v
                "lumOff" -> lumOff = v
                "tint" -> tint = v
                "shade" -> shade = v
                "alpha" -> alpha = v.coerceIn(0f, 1f)
            }
        }
        return applyTransforms(base, lumMod, lumOff, tint, shade, alpha)
    }

    fun readFirstColorIn(container: Element, scheme: Map<String, Int>): Int? {
        for (ch in childElements(container)) {
            val n = localName(ch)
            if (n == "srgbClr" || n == "schemeClr" || n == "sysClr" || n == "prstClr") {
                return resolveColorElement(ch, scheme)
            }
        }
        return null
    }

    fun applyTransforms(
        color: Int,
        lumMod: Float = 1f,
        lumOff: Float = 0f,
        tint: Float? = null,
        shade: Float? = null,
        alpha: Float = 1f
    ): Int {
        var r = Color.red(color) / 255f
        var g = Color.green(color) / 255f
        var b = Color.blue(color) / 255f

        if (tint != null) {
            r = r * tint + (1f - tint)
            g = g * tint + (1f - tint)
            b = b * tint + (1f - tint)
        }
        if (shade != null) {
            r *= shade
            g *= shade
            b *= shade
        }
        if (lumMod != 1f || lumOff != 0f) {
            val hsl = rgbToHsl(r, g, b)
            hsl[2] = (hsl[2] * lumMod + lumOff).coerceIn(0f, 1f)
            val rgb = hslToRgb(hsl[0], hsl[1], hsl[2])
            r = rgb[0]; g = rgb[1]; b = rgb[2]
        }
        val a = (Color.alpha(color) * alpha).roundToInt().coerceIn(0, 255)
        return Color.argb(
            a,
            (r * 255f).roundToInt().coerceIn(0, 255),
            (g * 255f).roundToInt().coerceIn(0, 255),
            (b * 255f).roundToInt().coerceIn(0, 255)
        )
    }

    fun applyExcelTint(color: Int, tint: Double): Int {
        if (tint == 0.0) return color
        val hsl = rgbToHsl(Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f)
        hsl[2] = if (tint < 0) (hsl[2] * (1.0 + tint)).toFloat().coerceIn(0f, 1f)
        else (hsl[2] * (1.0 - tint) + tint).toFloat().coerceIn(0f, 1f)
        val rgb = hslToRgb(hsl[0], hsl[1], hsl[2])
        return Color.rgb(
            (rgb[0] * 255f).roundToInt().coerceIn(0, 255),
            (rgb[1] * 255f).roundToInt().coerceIn(0, 255),
            (rgb[2] * 255f).roundToInt().coerceIn(0, 255)
        )
    }

    private fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val l = (max + min) / 2f
        if (max == min) return floatArrayOf(0f, 0f, l)
        val d = max - min
        val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
        val h = when (max) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f)) / 6f
            g -> ((b - r) / d + 2f) / 6f
            else -> ((r - g) / d + 4f) / 6f
        }
        return floatArrayOf(h, s, l)
    }

    private fun hslToRgb(h: Float, s: Float, l: Float): FloatArray {
        if (s == 0f) return floatArrayOf(l, l, l)
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        fun hue(tRaw: Float): Float {
            var t = tRaw
            if (t < 0f) t += 1f
            if (t > 1f) t -= 1f
            return when {
                t < 1f / 6f -> p + (q - p) * 6f * t
                t < 1f / 2f -> q
                t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
                else -> p
            }
        }
        return floatArrayOf(hue(h + 1f / 3f), hue(h), hue(h - 1f / 3f))
    }

    private fun presetColor(name: String): Int? = when (name.lowercase()) {
        "black" -> Color.BLACK
        "white" -> Color.WHITE
        "red" -> Color.RED
        "green" -> Color.parseColor("#008000")
        "blue" -> Color.BLUE
        "yellow" -> Color.YELLOW
        "cyan", "aqua" -> Color.CYAN
        "magenta" -> Color.MAGENTA
        "gray", "grey" -> Color.GRAY
        "darkgray", "darkgrey" -> Color.DKGRAY
        "lightgray", "lightgrey" -> Color.LTGRAY
        "orange" -> Color.parseColor("#FFA500")
        "navy" -> Color.parseColor("#000080")
        "teal" -> Color.parseColor("#008080")
        "darkred" -> Color.parseColor("#8B0000")
        else -> null
    }

    fun readRels(zip: ZipFile, relsPath: String, baseDir: String): Map<String, Pair<String, String>> {
        val doc = parseDom(zip, relsPath) ?: return emptyMap()
        val map = mutableMapOf<String, Pair<String, String>>()
        childElements(doc.documentElement, "Relationship").forEach { el ->
            val id = attrLocal(el, "Id") ?: return@forEach
            val type = attrLocal(el, "Type").orEmpty()
            val raw = attrLocal(el, "Target").orEmpty().replace("\\", "/").replace("%20", " ")
            if (raw.isNotBlank()) map[id] = type to resolvePath(baseDir, raw)
        }
        return map
    }

    fun resolvePath(baseDir: String, rawTarget: String): String {
        val t = rawTarget.replace("\\", "/")
        if (t.startsWith("/")) return normalizePath(t.removePrefix("/"))
        return normalizePath(baseDir.trimEnd('/') + "/" + t)
    }

    private fun normalizePath(path: String): String {
        val parts = mutableListOf<String>()
        path.split("/").forEach { seg ->
            when (seg) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }
}
