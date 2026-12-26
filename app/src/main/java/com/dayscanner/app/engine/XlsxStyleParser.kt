package com.dayscanner.app.engine

import android.graphics.Color
import org.xmlpull.v1.XmlPullParser
import java.util.zip.ZipFile

data class CellStyleInfo(
    val bgColor: Int? = null,
    val textColor: Int? = null,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val sizeSp: Float = 12f,
    val alignH: String = "left" // left / center / right
)

data class MergedCellRange(
    val r1: Int,
    val c1: Int,
    val r2: Int,
    val c2: Int
)

/**
 * Lightweight OOXML xl/styles.xml parser for faithful Excel (.xlsx / .xlsm) rendering.
 * Reads fonts (bold, italic, size, color), solid fills (rgb / theme+tint / indexed),
 * and cellXfs alignment so spreadsheets display and print with their actual colors,
 * headers, column widths, and merged cells.
 */
object XlsxStyleParser {

    // Standard OOXML theme color order inside xl/styles.xml differs slightly from ppt/theme!
    private val EXCEL_THEME_SLOTS = listOf(
        "lt1", "dk1", "lt2", "dk2",
        "accent1", "accent2", "accent3", "accent4", "accent5", "accent6",
        "hlink", "folHlink"
    )

    private data class FontDef(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val sizePt: Float = 11f,
        val color: Int? = null
    )

    private fun readColorAttr(p: XmlPullParser, scheme: Map<String, Int>): Int? {
        OoxmlTheme.attr(p, "rgb")?.let { rgb ->
            val clean = if (rgb.length == 8) rgb.substring(2) else rgb
            return OoxmlTheme.parseHexColor(clean)
        }
        val themeIdx = OoxmlTheme.attr(p, "theme")?.toIntOrNull()
        if (themeIdx != null && themeIdx in EXCEL_THEME_SLOTS.indices) {
            val base = scheme[EXCEL_THEME_SLOTS[themeIdx]] ?: return null
            val tint = OoxmlTheme.attr(p, "tint")?.toDoubleOrNull() ?: 0.0
            return OoxmlTheme.applyExcelTint(base, tint)
        }
        val indexed = OoxmlTheme.attr(p, "indexed")?.toIntOrNull()
        if (indexed != null) return indexedExcelColor(indexed)
        return null
    }

    private fun indexedExcelColor(idx: Int): Int? = when (idx) {
        0, 64 -> Color.BLACK
        1 -> Color.WHITE
        2 -> Color.parseColor("#FF0000")
        3 -> Color.parseColor("#00FF00")
        4 -> Color.parseColor("#0000FF")
        5 -> Color.parseColor("#FFFF00")
        8 -> Color.BLACK
        9 -> Color.WHITE
        10 -> Color.parseColor("#CC0000")
        11 -> Color.parseColor("#008000")
        12 -> Color.parseColor("#0000CC")
        13 -> Color.parseColor("#FFFF00")
        22 -> Color.parseColor("#C0C0C0")
        23 -> Color.parseColor("#808080")
        else -> null
    }

