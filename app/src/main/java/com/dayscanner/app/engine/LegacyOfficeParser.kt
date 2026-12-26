package com.dayscanner.app.engine

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Pure-Kotlin, zero-dependency offline reader for legacy Microsoft Office files:
 *  - .xls (Binary OLE2/CFBF BIFF8 + BIFF5, HTML tables, XML SpreadsheetML, ZIP-renamed .xlsx, TSV/CSV)
 *  - .ppt (Binary OLE2 PowerPoint 97-2003 text atoms + embedded JPEG/PNG pictures, ZIP-renamed .pptx)
 *  - .doc (OLE2 WordDocument text extraction, RTF, HTML, ZIP-renamed .docx)
 *  - OLE2 magic-byte format sniffer (for extension-less content:// URIs)
 */
object LegacyOfficeParser {

    private const val END_OF_CHAIN = -2 // 0xFFFFFFFE
    private const val FREE_SECT = -1    // 0xFFFFFFFF

    private data class OleEntry(
        val name: String,
        val type: Int,
        val startSector: Int,
        val size: Int
    )

    private data class BoundSheet(
        val bofPos: Int,
        val name: String,
        val sheetType: Int // 0 = worksheet, 2 = chart, 6 = VB module
    )

    fun isOle2(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            (bytes[0].toInt() and 0xFF) == 0xD0 &&
            (bytes[1].toInt() and 0xFF) == 0xCF &&
            (bytes[2].toInt() and 0xFF) == 0x11 &&
            (bytes[3].toInt() and 0xFF) == 0xE0

    fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

    /**
     * Inspects OLE2 directory stream names to accurately classify extension-less files.
     */
    fun sniffOleFormat(file: File): FileFormatKind = runCatching {
        val bytes = file.readBytes()
        if (!isOle2(bytes)) return FileFormatKind.UNKNOWN
        val entries = listOleEntries(bytes)
        val names = entries.map { it.name.lowercase() }
        when {
            names.any { it == "workbook" || it == "book" } -> FileFormatKind.XLS
            names.any { it == "powerpoint document" } -> FileFormatKind.PPT
            names.any { it == "worddocument" } -> FileFormatKind.DOC
            else -> FileFormatKind.UNKNOWN
        }
    }.getOrDefault(FileFormatKind.UNKNOWN)

    // ---------------------------------------------------------------------
    // Excel (.xls) — handles ALL 5 real-world .xls variants
    // ---------------------------------------------------------------------
    fun parseXls(file: File, displayName: String): ParsedFilePreview {
        val bytes = file.readBytes()
        if (bytes.isEmpty()) error("File is empty")

        if (isZip(bytes)) {
            return UniversalFileEngine.parseFile(file, displayName, FileFormatKind.XLSX, file.parentFile ?: file)
        }

        if (isOle2(bytes)) {
            val entries = listOleEntries(bytes)
            val hasEnc = entries.any { it.name.equals("EncryptionInfo", true) || it.name.equals("EncryptedPackage", true) }
            if (hasEnc) error("This Excel file is password-protected")

            val wbStream = readOleStream(bytes, entries, listOf("workbook", "book"))
                ?: error("No Workbook stream found inside .xls file")
            val sheets = parseBiffWorkbook(wbStream)
            val totalRows = sheets.sumOf { it.rows.size }
            val plain = sheets.joinToString("\n\n") { s ->
                "=== ${s.name} ===\n" + s.rows.joinToString("\n") { it.joinToString(", ") }
            }
            return ParsedFilePreview(
                kind = FileFormatKind.XLS,
                fileName = displayName,
                cachedPath = file.absolutePath,
                summary = "${sheets.size} sheet(s) · $totalRows row(s)",
                plainText = plain,
                sheets = sheets
            )
        }

        val text = decodeSmartText(bytes)
        val lowerHead = text.take(8192).lowercase()

        // Many HR / college / bank portals export HTML <table>, MHTML, or XML SpreadsheetML as .xls!
        if (lowerHead.contains("<table") || lowerHead.contains("<html") || lowerHead.contains("<!doctype")) {
            return parseHtmlTableAsSheets(text, file, displayName)
        }
        if (lowerHead.contains("<workbook") || lowerHead.contains("<worksheet") || lowerHead.trimStart().startsWith("<?xml")) {
            return parseXmlSpreadsheetAsSheets(text, file, displayName)
        }

        // Plain TSV / CSV fallback disguised as .xls
        val sampleLines = text.lines().filter { it.isNotBlank() }.take(20)
        val tabCount = sampleLines.sumOf { l -> l.count { it == '\t' } }
        val commaCount = sampleLines.sumOf { l -> l.count { it == ',' } }
        val semiCount = sampleLines.sumOf { l -> l.count { it == ';' } }
        val delim = when {
            tabCount >= commaCount && tabCount >= semiCount && tabCount > 0 -> '\t'
            semiCount > commaCount && semiCount > 0 -> ';'
            else -> ','
        }
        val rows = text.lines()
            .filter { it.isNotBlank() }
            .take(800)
            .map { parseDelimitedLine(it, delim) }
        val sheet = ParsedSheet(displayName.substringBeforeLast('.'), rows)
        return ParsedFilePreview(
            kind = FileFormatKind.XLS,
            fileName = displayName,
            cachedPath = file.absolutePath,
            summary = "${rows.size} row(s) · ${rows.maxOfOrNull { it.size } ?: 0} col(s)",
            plainText = text,
            sheets = listOf(sheet)
        )
    }

    // ---------------------------------------------------------------------
    // PowerPoint (.ppt) — binary OLE2 97-2003 text + embedded Pictures
    // ---------------------------------------------------------------------
    fun parsePpt(file: File, displayName: String, workDir: File): ParsedFilePreview {
        val bytes = file.readBytes()
        if (bytes.isEmpty()) error("File is empty")

        if (isZip(bytes)) {
            return UniversalFileEngine.parseFile(file, displayName, FileFormatKind.PPTX, workDir)
        }
        if (!isOle2(bytes)) {
            error("Not a valid PowerPoint (.ppt) binary file")
        }

        val entries = listOleEntries(bytes)
        if (entries.any { it.name.equals("EncryptedPackage", true) }) {
            error("This PowerPoint file is password-protected")
        }

        val pptStream = readOleStream(bytes, entries, listOf("powerpoint document"))
            ?: error("No PowerPoint Document stream found inside .ppt file")

        // Walk MS-PPT records to extract text grouped by slide boundaries (SlidePersistAtom)
        val slideTextGroups = mutableListOf<MutableList<String>>()
        val looseTexts = mutableListOf<String>()
        var inSlideListWithText = false

        fun walkPpt(data: ByteArray, start: Int, end: Int, insideSlideList: Boolean) {
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            var off = start
            while (off + 8 <= end) {
                val verInst = buf.getShort(off).toInt() and 0xFFFF
                val ver = verInst and 0x0F
                val inst = (verInst ushr 4) and 0x0FFF
                val recType = buf.getShort(off + 2).toInt() and 0xFFFF
                val recLen = buf.getInt(off + 4).toLong() and 0xFFFFFFFFL
                val bodyStart = off + 8
                val bodyEnd = (bodyStart + recLen).coerceAtMost(end.toLong()).toInt()
                if (bodyEnd < bodyStart) break

                val isContainer = ver == 0x0F
                if (isContainer) {
                    val isSlideList = recType == 0x0FF0 && inst == 0 // SlideListWithText (slides, not master/notes)
                    if (isSlideList) inSlideListWithText = true
                    walkPpt(data, bodyStart, bodyEnd, insideSlideList || isSlideList)
                    if (isSlideList) inSlideListWithText = false
                } else {
                    when (recType) {
                        0x03F3 -> { // SlidePersistAtom -> start new slide group
                            if (insideSlideList) slideTextGroups.add(mutableListOf())
                        }
                        0x0FA0 -> { // TextCharsAtom (UTF-16LE)
                            val txt = String(data, bodyStart, bodyEnd - bodyStart, Charsets.UTF_16LE)
                                .replace('\r', '\n').replace('\u000B', '\n')
                            val cleanLines = txt.lines().map { it.trim() }.filter { it.isNotEmpty() && !isNoiseText(it) }
                            if (cleanLines.isNotEmpty()) {
                                if (insideSlideList && slideTextGroups.isNotEmpty()) {
                                    slideTextGroups.last().addAll(cleanLines)
                                } else {
                                    looseTexts.addAll(cleanLines)
                                }
                            }
                        }
                        0x0FA8 -> { // TextBytesAtom (Windows-1252 / Latin-1)
                            val txt = String(data, bodyStart, bodyEnd - bodyStart, Charsets.ISO_8859_1)
                                .replace('\r', '\n').replace('\u000B', '\n')
                            val cleanLines = txt.lines().map { it.trim() }.filter { it.isNotEmpty() && !isNoiseText(it) }
                            if (cleanLines.isNotEmpty()) {
                                if (insideSlideList && slideTextGroups.isNotEmpty()) {
                                    slideTextGroups.last().addAll(cleanLines)
                                } else {
                                    looseTexts.addAll(cleanLines)
                                }
                            }
                        }
                    }
                }
                off = bodyEnd
            }
        }
        walkPpt(pptStream, 0, pptStream.size, false)

        // Carve embedded JPEG / PNG pictures out of the "Pictures" stream (best effort)
        val picturePaths = mutableListOf<String>()
        readOleStream(bytes, entries, listOf("pictures"))?.let { picStream ->
            extractPptPictures(picStream, workDir, picturePaths)
        }

        val finalGroups = slideTextGroups.filter { it.isNotEmpty() }.ifEmpty {
            if (looseTexts.isNotEmpty()) looseTexts.chunked(6) else emptyList()
        }
        val slides = finalGroups.mapIndexed { idx, lines ->
            val title = lines.firstOrNull() ?: "Slide ${idx + 1}"
            val bullets = if (lines.size > 1) lines.drop(1).distinct() else emptyList()
            val img = picturePaths.getOrNull(idx)?.let { listOf(it) } ?: emptyList()
            ParsedSlide(idx + 1, title, bullets, img)
        }.ifEmpty {
            if (picturePaths.isNotEmpty()) {
                picturePaths.mapIndexed { idx, p -> ParsedSlide(idx + 1, "Slide ${idx + 1}", emptyList(), listOf(p)) }
            } else {
                listOf(ParsedSlide(1, displayName.substringBeforeLast('.'), listOf("No readable text found in this binary .ppt file.")))
            }
        }

        val plain = slides.joinToString("\n\n") { s ->
            "--- Slide ${s.index}: ${s.title} ---\n" + s.bullets.joinToString("\n") { "• $it" }
        }
        return ParsedFilePreview(
            kind = FileFormatKind.PPT,
            fileName = displayName,
            cachedPath = file.absolutePath,
            summary = "${slides.size} slide(s)",
            plainText = plain,
            slides = slides
        )
    }

    private fun extractPptPictures(stream: ByteArray, workDir: File, outPaths: MutableList<String>) {
        workDir.mkdirs()
        val buf = ByteBuffer.wrap(stream).order(ByteOrder.LITTLE_ENDIAN)
        val stamp = System.currentTimeMillis()
        var off = 0
        var idx = 0
        while (off + 8 <= stream.size && idx < 30) {
            val verInst = buf.getShort(off).toInt() and 0xFFFF
            val inst = (verInst ushr 4) and 0x0FFF
            val recType = buf.getShort(off + 2).toInt() and 0xFFFF
            val recLen = buf.getInt(off + 4).toLong() and 0xFFFFFFFFL
            val bodyStart = off + 8
            val bodyEnd = (bodyStart + recLen).coerceAtMost(stream.size.toLong()).toInt()
            if (bodyEnd <= bodyStart) break

            // 0xF01D = JPEG, 0xF01E = PNG inside OfficeArt BLIP records
            if (recType == 0xF01D || recType == 0xF01E) {
                val hasTwoUids = when (recType) {
                    0xF01D -> inst == 0x46B || inst == 0x6E3
                    0xF01E -> inst == 0x6E1
                    else -> false
                }
                val hdrSkip = 17 + if (hasTwoUids) 16 else 0
                val imgStart = bodyStart + hdrSkip
                if (imgStart < bodyEnd - 16) {
                    val ext = if (recType == 0xF01D) "jpg" else "png"
                    val outF = File(workDir, "pptbin_${stamp}_${idx}.$ext")
                    runCatching {
                        outF.outputStream().use { it.write(stream, imgStart, bodyEnd - imgStart) }
                        if (outF.length() > 512) {
                            outPaths.add(outF.absolutePath)
                            idx++
                        } else outF.delete()
                    }
                }
            }
            off = bodyEnd
        }
    }

    private fun isNoiseText(s: String): Boolean {
        if (s.equals("Click to edit Master title style", true)) return true
        if (s.startsWith("Click to edit Master", true)) return true
        if (s == "*" || s == "‹#›") return true
        return false
    }

    // ---------------------------------------------------------------------
    // Word (.doc) — OLE2 WordDocument, RTF, HTML, or ZIP-renamed .docx
    // ---------------------------------------------------------------------
    fun parseDoc(file: File, displayName: String): ParsedFilePreview {
        val bytes = file.readBytes()
        if (bytes.isEmpty()) error("File is empty")

        if (isZip(bytes)) {
            return UniversalFileEngine.parseFile(file, displayName, FileFormatKind.DOCX, file.parentFile ?: file)
        }
        val text = when {
            bytes.size >= 5 && String(bytes, 0, 5, Charsets.US_ASCII) == "{\\rtf" ->
                stripRtf(decodeSmartText(bytes))
            isOle2(bytes) -> {
                val entries = listOleEntries(bytes)
                if (entries.any { it.name.equals("EncryptedPackage", true) }) {
                    error("This Word file is password-protected")
                }
                val wd = readOleStream(bytes, entries, listOf("worddocument")) ?: bytes
                extractReadableRuns(wd)
            }
            else -> {
                val s = decodeSmartText(bytes)
                if (s.contains("<html", true) || s.contains("<p", true) || s.contains("<div", true)) stripHtml(s) else s
            }
        }
        val paras = text.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { line ->
                val isHeading = line.length in 3..52 && !line.endsWith(".") && line.all { !it.isISOControl() } &&
                    (line == line.uppercase() || line.endsWith(":"))
                line to isHeading
            }
            .ifEmpty { listOf("(No readable text extracted)" to false) }
        val plain = paras.joinToString("\n\n") { it.first }
        return ParsedFilePreview(
            kind = FileFormatKind.DOC,
            fileName = displayName,
            cachedPath = file.absolutePath,
            summary = "${paras.size} paragraph(s) · ${plain.split(Regex("\\s+")).count { it.isNotBlank() }} words",
            plainText = plain,
            paragraphs = paras
        )
    }

    // ---------------------------------------------------------------------
    // OLE2 / CFBF Container Reader
    // ---------------------------------------------------------------------
    private fun buildFatContext(fileBytes: ByteArray): Pair<Int, IntArray>? {
        if (fileBytes.size < 512) return null
        val hdr = ByteBuffer.wrap(fileBytes).order(ByteOrder.LITTLE_ENDIAN)
        val sectorShift = hdr.getShort(0x1E).toInt() and 0xFFFF
        if (sectorShift !in 9..16) return null
        val sectorSize = 1 shl sectorShift
        val totalSectors = ((fileBytes.size - sectorSize) / sectorSize).coerceAtLeast(0)
        val firstDifatSector = hdr.getInt(0x44)
        val numDifatSectors = hdr.getInt(0x48).coerceIn(0, 1000)

        fun sectorOffset(sid: Int): Int = (sid + 1) * sectorSize

        val fatSectorIds = mutableListOf<Int>()
        for (i in 0 until 109) {
            val sid = hdr.getInt(0x4C + i * 4)
            if (sid in 0 until totalSectors) fatSectorIds.add(sid)
        }
        var difatSid = firstDifatSector
        var guard = 0
        while (difatSid in 0 until totalSectors && guard < numDifatSectors + 2) {
            val off = sectorOffset(difatSid)
            if (off + sectorSize > fileBytes.size) break
            val entriesPerSec = (sectorSize / 4) - 1
            for (i in 0 until entriesPerSec) {
                val sid = hdr.getInt(off + i * 4)
                if (sid in 0 until totalSectors) fatSectorIds.add(sid)
            }
            difatSid = hdr.getInt(off + entriesPerSec * 4)
            guard++
        }

        val intsPerSector = sectorSize / 4
        val fat = IntArray(fatSectorIds.size * intsPerSector) { FREE_SECT }
        fatSectorIds.forEachIndexed { fIdx, sid ->
            val off = sectorOffset(sid)
            if (off + sectorSize <= fileBytes.size) {
                for (i in 0 until intsPerSector) {
                    fat[fIdx * intsPerSector + i] = hdr.getInt(off + i * 4)
                }
            }
        }
        return sectorSize to fat
    }

    private fun readRegularChain(fileBytes: ByteArray, sectorSize: Int, fat: IntArray, startSid: Int, maxLen: Int = Int.MAX_VALUE): ByteArray {
        val totalSectors = ((fileBytes.size - sectorSize) / sectorSize).coerceAtLeast(0)
        val out = ByteArrayOutputStream()
        var sid = startSid
        var guard = 0
        while (sid in 0 until totalSectors && guard < fat.size + 8 && out.size() < maxLen) {
            val off = (sid + 1) * sectorSize
            if (off + sectorSize > fileBytes.size) break
            val take = min(sectorSize, maxLen - out.size())
            out.write(fileBytes, off, take)
            sid = if (sid < fat.size) fat[sid] else END_OF_CHAIN
            guard++
        }
        return out.toByteArray()
    }

    private fun listOleEntries(fileBytes: ByteArray): List<OleEntry> {
        val (sectorSize, fat) = buildFatContext(fileBytes) ?: return emptyList()
        val hdr = ByteBuffer.wrap(fileBytes).order(ByteOrder.LITTLE_ENDIAN)
        val firstDirSector = hdr.getInt(0x30)
        val dirBytes = readRegularChain(fileBytes, sectorSize, fat, firstDirSector)
        val dirBuf = ByteBuffer.wrap(dirBytes).order(ByteOrder.LITTLE_ENDIAN)
        val entries = mutableListOf<OleEntry>()
        var off = 0
        while (off + 128 <= dirBytes.size) {
            val nameLen = dirBuf.getShort(off + 0x40).toInt() and 0xFFFF
            val type = dirBuf.get(off + 0x42).toInt() and 0xFF
            if (type != 0 && nameLen in 2..64) {
                val chars = (nameLen / 2) - 1
                val name = String(dirBytes, off, (chars * 2).coerceAtLeast(0), Charsets.UTF_16LE)
                val startSec = dirBuf.getInt(off + 0x74)
                val size = dirBuf.getInt(off + 0x78)
                if (size >= 0) entries.add(OleEntry(name, type, startSec, size))
            }
            off += 128
        }
        return entries
    }

    private fun readOleStream(fileBytes: ByteArray, entries: List<OleEntry>, targetNamesLower: List<String>): ByteArray? {
        val (sectorSize, fat) = buildFatContext(fileBytes) ?: return null
        val hdr = ByteBuffer.wrap(fileBytes).order(ByteOrder.LITTLE_ENDIAN)
        val miniSectorShift = hdr.getShort(0x20).toInt() and 0xFFFF
        val miniSectorSize = (1 shl miniSectorShift.coerceIn(4, 10))
        val miniCutoff = hdr.getInt(0x38).takeIf { it > 0 } ?: 4096
        val firstMiniFatSector = hdr.getInt(0x3C)
        val numMiniFatSectors = hdr.getInt(0x40).coerceIn(0, 1000)

        val target = entries.firstOrNull { e ->
            e.type == 2 && targetNamesLower.any { e.name.equals(it, ignoreCase = true) }
        } ?: return null

        if (target.size >= miniCutoff || firstMiniFatSector < 0 || numMiniFatSectors <= 0) {
            return readRegularChain(fileBytes, sectorSize, fat, target.startSector, target.size)
        }

        val root = entries.firstOrNull { it.type == 5 }
            ?: return readRegularChain(fileBytes, sectorSize, fat, target.startSector, target.size)
        val miniStream = readRegularChain(fileBytes, sectorSize, fat, root.startSector, if (root.size > 0) root.size else Int.MAX_VALUE)
        val miniFatBytes = readRegularChain(fileBytes, sectorSize, fat, firstMiniFatSector, numMiniFatSectors * sectorSize)
        val miniFatBuf = ByteBuffer.wrap(miniFatBytes).order(ByteOrder.LITTLE_ENDIAN)
        val miniFatLen = miniFatBytes.size / 4
        val out = ByteArrayOutputStream()
        var mSid = target.startSector
        var guard = 0
        while (mSid in 0 until miniFatLen && guard < miniFatLen + 8 && out.size() < target.size) {
            val mOff = mSid * miniSectorSize
            if (mOff + miniSectorSize > miniStream.size) break
            val take = min(miniSectorSize, target.size - out.size())
            out.write(miniStream, mOff, take)
            mSid = miniFatBuf.getInt(mSid * 4)
            guard++
        }
        return out.toByteArray()
    }

    // ---------------------------------------------------------------------
    // BIFF8 / BIFF5 (.xls) Record Reader
    // ---------------------------------------------------------------------
    private class BiffReader(private val chunks: List<ByteArray>) {
        var ci = 0
        var pos = 0

        fun remaining(): Int {
            var r = 0
            for (i in ci until chunks.size) {
                r += if (i == ci) chunks[i].size - pos else chunks[i].size
            }
            return r
        }

        fun ensureChunk(): Boolean {
            while (ci < chunks.size && pos >= chunks[ci].size) {
                ci++; pos = 0
            }
            return ci < chunks.size
        }

        fun readByte(): Int {
            if (!ensureChunk()) return 0
            return chunks[ci][pos++].toInt() and 0xFF
        }

        fun readUShort(): Int = readByte() or (readByte() shl 8)
        fun readInt(): Int =
            readByte() or (readByte() shl 8) or (readByte() shl 16) or (readByte() shl 24)

        fun skip(n: Int) {
            var left = n
            while (left > 0 && ensureChunk()) {
                val avail = chunks[ci].size - pos
                val take = min(avail, left)
                pos += take
                left -= take
            }
        }

        fun readBiffString(charCount: Int, initialUnicode: Boolean): String {
            var isUnicode = initialUnicode
            var left = charCount
            var prevChunk = ci
            val sb = StringBuilder(charCount)
            while (left > 0 && ensureChunk()) {
                if (ci != prevChunk && pos == 0) {
                    prevChunk = ci
                    val opt = readByte()
                    isUnicode = (opt and 0x01) != 0
                } else {
                    prevChunk = ci
                }
                if (isUnicode) {
                    val availChars = (chunks[ci].size - pos) / 2
                    if (availChars <= 0) { ci++; pos = 0; continue }
                    val take = min(availChars, left)
                    repeat(take) {
                        val lo = readByte()
                        val hi = readByte()
                        sb.append((lo or (hi shl 8)).toChar())
                    }
                    left -= take
                } else {
                    val availChars = chunks[ci].size - pos
                    val take = min(availChars, left)
                    repeat(take) { sb.append(readByte().toChar()) }
                    left -= take
                }
            }
            return sb.toString()
        }
    }

    private fun parseBiffWorkbook(stream: ByteArray): List<ParsedSheet> {
        val buf = ByteBuffer.wrap(stream).order(ByteOrder.LITTLE_ENDIAN)
        val boundSheets = mutableListOf<BoundSheet>()
        val sst = mutableListOf<String>()
        val sheetByPos = linkedMapOf<Int, MutableMap<Int, MutableMap<Int, String>>>()

        // Detect BIFF version from first BOF record
        val biffVersion = if (stream.size >= 6 && (buf.getShort(0).toInt() and 0xFFFF) == 0x0809) {
            buf.getShort(4).toInt() and 0xFFFF
        } else 0x0600
        val isBiff8 = biffVersion >= 0x0600

        var i = 0
        var bofDepth = 0
        var currentSheetCells: MutableMap<Int, MutableMap<Int, String>>? = null
        var lastFormulaCoord: Pair<Int, Int>? = null

        while (i + 4 <= stream.size) {
            val recId = buf.getShort(i).toInt() and 0xFFFF
            val recLen = buf.getShort(i + 2).toInt() and 0xFFFF
            val dataStart = i + 4
            if (dataStart + recLen > stream.size) break

            when (recId) {
                0x002F -> error("This .xls file is password-protected") // FILEPASS
                0x0809 -> { // BOF
                    val bofType = if (recLen >= 4) buf.getShort(dataStart + 2).toInt() and 0xFFFF else 0
                    if (bofDepth == 0 && bofType == 0x0010) {
                        val cells = mutableMapOf<Int, MutableMap<Int, String>>()
                        sheetByPos[i] = cells
                        currentSheetCells = cells
                    } else if (bofDepth == 0) {
                        currentSheetCells = null
                    }
                    bofDepth++
                }
                0x000A -> { // EOF
                    bofDepth = (bofDepth - 1).coerceAtLeast(0)
                    if (bofDepth == 0) currentSheetCells = null
                }
                0x0085 -> { // BOUNDSHEET
                    if (recLen >= 8) {
                        val bofPos = buf.getInt(dataStart)
                        val sheetType = stream[dataStart + 5].toInt() and 0xFF
                        val nameLen = stream[dataStart + 6].toInt() and 0xFF
                        val name = if (isBiff8) {
                            val opt = stream[dataStart + 7].toInt() and 0xFF
                            val uni = (opt and 0x01) != 0
                            val bLen = if (uni) nameLen * 2 else nameLen
                            val nStart = dataStart + 8
                            if (nStart + bLen <= dataStart + recLen) {
                                if (uni) String(stream, nStart, bLen, Charsets.UTF_16LE)
                                else String(stream, nStart, bLen, Charsets.ISO_8859_1)
                            } else "Sheet"
                        } else {
                            val nStart = dataStart + 7
                            if (nStart + nameLen <= dataStart + recLen) {
                                String(stream, nStart, nameLen, Charsets.ISO_8859_1)
                            } else "Sheet"
                        }
                        boundSheets.add(BoundSheet(bofPos, name, sheetType))
                    }
                }
                0x00FC -> { // SST + following CONTINUE (0x003C) records
                    val chunks = mutableListOf<ByteArray>()
                    chunks.add(stream.copyOfRange(dataStart, dataStart + recLen))
                    var look = dataStart + recLen
                    while (look + 4 <= stream.size) {
                        val nextId = buf.getShort(look).toInt() and 0xFFFF
                        val nextLen = buf.getShort(look + 2).toInt() and 0xFFFF
                        if (nextId == 0x003C && look + 4 + nextLen <= stream.size) {
                            chunks.add(stream.copyOfRange(look + 4, look + 4 + nextLen))
                            look += 4 + nextLen
                        } else break
                    }
                    parseSstChunks(chunks, sst)
                    i = look
                    continue
                }
                0x00FD -> { // LABELSST
                    val cells = currentSheetCells
                    if (cells != null && recLen >= 10) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val sstIdx = buf.getInt(dataStart + 6)
                        putCell(cells, row, col, sst.getOrNull(sstIdx).orEmpty())
                    }
                }
                0x0204, 0x00D6 -> { // LABEL / RSTRING
                    val cells = currentSheetCells
                    if (cells != null && recLen >= 8) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val len = buf.getShort(dataStart + 6).toInt() and 0xFFFF
                        val v = if (isBiff8 && recLen >= 9) {
                            val opt = stream[dataStart + 8].toInt() and 0xFF
                            val uni = (opt and 0x01) != 0
                            val sOff = dataStart + 9
                            val bLen = if (uni) len * 2 else len
                            if (sOff + bLen <= dataStart + recLen) {
                                if (uni) String(stream, sOff, bLen, Charsets.UTF_16LE)
                                else String(stream, sOff, bLen, Charsets.ISO_8859_1)
                            } else ""
                        } else {
                            val sOff = dataStart + 8
                            if (sOff + len <= dataStart + recLen) String(stream, sOff, len, Charsets.ISO_8859_1) else ""
                        }
                        putCell(cells, row, col, v)
                    }
                }
                0x0203 -> { // NUMBER
                    val cells = currentSheetCells
                    if (cells != null && recLen >= 14) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        putCell(cells, row, col, formatNumber(buf.getDouble(dataStart + 6)))
                    }
                }
                0x027E -> { // RK
                    val cells = currentSheetCells
                    if (cells != null && recLen >= 10) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        putCell(cells, row, col, formatNumber(decodeRk(buf.getInt(dataStart + 6))))
                    }
                }
                0x00BD -> { // MULRK
                    val cells = currentSheetCells
                    if (cells != null && recLen >= 6) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val firstCol = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val lastCol = buf.getShort(dataStart + recLen - 2).toInt() and 0xFFFF
                        var p = dataStart + 4
                        for (c in firstCol..lastCol) {
                            if (p + 6 > dataStart + recLen - 2) break
                            putCell(cells, row, c, formatNumber(decodeRk(buf.getInt(p + 2))))
                            p += 6
                        }
                    }
                }
                0x0006, 0x0206, 0x0406 -> { // FORMULA
                    val cells = currentSheetCells
                    if (cells != null && recLen >= 14) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val b6 = stream[dataStart + 12].toInt() and 0xFF
                        val b7 = stream[dataStart + 13].toInt() and 0xFF
                        if (b6 == 0xFF && b7 == 0xFF) {
                            when (stream[dataStart + 6].toInt() and 0xFF) {
                                0x00 -> lastFormulaCoord = row to col
                                0x01 -> putCell(cells, row, col, if (stream[dataStart + 8].toInt() != 0) "TRUE" else "FALSE")
                                else -> lastFormulaCoord = null
                            }
                        } else {
                            putCell(cells, row, col, formatNumber(buf.getDouble(dataStart + 6)))
                            lastFormulaCoord = null
                        }
                    }
                }
                0x0207, 0x0007 -> { // STRING (formula cached string)
                    val cells = currentSheetCells
                    val coord = lastFormulaCoord
                    if (cells != null && coord != null && recLen >= 3) {
                        val len = buf.getShort(dataStart).toInt() and 0xFFFF
                        val v = if (isBiff8) {
                            val opt = stream[dataStart + 2].toInt() and 0xFF
                            val uni = (opt and 0x01) != 0
                            val sOff = dataStart + 3
                            val bLen = if (uni) len * 2 else len
                            if (sOff + bLen <= dataStart + recLen) {
                                if (uni) String(stream, sOff, bLen, Charsets.UTF_16LE)
                                else String(stream, sOff, bLen, Charsets.ISO_8859_1)
                            } else ""
                        } else {
                            val sOff = dataStart + 2
                            if (sOff + len <= dataStart + recLen) String(stream, sOff, len, Charsets.ISO_8859_1) else ""
                        }
                        putCell(cells, coord.first, coord.second, v)
                    }
                    lastFormulaCoord = null
                }
                0x0205 -> { // BOOLERR
                    val cells = currentSheetCells
                    if (cells != null && recLen >= 8) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val v = stream[dataStart + 6].toInt() and 0xFF
                        val isErr = (stream[dataStart + 7].toInt() and 0xFF) != 0
                        if (!isErr) putCell(cells, row, col, if (v != 0) "TRUE" else "FALSE")
                    }
                }
            }
            i = dataStart + recLen
        }

        if (sheetByPos.isEmpty()) return listOf(ParsedSheet("Sheet 1", emptyList()))
        val nameByPos = boundSheets.associate { it.bofPos to it.name }
        val fallbackNames = boundSheets.filter { it.sheetType == 0 }.map { it.name }
        return sheetByPos.entries.mapIndexed { idx, (pos, rowMap) ->
            val name = nameByPos[pos] ?: fallbackNames.getOrNull(idx) ?: "Sheet ${idx + 1}"
            val sortedRows = rowMap.toSortedMap()
            val maxCol = sortedRows.values.maxOfOrNull { it.keys.maxOrNull() ?: 0 }?.coerceAtMost(24) ?: 0
            val rows = sortedRows.values.take(800).map { cols ->
                val list = MutableList(maxCol + 1) { "" }
                cols.forEach { (c, v) -> if (c in list.indices) list[c] = v }
                list
            }.filter { r -> r.any { it.isNotBlank() } }
            ParsedSheet(name, rows)
        }
    }

    private fun parseSstChunks(chunks: List<ByteArray>, out: MutableList<String>) {
        if (chunks.isEmpty() || chunks[0].size < 8) return
        val r = BiffReader(chunks)
        r.skip(4)
        val unique = r.readInt().coerceIn(0, 120000)
        repeat(unique) {
            if (r.remaining() < 3) return
            val len = r.readUShort()
            val flags = r.readByte()
            val isUnicode = (flags and 0x01) != 0
            val hasExt = (flags and 0x04) != 0
            val hasRich = (flags and 0x08) != 0
            val richRuns = if (hasRich) r.readUShort() else 0
            val extLen = if (hasExt) r.readInt() else 0
            out.add(r.readBiffString(len, isUnicode))
            if (richRuns > 0) r.skip(richRuns * 4)
            if (extLen > 0) r.skip(extLen)
        }
    }

    private fun putCell(map: MutableMap<Int, MutableMap<Int, String>>, row: Int, col: Int, value: String) {
        if (row > 2500 || col > 32) return
        val clean = value.trim()
        if (clean.isEmpty()) return
        map.getOrPut(row) { mutableMapOf() }[col] = clean
    }

    private fun decodeRk(rk: Int): Double {
        val raw = if ((rk and 0x02) != 0) {
            (rk shr 2).toDouble()
        } else {
            val bits = (rk and 0xFFFFFFFC.toInt()).toLong() shl 32
            java.lang.Double.longBitsToDouble(bits)
        }
        return if ((rk and 0x01) != 0) raw / 100.0 else raw
    }

    private fun formatNumber(d: Double): String {
        if (d.isNaN() || d.isInfinite()) return ""
        val rounded = d.roundToLong()
        return if (abs(d - rounded.toDouble()) < 1e-9 && abs(d) < 1e15) {
            rounded.toString()
        } else {
            String.format("%.4f", d).trimEnd('0').trimEnd('.')
        }
    }

    // ---------------------------------------------------------------------
    // HTML Table / XML SpreadsheetML disguised as .xls
    // ---------------------------------------------------------------------
    private fun parseHtmlTableAsSheets(html: String, file: File, displayName: String): ParsedFilePreview {
        val rowRegex = Regex("(?is)<tr[^>]*>(.*?)</tr>")
        val cellRegex = Regex("(?is)<t[hd][^>]*>(.*?)</t[hd]>")
        val rows = rowRegex.findAll(html).take(800).mapNotNull { rm ->
            val cells = cellRegex.findAll(rm.groupValues[1])
                .map { cm -> decodeEntities(cm.groupValues[1].replace(Regex("(?is)<style.*?</style>|<script.*?</script>"), "").replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()) }
                .toList()
            cells.takeIf { it.any { c -> c.isNotBlank() } }
        }.toList()
        val sheet = ParsedSheet(displayName.substringBeforeLast('.'), rows)
        val plain = rows.joinToString("\n") { it.joinToString(", ") }
        return ParsedFilePreview(
            kind = FileFormatKind.XLS,
            fileName = displayName,
            cachedPath = file.absolutePath,
            summary = "${rows.size} row(s) · ${rows.maxOfOrNull { it.size } ?: 0} col(s)",
            plainText = plain,
            sheets = listOf(sheet)
        )
    }

    private fun parseXmlSpreadsheetAsSheets(xml: String, file: File, displayName: String): ParsedFilePreview {
        val wsRegex = Regex("(?is)<(?:ss:)?Worksheet[^>]*?(?:ss:)?Name=\"([^\"]*)\"[^>]*>(.*?)</(?:ss:)?Worksheet>")
        val rowRegex = Regex("(?is)<(?:ss:)?Row[^>]*>(.*?)</(?:ss:)?Row>")
        val cellRegex = Regex("(?is)<(?:ss:)?Data[^>]*>(.*?)</(?:ss:)?Data>")
        val sheets = wsRegex.findAll(xml).map { wm ->
            val name = decodeEntities(wm.groupValues[1]).ifBlank { "Sheet" }
            val rows = rowRegex.findAll(wm.groupValues[2]).take(800).mapNotNull { rm ->
                val cells = cellRegex.findAll(rm.groupValues[1])
                    .map { decodeEntities(it.groupValues[1].trim()) }
                    .toList()
                cells.takeIf { it.any { c -> c.isNotBlank() } }
            }.toList()
            ParsedSheet(name, rows)
        }.toList().ifEmpty {
            val rows = rowRegex.findAll(xml).take(800).mapNotNull { rm ->
                val cells = cellRegex.findAll(rm.groupValues[1])
                    .map { decodeEntities(it.groupValues[1].trim()) }
                    .toList()
                cells.takeIf { it.any { c -> c.isNotBlank() } }
            }.toList()
            listOf(ParsedSheet(displayName.substringBeforeLast('.'), rows))
        }
        val totalRows = sheets.sumOf { it.rows.size }
        val plain = sheets.joinToString("\n\n") { s ->
            "=== ${s.name} ===\n" + s.rows.joinToString("\n") { it.joinToString(", ") }
        }
        return ParsedFilePreview(
            kind = FileFormatKind.XLS,
            fileName = displayName,
            cachedPath = file.absolutePath,
            summary = "${sheets.size} sheet(s) · $totalRows row(s)",
            plainText = plain,
            sheets = sheets
        )
    }

    private fun parseDelimitedLine(line: String, delim: Char): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') { cur.append('"'); i++ }
                    else inQuotes = !inQuotes
                }
                ch == delim && !inQuotes -> { out.add(cur.toString().trim()); cur.clear() }
                else -> cur.append(ch)
            }
            i++
        }
        out.add(cur.toString().trim())
        return out
    }

    private fun decodeSmartText(bytes: ByteArray): String {
        if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xFE) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFE && (bytes[1].toInt() and 0xFF) == 0xFF) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        return String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
    }

    private fun extractReadableRuns(bytes: ByteArray): String {
        val out = StringBuilder()
        val run = StringBuilder()
        var i = 0
        while (i + 1 < bytes.size) {
            val c = (bytes[i].toInt() and 0xFF) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
            val isOk = c in 32..126 || c == 10 || c == 13 || c == 9 || c in 0x0900..0x097F
            if (isOk) {
                run.append(if (c == 13) '\n' else c.toChar())
            } else {
                if (run.length >= 6) {
                    val s = run.toString().trim()
                    if (s.count(Char::isLetterOrDigit) >= 4) out.append(s).append('\n')
                }
                run.clear()
            }
            i += 2
        }
        if (out.length < 40) {
            val aRun = StringBuilder()
            for (b in bytes) {
                val ch = b.toInt() and 0xFF
                if (ch in 32..126 || ch == 10 || ch == 13) {
                    aRun.append(if (ch == 13) '\n' else ch.toChar())
                } else {
                    if (aRun.length >= 10) out.append(aRun.toString().trim()).append('\n')
                    aRun.clear()
                }
            }
        }
        return out.toString()
    }

    private fun stripRtf(rtf: String): String = rtf
        .replace(Regex("\\\\par[d]?\\s*"), "\n")
        .replace(Regex("\\\\tab\\s*"), "  ")
        .replace(Regex("\\\\[a-z]+-?\\d*\\s?"), "")
        .replace("{", "")
        .replace("}", "")

    fun stripHtml(html: String): String = decodeEntities(
        html.replace(Regex("(?is)<style.*?</style>"), "")
            .replace(Regex("(?is)<script.*?</script>"), "")
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</tr>|</h[1-6]>"), "\n")
            .replace(Regex("<[^>]+>"), " ")
    )

    private fun decodeEntities(s: String): String = s
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
}
