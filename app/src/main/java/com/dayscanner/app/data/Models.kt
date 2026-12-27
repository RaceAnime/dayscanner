package com.dayscanner.app.data

import java.util.UUID

enum class DocFilter(val id: String, val label: String) {
    ORIGINAL("original", "Original"),
    LIGHTEN("lighten", "Lighten"),
    MAGIC("magic", "Magic"),
    NO_SHADOW("no_shadow", "No Shadow"),
    VIBRANT("vibrant", "Vibrant"),
    BW("bw", "B&W"),
    GRAY("gray", "Gray"),
    WHITEBOARD("whiteboard", "Clear"),
    INVERT("invert", "Invert");

    companion object {
        fun fromId(id: String): DocFilter = entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}

enum class CollageTemplate(
    val id: String,
    val label: String,
    val cols: Int,
    val rows: Int,
    val isIdPreset: Boolean = false,
    val isFreeform: Boolean = false
) {
    ID_CARD("id_card", "ID Card", 1, 2, isIdPreset = true),
    GRID_2X1("2x1", "2×1", 1, 2),
    GRID_1X2("1x2", "1×2", 2, 1),
    GRID_3X1("3x1", "3×1", 1, 3),
    GRID_2X2("2x2", "2×2", 2, 2),
    GRID_2X3("2x3", "2×3", 2, 3),
    GRID_3X2("3x2", "3×2", 2, 3), // 3 rows x 2 cols
    GRID_3X3("3x3", "3×3", 3, 3),
    GRID_8X1("8x1", "8×1", 2, 4),
    FREE("free", "Free", 2, 2, isFreeform = true);

    val perPage: Int get() = cols * rows
}

/**
 * Interactive freeform collage item positioned in normalized (0..1) sheet
 * coordinates. Every item can be freely dragged, corner-resized, rotated 90°,
 * trimmed, and moved between pages — rendered identically onto the output PDF/JPEG.
 */
data class CollageTile(
    val id: String = UUID.randomUUID().toString(),
    val path: String,
    val rotationDeg: Int = 0,
    val scale: Float = 1.0f,
    val autoTrim: Boolean = false,
    val pageIndex: Int = 0,
    val centerX: Float = 0.5f,   // normalized 0..1 on paper
    val centerY: Float = 0.5f,   // normalized 0..1 on paper
    val boxW: Float = 0.42f,     // normalized width fraction of paper
    val boxH: Float = 0.28f,     // normalized height fraction of paper
    val aspect: Float = 1.4f,    // natural w/h after trim & rotation
    val zOrder: Int = 0,
    val sourceUri: String? = null
)

enum class PageSizePreset(val id: String, val label: String, val widthPt: Int, val heightPt: Int) {
    A4("a4", "A4", 595, 842),
    LETTER("letter", "Letter", 612, 792),
    LEGAL("legal", "Legal", 612, 1008),
    FIT("fit", "Fit Image", 0, 0);

    companion object {
        fun fromId(id: String): PageSizePreset = entries.firstOrNull { it.id == id } ?: A4
    }
}

enum class ExportQuality(val id: String, val label: String, val jpegQuality: Int, val maxDim: Int) {
    HIGH("high", "Print HD (300 DPI)", 95, 3800),
    BALANCED("balanced", "High", 90, 2600),
    SMALL("small", "Compact", 78, 1800);

    companion object {
        fun fromId(id: String): ExportQuality = entries.firstOrNull { it.id == id } ?: HIGH
    }
}

enum class SortOrder(val id: String, val label: String) {
    NEWEST("newest", "Newest"),
    OLDEST("oldest", "Oldest"),
    NAME("name", "Name"),
    PAGES("pages", "Pages");

    companion object {
        fun fromId(id: String): SortOrder = entries.firstOrNull { it.id == id } ?: NEWEST
    }
}

data class ScanPage(
    val id: String = UUID.randomUUID().toString(),
    val originalPath: String,
    val processedPath: String,
    val filter: DocFilter = DocFilter.ORIGINAL,
    val rotation: Int = 0,
    val brightness: Float = 0f,   // -100..100
    val contrast: Float = 1f,     // 0.5..2.0
    val sharpness: Float = 0f,    // 0..1 (blurry photo cleaner / deblur)
    val ocrText: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class ScanDocument(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val folder: String = "General",
    val pages: List<ScanPage> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val tags: List<String> = emptyList(),
    val starred: Boolean = false
) {
    val combinedOcrText: String
        get() = pages.mapNotNull { it.ocrText.takeIf(String::isNotBlank) }.joinToString("\n\n")
}

data class AppSettings(
    val defaultFilter: DocFilter = DocFilter.MAGIC,
    val autoApplyFilter: Boolean = true,
    val defaultPageSize: PageSizePreset = PageSizePreset.A4,
    val defaultQuality: ExportQuality = ExportQuality.HIGH,
    val includePageNumbers: Boolean = false,
    val gridView: Boolean = true,
    val darkMode: Boolean = false,
    val sortOrder: SortOrder = SortOrder.NEWEST,
    val customFolders: List<String> = listOf("General", "ID Cards", "Receipts", "Notes")
)

data class ExportOptions(
    val pageSize: PageSizePreset = PageSizePreset.A4,
    val quality: ExportQuality = ExportQuality.HIGH,
    val addMargin: Boolean = true,
    val addPageNumbers: Boolean = false,
    val watermarkText: String = "",
    val watermarkOpacity: Float = 0.22f,
    val watermarkAngle: Float = -35f,
    val password: String = ""
)

data class SignatureAsset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val path: String,
    val createdAt: Long = System.currentTimeMillis()
)