    fun loadCellXfs(zip: ZipFile): List<CellStyleInfo> {
        val scheme = OoxmlTheme.loadThemeColors(zip, "xl/theme/theme1.xml")
        val entry = zip.getEntry("xl/styles.xml") ?: return emptyList()
        val fonts = mutableListOf<FontDef>()
        val fills = mutableListOf<Int?>()
        val xfs = mutableListOf<CellStyleInfo>()

        runCatching {
            zip.getInputStream(entry).use { ins ->
                val p = OoxmlTheme.newParser(ins)
                var section = ""
                var inFont = false; var fBold = false; var fItal = false; var fSize = 11f; var fCol: Int? = null
                var inFill = false; var fillPattern = ""; var fillColor: Int? = null
                var inXf = false; var xfFont = 0; var xfFill = 0; var xfAlign = "left"

                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    val name = p.name?.substringAfter(':') ?: ""
                    when (ev) {
                        XmlPullParser.START_TAG -> when (name) {
                            "fonts", "fills", "cellXfs", "cellStyleXfs" -> section = name
                            "font" -> if (section == "fonts") {
                                inFont = true; fBold = false; fItal = false; fSize = 11f; fCol = null
                            }
                            "b" -> if (inFont) fBold = OoxmlTheme.attr(p, "val") != "0" && OoxmlTheme.attr(p, "val") != "false"
                            "i" -> if (inFont) fItal = OoxmlTheme.attr(p, "val") != "0" && OoxmlTheme.attr(p, "val") != "false"
                            "sz" -> if (inFont) OoxmlTheme.attr(p, "val")?.toFloatOrNull()?.let { fSize = it }
                            "color" -> if (inFont) fCol = readColorAttr(p, scheme)

                            "fill" -> if (section == "fills") {
                                inFill = true; fillPattern = ""; fillColor = null
                            }
                            "patternFill" -> if (inFill) fillPattern = OoxmlTheme.attr(p, "patternType").orEmpty()
                            "fgColor" -> if (inFill && fillPattern.equals("solid", true)) {
                                fillColor = readColorAttr(p, scheme)
                            }

                            "xf" -> if (section == "cellXfs") {
                                inXf = true
                                xfFont = OoxmlTheme.attr(p, "fontId")?.toIntOrNull() ?: 0
                                xfFill = OoxmlTheme.attr(p, "fillId")?.toIntOrNull() ?: 0
                                xfAlign = "left"
                            }
                            "alignment" -> if (inXf) {
                                xfAlign = when (OoxmlTheme.attr(p, "horizontal")?.lowercase()) {
                                    "center", "centercontinuous" -> "center"
                                    "right" -> "right"
                                    else -> "left"
                                }
                            }
                        }
                        XmlPullParser.END_TAG -> when (name) {
                            "fonts", "fills", "cellXfs", "cellStyleXfs" -> if (section == name) section = ""
                            "font" -> if (inFont) {
                                fonts.add(FontDef(fBold, fItal, fSize, fCol)); inFont = false
                            }
                            "fill" -> if (inFill) {
                                fills.add(if (fillPattern.equals("solid", true)) fillColor else null)
                                inFill = false
                            }
                            "xf" -> if (inXf) {
                                val f = fonts.getOrNull(xfFont)
                                val bg = fills.getOrNull(xfFill)
                                xfs.add(
                                    CellStyleInfo(
                                        bgColor = bg,
                                        textColor = f?.color,
                                        bold = f?.bold ?: false,
                                        italic = f?.italic ?: false,
                                        sizeSp = (f?.sizePt ?: 11f).coerceIn(9f, 20f),
                                        alignH = xfAlign
                                    )
                                )
                                inXf = false
                            }
                        }
                    }
                    ev = p.next()
                }
            }
        }
        return xfs
    }

    fun parseMergeRef(ref: String): MergedCellRange? {
        val parts = ref.split(":")
        if (parts.size != 2) return null
        val (r1, c1) = parseCellCoord(parts[0]) ?: return null
        val (r2, c2) = parseCellCoord(parts[1]) ?: return null
        return MergedCellRange(minOf(r1, r2), minOf(c1, c2), maxOf(r1, r2), maxOf(c1, c2))
    }

    private fun parseCellCoord(ref: String): Pair<Int, Int>? {
        var col = 0
        var rowStr = ""
        for (ch in ref) {
            if (ch.isLetter()) col = col * 26 + (ch.uppercaseChar() - 'A' + 1)
            else if (ch.isDigit()) rowStr += ch
        }
        val r = rowStr.toIntOrNull() ?: return null
        return (r - 1).coerceAtLeast(0) to (col - 1).coerceAtLeast(0)
    }
}
