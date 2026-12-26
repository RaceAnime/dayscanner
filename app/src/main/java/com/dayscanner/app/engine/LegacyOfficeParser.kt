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
 *  - .xls (Binary OLE2/CFBF BIFF8, HTML table exports, XML SpreadsheetML, CSV/TSV)
 *  - .doc (OLE2 text stream, RTF plain-text fallback, HTML fallback)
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

    private fun isOle2(bytes: ByteArray): Boolean =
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

    fun parseXls(file: File, displayName: String): ParsedFilePreview {
        val bytes = file.readBytes()
        if (isZip(bytes)) {
            // Someone renamed an .xlsx to .xls — parse directly as OOXML!
            return UniversalFileEngine.parseFile(file, displayName, FileFormatKind.XLSX, file.parentFile ?: file)
        }
        val head = String(bytes, 0, min(bytes.size, 4096), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n', '\t')
        val lowerHead = head.lowercase()

        // Many HR / college portals export HTML <table> or XML SpreadsheetML with a .xls extension!
        if (lowerHead.contains("<table") || lowerHead.contains("<html") || lowerHead.contains("<!doctype")) {
            return parseHtmlTableAsSheets(String(bytes, Charsets.UTF_8), file, displayName)
        }
        if (lowerHead.contains("<workbook") || lowerHead.contains("<worksheet") || lowerHead.startsWith("<?xml")) {
            return parseXmlSpreadsheetAsSheets(String(bytes, Charsets.UTF_8), file, displayName)
        }

        if (isOle2(bytes)) {
            val wbStream = readOleStream(bytes, listOf("workbook", "book"))
                ?: error("No Workbook stream found inside .xls file")
            val sheets = parseBiff8Workbook(wbStream)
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

        // Plain TSV / CSV fallback disguised as .xls
        val text = String(bytes, Charsets.UTF_8)
        val delim = if (text.count { it == '\t' } > text.count { it == ',' }) '\t' else ','
        val rows = text.lines()
            .filter { it.isNotBlank() }
            .take(600)
            .map { line -> line.split(delim).map { it.trim().trim('"') } }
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

    fun parseDoc(file: File, displayName: String): ParsedFilePreview {
        val bytes = file.readBytes()
        if (isZip(bytes)) {
            return UniversalFileEngine.parseFile(file, displayName, FileFormatKind.DOCX, file.parentFile ?: file)
        }
        val text = when {
            bytes.size >= 5 && String(bytes, 0, 5, Charsets.US_ASCII) == "{\\rtf" ->
                stripRtf(String(bytes, Charsets.UTF_8))
            isOle2(bytes) -> {
                val wd = readOleStream(bytes, listOf("worddocument")) ?: bytes
                extractReadableRuns(wd)
            }
            else -> {
                val s = String(bytes, Charsets.UTF_8)
                if (s.contains("<html", true) || s.contains("<p", true)) stripHtml(s) else s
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
    private fun readOleStream(fileBytes: ByteArray, targetNamesLower: List<String>): ByteArray? {
        if (fileBytes.size < 512) return null
        val hdr = ByteBuffer.wrap(fileBytes).order(ByteOrder.LITTLE_ENDIAN)
        val sectorShift = hdr.getShort(0x1E).toInt() and 0xFFFF
        val miniSectorShift = hdr.getShort(0x20).toInt() and 0xFFFF
        val sectorSize = 1 shl sectorShift
        val miniSectorSize = 1 shl miniSectorShift
        val numFatSectors = hdr.getInt(0x2C)
        val firstDirSector = hdr.getInt(0x30)
        val miniCutoff = hdr.getInt(0x38).takeIf { it > 0 } ?: 4096
        val firstMiniFatSector = hdr.getInt(0x3C)
        val numMiniFatSectors = hdr.getInt(0x40)
        val firstDifatSector = hdr.getInt(0x44)
        val numDifatSectors = hdr.getInt(0x48)

        fun sectorOffset(sid: Int): Int = (sid + 1) * sectorSize
        val totalSectors = (fileBytes.size / sectorSize) - 1

        // Collect FAT sector IDs from header (109 entries) + DIFAT chain
        val fatSectorIds = mutableListOf<Int>()
        for (i in 0 until 109) {
            val sid = hdr.getInt(0x4C + i * 4)
            if (sid >= 0 && sid < totalSectors) fatSectorIds.add(sid)
        }
        var difatSid = firstDifatSector
        var difatCount = 0
        while (difatSid >= 0 && difatSid < totalSectors && difatCount < numDifatSectors + 2) {
            val off = sectorOffset(difatSid)
            if (off + sectorSize > fileBytes.size) break
            val entriesPerSec = (sectorSize / 4) - 1
            for (i in 0 until entriesPerSec) {
                val sid = hdr.getInt(off + i * 4)
                if (sid >= 0 && sid < totalSectors) fatSectorIds.add(sid)
            }
            difatSid = hdr.getInt(off + entriesPerSec * 4)
            difatCount++
        }

        // Build FAT table
        val intsPerSector = sectorSize / 4
        val fat = IntArray(min(numFatSectors.coerceAtLeast(fatSectorIds.size), fatSectorIds.size) * intsPerSector) { FREE_SECT }
        fatSectorIds.forEachIndexed { fIdx, sid ->
            val off = sectorOffset(sid)
            if (off + sectorSize <= fileBytes.size && (fIdx + 1) * intsPerSector <= fat.size) {
                for (i in 0 until intsPerSector) {
                    fat[fIdx * intsPerSector + i] = hdr.getInt(off + i * 4)
                }
            }
        }

        fun readChain(startSid: Int, maxLen: Int = Int.MAX_VALUE): ByteArray {
            val out = ByteArrayOutputStream()
            var sid = startSid
            var guard = 0
            while (sid >= 0 && sid < totalSectors && guard < fat.size + 4 && out.size() < maxLen) {
                val off = sectorOffset(sid)
                if (off + sectorSize > fileBytes.size) break
                val take = min(sectorSize, maxLen - out.size())
                out.write(fileBytes, off, take)
                sid = if (sid < fat.size) fat[sid] else END_OF_CHAIN
                guard++
            }
            return out.toByteArray()
        }

        // Parse directory entries
        val dirBytes = readChain(firstDirSector)
        val dirBuf = ByteBuffer.wrap(dirBytes).order(ByteOrder.LITTLE_ENDIAN)
        val entries = mutableListOf<OleEntry>()
        var off = 0
        while (off + 128 <= dirBytes.size) {
            val nameLen = dirBuf.getShort(off + 0x40).toInt() and 0xFFFF
            val type = dirBuf.get(off + 0x42).toInt() and 0xFF
            if (type != 0 && nameLen >= 2 && nameLen <= 64) {
                val chars = (nameLen / 2) - 1
                val name = String(dirBytes, off, (chars * 2).coerceAtLeast(0), Charsets.UTF_16LE)
                val startSec = dirBuf.getInt(off + 0x74)
                val size = dirBuf.getInt(off + 0x78)
                if (size >= 0) entries.add(OleEntry(name, type, startSec, size))
            }
            off += 128
        }

        val target = entries.firstOrNull { e ->
            e.type == 2 && targetNamesLower.any { e.name.equals(it, ignoreCase = true) }
        } ?: return null

        if (target.size >= miniCutoff || firstMiniFatSector < 0 || numMiniFatSectors <= 0) {
            return readChain(target.startSector, target.size)
        }

        // Small stream lives inside MiniFAT / Root Entry mini-stream container
        val root = entries.firstOrNull { it.type == 5 } ?: return readChain(target.startSector, target.size)
        val miniStream = readChain(root.startSector, root.size)
        val miniFatBytes = readChain(firstMiniFatSector, numMiniFatSectors * sectorSize)
        val miniFatBuf = ByteBuffer.wrap(miniFatBytes).order(ByteOrder.LITTLE_ENDIAN)
        val miniFatLen = miniFatBytes.size / 4
        val out = ByteArrayOutputStream()
        var mSid = target.startSector
        var guard = 0
        while (mSid >= 0 && mSid < miniFatLen && guard < miniFatLen + 4 && out.size() < target.size) {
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
    // BIFF8 (.xls) Record Reader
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
                // Crossing into a CONTINUE chunk mid-string starts with a new 1-byte option flag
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

    private fun parseBiff8Workbook(stream: ByteArray): List<ParsedSheet> {
        val buf = ByteBuffer.wrap(stream).order(ByteOrder.LITTLE_ENDIAN)
        val sheetNames = mutableListOf<String>()
        val sst = mutableListOf<String>()
        val sheetCellsList = mutableListOf<MutableMap<Int, MutableMap<Int, String>>>()

        var i = 0
        var bofDepth = 0
        var inGlobals = false
        var currentSheetIdx = -1
        var lastFormulaCoord: Pair<Int, Int>? = null

        while (i + 4 <= stream.size) {
            val recId = buf.getShort(i).toInt() and 0xFFFF
            val recLen = buf.getShort(i + 2).toInt() and 0xFFFF
            val dataStart = i + 4
            if (dataStart + recLen > stream.size) break

            when (recId) {
                0x0809 -> { // BOF
                    val bofType = if (recLen >= 4) buf.getShort(dataStart + 2).toInt() and 0xFFFF else 0
                    if (bofDepth == 0) {
                        when (bofType) {
                            0x0005 -> inGlobals = true
                            0x0010 -> {
                                inGlobals = false
                                sheetCellsList.add(mutableMapOf())
                                currentSheetIdx = sheetCellsList.lastIndex
                            }
                            else -> { inGlobals = false; currentSheetIdx = -1 }
                        }
                    }
                    bofDepth++
                }
                0x000A -> { // EOF
                    bofDepth = (bofDepth - 1).coerceAtLeast(0)
                    if (bofDepth == 0) {
                        inGlobals = false
                        currentSheetIdx = -1
                    }
                }
                0x0085 -> { // BOUNDSHEET
                    if (recLen >= 8) {
                        val nameLen = stream[dataStart + 6].toInt() and 0xFF
                        val opt = stream[dataStart + 7].toInt() and 0xFF
                        val isUnicode = (opt and 0x01) != 0
                        val nStart = dataStart + 8
                        val byteLen = if (isUnicode) nameLen * 2 else nameLen
                        if (nStart + byteLen <= stream.size) {
                            val name = if (isUnicode) {
                                String(stream, nStart, byteLen, Charsets.UTF_16LE)
                            } else {
                                String(stream, nStart, byteLen, Charsets.ISO_8859_1)
                            }
                            sheetNames.add(name)
                        }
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
                    if (currentSheetIdx >= 0 && recLen >= 10) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val sstIdx = buf.getInt(dataStart + 6)
                        val v = sst.getOrNull(sstIdx).orEmpty()
                        putCell(sheetCellsList[currentSheetIdx], row, col, v)
                    }
                }
                0x0204 -> { // LABEL
                    if (currentSheetIdx >= 0 && recLen >= 8) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val len = buf.getShort(dataStart + 6).toInt() and 0xFFFF
                        val opt = if (recLen >= 9) stream[dataStart + 8].toInt() and 0xFF else 0
                        val uni = (opt and 0x01) != 0
                        val sOff = dataStart + 9
                        val bLen = if (uni) len * 2 else len
                        if (sOff + bLen <= dataStart + recLen) {
                            val v = if (uni) String(stream, sOff, bLen, Charsets.UTF_16LE)
                            else String(stream, sOff, bLen, Charsets.ISO_8859_1)
                            putCell(sheetCellsList[currentSheetIdx], row, col, v)
                        }
                    }
                }
                0x0203 -> { // NUMBER
                    if (currentSheetIdx >= 0 && recLen >= 14) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val num = buf.getDouble(dataStart + 6)
                        putCell(sheetCellsList[currentSheetIdx], row, col, formatNumber(num))
                    }
                }
                0x027E -> { // RK
                    if (currentSheetIdx >= 0 && recLen >= 10) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val rk = buf.getInt(dataStart + 6)
                        putCell(sheetCellsList[currentSheetIdx], row, col, formatNumber(decodeRk(rk)))
                    }
                }
                0x00BD -> { // MULRK
                    if (currentSheetIdx >= 0 && recLen >= 6) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val firstCol = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val lastCol = buf.getShort(dataStart + recLen - 2).toInt() and 0xFFFF
                        var p = dataStart + 4
                        for (c in firstCol..lastCol) {
                            if (p + 6 > dataStart + recLen - 2) break
                            val rk = buf.getInt(p + 2)
                            putCell(sheetCellsList[currentSheetIdx], row, c, formatNumber(decodeRk(rk)))
                            p += 6
                        }
                    }
                }
                0x0006 -> { // FORMULA
                    if (currentSheetIdx >= 0 && recLen >= 14) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val b6 = stream[dataStart + 12].toInt() and 0xFF
                        val b7 = stream[dataStart + 13].toInt() and 0xFF
                        if (b6 == 0xFF && b7 == 0xFF) {
                            when (stream[dataStart + 6].toInt() and 0xFF) {
                                0x00 -> lastFormulaCoord = row to col
                                0x01 -> putCell(
                                    sheetCellsList[currentSheetIdx], row, col,
                                    if (stream[dataStart + 8].toInt() != 0) "TRUE" else "FALSE"
                                )
                                else -> lastFormulaCoord = null
                            }
                        } else {
                            val num = buf.getDouble(dataStart + 6)
                            putCell(sheetCellsList[currentSheetIdx], row, col, formatNumber(num))
                            lastFormulaCoord = null
                        }
                    }
                }
                0x0207 -> { // STRING (formula cached string)
                    val coord = lastFormulaCoord
                    if (currentSheetIdx >= 0 && coord != null && recLen >= 3) {
                        val len = buf.getShort(dataStart).toInt() and 0xFFFF
                        val opt = stream[dataStart + 2].toInt() and 0xFF
                        val uni = (opt and 0x01) != 0
                        val sOff = dataStart + 3
                        val bLen = if (uni) len * 2 else len
                        if (sOff + bLen <= dataStart + recLen) {
                            val v = if (uni) String(stream, sOff, bLen, Charsets.UTF_16LE)
                            else String(stream, sOff, bLen, Charsets.ISO_8859_1)
                            putCell(sheetCellsList[currentSheetIdx], coord.first, coord.second, v)
                        }
                    }
                    lastFormulaCoord = null
                }
                0x0205 -> { // BOOLERR
                    if (currentSheetIdx >= 0 && recLen >= 8) {
                        val row = buf.getShort(dataStart).toInt() and 0xFFFF
                        val col = buf.getShort(dataStart + 2).toInt() and 0xFFFF
                        val v = stream[dataStart + 6].toInt() and 0xFF
                        val isErr = (stream[dataStart + 7].toInt() and 0xFF) != 0
                        if (!isErr) {
                            putCell(sheetCellsList[currentSheetIdx], row, col, if (v != 0) "TRUE" else "FALSE")
                        }
                    }
                }
            }
            i = dataStart + recLen
        }

        if (sheetCellsList.isEmpty()) return listOf(ParsedSheet("Sheet 1", emptyList()))
        return sheetCellsList.mapIndexed { idx, rowMap ->
            val name = sheetNames.getOrNull(idx) ?: "Sheet ${idx + 1}"
            val sortedRows = rowMap.toSortedMap()
            val maxCol = sortedRows.values.maxOfOrNull { it.keys.maxOrNull() ?: 0 }?.coerceAtMost(24) ?: 0
            val rows = sortedRows.values.take(600).map { cols ->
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
        r.skip(4) // total strings
        val unique = r.readInt().coerceIn(0, 100000)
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
        if (row > 2000 || col > 32) return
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
        val rows = rowRegex.findAll(html).take(600).mapNotNull { rm ->
            val cells = cellRegex.findAll(rm.groupValues[1])
                .map { cm -> decodeEntities(cm.groupValues[1].replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()) }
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
            val rows = rowRegex.findAll(wm.groupValues[2]).take(600).mapNotNull { rm ->
                val cells = cellRegex.findAll(rm.groupValues[1])
                    .map { decodeEntities(it.groupValues[1].trim()) }
                    .toList()
                cells.takeIf { it.any { c -> c.isNotBlank() } }
            }.toList()
            ParsedSheet(name, rows)
        }.toList().ifEmpty {
            val rows = rowRegex.findAll(xml).take(600).mapNotNull { rm ->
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
            // Fallback ASCII scan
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

    private fun stripHtml(html: String): String = decodeEntities(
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
