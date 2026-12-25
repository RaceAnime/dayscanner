package com.dayscanner.app.data

import java.util.UUID

enum class DocFilter(val id: String, val label: String) {
    ORIGINAL("original", "Original"),
    MAGIC("magic", "Magic"),
    VIBRANT("vibrant", "Vibrant"),
    BW("bw", "B&W"),
    GRAY("gray", "Gray"),
    WHITEBOARD("whiteboard", "Clear"),
    INVERT("invert", "Invert");

    companion object {
        fun fromId(id: String): DocFilter = entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}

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
    HIGH("high", "High (Crisp)", 92, 2400),
    BALANCED("balanced", "Balanced", 80, 1800),
    SMALL("small", "Compact", 62, 1280);

    companion object {
        fun fromId(id: String): ExportQuality = entries.firstOrNull { it.id == id } ?: BALANCED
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
    val defaultQuality: ExportQuality = ExportQuality.BALANCED,
    val includePageNumbers: Boolean = false,
    val gridView: Boolean = true,
    val sortOrder: SortOrder = SortOrder.NEWEST,
    val customFolders: List<String> = listOf("General", "ID Cards", "Receipts", "Notes")
)

data class ExportOptions(
    val pageSize: PageSizePreset = PageSizePreset.A4,
    val quality: ExportQuality = ExportQuality.BALANCED,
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
