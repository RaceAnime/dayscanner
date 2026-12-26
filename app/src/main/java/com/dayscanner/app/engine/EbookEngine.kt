package com.dayscanner.app.engine

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.zip.ZipFile
import kotlin.math.min

enum class ReaderTheme(
    val id: String,
    val label: String,
    val bgHex: String,
    val fgHex: String,
    val mutedHex: String,
    val linkHex: String
) {
    DAY("day", "Day", "#FFFFFF", "#1E293B", "#64748B", "#007E8F"),
    SEPIA("sepia", "Sepia", "#F6EFE2", "#3E3224", "#7C6A55", "#0F766E"),
    CYAN_MIST("cyan", "Cyan", "#ECF9FC", "#083344", "#476B78", "#00899D"),
    SLATE("slate", "Slate", "#1E293B", "#E2E8F0", "#94A3B8", "#38BDF8"),
    AMOLED("amoled", "Night", "#090D12", "#D6DDE6", "#7E8B9B", "#22D3EE")
}

enum class ReaderFont(val id: String, val label: String, val cssFamily: String) {
    SERIF("serif", "Serif", "Georgia, 'Times New Roman', serif"),
    SANS("sans", "Sans", "-apple-system, Roboto, sans-serif"),
    CLASSIC("classic", "Book", "Palatino, 'Book Antiqua', Georgia, serif"),
    DYSLEXIC("dyslexic", "Dyslexic", "'OpenDyslexic', sans-serif"),
    MONO("mono", "Mono", "'Courier New', monospace")
}

data class ReaderSettings(
    val theme: ReaderTheme = ReaderTheme.DAY,
    val font: ReaderFont = ReaderFont.SERIF,
    val fontSizePx: Int = 18,
    val lineHeight: Float = 1.65f,
    val paragraphGapEm: Float = 0.85f,
    val marginPx: Int = 22,
    val justify: Boolean = true,
    val pagedMode: Boolean = false,
    val enableChapterJs: Boolean = true,
    val fullScreen: Boolean = false,
    val brightness: Float = 1.0f
)

data class EbookChapter(
    val index: Int,
    val title: String,
    val relativePath: String, // relative to book rootDir
    val anchor: String = ""
)

