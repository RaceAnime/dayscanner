package com.dayscanner.app.engine

import android.graphics.Color
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.util.zip.ZipFile
import kotlin.math.roundToInt

/**
 * Shared OOXML Theme & Color Resolver for PowerPoint (.pptx), Word (.docx), and Excel (.xlsx).
 * Supports srgbClr, sysClr, schemeClr (dk1/lt1/dk2/lt2/accent1..6/tx1/bg1/tx2/bg2/hlink),
 * plus lumMod, lumOff, tint, shade, and alpha color transforms.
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

    fun loadThemeColors(zip: ZipFile, themePath: String = "ppt/theme/theme1.xml"): Map<String, Int> {
        val map = DEFAULT_SCHEME.toMutableMap()
        val entry = zip.getEntry(themePath)
            ?: zip.entries().asSequence().firstOrNull {
                val n = it.name.lowercase()
                n.contains("theme/theme") && n.endsWith(".xml")
            }
            ?: return finalizeAliases(map)

        runCatching {
            zip.getInputStream(entry).use { ins ->
                val p = newParser(ins)
                var inClrScheme = false
                var curSlot: String? = null
                var event = p.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    val name = p.name?.substringAfter(':') ?: ""
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            if (name == "clrScheme") {
                                inClrScheme = true
                            } else if (inClrScheme && name in DEFAULT_SCHEME.keys) {
                                curSlot = name
                            } else if (inClrScheme && curSlot != null) {
                                when (name) {
                                    "srgbClr" -> attr(p, "val")?.let { parseHexColor(it) }?.let { map[curSlot!!] = it }
                                    "sysClr" -> (attr(p, "lastClr") ?: attr(p, "val"))?.let { parseHexColor(it) }?.let { map[curSlot!!] = it }
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            if (name == "clrScheme") inClrScheme = false
                            else if (name == curSlot) curSlot = null
                        }
                    }
                    event = p.next()
                }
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
                6 -> Color.parseColor("#$clean")
                8 -> Color.parseColor("#$clean")
                else -> null
            }
        }.getOrNull()
    }

    fun attr(p: XmlPullParser, localName: String): String? {
        for (i in 0 until p.attributeCount) {
            val n = p.getAttributeName(i)
            if (n == localName || n.substringAfter(':') == localName) return p.getAttributeValue(i)
        }
        return null
    }

    /**
     * Reads a color element (srgbClr / schemeClr / sysClr / prstClr) with optional
     * lumMod, lumOff, tint, shade, alpha child modifiers.
     */
    fun readColorNode(
        p: XmlPullParser,
        tagName: String,
        scheme: Map<String, Int>
    ): Int? {
        var base: Int? = when (tagName) {
            "srgbClr" -> attr(p, "val")?.let { parseHexColor(it) }
            "schemeClr" -> attr(p, "val")?.let { scheme[it] }
            "sysClr" -> (attr(p, "lastClr") ?: attr(p, "val"))?.let { parseHexColor(it) }
            "prstClr" -> presetColor(attr(p, "val").orEmpty())
            else -> null
        }
        if (p.isEmptyElementTag) return base

        var lumMod = 1.0f
        var lumOff = 0.0f
        var tint: Float? = null
        var shade: Float? = null
        var alpha = 1.0f

        var depth = 1
        while (depth > 0) {
            val event = p.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            val name = p.name?.substringAfter(':') ?: ""
            when (event) {
                XmlPullParser.START_TAG -> {
                    depth++
                    val v = attr(p, "val")?.toFloatOrNull()?.div(100000f)
                    if (v != null) {
                        when (name) {
                            "lumMod" -> lumMod = v
                            "lumOff" -> lumOff = v
                            "tint" -> tint = v
                            "shade" -> shade = v
                            "alpha" -> alpha = v.coerceIn(0f, 1f)
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
            }
        }
        base = base ?: return null
        return applyTransforms(base, lumMod, lumOff, tint, shade, alpha)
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
        val r = Color.red(color) / 255f
        val g = Color.green(color) / 255f
        val b = Color.blue(color) / 255f
        val hsl = rgbToHsl(r, g, b)
        hsl[2] = if (tint < 0) {
            (hsl[2] * (1.0 + tint)).toFloat().coerceIn(0f, 1f)
        } else {
            (hsl[2] * (1.0 - tint) + tint).toFloat().coerceIn(0f, 1f)
        }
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
        val entry = zip.getEntry(relsPath) ?: return emptyMap()
        val map = mutableMapOf<String, Pair<String, String>>()
        runCatching {
            zip.getInputStream(entry).use { ins ->
                val p = newParser(ins)
                var e = p.eventType
                while (e != XmlPullParser.END_DOCUMENT) {
                    if (e == XmlPullParser.START_TAG && (p.name?.substringAfter(':') == "Relationship")) {
                        val id = attr(p, "Id")
                        val type = attr(p, "Type").orEmpty()
                        val raw = attr(p, "Target").orEmpty().replace("\\", "/").replace("%20", " ")
                        if (id != null && raw.isNotBlank()) {
                            val resolved = resolvePath(baseDir, raw)
                            map[id] = type to resolved
                        }
                    }
                    e = p.next()
                }
            }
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
