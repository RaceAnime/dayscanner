package com.dayscanner.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class DocumentRepository(private val context: Context) {

    val docsDir: File = File(context.filesDir, "docs").apply { mkdirs() }
    val exportsDir: File = File(context.filesDir, "exports").apply { mkdirs() }
    val signaturesDir: File = File(context.filesDir, "signatures").apply { mkdirs() }
    val cameraCacheDir: File = File(context.cacheDir, "camera").apply { mkdirs() }
    val shareCacheDir: File = File(context.cacheDir, "share").apply { mkdirs() }

    private val indexFile = File(context.filesDir, "documents.json")
    private val settingsFile = File(context.filesDir, "settings.json")
    private val signaturesFile = File(context.filesDir, "signatures.json")

    fun defaultTitle(prefix: String = "Scan"): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.getDefault()).format(Date())
        return "$prefix $stamp"
    }

    fun newPageFile(docId: String, pageId: String, suffix: String): File {
        val dir = File(docsDir, docId).apply { mkdirs() }
        return File(dir, "${pageId}_$suffix.jpg")
    }

    fun newSignatureFile(sigId: String): File {
        return File(signaturesDir, "sig_$sigId.png")
    }

    fun deleteDocumentFiles(doc: ScanDocument) {
        File(docsDir, doc.id).deleteRecursively()
    }

    fun loadDocuments(): List<ScanDocument> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val pagesArr = o.optJSONArray("pages") ?: JSONArray()
                    val pages = buildList {
                        for (j in 0 until pagesArr.length()) {
                            val p = pagesArr.getJSONObject(j)
                            val orig = p.optString("originalPath")
                            val proc = p.optString("processedPath")
                            if (File(orig).exists() || File(proc).exists()) {
                                add(
                                    ScanPage(
                                        id = p.optString("id", UUID.randomUUID().toString()),
                                        originalPath = if (File(orig).exists()) orig else proc,
                                        processedPath = if (File(proc).exists()) proc else orig,
                                        filter = DocFilter.fromId(p.optString("filter", "original")),
                                        rotation = p.optInt("rotation", 0),
                                        brightness = p.optDouble("brightness", 0.0).toFloat(),
                                        contrast = p.optDouble("contrast", 1.0).toFloat(),
                                        sharpness = p.optDouble("sharpness", 0.0).toFloat(),
                                        ocrText = p.optString("ocrText", ""),
                                        createdAt = p.optLong("createdAt", System.currentTimeMillis())
                                    )
                                )
                            }
                        }
                    }
                    val tagsArr = o.optJSONArray("tags") ?: JSONArray()
                    val tags = buildList {
                        for (k in 0 until tagsArr.length()) add(tagsArr.optString(k))
                    }
                    add(
                        ScanDocument(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            title = o.optString("title", "Untitled Scan"),
                            folder = o.optString("folder", "General"),
                            pages = pages,
                            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                            updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                            tags = tags,
                            starred = o.optBoolean("starred", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveDocuments(docs: List<ScanDocument>) {
        val arr = JSONArray()
        docs.forEach { doc ->
            val o = JSONObject()
            o.put("id", doc.id)
            o.put("title", doc.title)
            o.put("folder", doc.folder)
            o.put("createdAt", doc.createdAt)
            o.put("updatedAt", doc.updatedAt)
            o.put("starred", doc.starred)
            val tagsArr = JSONArray()
            doc.tags.forEach { tagsArr.put(it) }
            o.put("tags", tagsArr)
            val pagesArr = JSONArray()
            doc.pages.forEach { p ->
                val po = JSONObject()
                po.put("id", p.id)
                po.put("originalPath", p.originalPath)
                po.put("processedPath", p.processedPath)
                po.put("filter", p.filter.id)
                po.put("rotation", p.rotation)
                po.put("brightness", p.brightness.toDouble())
                po.put("contrast", p.contrast.toDouble())
                po.put("sharpness", p.sharpness.toDouble())
                po.put("ocrText", p.ocrText)
                po.put("createdAt", p.createdAt)
                pagesArr.put(po)
            }
            o.put("pages", pagesArr)
            arr.put(o)
        }
        indexFile.writeText(arr.toString())
    }

    fun loadSettings(): AppSettings {
        if (!settingsFile.exists()) return AppSettings()
        return runCatching {
            val o = JSONObject(settingsFile.readText())
            val foldersArr = o.optJSONArray("customFolders")
            val folders = if (foldersArr != null && foldersArr.length() > 0) {
                buildList { for (i in 0 until foldersArr.length()) add(foldersArr.optString(i)) }
                    .filter { it.isNotBlank() }
                    .distinct()
            } else {
                listOf("General", "ID Cards", "Receipts", "Notes")
            }
            AppSettings(
                defaultFilter = DocFilter.fromId(o.optString("defaultFilter", DocFilter.MAGIC.id)),
                autoApplyFilter = o.optBoolean("autoApplyFilter", true),
                defaultPageSize = PageSizePreset.fromId(o.optString("defaultPageSize", PageSizePreset.A4.id)),
                defaultQuality = ExportQuality.fromId(o.optString("defaultQuality", ExportQuality.BALANCED.id)),
                includePageNumbers = o.optBoolean("includePageNumbers", false),
                gridView = o.optBoolean("gridView", true),
                darkMode = o.optBoolean("darkMode", false),
                sortOrder = SortOrder.fromId(o.optString("sortOrder", SortOrder.NEWEST.id)),
                customFolders = folders
            )
        }.getOrDefault(AppSettings())
    }

    fun saveSettings(s: AppSettings) {
        val o = JSONObject()
        o.put("defaultFilter", s.defaultFilter.id)
        o.put("autoApplyFilter", s.autoApplyFilter)
        o.put("defaultPageSize", s.defaultPageSize.id)
        o.put("defaultQuality", s.defaultQuality.id)
        o.put("includePageNumbers", s.includePageNumbers)
        o.put("gridView", s.gridView)
        o.put("darkMode", s.darkMode)
        o.put("sortOrder", s.sortOrder.id)
        val arr = JSONArray()
        s.customFolders.forEach { arr.put(it) }
        o.put("customFolders", arr)
        settingsFile.writeText(o.toString())
    }

    fun loadSignatures(): List<SignatureAsset> {
        if (!signaturesFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(signaturesFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val path = o.optString("path")
                    if (File(path).exists()) {
                        add(
                            SignatureAsset(
                                id = o.optString("id", UUID.randomUUID().toString()),
                                name = o.optString("name", "Signature"),
                                path = path,
                                createdAt = o.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveSignatures(sigs: List<SignatureAsset>) {
        val arr = JSONArray()
        sigs.forEach { s ->
            val o = JSONObject()
            o.put("id", s.id)
            o.put("name", s.name)
            o.put("path", s.path)
            o.put("createdAt", s.createdAt)
            arr.put(o)
        }
        signaturesFile.writeText(arr.toString())
    }

    fun estimateTotalStorageBytes(docs: List<ScanDocument>): Long {
        var total = 0L
        docs.forEach { doc ->
            val dir = File(docsDir, doc.id)
            if (dir.exists()) {
                dir.walkTopDown().filter { it.isFile }.forEach { total += it.length() }
            }
        }
        return total
    }
}