data class EbookBookmark(
    val id: String = UUID.randomUUID().toString(),
    val chapterIdx: Int,
    val chapterTitle: String,
    val scrollFraction: Float,
    val snippet: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class EbookAnnotation(
    val id: String = UUID.randomUUID().toString(),
    val chapterIdx: Int,
    val chapterTitle: String,
    val selectedText: String,
    val colorHex: String,   // #FEF08A, #A5F3FC, #BBF7D0, #FBCFE8
    val style: String,      // "highlight" or "underline"
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class EbookMeta(
    val id: String,
    val title: String,
    val author: String = "Unknown Author",
    val format: String, // "EPUB" or "MOBI"
    val rootDir: String,
    val coverPath: String? = null,
    val chapters: List<EbookChapter> = emptyList(),
    val bookmarks: List<EbookBookmark> = emptyList(),
    val annotations: List<EbookAnnotation> = emptyList(),
    val lastChapterIdx: Int = 0,
    val lastScrollFraction: Float = 0f,
    val totalSizeBytes: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = System.currentTimeMillis()
) {
    val overallProgress: Float
        get() {
            if (chapters.isEmpty()) return 0f
            return ((lastChapterIdx + lastScrollFraction.coerceIn(0f, 1f)) / chapters.size.toFloat()).coerceIn(0f, 1f)
        }
}

/**
 * 100% offline eBook Engine & Library Repository for EPUB & MOBI/PRC/AZW.
 * Streams even huge 100 MB+ EPUBs directly to disk without OOMing RAM,
 * and includes a pure-Kotlin PalmDB + PalmDOC LZ77 decompressor for MOBI.
 */
class EbookRepository(context: Context) {
    val booksRoot: File = File(context.filesDir, "ebooks").apply { mkdirs() }
    private val libraryFile: File = File(booksRoot, "library.json")
    private val settingsFile: File = File(booksRoot, "reader_settings.json")

    fun loadLibrary(): List<EbookMeta> = runCatching {
        if (!libraryFile.exists()) return emptyList()
        val arr = JSONArray(libraryFile.readText())
        (0 until arr.length()).mapNotNull { i -> parseBookJson(arr.getJSONObject(i)) }
    }.getOrDefault(emptyList())

    fun saveLibrary(books: List<EbookMeta>) {
        runCatching {
            val arr = JSONArray()
            books.forEach { arr.put(toBookJson(it)) }
            libraryFile.writeText(arr.toString())
        }
    }

    fun loadReaderSettings(): ReaderSettings = runCatching {
        if (!settingsFile.exists()) return ReaderSettings()
        val o = JSONObject(settingsFile.readText())
        ReaderSettings(
            theme = ReaderTheme.entries.firstOrNull { it.id == o.optString("theme") } ?: ReaderTheme.DAY,
            font = ReaderFont.entries.firstOrNull { it.id == o.optString("font") } ?: ReaderFont.SERIF,
            fontSizePx = o.optInt("fontSizePx", 18).coerceIn(12, 34),
            lineHeight = o.optDouble("lineHeight", 1.65).toFloat().coerceIn(1.2f, 2.2f),
            paragraphGapEm = o.optDouble("paragraphGapEm", 0.85).toFloat().coerceIn(0.3f, 2.0f),
            marginPx = o.optInt("marginPx", 22).coerceIn(10, 56),
            justify = o.optBoolean("justify", true),
            pagedMode = o.optBoolean("pagedMode", false),
            enableChapterJs = o.optBoolean("enableChapterJs", true),
            fullScreen = o.optBoolean("fullScreen", false),
            brightness = o.optDouble("brightness", 1.0).toFloat().coerceIn(0.35f, 1.0f)
        )
    }.getOrDefault(ReaderSettings())

    fun saveReaderSettings(s: ReaderSettings) {
        runCatching {
            val o = JSONObject()
                .put("theme", s.theme.id)
                .put("font", s.font.id)
                .put("fontSizePx", s.fontSizePx)
                .put("lineHeight", s.lineHeight.toDouble())
                .put("paragraphGapEm", s.paragraphGapEm.toDouble())
                .put("marginPx", s.marginPx)
                .put("justify", s.justify)
                .put("pagedMode", s.pagedMode)
                .put("enableChapterJs", s.enableChapterJs)
                .put("fullScreen", s.fullScreen)
                .put("brightness", s.brightness.toDouble())
            settingsFile.writeText(o.toString())
        }
    }

    fun deleteBookFiles(book: EbookMeta) {
        runCatching { File(book.rootDir).deleteRecursively() }
    }

    fun importFromUri(context: Context, uri: Uri, displayName: String): EbookMeta {
        val bookId = UUID.randomUUID().toString()
        val bookDir = File(booksRoot, bookId).apply { mkdirs() }
        val tmpFile = File(bookDir, "_import.bin")
        context.contentResolver.openInputStream(uri)?.use { ins ->
            FileOutputStream(tmpFile).use { out -> ins.copyTo(out) }
        } ?: error("Cannot read selected ebook")

        val sizeBytes = tmpFile.length()
        if (sizeBytes < 64) {
            bookDir.deleteRecursively()
            error("File is empty or too small")
        }

        val head = ByteArray(68)
        val n = tmpFile.inputStream().use { it.read(head) }.coerceAtLeast(0)
        val ext = displayName.substringAfterLast('.', "").lowercase()
        val isZip = n >= 4 && LegacyOfficeParser.isZip(head)
        val isMobiMagic = n >= 68 && String(head, 60, 8, Charsets.US_ASCII).let { it == "BOOKMOBI" || it == "TEXtREAd" }

        return try {
            val meta = when {
                isZip || ext == "epub" -> extractEpub(tmpFile, bookId, bookDir, displayName, sizeBytes)
                isMobiMagic || ext in listOf("mobi", "prc", "azw") -> extractMobi(tmpFile, bookId, bookDir, displayName, sizeBytes)
                else -> error("Unsupported ebook format: $displayName")
            }
            tmpFile.delete()
            meta
        } catch (e: Exception) {
            bookDir.deleteRecursively()
            throw e
        }
    }

    // ---------------------------------------------------------------------
    // EPUB 2 & 3 Lazy Disk Extractor (supports huge books + HTML/CSS/JS!)
    // ---------------------------------------------------------------------
    private fun extractEpub(
        epubFile: File,
        bookId: String,
        bookDir: File,
        displayName: String,
        sizeBytes: Long
    ): EbookMeta {
        val canonicalRoot = bookDir.canonicalFile
        ZipFile(epubFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val dest = File(bookDir, entry.name).canonicalFile
                // Zip-slip path traversal guard!
                if (!dest.path.startsWith(canonicalRoot.path + File.separator)) continue
                dest.parentFile?.mkdirs()
                zip.getInputStream(entry).use { ins ->
                    FileOutputStream(dest).use { out -> ins.copyTo(out) }
                }
            }
        }

        // Locate OPF package file via META-INF/container.xml
        val containerFile = File(bookDir, "META-INF/container.xml")
        val opfRelPath = if (containerFile.exists()) {
            parseXmlFile(containerFile)?.let { doc ->
                OoxmlTheme.firstDescendant(doc.documentElement, "rootfile")
                    ?.let { OoxmlTheme.attrLocal(it, "full-path") }
            }
        } else null
        val opfFile = opfRelPath?.let { File(bookDir, it) }?.takeIf { it.exists() }
            ?: bookDir.walkTopDown().firstOrNull { it.extension.equals("opf", true) }
            ?: error("Invalid EPUB: missing OPF package file")

        val opfDir = opfFile.parentFile ?: bookDir
        val opfDoc = parseXmlFile(opfFile) ?: error("Could not parse EPUB metadata")
        val root = opfDoc.documentElement

        val metaEl = OoxmlTheme.firstDescendant(root, "metadata")
        val title = metaEl?.let { OoxmlTheme.firstDescendant(it, "title")?.textContent?.trim() }
            ?.takeIf { it.isNotEmpty() } ?: displayName.substringBeforeLast('.')
        val author = metaEl?.let { OoxmlTheme.firstDescendant(it, "creator")?.textContent?.trim() }
            ?.takeIf { it.isNotEmpty() } ?: "Unknown Author"

        // Build manifest id -> (resolvedFile, mediaType, properties)
        data class MItem(val href: String, val mediaType: String, val props: String)
        val manifest = mutableMapOf<String, MItem>()
        var coverId: String? = null
        metaEl?.let { m ->
            OoxmlTheme.childElements(m, "meta").forEach { el ->
                if (OoxmlTheme.attrLocal(el, "name") == "cover") {
                    coverId = OoxmlTheme.attrLocal(el, "content")
                }
            }
        }
        val manifestEl = OoxmlTheme.firstDescendant(root, "manifest")
        manifestEl?.let { m ->
            OoxmlTheme.childElements(m, "item").forEach { it ->
                val id = OoxmlTheme.attrLocal(it, "id") ?: return@forEach
                val href = java.net.URLDecoder.decode(OoxmlTheme.attrLocal(it, "href").orEmpty(), "UTF-8")
                val mt = OoxmlTheme.attrLocal(it, "media-type").orEmpty()
                val props = OoxmlTheme.attrLocal(it, "properties").orEmpty()
                manifest[id] = MItem(href, mt, props)
                if (props.contains("cover-image")) coverId = id
            }
        }

        val coverPath = coverId?.let { manifest[it]?.href }
            ?.let { File(opfDir, it) }
            ?.takeIf { it.exists() }
            ?.absolutePath

        // Parse TOC titles (EPUB3 nav.xhtml or EPUB2 toc.ncx)
        val tocMap = mutableMapOf<String, String>() // normalized relative path -> title
        manifest.values.firstOrNull { it.props.contains("nav") }?.let { nav ->
            val navFile = File(opfDir, nav.href)
            if (navFile.exists()) parseEpub3Nav(navFile, bookDir, tocMap)
        }
        if (tocMap.isEmpty()) {
            manifest.values.firstOrNull { it.mediaType.contains("dtbncx") || it.href.endsWith(".ncx", true) }?.let { ncx ->
                val ncxFile = File(opfDir, ncx.href)
                if (ncxFile.exists()) parseEpub2Ncx(ncxFile, bookDir, tocMap)
            }
        }

        // Build ordered spine chapter list
        val chapters = mutableListOf<EbookChapter>()
        val spineEl = OoxmlTheme.firstDescendant(root, "spine")
        spineEl?.let { sp ->
            OoxmlTheme.childElements(sp, "itemref").forEachIndexed { idx, ref ->
                val idref = OoxmlTheme.attrLocal(ref, "idref") ?: return@forEachIndexed
                val item = manifest[idref] ?: return@forEachIndexed
                val file = File(opfDir, item.href).canonicalFile
                if (!file.exists()) return@forEachIndexed
                val rel = file.relativeTo(bookDir.canonicalFile).path.replace("\\", "/")
                val chTitle = tocMap[rel.lowercase()]
                    ?: tocMap[file.name.lowercase()]
                    ?: "Chapter ${chapters.size + 1}"
                chapters.add(EbookChapter(chapters.size, chTitle, rel))
            }
        }
        if (chapters.isEmpty()) error("No readable chapters found in EPUB")

        return EbookMeta(
            id = bookId,
            title = title,
            author = author,
            format = "EPUB",
            rootDir = bookDir.absolutePath,
            coverPath = coverPath,
            chapters = chapters,
            totalSizeBytes = sizeBytes
        )
    }

    private fun parseEpub3Nav(navFile: File, bookDir: File, out: MutableMap<String, String>) {
        runCatching {
            val doc = parseXmlFile(navFile) ?: return
            val navDir = navFile.parentFile ?: bookDir
            val target = OoxmlTheme.firstDescendant(doc.documentElement, "nav") ?: doc.documentElement
            val links = target.getElementsByTagName("a")
            for (i in 0 until links.length) {
                val a = links.item(i) as? Element ?: continue
                val href = a.getAttribute("href").substringBefore('#').trim()
                val label = a.textContent?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                if (href.isNotBlank() && label.isNotBlank()) {
                    val decoded = runCatching { java.net.URLDecoder.decode(href, "UTF-8") }.getOrDefault(href)
                    val f = File(navDir, decoded).canonicalFile
                    if (f.exists()) {
                        out[f.relativeTo(bookDir.canonicalFile).path.replace("\\", "/").lowercase()] = label
                    }
                    out[f.name.lowercase()] = label
                }
            }
        }
    }

    private fun parseEpub2Ncx(ncxFile: File, bookDir: File, out: MutableMap<String, String>) {
        runCatching {
            val doc = parseXmlFile(ncxFile) ?: return
            val ncxDir = ncxFile.parentFile ?: bookDir
            val points = doc.getElementsByTagName("navPoint")
            for (i in 0 until points.length) {
                val np = points.item(i) as? Element ?: continue
                val label = OoxmlTheme.firstDescendant(np, "text")?.textContent?.trim().orEmpty()
                val src = OoxmlTheme.firstChild(np, "content")?.let { OoxmlTheme.attrLocal(it, "src") }
                    ?.substringBefore('#')?.trim().orEmpty()
                if (label.isNotBlank() && src.isNotBlank()) {
                    val decoded = runCatching { java.net.URLDecoder.decode(src, "UTF-8") }.getOrDefault(src)
                    val f = File(ncxDir, decoded).canonicalFile
                    if (f.exists()) {
                        out[f.relativeTo(bookDir.canonicalFile).path.replace("\\", "/").lowercase()] = label
                    }
                    out[f.name.lowercase()] = label
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Pure-Kotlin MOBI / PRC / AZW PalmDB + PalmDOC LZ77 Extractor
    // ---------------------------------------------------------------------
    private fun extractMobi(
        mobiFile: File,
        bookId: String,
        bookDir: File,
        displayName: String,
        sizeBytes: Long
    ): EbookMeta {
        val bytes = mobiFile.readBytes()
        if (bytes.size < 84) error("Invalid MOBI file")
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)

        val palmName = String(bytes, 0, 32, Charsets.ISO_8859_1).trim('\u0000', ' ')
        val numRecords = buf.getShort(76).toInt() and 0xFFFF
        if (numRecords < 2 || 78 + numRecords * 8 > bytes.size) error("Invalid PalmDB record table")

        val offsets = IntArray(numRecords + 1)
        for (i in 0 until numRecords) {
            offsets[i] = buf.getInt(78 + i * 8)
        }
        offsets[numRecords] = bytes.size

        fun recordBytes(idx: Int): ByteArray {
            val s = offsets[idx].coerceIn(0, bytes.size)
            val e = offsets[idx + 1].coerceIn(s, bytes.size)
            return bytes.copyOfRange(s, e)
        }

        val rec0 = recordBytes(0)
        if (rec0.size < 16) error("Corrupt MOBI header record")
        val h0 = ByteBuffer.wrap(rec0).order(ByteOrder.BIG_ENDIAN)
        val compression = h0.getShort(0).toInt() and 0xFFFF
        val textRecCount = h0.getShort(8).toInt() and 0xFFFF
        val encryption = h0.getShort(12).toInt() and 0xFFFF
        if (encryption != 0) error("This MOBI/AZW file is DRM-protected and cannot be opened offline")
        if (compression == 17480) error("HUFF/CDIC MOBI compression isn't supported yet — convert to EPUB to read")

        var encoding = Charsets.ISO_8859_1
        var title = palmName.ifBlank { displayName.substringBeforeLast('.') }
        var author = "Unknown Author"
        var firstImgRec = -1
        var trailingFlags = 0

        if (rec0.size >= 132 && String(rec0, 16, 4, Charsets.US_ASCII) == "MOBI") {
            val encCode = h0.getInt(28)
            if (encCode == 65001) encoding = Charsets.UTF_8
            firstImgRec = h0.getInt(108)
            val fullNameOff = h0.getInt(84)
            val fullNameLen = h0.getInt(88)
            if (fullNameOff > 0 && fullNameLen > 0 && fullNameOff + fullNameLen <= rec0.size) {
                val fn = String(rec0, fullNameOff, fullNameLen, encoding).trim()
                if (fn.isNotEmpty()) title = fn
            }
            val exthFlag = h0.getInt(128)
            val mobiHdrLen = h0.getInt(20)
            if (mobiHdrLen >= 228 && rec0.size >= 244) {
                trailingFlags = h0.getShort(242).toInt() and 0xFFFF
            }
            // Read EXTH author (type 100) and updated title (type 503)
            val exthOff = 16 + mobiHdrLen
            if ((exthFlag and 0x40) != 0 && exthOff + 12 <= rec0.size &&
                String(rec0, exthOff, 4, Charsets.US_ASCII) == "EXTH"
            ) {
                val exthCount = h0.getInt(exthOff + 8).coerceIn(0, 200)
                var p = exthOff + 12
                repeat(exthCount) {
                    if (p + 8 > rec0.size) return@repeat
                    val recType = h0.getInt(p)
                    val recLen = h0.getInt(p + 4)
                    if (recLen < 8 || p + recLen > rec0.size) return@repeat
                    when (recType) {
                        100 -> author = String(rec0, p + 8, recLen - 8, encoding).trim().ifBlank { author }
                        503 -> title = String(rec0, p + 8, recLen - 8, encoding).trim().ifBlank { title }
                    }
                    p += recLen
                }
            }
        }

        // Decompress text records
        val textOut = ByteArrayOutputStream()
        val maxTextRec = textRecCount.coerceAtMost(numRecords - 1)
        for (i in 1..maxTextRec) {
            var raw = recordBytes(i)
            val trimBytes = calcTrailingTrim(raw, trailingFlags)
            if (trimBytes > 0 && trimBytes < raw.size) raw = raw.copyOf(raw.size - trimBytes)
            val decoded = when (compression) {
                1 -> raw
                2 -> decompressPalmDocLz77(raw)
                else -> raw
            }
            textOut.write(decoded)
        }
        val fullHtml = String(textOut.toByteArray(), encoding)

        // Extract cover / first few embedded images
        var coverPath: String? = null
        if (firstImgRec in 1 until numRecords) {
            val imgDir = File(bookDir, "images").apply { mkdirs() }
            for (ri in firstImgRec until min(numRecords, firstImgRec + 60)) {
                val ib = recordBytes(ri)
                if (ib.size > 256 && (
                        ((ib[0].toInt() and 0xFF) == 0xFF && (ib[1].toInt() and 0xFF) == 0xD8) ||
                            ((ib[0].toInt() and 0xFF) == 0x89 && ib[1] == 'P'.code.toByte())
                        )
                ) {
                    val ext = if ((ib[0].toInt() and 0xFF) == 0x89) "png" else "jpg"
                    val f = File(imgDir, "img_$ri.$ext")
                    f.writeBytes(ib)
                    if (coverPath == null) coverPath = f.absolutePath
                }
            }
        }

        // Split HTML into snappy chapter files (~42 KB each or at <mbp:pagebreak>)
        val rawParts = fullHtml.split(Regex("(?i)<mbp:pagebreak\\s*/?>"))
        val chunks = mutableListOf<String>()
        rawParts.forEach { part ->
            val t = part.trim()
            if (t.isEmpty()) return@forEach
            if (t.length <= 55_000) {
                chunks.add(t)
            } else {
                // Split giant chapters cleanly on closing </p> or </div> tags
                var pos = 0
                while (pos < t.length) {
                    val targetEnd = (pos + 45_000).coerceAtMost(t.length)
                    val cut = if (targetEnd < t.length) {
                        val pIdx = t.indexOf("</p>", targetEnd)
                        if (pIdx != -1 && pIdx - targetEnd < 6000) pIdx + 4 else targetEnd
                    } else targetEnd
                    chunks.add(t.substring(pos, cut))
                    pos = cut
                }
            }
        }
        val finalChunks = chunks.ifEmpty { listOf("<p>${fullHtml.ifBlank { "(Empty book)" }}</p>") }

        val chapters = finalChunks.mapIndexed { idx, chunk ->
            val rel = "ch_${idx + 1}.html"
            val chFile = File(bookDir, rel)
            val headingMatch = Regex("(?is)<h[1-3][^>]*>(.*?)</h[1-3]>").find(chunk)
            val chTitle = headingMatch?.groupValues?.get(1)
                ?.replace(Regex("<[^>]+>"), " ")
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                ?.takeIf { it.length in 2..80 }
                ?: "Section ${idx + 1}"
            val html = if (chunk.contains("<html", true)) chunk else "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body>$chunk</body></html>"
            chFile.writeText(html, Charsets.UTF_8)
            EbookChapter(idx, chTitle, rel)
        }

        return EbookMeta(
            id = bookId,
            title = title,
            author = author,
            format = "MOBI",
            rootDir = bookDir.absolutePath,
            coverPath = coverPath,
            chapters = chapters,
            totalSizeBytes = sizeBytes
        )
    }

    private fun calcTrailingTrim(data: ByteArray, flags: Int): Int {
        var size = 0
        var bit = 1
        while (bit < 16) {
            if ((flags and (1 shl bit)) != 0) {
                var v = 0
                var shift = 0
                var pos = data.size - size - 1
                var count = 0
                while (pos >= 0 && count < 4) {
                    val b = data[pos].toInt() and 0xFF
                    v = v or ((b and 0x7F) shl shift)
                    shift += 7
                    pos--; count++
                    if ((b and 0x80) != 0) break
                }
                size += (v and 0x7FFFFFFF).coerceAtMost(data.size - size)
            }
            bit++
        }
        if ((flags and 0x01) != 0 && size < data.size) {
            size += ((data[data.size - size - 1].toInt() and 0x03) + 1)
        }
        return size.coerceIn(0, data.size)
    }

    private fun decompressPalmDocLz77(src: ByteArray): ByteArray {
        var buf = ByteArray(maxOf(src.size * 2, 256))
        var len = 0
        fun ensure(extra: Int) {
            if (len + extra <= buf.size) return
            var newSize = buf.size
            while (newSize < len + extra) newSize *= 2
            buf = buf.copyOf(newSize)
        }
        var i = 0
        while (i < src.size) {
            val c = src[i++].toInt() and 0xFF
            when {
                c in 1..8 -> {
                    val take = min(c, src.size - i)
                    ensure(take)
                    System.arraycopy(src, i, buf, len, take)
                    len += take
                    i += take
                }
                c <= 0x7F -> {
                    ensure(1)
                    buf[len++] = c.toByte()
                }
                c >= 0xC0 -> {
                    ensure(2)
                    buf[len++] = ' '.code.toByte()
                    buf[len++] = (c xor 0x80).toByte()
                }
                else -> {
                    if (i >= src.size) break
                    val next = src[i++].toInt() and 0xFF
                    val pair = (c shl 8) or next
                    val distance = (pair ushr 3) and 0x07FF
                    val copyLen = (pair and 0x07) + 3
                    val start = len - distance
                    if (distance > 0 && start >= 0) {
                        ensure(copyLen)
                        repeat(copyLen) {
                            buf[len] = buf[len - distance]
                            len++
                        }
                    }
                }
            }
        }
        return buf.copyOf(len)
    }

    private fun parseXmlFile(file: File): org.w3c.dom.Document? = runCatching {
        val dbf = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
        }
        file.inputStream().use { dbf.newDocumentBuilder().parse(it) }
    }.getOrNull()

    // ---------------------------------------------------------------------
    // JSON Serialization
    // ---------------------------------------------------------------------
    private fun toBookJson(b: EbookMeta): JSONObject {
        val chArr = JSONArray()
        b.chapters.forEach { c ->
            chArr.put(JSONObject().put("i", c.index).put("t", c.title).put("p", c.relativePath).put("a", c.anchor))
        }
        val bmArr = JSONArray()
        b.bookmarks.forEach { bm ->
            bmArr.put(
                JSONObject()
                    .put("id", bm.id).put("ci", bm.chapterIdx).put("ct", bm.chapterTitle)
                    .put("sf", bm.scrollFraction.toDouble()).put("sn", bm.snippet).put("at", bm.createdAt)
            )
        }
        val anArr = JSONArray()
        b.annotations.forEach { an ->
            anArr.put(
                JSONObject()
                    .put("id", an.id).put("ci", an.chapterIdx).put("ct", an.chapterTitle)
                    .put("tx", an.selectedText).put("col", an.colorHex).put("st", an.style)
                    .put("n", an.note).put("at", an.createdAt)
            )
        }
        return JSONObject()
            .put("id", b.id).put("title", b.title).put("author", b.author).put("format", b.format)
            .put("rootDir", b.rootDir).put("coverPath", b.coverPath ?: JSONObject.NULL)
            .put("lastCh", b.lastChapterIdx).put("lastSf", b.lastScrollFraction.toDouble())
            .put("size", b.totalSizeBytes).put("addedAt", b.addedAt).put("lastOpenedAt", b.lastOpenedAt)
            .put("chapters", chArr).put("bookmarks", bmArr).put("annotations", anArr)
    }

    private fun parseBookJson(o: JSONObject): EbookMeta? = runCatching {
        val rootDir = o.getString("rootDir")
        if (!File(rootDir).exists()) return null
        val chs = mutableListOf<EbookChapter>()
        o.optJSONArray("chapters")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                chs.add(EbookChapter(c.getInt("i"), c.getString("t"), c.getString("p"), c.optString("a", "")))
            }
        }
        val bms = mutableListOf<EbookBookmark>()
        o.optJSONArray("bookmarks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val bm = arr.getJSONObject(i)
                bms.add(
                    EbookBookmark(
                        bm.getString("id"), bm.getInt("ci"), bm.getString("ct"),
                        bm.optDouble("sf", 0.0).toFloat(), bm.optString("sn", ""), bm.optLong("at", 0L)
                    )
                )
            }
        }
        val ans = mutableListOf<EbookAnnotation>()
        o.optJSONArray("annotations")?.let { arr ->
            for (i in 0 until arr.length()) {
                val an = arr.getJSONObject(i)
                ans.add(
                    EbookAnnotation(
                        an.getString("id"), an.getInt("ci"), an.getString("ct"),
                        an.getString("tx"), an.optString("col", "#FEF08A"),
                        an.optString("st", "highlight"), an.optString("n", ""), an.optLong("at", 0L)
                    )
                )
            }
        }
        EbookMeta(
            id = o.getString("id"),
            title = o.getString("title"),
            author = o.optString("author", "Unknown Author"),
            format = o.optString("format", "EPUB"),
            rootDir = rootDir,
            coverPath = o.optString("coverPath").takeIf { it.isNotBlank() && it != "null" },
            chapters = chs,
            bookmarks = bms,
            annotations = ans,
            lastChapterIdx = o.optInt("lastCh", 0),
            lastScrollFraction = o.optDouble("lastSf", 0.0).toFloat(),
            totalSizeBytes = o.optLong("size", 0L),
            addedAt = o.optLong("addedAt", 0L),
            lastOpenedAt = o.optLong("lastOpenedAt", 0L)
        )
    }.getOrNull()
}
