package com.dayscanner.app.ui

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import android.print.PrintAttributes
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dayscanner.app.data.AppSettings
import com.dayscanner.app.data.CollageTemplate
import com.dayscanner.app.data.CollageTile
import com.dayscanner.app.data.DocFilter
import com.dayscanner.app.data.DocumentRepository
import com.dayscanner.app.data.ExportOptions
import com.dayscanner.app.data.PageSizePreset
import com.dayscanner.app.data.ScanDocument
import com.dayscanner.app.data.ScanPage
import com.dayscanner.app.data.SignatureAsset
import com.dayscanner.app.data.SortOrder
import com.dayscanner.app.engine.BgRemover
import com.dayscanner.app.engine.ConversionOutput
import com.dayscanner.app.engine.ConvertTarget
import com.dayscanner.app.engine.ConverterSource
import com.dayscanner.app.engine.EbookAnnotation
import com.dayscanner.app.engine.EbookBookmark
import com.dayscanner.app.engine.EbookMeta
import com.dayscanner.app.engine.EbookRepository
import com.dayscanner.app.engine.FileConverterEngine
import com.dayscanner.app.engine.FileFormatKind
import com.dayscanner.app.engine.ImageProcessor
import com.dayscanner.app.engine.OcrEngine
import com.dayscanner.app.engine.OcrLanguage
import com.dayscanner.app.engine.ParsedFilePreview
import com.dayscanner.app.engine.ParsedSheet
import com.dayscanner.app.engine.PassportPaper
import com.dayscanner.app.engine.PassportPhotoItem
import com.dayscanner.app.engine.PassportSheetOptions
import com.dayscanner.app.engine.PassportSheetRenderer
import com.dayscanner.app.engine.PdfEngine
import com.dayscanner.app.engine.PptxCanvasRenderer
import com.dayscanner.app.engine.PrintHelper
import com.dayscanner.app.engine.ReaderSettings
import com.dayscanner.app.engine.UniversalFileEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.ref.WeakReference
import java.util.UUID

sealed class AppRoute {
    data object Home : AppRoute()
    data class DocDetail(val docId: String) : AppRoute()
    data class PageEditor(val docId: String, val pageId: String) : AppRoute()
    data class PdfAnnotator(val docId: String, val pageId: String) : AppRoute()
    data class Ocr(val docId: String, val pageId: String) : AppRoute()
    data class Signature(val attachDocId: String? = null, val attachPageId: String? = null) : AppRoute()
    data object PdfTools : AppRoute()
    data class IdCardOrCollage(
        val isIdCard: Boolean,
        val initialPaths: List<String> = emptyList(),
        val suggestedTitle: String = ""
    ) : AppRoute()
    data object PassportStudio : AppRoute()
    data object FileHub : AppRoute()
    data object EbookLibrary : AppRoute()
    data class EbookReader(val bookId: String) : AppRoute()
    data object FileConverter : AppRoute()
    data object Settings : AppRoute()
}

data class MainUiState(
    val documents: List<ScanDocument> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val signatures: List<SignatureAsset> = emptyList(),
    val selectedFolder: String = "All",
    val searchQuery: String = "",
    val route: AppRoute = AppRoute.Home,
    val isBusy: Boolean = false,
    val busyMessage: String = "",
    val ocrResult: String = "",
    val storageBytes: Long = 0L,
    val filePreview: ParsedFilePreview? = null,
    val fileError: String? = null,
    val ebooks: List<EbookMeta> = emptyList(),
    val readerSettings: ReaderSettings = ReaderSettings(),
    val ebookError: String? = null,
    val convertSource: ConverterSource? = null,
    val convertOutput: ConversionOutput? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    val repo = DocumentRepository(application)
    val ebookRepo = EbookRepository(application)

    private val _state = MutableStateFlow(MainUiState())
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    private var activityRef: WeakReference<Activity>? = null

    fun attachActivity(activity: Activity) {
        activityRef = WeakReference(activity)
    }

    private fun safePrint(
        pdfFile: File,
        jobName: String,
        mediaSize: PrintAttributes.MediaSize = PrintAttributes.MediaSize.ISO_A4
    ) {
        val act = activityRef?.get()
        if (act == null || !PrintHelper.printPdf(act, pdfFile, jobName, mediaSize)) {
            toast("Could not open print dialog — PDF saved in Downloads")
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val docs = repo.loadDocuments()
            val settings = repo.loadSettings()
            val sigs = repo.loadSignatures()
            val bytes = repo.estimateTotalStorageBytes(docs)
            val books = ebookRepo.loadLibrary()
            val readerPrefs = ebookRepo.loadReaderSettings()
            _state.update {
                it.copy(
                    documents = docs,
                    settings = settings,
                    signatures = sigs,
                    storageBytes = bytes,
                    ebooks = books,
                    readerSettings = readerPrefs
                )
            }
        }
    }

    private fun appContext(): Context = getApplication<Application>()

    private fun toast(msg: String) {
        viewModelScope.launch(Dispatchers.Main) {
            Toast.makeText(appContext(), msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun navigate(route: AppRoute) {
        _state.update { it.copy(route = route) }
    }

    fun setFolder(folder: String) {
        _state.update { it.copy(selectedFolder = folder) }
    }

    fun setSearch(query: String) {
        _state.update { it.copy(searchQuery = query) }
    }

    fun addFolder(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val current = _state.value.settings
        if (current.customFolders.any { it.equals(clean, ignoreCase = true) }) {
            toast("Folder already exists")
            return
        }
        updateSettings(current.copy(customFolders = current.customFolders + clean))
    }

    fun updateSettings(newSettings: AppSettings) {
        _state.update { it.copy(settings = newSettings) }
        viewModelScope.launch(Dispatchers.IO) {
            repo.saveSettings(newSettings)
        }
    }

    fun setSortOrder(order: SortOrder) {
        updateSettings(_state.value.settings.copy(sortOrder = order))
    }

    fun toggleGridView() {
        updateSettings(_state.value.settings.copy(gridView = !_state.value.settings.gridView))
    }

    private fun persistDocs(updated: List<ScanDocument>) {
        _state.update { it.copy(documents = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            repo.saveDocuments(updated)
            val bytes = repo.estimateTotalStorageBytes(updated)
            _state.update { it.copy(storageBytes = bytes) }
        }
    }

    fun getDocument(docId: String): ScanDocument? =
        _state.value.documents.firstOrNull { it.id == docId }

    fun filteredDocuments(): List<ScanDocument> {
        val s = _state.value
        val q = s.searchQuery.trim().lowercase()
        val list = s.documents.filter { doc ->
            val folderOk = when (s.selectedFolder) {
                "All" -> true
                "Starred" -> doc.starred
                else -> doc.folder.equals(s.selectedFolder, ignoreCase = true)
            }
            val searchOk = if (q.isEmpty()) {
                true
            } else {
                doc.title.lowercase().contains(q) ||
                    doc.folder.lowercase().contains(q) ||
                    doc.combinedOcrText.lowercase().contains(q)
            }
            folderOk && searchOk
        }
        return when (s.settings.sortOrder) {
            SortOrder.NEWEST -> list.sortedByDescending { it.updatedAt }
            SortOrder.OLDEST -> list.sortedBy { it.updatedAt }
            SortOrder.NAME -> list.sortedBy { it.title.lowercase() }
            SortOrder.PAGES -> list.sortedByDescending { it.pages.size }
        }
    }

    /**
     * Imports image URIs into a new document or appends to an existing one.
     */
    fun importImageUris(
        uris: List<Uri>,
        targetDocId: String? = null,
        folder: String? = null,
        titlePrefix: String = "Scan",
        applyDefaultFilter: Boolean = _state.value.settings.autoApplyFilter
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Processing ${uris.size} page(s)…") }
            val resultDocId = withContext(Dispatchers.IO) {
                val docId = targetDocId ?: UUID.randomUUID().toString()
                val defaultFilter = if (applyDefaultFilter) _state.value.settings.defaultFilter else DocFilter.ORIGINAL
                val newPages = uris.mapNotNull { uri ->
                    val pageId = UUID.randomUUID().toString()
                    val origFile = repo.newPageFile(docId, pageId, "orig")
                    val procFile = repo.newPageFile(docId, pageId, "proc")
                    if (!ImageProcessor.copyUriToFile(appContext(), uri, origFile, 3400)) return@mapNotNull null
                    if (defaultFilter == DocFilter.ORIGINAL) {
                        origFile.copyTo(procFile, overwrite = true)
                    } else {
                        val bmp = ImageProcessor.decodeSampled(origFile.absolutePath, 3200)
                        if (bmp != null) {
                            val filtered = ImageProcessor.applyTransformAndFilter(bmp, defaultFilter)
                            ImageProcessor.saveJpeg(filtered, procFile, 94)
                            if (filtered != bmp) filtered.recycle()
                            bmp.recycle()
                        } else {
                            origFile.copyTo(procFile, overwrite = true)
                        }
                    }
                    ScanPage(
                        id = pageId,
                        originalPath = origFile.absolutePath,
                        processedPath = procFile.absolutePath,
                        filter = defaultFilter
                    )
                }
                if (newPages.isEmpty()) return@withContext null

                val docs = _state.value.documents.toMutableList()
                val existingIdx = docs.indexOfFirst { it.id == docId }
                if (existingIdx >= 0) {
                    val old = docs[existingIdx]
                    docs[existingIdx] = old.copy(
                        pages = old.pages + newPages,
                        updatedAt = System.currentTimeMillis()
                    )
                } else {
                    val chosenFolder = folder ?: _state.value.selectedFolder.takeIf {
                        it != "All" && it != "Starred"
                    } ?: "General"
                    docs.add(
                        0,
                        ScanDocument(
                            id = docId,
                            title = repo.defaultTitle(titlePrefix),
                            folder = chosenFolder,
                            pages = newPages
                        )
                    )
                }
                persistDocs(docs)
                docId
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            if (resultDocId != null) {
                navigate(AppRoute.DocDetail(resultDocId))
                toast("Saved ${uris.size} page(s)")
            } else {
                toast("Could not load selected images")
            }
        }
    }

    /**
     * Imports an existing PDF (unlimited pages — full books supported!) into an editable
     * multi-page Dayscanner document with live page-by-page progress and per-page error resilience.
     */
    fun importPdfAsDocument(uri: Uri) {
        importMultiplePdfs(listOf(uri))
    }

    /**
     * Imports one or multiple PDFs sequentially (unlimited pages per book) completely offline.
     */
    fun importMultiplePdfs(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var lastDocId: String? = null
            var importedDocs = 0
            var totalImportedPages = 0
            var skippedPages = 0

            uris.forEachIndexed { fileIdx, uri ->
                val displayName = UniversalFileEngine.queryDisplayName(appContext(), uri)
                    .substringBeforeLast('.')
                    .ifBlank { repo.defaultTitle("PDF") }
                val filePrefix = if (uris.size > 1) "File ${fileIdx + 1}/${uris.size} · " else ""
                _state.update { it.copy(isBusy = true, busyMessage = "${filePrefix}Opening $displayName…") }

                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val docId = UUID.randomUUID().toString()
                        val pages = mutableListOf<ScanPage>()
                        var badCount = 0
                        PdfEngine.renderPdfPages(
                            context = appContext(),
                            uri = uri,
                            maxWidth = 1700,
                            maxPages = Int.MAX_VALUE,
                            onPageError = { _, _, _ -> badCount++ }
                        ) { index, total, bmp ->
                            val pageId = UUID.randomUUID().toString()
                            val orig = repo.newPageFile(docId, pageId, "orig")
                            val proc = repo.newPageFile(docId, pageId, "proc")
                            ImageProcessor.saveJpeg(bmp, orig, 90)
                            orig.copyTo(proc, overwrite = true)
                            bmp.recycle()
                            pages += ScanPage(
                                id = pageId,
                                originalPath = orig.absolutePath,
                                processedPath = proc.absolutePath,
                                filter = DocFilter.ORIGINAL
                            )
                            _state.update {
                                it.copy(busyMessage = "${filePrefix}Importing page ${index + 1} of $total…")
                            }
                        }
                        if (pages.isEmpty()) return@runCatching Triple(null as String?, 0, badCount)
                        val doc = ScanDocument(
                            id = docId,
                            title = displayName,
                            folder = "General",
                            pages = pages
                        )
                        persistDocs(listOf(doc) + _state.value.documents)
                        Triple(docId, pages.size, badCount)
                    }.getOrDefault(Triple(null, 0, 0))
                }
                val (docId, pageCnt, badCnt) = res
                if (docId != null) {
                    lastDocId = docId
                    importedDocs++
                    totalImportedPages += pageCnt
                    skippedPages += badCnt
                }
            }

            _state.update { it.copy(isBusy = false, busyMessage = "") }
            if (importedDocs > 0) {
                if (uris.size == 1 && lastDocId != null) {
                    navigate(AppRoute.DocDetail(lastDocId!!))
                }
                val skipNote = if (skippedPages > 0) " ($skippedPages bad page(s) skipped)" else ""
                toast("Imported $importedDocs PDF(s) · $totalImportedPages page(s)$skipNote")
            } else {
                toast("Failed to import selected PDF(s)")
            }
        }
    }

    /**
     * Shares multiple selected documents locally via OS share sheet:
     *  - mergeIntoSinglePdf = false → exports each doc as PDF & shares via ACTION_SEND_MULTIPLE
     *  - mergeIntoSinglePdf = true  → combines all selected docs into 1 PDF & shares via ACTION_SEND
     */
    fun shareMultipleDocuments(docIds: List<String>, mergeIntoSinglePdf: Boolean) {
        val docs = docIds.mapNotNull { id -> getDocument(id) }.filter { it.pages.isNotEmpty() }
        if (docs.isEmpty()) {
            toast("Select at least 1 document with pages")
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    busyMessage = if (mergeIntoSinglePdf) "Merging ${docs.size} doc(s) into 1 PDF…" else "Preparing ${docs.size} PDF(s) to share…"
                )
            }
            val opts = ExportOptions(
                pageSize = _state.value.settings.defaultPageSize,
                quality = _state.value.settings.defaultQuality,
                addPageNumbers = _state.value.settings.includePageNumbers
            )
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val pkg = appContext().packageName
                    if (mergeIntoSinglePdf) {
                        val allPages = docs.flatMap { it.pages }
                        val combined = ScanDocument(
                            id = UUID.randomUUID().toString(),
                            title = if (docs.size == 1) docs.first().title else "Combined_${docs.size}_Docs",
                            folder = "General",
                            pages = allPages
                        )
                        val out = File(repo.shareCacheDir, safeFileName(combined.title, "pdf"))
                        PdfEngine.exportDocumentToPdf(combined, opts, out)
                        listOf(FileProvider.getUriForFile(appContext(), "$pkg.fileprovider", out) to out.name)
                    } else {
                        docs.mapIndexed { idx, d ->
                            _state.update { it.copy(busyMessage = "Preparing PDF ${idx + 1} of ${docs.size}…") }
                            val out = File(repo.shareCacheDir, safeFileName("${idx + 1}_${d.title}", "pdf"))
                            PdfEngine.exportDocumentToPdf(d, opts, out)
                            FileProvider.getUriForFile(appContext(), "$pkg.fileprovider", out) to out.name
                        }
                    }
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            result.onSuccess { uriPairs ->
                if (uriPairs.isEmpty()) return@onSuccess
                val uris = ArrayList(uriPairs.map { it.first })
                val intent = if (uris.size == 1) {
                    Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, uris.first())
                        clipData = ClipData.newUri(appContext().contentResolver, uriPairs.first().second, uris.first())
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                } else {
                    val clip = ClipData.newUri(appContext().contentResolver, uriPairs.first().second, uris.first())
                    for (i in 1 until uris.size) {
                        clip.addItem(ClipData.Item(uris[i]))
                    }
                    Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                        type = "application/pdf"
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                        clipData = clip
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                appContext().startActivity(
                    Intent.createChooser(intent, "Share ${uris.size} PDF(s)").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }.onFailure { err ->
                toast("Share failed: ${err.localizedMessage ?: "error"}")
            }
        }
    }

    /** Multi-file wrapper for Universal File Hub (opens single preview, or batch-imports multiple files!). */
    fun openMultipleUniversalFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.size == 1) {
            openUniversalFile(uris.first())
            return
        }
        val ctx = appContext()
        val pdfUris = mutableListOf<Uri>()
        val imgUris = mutableListOf<Uri>()
        val ebookUris = mutableListOf<Uri>()
        var otherFirst: Uri? = null
        uris.forEach { u ->
            val name = UniversalFileEngine.queryDisplayName(ctx, u)
            val mime = runCatching { ctx.contentResolver.getType(u) }.getOrNull().orEmpty().lowercase()
            val kind = UniversalFileEngine.detectFormat(name, mime)
            when {
                kind == FileFormatKind.PDF -> pdfUris += u
                mime.startsWith("image/") && !mime.contains("svg") -> imgUris += u
                mime.contains("epub") || mime.contains("mobi") || name.endsWith(".epub", true) || name.endsWith(".mobi", true) -> ebookUris += u
                otherFirst == null -> otherFirst = u
            }
        }
        if (pdfUris.isNotEmpty()) importMultiplePdfs(pdfUris)
        if (imgUris.isNotEmpty()) importImageUris(imgUris)
        if (ebookUris.isNotEmpty()) importMultipleEbooks(ebookUris)
        if (otherFirst != null && pdfUris.isEmpty() && imgUris.isEmpty() && ebookUris.isEmpty()) {
            openUniversalFile(otherFirst!!)
        }
    }

    /** Imports multiple EPUB / MOBI ebooks sequentially completely offline. */
    fun importMultipleEbooks(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.size == 1) {
            importEbook(uris.first())
            return
        }
        viewModelScope.launch {
            var added = 0
            uris.forEachIndexed { idx, uri ->
                val name = UniversalFileEngine.queryDisplayName(appContext(), uri)
                _state.update { it.copy(isBusy = true, busyMessage = "Adding ebook ${idx + 1} of ${uris.size}: $name…") }
                val res = withContext(Dispatchers.IO) {
                    runCatching { ebookRepo.importFromUri(appContext(), uri, name) }
                }
                res.onSuccess { book ->
                    val updated = listOf(book) + _state.value.ebooks.filterNot { it.id == book.id }
                    withContext(Dispatchers.IO) { ebookRepo.saveLibrary(updated) }
                    _state.update { it.copy(ebooks = updated, ebookError = null) }
                    added++
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            toast("Added $added of ${uris.size} ebook(s)")
        }
    }

    fun renameDocument(docId: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        val updated = _state.value.documents.map {
            if (it.id == docId) it.copy(title = clean, updatedAt = System.currentTimeMillis()) else it
        }
        persistDocs(updated)
    }

    fun moveDocumentToFolder(docId: String, folder: String) {
        val updated = _state.value.documents.map {
            if (it.id == docId) it.copy(folder = folder, updatedAt = System.currentTimeMillis()) else it
        }
        persistDocs(updated)
        toast("Moved to $folder")
    }

    fun toggleStar(docId: String) {
        val updated = _state.value.documents.map {
            if (it.id == docId) it.copy(starred = !it.starred) else it
        }
        persistDocs(updated)
    }

    fun deleteDocument(docId: String) {
        val target = getDocument(docId) ?: return
        val updated = _state.value.documents.filterNot { it.id == docId }
        persistDocs(updated)
        viewModelScope.launch(Dispatchers.IO) {
            repo.deleteDocumentFiles(target)
        }
        if ((_state.value.route as? AppRoute.DocDetail)?.docId == docId) {
            navigate(AppRoute.Home)
        }
        toast("Deleted \"${target.title}\"")
    }

    fun deleteDocuments(docIds: Set<String>) {
        if (docIds.isEmpty()) return
        val targets = _state.value.documents.filter { it.id in docIds }
        val updated = _state.value.documents.filterNot { it.id in docIds }
        persistDocs(updated)
        viewModelScope.launch(Dispatchers.IO) {
            targets.forEach { repo.deleteDocumentFiles(it) }
        }
        toast("Deleted ${targets.size} document${if (targets.size == 1) "" else "s"}")
    }

    fun moveDocumentsToFolder(docIds: Set<String>, folder: String) {
        if (docIds.isEmpty()) return
        val updated = _state.value.documents.map { doc ->
            if (doc.id in docIds) doc.copy(folder = folder, updatedAt = System.currentTimeMillis()) else doc
        }
        persistDocs(updated)
        toast("Moved ${docIds.size} doc${if (docIds.size == 1) "" else "s"} to $folder")
    }

    fun mergeDocuments(docIds: List<String>, newTitle: String, deleteOriginals: Boolean) {
        val sources = docIds.mapNotNull { id -> _state.value.documents.firstOrNull { it.id == id } }
        if (sources.size < 2) {
            toast("Select at least 2 documents to merge")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Merging ${sources.size} documents…") }
            val mergedId = withContext(Dispatchers.IO) {
                runCatching {
                    val newId = UUID.randomUUID().toString()
                    val combinedPages = mutableListOf<ScanPage>()
                    sources.forEach { srcDoc ->
                        srcDoc.pages.forEach { sp ->
                            val pid = UUID.randomUUID().toString()
                            val newOrig = repo.newPageFile(newId, pid, "orig")
                            val newProc = repo.newPageFile(newId, pid, "proc")
                            val origFile = File(sp.originalPath)
                            val procFile = File(sp.processedPath)
                            if (origFile.exists()) origFile.copyTo(newOrig, overwrite = true)
                            else if (procFile.exists()) procFile.copyTo(newOrig, overwrite = true)
                            if (procFile.exists()) procFile.copyTo(newProc, overwrite = true)
                            else if (newOrig.exists()) newOrig.copyTo(newProc, overwrite = true)
                            if (newProc.exists()) {
                                combinedPages.add(
                                    sp.copy(
                                        id = pid,
                                        originalPath = newOrig.absolutePath,
                                        processedPath = newProc.absolutePath
                                    )
                                )
                            }
                        }
                    }
                    if (combinedPages.isEmpty()) error("Selected documents have no pages")
                    val merged = ScanDocument(
                        id = newId,
                        title = newTitle.trim().ifBlank { "Merged ${sources.first().title}" },
                        folder = sources.first().folder,
                        pages = combinedPages
                    )
                    val remaining = if (deleteOriginals) {
                        val drop = docIds.toSet()
                        sources.forEach { repo.deleteDocumentFiles(it) }
                        _state.value.documents.filterNot { it.id in drop }
                    } else {
                        _state.value.documents
                    }
                    persistDocs(listOf(merged) + remaining)
                    newId
                }.getOrNull()
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            if (mergedId != null) {
                navigate(AppRoute.DocDetail(mergedId))
                toast("Merged ${sources.size} documents!")
            } else {
                toast("Merge failed")
            }
        }
    }

    fun transferPagesToDoc(
        sourceDocId: String,
        pageIds: Set<String>,
        targetDocId: String?,
        newDocTitle: String?,
        move: Boolean
    ) {
        val srcDoc = getDocument(sourceDocId) ?: return
        val pagesToTransfer = srcDoc.pages.filter { it.id in pageIds }
        if (pagesToTransfer.isEmpty()) {
            toast("No pages selected")
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    busyMessage = if (move) "Moving ${pagesToTransfer.size} page(s)…" else "Copying ${pagesToTransfer.size} page(s)…"
                )
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val destId = targetDocId ?: UUID.randomUUID().toString()
                    val copied = pagesToTransfer.mapNotNull { sp ->
                        val pid = UUID.randomUUID().toString()
                        val newOrig = repo.newPageFile(destId, pid, "orig")
                        val newProc = repo.newPageFile(destId, pid, "proc")
                        val origF = File(sp.originalPath)
                        val procF = File(sp.processedPath)
                        if (origF.exists()) origF.copyTo(newOrig, overwrite = true)
                        else if (procF.exists()) procF.copyTo(newOrig, overwrite = true)
                        if (procF.exists()) procF.copyTo(newProc, overwrite = true)
                        else if (newOrig.exists()) newOrig.copyTo(newProc, overwrite = true)
                        if (!newProc.exists()) return@mapNotNull null
                        sp.copy(
                            id = pid,
                            originalPath = newOrig.absolutePath,
                            processedPath = newProc.absolutePath
                        )
                    }
                    if (copied.isEmpty()) error("Could not copy pages")

                    val now = System.currentTimeMillis()
                    val nextDocs = _state.value.documents.toMutableList()
                    if (targetDocId != null) {
                        val idx = nextDocs.indexOfFirst { it.id == targetDocId }
                        if (idx == -1) error("Target document not found")
                        val existing = nextDocs[idx]
                        nextDocs[idx] = existing.copy(pages = existing.pages + copied, updatedAt = now)
                    } else {
                        val fresh = ScanDocument(
                            id = destId,
                            title = newDocTitle?.trim()?.ifBlank { "${srcDoc.title} (Part)" } ?: "${srcDoc.title} (Part)",
                            folder = srcDoc.folder,
                            pages = copied
                        )
                        nextDocs.add(0, fresh)
                    }

                    var srcDeleted = false
                    if (move) {
                        val sIdx = nextDocs.indexOfFirst { it.id == sourceDocId }
                        if (sIdx != -1) {
                            val remPages = nextDocs[sIdx].pages.filterNot { it.id in pageIds }
                            if (remPages.isEmpty()) {
                                val old = nextDocs.removeAt(sIdx)
                                repo.deleteDocumentFiles(old)
                                srcDeleted = true
                            } else {
                                pagesToTransfer.forEach { sp ->
                                    runCatching { File(sp.originalPath).delete() }
                                    runCatching { File(sp.processedPath).delete() }
                                }
                                nextDocs[sIdx] = nextDocs[sIdx].copy(pages = remPages, updatedAt = now)
                            }
                        }
                    }
                    persistDocs(nextDocs)
                    destId to srcDeleted
                }.getOrNull()
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            if (result != null) {
                val (destId, srcDeleted) = result
                val verb = if (move) "Moved" else "Copied"
                val targetName = _state.value.documents.firstOrNull { it.id == destId }?.title ?: "document"
                toast("$verb ${pagesToTransfer.size} page(s) to \"$targetName\"")
                if (srcDeleted || targetDocId == null) {
                    navigate(AppRoute.DocDetail(destId))
                }
            } else {
                toast("Could not transfer pages")
            }
        }
    }

    fun duplicateDocument(docId: String) {
        val src = getDocument(docId) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val newId = UUID.randomUUID().toString()
            val copiedPages = src.pages.map { p ->
                val pid = UUID.randomUUID().toString()
                val newOrig = repo.newPageFile(newId, pid, "orig")
                val newProc = repo.newPageFile(newId, pid, "proc")
                File(p.originalPath).takeIf { it.exists() }?.copyTo(newOrig, overwrite = true)
                File(p.processedPath).takeIf { it.exists() }?.copyTo(newProc, overwrite = true)
                p.copy(id = pid, originalPath = newOrig.absolutePath, processedPath = newProc.absolutePath)
            }
            val copy = src.copy(
                id = newId,
                title = "${src.title} (Copy)",
                pages = copiedPages,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            persistDocs(listOf(copy) + _state.value.documents)
            toast("Duplicated document")
        }
    }

    fun movePage(docId: String, pageIndex: Int, delta: Int) {
        val doc = getDocument(docId) ?: return
        val target = pageIndex + delta
        if (target !in doc.pages.indices) return
        val list = doc.pages.toMutableList()
        val item = list.removeAt(pageIndex)
        list.add(target, item)
        persistDocs(_state.value.documents.map {
            if (it.id == docId) it.copy(pages = list, updatedAt = System.currentTimeMillis()) else it
        })
    }

    /**
     * Moves one or multiple selected pages together (preserving relative order)
     * so they land cleanly at [targetIndex] in the document.
     */
    fun moveSelectedPagesTo(docId: String, selectedIds: Set<String>, targetIndex: Int) {
        val doc = getDocument(docId) ?: return
        if (selectedIds.isEmpty()) return
        val moving = doc.pages.filter { it.id in selectedIds }
        if (moving.isEmpty() || moving.size == doc.pages.size) return

        // If moving forward, insert after target; if backward, insert before target.
        val firstSelectedIdx = doc.pages.indexOfFirst { it.id in selectedIds }
        val clampedTarget = targetIndex.coerceIn(0, doc.pages.size - 1)
        val takeCount = if (clampedTarget > firstSelectedIdx) clampedTarget + 1 else clampedTarget
        val insertAt = doc.pages.take(takeCount).count { it.id !in selectedIds }
        val remaining = doc.pages.filterNot { it.id in selectedIds }.toMutableList()
        val finalIdx = insertAt.coerceIn(0, remaining.size)
        remaining.addAll(finalIdx, moving)

        if (remaining == doc.pages) return
        persistDocs(_state.value.documents.map {
            if (it.id == docId) it.copy(pages = remaining, updatedAt = System.currentTimeMillis()) else it
        })
    }

    /**
     * Shifts the selected pages together by 1 step left/right, or to Start/End.
     */
    fun shiftSelectedPages(docId: String, selectedIds: Set<String>, direction: String) {
        val doc = getDocument(docId) ?: return
        if (selectedIds.isEmpty()) return
        val pages = doc.pages
        val moving = pages.filter { it.id in selectedIds }
        if (moving.isEmpty() || moving.size == pages.size) return

        val reordered = when (direction) {
            "start" -> moving + pages.filterNot { it.id in selectedIds }
            "end" -> pages.filterNot { it.id in selectedIds } + moving
            "left" -> {
                val list = pages.toMutableList()
                for (i in 1 until list.size) {
                    if (list[i].id in selectedIds && list[i - 1].id !in selectedIds) {
                        val tmp = list[i - 1]
                        list[i - 1] = list[i]
                        list[i] = tmp
                    }
                }
                list
            }
            "right" -> {
                val list = pages.toMutableList()
                for (i in list.size - 2 downTo 0) {
                    if (list[i].id in selectedIds && list[i + 1].id !in selectedIds) {
                        val tmp = list[i + 1]
                        list[i + 1] = list[i]
                        list[i] = tmp
                    }
                }
                list
            }
            else -> pages
        }
        if (reordered == pages) return
        persistDocs(_state.value.documents.map {
            if (it.id == docId) it.copy(pages = reordered, updatedAt = System.currentTimeMillis()) else it
        })
    }

    /**
     * Splits any external PDF into Odd (1,3,5…) and Even (2,4,6… or reversed) PDFs
     * for one-tap manual duplex book printing.
     * action: "save_both", "print_odd", "print_even"
     */
    fun splitPdfOddEven(uri: Uri, baseName: String, reverseEven: Boolean, action: String) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Preparing Odd / Even book split…") }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val count = PdfEngine.getPdfPageCount(appContext(), uri)
                    if (count <= 0) error("Could not read PDF pages")
                    val oddIdx = (0 until count).filter { it % 2 == 0 } // 1-based odd: 1,3,5…
                    val evenRaw = (0 until count).filter { it % 2 == 1 } // 1-based even: 2,4,6…
                    val evenIdx = if (reverseEven) evenRaw.reversed() else evenRaw
                    val cleanName = baseName.ifBlank { "Book" }
                    val oddFile = File(repo.exportsDir, safeFileName("${cleanName}_ODD", "pdf"))
                    val evenFile = File(repo.exportsDir, safeFileName("${cleanName}_EVEN", "pdf"))

                    when (action) {
                        "print_odd" -> {
                            PdfEngine.splitPdf(appContext(), uri, oddIdx, oddFile, preserveOrder = true)
                            oddFile to null
                        }
                        "print_even" -> {
                            if (evenIdx.isEmpty()) error("PDF only has 1 page (no even pages)")
                            PdfEngine.splitPdf(appContext(), uri, evenIdx, evenFile, preserveOrder = true)
                            null to evenFile
                        }
                        else -> {
                            PdfEngine.splitPdf(appContext(), uri, oddIdx, oddFile, preserveOrder = true)
                            PdfEngine.saveToDownloads(appContext(), oddFile, oddFile.name, "application/pdf")
                            if (evenIdx.isNotEmpty()) {
                                PdfEngine.splitPdf(appContext(), uri, evenIdx, evenFile, preserveOrder = true)
                                PdfEngine.saveToDownloads(appContext(), evenFile, evenFile.name, "application/pdf")
                            }
                            oddFile to (evenFile.takeIf { evenIdx.isNotEmpty() })
                        }
                    }
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            result.onSuccess { (odd, even) ->
                when (action) {
                    "print_odd" -> odd?.let { safePrint(it, it.nameWithoutExtension) }
                    "print_even" -> even?.let { safePrint(it, it.nameWithoutExtension) }
                    else -> {
                        val msg = if (even != null) "Saved ODD & EVEN PDFs to Downloads/Dayscanner"
                        else "Saved ODD PDF to Downloads/Dayscanner"
                        toast(msg)
                    }
                }
            }.onFailure { toast("Book split failed: ${it.localizedMessage ?: "error"}") }
        }
    }

    /**
     * Splits an open Dayscanner document into Odd / Even PDFs for manual duplex book printing.
     * action: "save_both", "print_odd", "print_even"
     */
    fun splitDocOddEven(docId: String, reverseEven: Boolean, action: String) {
        val doc = getDocument(docId) ?: return
        if (doc.pages.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Splitting Odd / Even pages…") }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val oddPages = doc.pages.filterIndexed { i, _ -> i % 2 == 0 }
                    val evenRaw = doc.pages.filterIndexed { i, _ -> i % 2 == 1 }
                    val evenPages = if (reverseEven) evenRaw.reversed() else evenRaw
                    val opts = ExportOptions(
                        pageSize = _state.value.settings.defaultPageSize,
                        quality = _state.value.settings.defaultQuality
                    )
                    val oddFile = File(repo.exportsDir, safeFileName("${doc.title}_ODD", "pdf"))
                    val evenFile = File(repo.exportsDir, safeFileName("${doc.title}_EVEN", "pdf"))

                    when (action) {
                        "print_odd" -> {
                            PdfEngine.exportDocumentToPdf(doc.copy(pages = oddPages), opts, oddFile)
                            oddFile to null
                        }
                        "print_even" -> {
                            if (evenPages.isEmpty()) error("Only 1 page (no even pages)")
                            PdfEngine.exportDocumentToPdf(doc.copy(pages = evenPages), opts, evenFile)
                            null to evenFile
                        }
                        else -> {
                            PdfEngine.exportDocumentToPdf(doc.copy(pages = oddPages), opts, oddFile)
                            PdfEngine.saveToDownloads(appContext(), oddFile, oddFile.name, "application/pdf")
                            if (evenPages.isNotEmpty()) {
                                PdfEngine.exportDocumentToPdf(doc.copy(pages = evenPages), opts, evenFile)
                                PdfEngine.saveToDownloads(appContext(), evenFile, evenFile.name, "application/pdf")
                            }
                            oddFile to (evenFile.takeIf { evenPages.isNotEmpty() })
                        }
                    }
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            result.onSuccess { (odd, even) ->
                when (action) {
                    "print_odd" -> odd?.let { safePrint(it, it.nameWithoutExtension) }
                    "print_even" -> even?.let { safePrint(it, it.nameWithoutExtension) }
                    else -> {
                        val msg = if (even != null) "Saved ODD & EVEN PDFs to Downloads/Dayscanner"
                        else "Saved ODD PDF to Downloads/Dayscanner"
                        toast(msg)
                    }
                }
            }.onFailure { toast("Book split failed: ${it.localizedMessage ?: "error"}") }
        }
    }

    fun deletePage(docId: String, pageId: String) {
        val doc = getDocument(docId) ?: return
        val removed = doc.pages.firstOrNull { it.id == pageId }
        val remaining = doc.pages.filterNot { it.id == pageId }
        if (remaining.isEmpty()) {
            deleteDocument(docId)
            return
        }
        persistDocs(_state.value.documents.map {
            if (it.id == docId) it.copy(pages = remaining, updatedAt = System.currentTimeMillis()) else it
        })
        if (removed != null) {
            viewModelScope.launch(Dispatchers.IO) {
                File(removed.originalPath).delete()
                File(removed.processedPath).delete()
            }
        }
        toast("Page removed")
    }

    fun rotatePageQuick(docId: String, pageId: String) {
        val doc = getDocument(docId) ?: return
        val page = doc.pages.firstOrNull { it.id == pageId } ?: return
        val newRot = (page.rotation + 90) % 360
        updatePageProcessing(docId, pageId, page.filter, newRot, page.brightness, page.contrast, page.sharpness)
    }

    fun applyFilterToAllPages(docId: String, filter: DocFilter) {
        val doc = getDocument(docId) ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Applying ${filter.label} to all pages…") }
            withContext(Dispatchers.IO) {
                val updatedPages = doc.pages.map { page ->
                    val orig = ImageProcessor.decodeSampled(page.originalPath, 3000)
                    if (orig != null) {
                        val out = ImageProcessor.applyTransformAndFilter(
                            orig, filter, page.rotation, page.brightness, page.contrast
                        )
                        val dest = repo.newPageFile(docId, page.id, "proc_${System.currentTimeMillis()}")
                        ImageProcessor.saveJpeg(out, dest, 94)
                        if (out != orig) out.recycle()
                        orig.recycle()
                        if (page.processedPath != page.originalPath) File(page.processedPath).delete()
                        page.copy(processedPath = dest.absolutePath, filter = filter)
                    } else {
                        page
                    }
                }
                persistDocs(_state.value.documents.map {
                    if (it.id == docId) it.copy(pages = updatedPages, updatedAt = System.currentTimeMillis()) else it
                })
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            toast("Applied ${filter.label} to all pages")
        }
    }

    fun updatePageProcessing(
        docId: String,
        pageId: String,
        filter: DocFilter,
        rotation: Int,
        brightness: Float,
        contrast: Float,
        sharpness: Float = 0f,
        onDone: (() -> Unit)? = null
    ) {
        val doc = getDocument(docId) ?: return
        val page = doc.pages.firstOrNull { it.id == pageId } ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Enhancing page…") }
            withContext(Dispatchers.IO) {
                val orig = ImageProcessor.decodeSampled(page.originalPath, 3000) ?: return@withContext
                val out = ImageProcessor.applyTransformAndFilter(orig, filter, rotation, brightness, contrast, sharpness)
                val dest = repo.newPageFile(docId, pageId, "proc_${System.currentTimeMillis()}")
                ImageProcessor.saveJpeg(out, dest, 94)
                if (out != orig) out.recycle()
                orig.recycle()
                if (page.processedPath != page.originalPath) File(page.processedPath).delete()
                val updatedPages = doc.pages.map {
                    if (it.id == pageId) {
                        it.copy(
                            processedPath = dest.absolutePath,
                            filter = filter,
                            rotation = rotation,
                            brightness = brightness,
                            contrast = contrast,
                            sharpness = sharpness
                        )
                    } else it
                }
                persistDocs(_state.value.documents.map {
                    if (it.id == docId) it.copy(pages = updatedPages, updatedAt = System.currentTimeMillis()) else it
                })
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            onDone?.invoke()
        }
    }

    fun applyPerspectiveCrop(
        docId: String,
        pageId: String,
        corners: List<PointF>,
        rotationDeg: Int? = null,
        onDone: (() -> Unit)? = null
    ) {
        val doc = getDocument(docId) ?: return
        val page = doc.pages.firstOrNull { it.id == pageId } ?: return
        val rotToUse = rotationDeg ?: page.rotation
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Straightening page…") }
            withContext(Dispatchers.IO) {
                val orig = ImageProcessor.decodeSampled(page.originalPath, 3000) ?: return@withContext
                val rotated = if (rotToUse % 360 != 0) {
                    val m = android.graphics.Matrix().apply { postRotate(rotToUse.toFloat()) }
                    val r = Bitmap.createBitmap(orig, 0, 0, orig.width, orig.height, m, true)
                    if (r != orig) orig.recycle()
                    r
                } else orig
                val cropped = ImageProcessor.perspectiveCrop(rotated, corners)
                val newOrig = repo.newPageFile(docId, pageId, "orig_${System.currentTimeMillis()}")
                ImageProcessor.saveJpeg(cropped, newOrig, 94)
                val filtered = ImageProcessor.applyTransformAndFilter(
                    cropped, page.filter, 0, page.brightness, page.contrast, page.sharpness
                )
                val newProc = repo.newPageFile(docId, pageId, "proc_${System.currentTimeMillis()}")
                ImageProcessor.saveJpeg(filtered, newProc, 92)
                if (filtered != cropped) filtered.recycle()
                if (cropped != rotated) cropped.recycle()
                rotated.recycle()

                File(page.originalPath).delete()
                if (page.processedPath != page.originalPath) File(page.processedPath).delete()

                val updatedPages = doc.pages.map {
                    if (it.id == pageId) {
                        it.copy(
                            originalPath = newOrig.absolutePath,
                            processedPath = newProc.absolutePath,
                            rotation = 0
                        )
                    } else it
                }
                persistDocs(_state.value.documents.map {
                    if (it.id == docId) it.copy(pages = updatedPages, updatedAt = System.currentTimeMillis()) else it
                })
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            toast("Page cropped & straightened")
            onDone?.invoke()
        }
    }

    fun runOcr(docId: String, pageId: String, language: OcrLanguage) {
        val doc = getDocument(docId) ?: return
        val page = doc.pages.firstOrNull { it.id == pageId } ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Reading text offline…") }
            val result = withContext(Dispatchers.IO) {
                val bmp = ImageProcessor.decodeSampled(page.processedPath, 2200)
                    ?: return@withContext Result.failure(IllegalStateException("Image missing"))
                val res = OcrEngine.recognizeText(bmp, language)
                bmp.recycle()
                res
            }
            result.onSuccess { text ->
                val updatedPages = doc.pages.map {
                    if (it.id == pageId) it.copy(ocrText = text) else it
                }
                persistDocs(_state.value.documents.map {
                    if (it.id == docId) it.copy(pages = updatedPages, updatedAt = System.currentTimeMillis()) else it
                })
                _state.update { it.copy(ocrResult = text, isBusy = false, busyMessage = "") }
                if (text.isBlank()) toast("No text detected on this page")
            }.onFailure { err ->
                _state.update { it.copy(isBusy = false, busyMessage = "") }
                toast("OCR failed: ${err.localizedMessage ?: "unknown error"}")
            }
        }
    }

    fun saveSignature(
        name: String,
        bitmap: Bitmap,
        attachDocId: String?,
        attachPageId: String?,
        onSaved: ((SignatureAsset) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val sigId = UUID.randomUUID().toString()
            val file = withContext(Dispatchers.IO) {
                val f = repo.newSignatureFile(sigId)
                ImageProcessor.savePng(bitmap, f)
                f
            }
            val asset = SignatureAsset(
                id = sigId,
                name = name.ifBlank { "Signature ${_state.value.signatures.size + 1}" },
                path = file.absolutePath
            )
            val newSigs = listOf(asset) + _state.value.signatures
            _state.update { it.copy(signatures = newSigs) }
            withContext(Dispatchers.IO) { repo.saveSignatures(newSigs) }
            toast("Signature saved")
            if (onSaved != null) {
                onSaved(asset)
            } else if (attachDocId != null && attachPageId != null) {
                stampSignatureOnPage(attachDocId, attachPageId, asset.path, 0.72f, 0.84f, 0.34f, 0f)
                navigate(AppRoute.DocDetail(attachDocId))
            }
        }
    }

    fun deleteSignature(sigId: String) {
        val target = _state.value.signatures.firstOrNull { it.id == sigId } ?: return
        val updated = _state.value.signatures.filterNot { it.id == sigId }
        _state.update { it.copy(signatures = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            File(target.path).delete()
            repo.saveSignatures(updated)
        }
    }

    fun stampSignatureOnPage(
        docId: String,
        pageId: String,
        sigPath: String,
        centerX: Float,
        centerY: Float,
        widthFrac: Float,
        rotationDeg: Float = 0f
    ) {
        val doc = getDocument(docId) ?: return
        val page = doc.pages.firstOrNull { it.id == pageId } ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Placing signature…") }
            withContext(Dispatchers.IO) {
                val base = ImageProcessor.decodeSampled(page.processedPath, 3200) ?: return@withContext
                val sig = ImageProcessor.decodeSampled(sigPath, 1200) ?: run {
                    base.recycle(); return@withContext
                }
                val stamped = ImageProcessor.stampSignature(base, sig, centerX, centerY, widthFrac, rotationDeg)
                val newOrig = repo.newPageFile(docId, pageId, "orig_s_${System.currentTimeMillis()}")
                val newProc = repo.newPageFile(docId, pageId, "proc_s_${System.currentTimeMillis()}")
                ImageProcessor.saveJpeg(stamped, newOrig, 95)
                ImageProcessor.saveJpeg(stamped, newProc, 94)
                base.recycle(); sig.recycle(); stamped.recycle()
                File(page.originalPath).delete()
                if (page.processedPath != page.originalPath) File(page.processedPath).delete()

                val updatedPages = doc.pages.map {
                    if (it.id == pageId) {
                        it.copy(
                            originalPath = newOrig.absolutePath,
                            processedPath = newProc.absolutePath,
                            rotation = 0,
                            filter = DocFilter.ORIGINAL
                        )
                    } else it
                }
                persistDocs(_state.value.documents.map {
                    if (it.id == docId) it.copy(pages = updatedPages, updatedAt = System.currentTimeMillis()) else it
                })
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            toast("Signature applied")
        }
    }

    fun copyUrisToTilePaths(uris: List<Uri>, onReady: (List<String>) -> Unit) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Loading ${uris.size} image(s)…") }
            val paths = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    val dest = File(repo.cameraCacheDir, "tile_${System.currentTimeMillis()}_${UUID.randomUUID()}.jpg")
                    if (ImageProcessor.copyUriToFile(appContext(), uri, dest, 2600)) dest.absolutePath else null
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            onReady(paths)
        }
    }

    fun composeSmartCollageDocument(
        tiles: List<CollageTile>,
        template: CollageTemplate,
        paper: PageSizePreset,
        watermark: String,
        drawFrame: Boolean,
        title: String
    ) {
        if (tiles.isEmpty()) {
            toast("Add at least 1 image")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Rendering ${paper.label} collage…") }
            val docId = withContext(Dispatchers.IO) {
                val id = UUID.randomUUID().toString()
                val pageBitmaps = ImageProcessor.composeSmartCollagePages(
                    tiles = tiles,
                    template = template,
                    paperPreset = paper,
                    watermarkText = watermark,
                    drawFrame = drawFrame
                )
                if (pageBitmaps.isEmpty()) return@withContext null
                val pages = pageBitmaps.map { bmp ->
                    val pid = UUID.randomUUID().toString()
                    val orig = repo.newPageFile(id, pid, "orig")
                    val proc = repo.newPageFile(id, pid, "proc")
                    ImageProcessor.saveJpeg(bmp, orig, 95)
                    orig.copyTo(proc, overwrite = true)
                    bmp.recycle()
                    ScanPage(id = pid, originalPath = orig.absolutePath, processedPath = proc.absolutePath)
                }
                val doc = ScanDocument(
                    id = id,
                    title = title.ifBlank { repo.defaultTitle(if (template.isIdPreset) "ID Sheet" else "Collage") },
                    folder = if (template.isIdPreset) "ID Cards" else "General",
                    pages = pages
                )
                persistDocs(listOf(doc) + _state.value.documents)
                id
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            if (docId != null) {
                navigate(AppRoute.DocDetail(docId))
                toast("Collage saved (${tiles.size} image(s))")
            } else {
                toast("Could not build collage")
            }
        }
    }

    fun deletePages(docId: String, pageIds: Set<String>) {
        val doc = getDocument(docId) ?: return
        if (pageIds.isEmpty()) return
        val removed = doc.pages.filter { it.id in pageIds }
        val remaining = doc.pages.filterNot { it.id in pageIds }
        if (remaining.isEmpty()) {
            deleteDocument(docId)
            return
        }
        persistDocs(_state.value.documents.map {
            if (it.id == docId) it.copy(pages = remaining, updatedAt = System.currentTimeMillis()) else it
        })
        viewModelScope.launch(Dispatchers.IO) {
            removed.forEach {
                File(it.originalPath).delete()
                File(it.processedPath).delete()
            }
        }
        toast("Removed ${removed.size} page(s)")
    }

    fun batchTransformPages(
        docId: String,
        pageIds: Set<String>,
        filter: DocFilter? = null,
        rotateDelta: Int = 0,
        autoTrim: Boolean = false,
        cleanBlur: Boolean = false,
        autoCrop: Boolean = false
    ) {
        val doc = getDocument(docId) ?: return
        val targets = if (pageIds.isEmpty()) doc.pages.map { it.id }.toSet() else pageIds
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Batch editing ${targets.size} page(s)…") }
            withContext(Dispatchers.IO) {
                val updatedPages = doc.pages.map { page ->
                    if (page.id !in targets) return@map page
                    val orig = ImageProcessor.decodeSampled(page.originalPath, 3000) ?: return@map page
                    var workingOrig = orig
                    var origModified = false
                    if (autoTrim) {
                        val trimmed = ImageProcessor.trimSolidBorders(workingOrig)
                        if (trimmed != workingOrig) {
                            workingOrig.recycle()
                            workingOrig = trimmed
                            origModified = true
                        }
                    }
                    if (autoCrop) {
                        val corners = ImageProcessor.detectDocumentCorners(workingOrig)
                        val isFull = corners[0].x <= 0.02f && corners[0].y <= 0.02f &&
                            corners[2].x >= 0.98f && corners[2].y >= 0.98f
                        if (!isFull) {
                            val cropped = ImageProcessor.perspectiveCrop(workingOrig, corners)
                            if (cropped != workingOrig) {
                                workingOrig.recycle()
                                workingOrig = cropped
                                origModified = true
                            }
                        }
                    }
                    val newFilter = filter ?: page.filter
                    val newRot = (page.rotation + rotateDelta) % 360
                    val newSharp = if (cleanBlur) maxOf(page.sharpness, 0.72f) else page.sharpness
                    val processed = ImageProcessor.applyTransformAndFilter(
                        workingOrig, newFilter, newRot, page.brightness, page.contrast, newSharp
                    )
                    val newOrigFile = if (origModified) {
                        repo.newPageFile(docId, page.id, "orig_b_${System.currentTimeMillis()}").also {
                            ImageProcessor.saveJpeg(workingOrig, it, 95)
                        }
                    } else null
                    val newProcFile = repo.newPageFile(docId, page.id, "proc_${System.currentTimeMillis()}")
                    ImageProcessor.saveJpeg(processed, newProcFile, 94)
                    if (processed != workingOrig) processed.recycle()
                    workingOrig.recycle()
                    if (page.processedPath != page.originalPath) File(page.processedPath).delete()
                    if (newOrigFile != null) File(page.originalPath).delete()
                    page.copy(
                        originalPath = newOrigFile?.absolutePath ?: page.originalPath,
                        processedPath = newProcFile.absolutePath,
                        filter = newFilter,
                        rotation = newRot,
                        sharpness = newSharp
                    )
                }
                persistDocs(_state.value.documents.map {
                    if (it.id == docId) it.copy(pages = updatedPages, updatedAt = System.currentTimeMillis()) else it
                })
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            toast("Updated ${targets.size} page(s)")
        }
    }

    fun savePagesToGallery(docId: String, pageIds: Set<String> = emptySet()) {
        val doc = getDocument(docId) ?: return
        val pages = if (pageIds.isEmpty()) doc.pages else doc.pages.filter { it.id in pageIds }
        if (pages.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Saving ${pages.size} image(s) to Gallery…") }
            val savedCount = withContext(Dispatchers.IO) {
                var ok = 0
                pages.forEachIndexed { idx, p ->
                    val f = File(p.processedPath)
                    if (f.exists()) {
                        val name = safeFileName("${doc.title}_${idx + 1}", "jpg")
                        if (PdfEngine.saveToGallery(appContext(), f, name) != null) ok++
                    }
                }
                ok
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            toast("Saved $savedCount image(s) to Pictures/Dayscanner")
        }
    }

    fun sharePagesAsImages(docId: String, pageIds: Set<String> = emptySet()) {
        val doc = getDocument(docId) ?: return
        val pages = if (pageIds.isEmpty()) doc.pages else doc.pages.filter { it.id in pageIds }
        val uris = pages.mapNotNull { page ->
            val f = File(page.processedPath)
            if (f.exists()) FileProvider.getUriForFile(appContext(), "${appContext().packageName}.fileprovider", f)
            else null
        }
        if (uris.isEmpty()) return
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/jpeg"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        appContext().startActivity(
            Intent.createChooser(intent, "Share ${uris.size} Image(s)").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    fun sharePagesAsLongImage(docId: String, pageIds: Set<String> = emptySet()) {
        val doc = getDocument(docId) ?: return
        val pages = if (pageIds.isEmpty()) doc.pages else doc.pages.filter { it.id in pageIds }
        if (pages.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Stitching long image…") }
            val outFile = withContext(Dispatchers.IO) {
                val bmp = ImageProcessor.stitchLongImage(pages.map { it.processedPath }) ?: return@withContext null
                val file = File(repo.exportsDir, safeFileName("${doc.title}_Long", "jpg"))
                ImageProcessor.saveJpeg(bmp, file, 88)
                bmp.recycle()
                file
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            if (outFile != null) shareFile(outFile, "image/jpeg")
            else toast("Could not create long image")
        }
    }

    fun exportSeparatePdfs(docId: String, pageIds: Set<String> = emptySet()) {
        val doc = getDocument(docId) ?: return
        val pages = if (pageIds.isEmpty()) doc.pages else doc.pages.filter { it.id in pageIds }
        if (pages.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Exporting ${pages.size} separate PDF(s)…") }
            val saved = withContext(Dispatchers.IO) {
                var count = 0
                val opts = ExportOptions(
                    pageSize = _state.value.settings.defaultPageSize,
                    quality = _state.value.settings.defaultQuality
                )
                pages.forEachIndexed { idx, p ->
                    val singleDoc = doc.copy(title = "${doc.title}_p${idx + 1}", pages = listOf(p))
                    val out = File(repo.exportsDir, safeFileName(singleDoc.title, "pdf"))
                    runCatching {
                        PdfEngine.exportDocumentToPdf(singleDoc, opts, out)
                        if (PdfEngine.saveToDownloads(appContext(), out, out.name, "application/pdf") != null) count++
                    }
                }
                count
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            toast("Saved $saved separate PDF(s) to Downloads/Dayscanner")
        }
    }

    fun copyPassportUris(uris: List<Uri>, onReady: (List<String>) -> Unit) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Loading ${uris.size} photo(s) at full resolution…") }
            val paths = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    // Save lossless PNG at full resolution (up to 3600px) so no lossy JPEG intermediate pass occurs!
                    val tmp = File(repo.cameraCacheDir, "pp_tmp_${System.currentTimeMillis()}_${UUID.randomUUID()}.bin")
                    val dest = File(repo.cameraCacheDir, "pp_${System.currentTimeMillis()}_${UUID.randomUUID()}.png")
                    val copied = runCatching {
                        appContext().contentResolver.openInputStream(uri)?.use { input ->
                            java.io.FileOutputStream(tmp).use { out -> input.copyTo(out) }
                        } != null
                    }.getOrDefault(false)
                    if (!copied) { tmp.delete(); return@mapNotNull null }
                    val bmp = ImageProcessor.decodeSampled(tmp.absolutePath, 3600)
                    tmp.delete()
                    if (bmp != null) {
                        ImageProcessor.savePng(bmp, dest)
                        bmp.recycle()
                        dest.absolutePath
                    } else null
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            onReady(paths)
        }
    }

    fun removePortraitBg(item: PassportPhotoItem, onReady: (String) -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Running offline ORMBG 1024 cutout (${item.cutoutMode})…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    // Decode high-res portrait capped at 2048px (>4× 300 DPI passport print size)
                    // to keep peak native + JVM RAM safely bounded alongside ORMBG 1024×1024.
                    val src = ImageProcessor.decodeSampled(item.originalPath, 2048)
                        ?: error("Photo missing")
                    val mode = BgRemover.CutoutMode.fromId(item.cutoutMode)
                    val cutRes = BgRemover.removeBackgroundWithStats(src, mode)
                    src.recycle()
                    val dest = File(repo.cameraCacheDir, "cut_${item.id}_${System.currentTimeMillis()}.png")
                    ImageProcessor.savePng(cutRes.bitmap, dest)
                    cutRes.bitmap.recycle()
                    dest.absolutePath to cutRes.stats
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            res.onSuccess { (path, st) ->
                onReady(path)
                val extra = st.fallbackNote?.let { " · $it" } ?: ""
                toast("${st.engineName} · ${st.inferenceMs} ms (${st.inputW}×${st.inputH})$extra")
            }.onFailure { err ->
                toast("BG removal failed: ${err.localizedMessage ?: "error"}")
            }
        }
    }

    fun saveCutoutBitmap(itemId: String, bitmap: Bitmap, onReady: (String) -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Saving cutout touch-up…") }
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val dest = File(repo.cameraCacheDir, "cut_manual_${itemId}_${System.currentTimeMillis()}.png")
                    ImageProcessor.savePng(bitmap, dest)
                    dest.absolutePath
                }.getOrNull()
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            if (path != null) {
                onReady(path)
                toast("Updated cutout!")
            } else toast("Failed to save touch-up")
        }
    }

    fun upscalePassportPhoto(
        item: PassportPhotoItem,
        scale: Int,
        sharpen: Boolean,
        onReady: (newOrigPath: String, newCutoutPath: String?) -> Unit
    ) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Upscaling portrait ${scale}× offline (0%)…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val src = ImageProcessor.decodeSampled(item.originalPath, 2048) ?: error("Photo missing")
                    val upOrig = com.dayscanner.app.engine.ImageUpscaler.upscale(src, scale = scale, restoreAndSharpen = sharpen) { p ->
                        _state.update { it.copy(busyMessage = "Upscaling portrait ${scale}× offline (${(p * 100).toInt()}%)…") }
                    }
                    src.recycle()
                    val origDest = File(repo.cameraCacheDir, "pp_up_${item.id}_${System.currentTimeMillis()}.png")
                    ImageProcessor.savePng(upOrig, origDest)
                    val outW = upOrig.width; val outH = upOrig.height
                    upOrig.recycle()

                    val newCut = if (item.useCutout && item.cutoutPath != null) {
                        val cSrc = ImageProcessor.decodeSampled(item.cutoutPath, 2048)
                        if (cSrc != null) {
                            val upCut = com.dayscanner.app.engine.ImageUpscaler.upscale(cSrc, scale = scale, restoreAndSharpen = sharpen)
                            cSrc.recycle()
                            val cutDest = File(repo.cameraCacheDir, "cut_up_${item.id}_${System.currentTimeMillis()}.png")
                            ImageProcessor.savePng(upCut, cutDest)
                            upCut.recycle()
                            cutDest.absolutePath
                        } else null
                    } else item.cutoutPath
                    Triple(origDest.absolutePath, newCut, "${outW}×${outH}")
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            res.onSuccess { (origP, cutP, dim) ->
                onReady(origP, cutP)
                toast("Upscaled offline to $dim px!")
            }.onFailure { err ->
                toast("Upscale failed: ${err.localizedMessage ?: "error"}")
            }
        }
    }

    fun saveAnnotatedPageBitmap(docId: String, pageId: String, bitmap: Bitmap) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Saving edited PDF page…") }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val doc = getDocument(docId) ?: error("Document not found")
                    val page = doc.pages.firstOrNull { it.id == pageId } ?: error("Page not found")
                    val newProc = repo.newPageFile(docId, pageId, "proc_${System.currentTimeMillis()}")
                    val newOrig = repo.newPageFile(docId, pageId, "orig_${System.currentTimeMillis()}")
                    ImageProcessor.saveJpeg(bitmap, newProc, 96)
                    ImageProcessor.saveJpeg(bitmap, newOrig, 96)
                    bitmap.recycle()
                    val updatedPages = doc.pages.map { p ->
                        if (p.id == pageId) p.copy(originalPath = newOrig.absolutePath, processedPath = newProc.absolutePath) else p
                    }
                    val updatedDocs = _state.value.documents.map { d ->
                        if (d.id == docId) d.copy(pages = updatedPages, updatedAt = System.currentTimeMillis()) else d
                    }
                    persistDocs(updatedDocs)
                    true
                }.getOrDefault(false)
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            if (ok) {
                toast("Saved page edits!")
                navigate(AppRoute.DocDetail(docId))
            } else {
                toast("Failed to save edits")
            }
        }
    }

    fun savePortraitToGallery(item: PassportPhotoItem, forceTransparentPng: Boolean = false) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    busyMessage = if (forceTransparentPng) "Saving transparent PNG (no BG)…" else "Saving HD portrait…"
                )
            }
            val ok = withContext(Dispatchers.IO) {
                val tw = 1200
                val th = ((item.heightMm / item.widthMm) * tw).toInt().coerceIn(600, 1800)
                val effective = if (forceTransparentPng) {
                    if (item.cutoutPath == null) return@withContext false
                    item.copy(useCutout = true, bgColor = android.graphics.Color.TRANSPARENT)
                } else item
                val isClear = effective.bgColor == android.graphics.Color.TRANSPARENT && effective.useCutout && effective.cutoutPath != null
                // When saving backgroundless PNG directly, preserve the FULL cutout resolution without white fill!
                val bmp = if (forceTransparentPng && effective.cutoutPath != null) {
                    val raw = ImageProcessor.decodeSampled(effective.cutoutPath, 3600) ?: return@withContext false
                    val out = BgRemover.composeEnhanced(
                        src = raw,
                        bgColor = android.graphics.Color.TRANSPARENT,
                        autoEnhance = effective.autoEnhance,
                        brightness = effective.brightness,
                        contrast = effective.contrast,
                        saturation = effective.saturation,
                        warmth = effective.warmth,
                        sharpness = effective.sharpness
                    )
                    if (out !== raw) raw.recycle()
                    out
                } else {
                    PassportSheetRenderer.renderCroppedPortrait(effective, tw, th) ?: return@withContext false
                }
                val ext = if (isClear) "png" else "jpg"
                val mime = if (isClear) "image/png" else "image/jpeg"
                val prefix = if (isClear) "Cutout_NoBG" else "Passport"
                val tmp = File(repo.exportsDir, "${prefix}_${System.currentTimeMillis()}.$ext")
                if (isClear) ImageProcessor.savePng(bmp, tmp) else ImageProcessor.saveJpeg(bmp, tmp, 96)
                bmp.recycle()
                PdfEngine.saveToGallery(appContext(), tmp, tmp.name, mime) != null
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            toast(
                when {
                    ok && forceTransparentPng -> "Saved backgroundless PNG to Pictures/Dayscanner"
                    ok -> "Saved HD portrait to Pictures/Dayscanner"
                    forceTransparentPng -> "Remove background first to save a transparent PNG"
                    else -> "Could not save portrait"
                }
            )
        }
    }

    fun exportPassportSheet(items: List<PassportPhotoItem>, opts: PassportSheetOptions, mode: String) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Rendering 300 DPI ${opts.paper.label} sheet…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val sheets = PassportSheetRenderer.renderSheetPages(items, opts, dpiScale = 1.0f)
                    if (sheets.isEmpty()) error("No sheets rendered")
                    val docId = UUID.randomUUID().toString()
                    val tempPages = mutableListOf<ScanPage>()
                    val imgFiles = mutableListOf<File>()
                    sheets.forEachIndexed { idx, bmp ->
                        val f = File(repo.exportsDir, "PassportSheet_${System.currentTimeMillis()}_${idx + 1}.jpg")
                        ImageProcessor.saveJpeg(bmp, f, 95)
                        bmp.recycle()
                        if (mode == "jpg") {
                            PdfEngine.saveToGallery(appContext(), f, f.name, "image/jpeg")
                        }
                        imgFiles += f
                        tempPages += ScanPage(originalPath = f.absolutePath, processedPath = f.absolutePath)
                    }
                    if (mode == "jpg" || mode == "share_jpg") {
                        return@runCatching Triple(null as File?, imgFiles, sheets.size)
                    }

                    // Exact physical paper size in points (1 mm = 72/25.4 pt) with ZERO extra margin!
                    val pdfOut = File(repo.exportsDir, "PassportSheet_${opts.paper.id}_${System.currentTimeMillis()}.pdf")
                    val pdf = com.tom_roush.pdfbox.pdmodel.PDDocument()
                    val ptW = opts.paper.widthMm * (72f / 25.4f)
                    val ptH = opts.paper.heightMm * (72f / 25.4f)
                    try {
                        tempPages.forEach { sp ->
                            val rect = com.tom_roush.pdfbox.pdmodel.common.PDRectangle(ptW, ptH)
                            val pg = com.tom_roush.pdfbox.pdmodel.PDPage(rect)
                            pdf.addPage(pg)
                            val pdImg = java.io.FileInputStream(File(sp.processedPath)).use { fis ->
                                com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory.createFromStream(pdf, fis)
                            }
                            com.tom_roush.pdfbox.pdmodel.PDPageContentStream(pdf, pg).use { cs ->
                                cs.drawImage(pdImg, 0f, 0f, ptW, ptH)
                            }
                        }
                        pdf.save(pdfOut)
                    } finally {
                        pdf.close()
                    }
                    if (mode == "pdf") {
                        PdfEngine.saveToDownloads(appContext(), pdfOut, pdfOut.name, "application/pdf")
                    }
                    Triple(pdfOut, imgFiles, sheets.size)
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            res.onSuccess { (pdfFile, imgFiles, count) ->
                when (mode) {
                    "jpg" -> toast("Saved $count HD sheet(s) to Pictures/Dayscanner")
                    "share_jpg" -> {
                        if (imgFiles.size == 1) {
                            shareFile(imgFiles.first(), "image/jpeg")
                        } else if (imgFiles.isNotEmpty()) {
                            val uris = ArrayList(
                                imgFiles.map { f ->
                                    FileProvider.getUriForFile(
                                        appContext(),
                                        "${appContext().packageName}.fileprovider",
                                        f
                                    )
                                }
                            )
                            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                type = "image/jpeg"
                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            appContext().startActivity(
                                Intent.createChooser(intent, "Share Passport Sheet(s)").apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        }
                    }
                    "share_pdf" -> pdfFile?.let { shareFile(it, "application/pdf") }
                    "print" -> pdfFile?.let {
                        val ms = when (opts.paper) {
                            PassportPaper.PHOTO_4X6 -> PrintAttributes.MediaSize.NA_INDEX_4X6
                            PassportPaper.LETTER -> PrintAttributes.MediaSize.NA_LETTER
                            PassportPaper.LEGAL -> PrintAttributes.MediaSize.NA_LEGAL
                            else -> PrintAttributes.MediaSize.ISO_A4
                        }
                        safePrint(it, "Passport Sheet", ms)
                    }
                    else -> pdfFile?.let { toast("Saved 300 DPI PDF (${it.name}) to Downloads/Dayscanner") }
                }
            }.onFailure { err ->
                toast("Sheet export failed: ${err.localizedMessage ?: "error"}")
            }
        }
    }

    fun composeIdCardDocument(frontUri: Uri?, backUri: Uri?, watermark: String) {
        if (frontUri == null && backUri == null) {
            toast("Select at least one side")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Creating ID card sheet…") }
            val docId = withContext(Dispatchers.IO) {
                val id = UUID.randomUUID().toString()
                val pid = UUID.randomUUID().toString()
                val fTmp = frontUri?.let { u ->
                    File(repo.cameraCacheDir, "id_f.jpg").also { ImageProcessor.copyUriToFile(appContext(), u, it, 1600) }
                }
                val bTmp = backUri?.let { u ->
                    File(repo.cameraCacheDir, "id_b.jpg").also { ImageProcessor.copyUriToFile(appContext(), u, it, 1600) }
                }
                val fBmp = fTmp?.let { ImageProcessor.decodeSampled(it.absolutePath, 1600) }
                val bBmp = bTmp?.let { ImageProcessor.decodeSampled(it.absolutePath, 1600) }
                val sheet = ImageProcessor.composeIdCardSheet(fBmp, bBmp, watermark)
                val orig = repo.newPageFile(id, pid, "orig")
                val proc = repo.newPageFile(id, pid, "proc")
                ImageProcessor.saveJpeg(sheet, orig, 92)
                orig.copyTo(proc, overwrite = true)
                fBmp?.recycle(); bBmp?.recycle(); sheet.recycle()
                fTmp?.delete(); bTmp?.delete()

                val doc = ScanDocument(
                    id = id,
                    title = repo.defaultTitle("ID Card"),
                    folder = "ID Cards",
                    pages = listOf(ScanPage(id = pid, originalPath = orig.absolutePath, processedPath = proc.absolutePath))
                )
                persistDocs(listOf(doc) + _state.value.documents)
                id
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            navigate(AppRoute.DocDetail(docId))
            toast("ID card sheet ready")
        }
    }

    fun composeCollageDocument(uris: List<Uri>, cols: Int, rows: Int) {
        if (uris.isEmpty()) {
            toast("Select images for collage")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Building collage sheet…") }
            val docId = withContext(Dispatchers.IO) {
                val id = UUID.randomUUID().toString()
                val pid = UUID.randomUUID().toString()
                val bmps = uris.take(cols * rows).mapIndexedNotNull { idx, u ->
                    val tf = File(repo.cameraCacheDir, "col_$idx.jpg")
                    if (ImageProcessor.copyUriToFile(appContext(), u, tf, 1200)) {
                        val b = ImageProcessor.decodeSampled(tf.absolutePath, 1200)
                        tf.delete()
                        b
                    } else null
                }
                if (bmps.isEmpty()) return@withContext null
                val sheet = ImageProcessor.composeCollageSheet(bmps, cols, rows)
                bmps.forEach { it.recycle() }
                val orig = repo.newPageFile(id, pid, "orig")
                val proc = repo.newPageFile(id, pid, "proc")
                ImageProcessor.saveJpeg(sheet, orig, 92)
                orig.copyTo(proc, overwrite = true)
                sheet.recycle()
                val doc = ScanDocument(
                    id = id,
                    title = repo.defaultTitle("Collage"),
                    folder = "General",
                    pages = listOf(ScanPage(id = pid, originalPath = orig.absolutePath, processedPath = proc.absolutePath))
                )
                persistDocs(listOf(doc) + _state.value.documents)
                id
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            if (docId != null) {
                navigate(AppRoute.DocDetail(docId))
                toast("Collage created")
            }
        }
    }

    private fun safeFileName(title: String, ext: String): String {
        val cleaned = title.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { "Dayscanner_Doc" }
        return "$cleaned.$ext"
    }

    fun exportPdf(docId: String, options: ExportOptions, share: Boolean, print: Boolean = false) {
        val doc = getDocument(docId) ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Generating PDF…") }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val fileName = safeFileName(doc.title, "pdf")
                    val out = File(repo.exportsDir, fileName)
                    PdfEngine.exportDocumentToPdf(doc, options, out)
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            result.onSuccess { pdf ->
                when {
                    print -> safePrint(pdf, doc.title)
                    share -> shareFile(pdf, "application/pdf")
                    else -> {
                        val saved = withContext(Dispatchers.IO) {
                            PdfEngine.saveToDownloads(appContext(), pdf, pdf.name, "application/pdf")
                        }
                        if (saved != null) toast("Saved to Downloads/Dayscanner/${pdf.name}")
                        else toast("Could not save PDF")
                    }
                }
            }.onFailure { err ->
                toast("PDF export failed: ${err.localizedMessage ?: "error"}")
            }
        }
    }

    fun shareDocumentImages(docId: String) {
        val doc = getDocument(docId) ?: return
        val uris = doc.pages.mapNotNull { page ->
            val f = File(page.processedPath)
            if (f.exists()) FileProvider.getUriForFile(appContext(), "${appContext().packageName}.fileprovider", f)
            else null
        }
        if (uris.isEmpty()) return
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/jpeg"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val chooser = Intent.createChooser(intent, "Share Images").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext().startActivity(chooser)
    }

    fun saveTextToDownloads(title: String, text: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = File(repo.exportsDir, safeFileName(title, "txt"))
            file.writeText(text)
            val uri = PdfEngine.saveToDownloads(appContext(), file, file.name, "text/plain")
            if (uri != null) toast("Saved OCR text to Downloads/Dayscanner/${file.name}")
            else toast("Could not save text file")
        }
    }

    fun mergePdfFiles(uris: List<Uri>, name: String, share: Boolean) {
        if (uris.size < 2) {
            toast("Pick at least 2 PDF files")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Merging ${uris.size} PDFs…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val out = File(repo.exportsDir, safeFileName(name.ifBlank { "Merged_${System.currentTimeMillis()}" }, "pdf"))
                    PdfEngine.mergePdfs(appContext(), uris, out)
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            res.onSuccess { file ->
                if (share) shareFile(file, "application/pdf")
                else {
                    PdfEngine.saveToDownloads(appContext(), file, file.name, "application/pdf")
                    toast("Saved to Downloads/Dayscanner/${file.name}")
                }
            }.onFailure { toast("Merge failed: ${it.localizedMessage ?: "error"}") }
        }
    }

    fun splitPdfFile(uri: Uri, indices: List<Int>, name: String, password: String, share: Boolean) {
        if (indices.isEmpty()) {
            toast("Select at least 1 page")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Extracting ${indices.size} page(s)…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val out = File(repo.exportsDir, safeFileName(name.ifBlank { "Split_${System.currentTimeMillis()}" }, "pdf"))
                    PdfEngine.splitPdf(appContext(), uri, indices, out, password)
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            res.onSuccess { file ->
                if (share) shareFile(file, "application/pdf")
                else {
                    PdfEngine.saveToDownloads(appContext(), file, file.name, "application/pdf")
                    toast("Saved to Downloads/Dayscanner/${file.name}")
                }
            }.onFailure { toast("Split failed: ${it.localizedMessage ?: "error"}") }
        }
    }

    fun lockPdfFile(uri: Uri, password: String, name: String, share: Boolean) {
        if (password.isBlank()) {
            toast("Enter a password")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Encrypting PDF with AES-128…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val out = File(repo.exportsDir, safeFileName(name.ifBlank { "Protected_${System.currentTimeMillis()}" }, "pdf"))
                    PdfEngine.protectPdf(appContext(), uri, password, out)
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            res.onSuccess { file ->
                if (share) shareFile(file, "application/pdf")
                else {
                    PdfEngine.saveToDownloads(appContext(), file, file.name, "application/pdf")
                    toast("Protected PDF saved to Downloads/Dayscanner")
                }
            }.onFailure { toast("Protection failed: ${it.localizedMessage ?: "error"}") }
        }
    }

    fun shareFile(file: File, mimeType: String) {
        val uri = FileProvider.getUriForFile(
            appContext(),
            "${appContext().packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(appContext().contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share ${file.name}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext().startActivity(chooser)
    }

    fun sharePlainText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        appContext().startActivity(
            Intent.createChooser(intent, "Share Extracted Text").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    fun clearAllCache() {
        viewModelScope.launch(Dispatchers.IO) {
            repo.cameraCacheDir.deleteRecursively()
            repo.shareCacheDir.deleteRecursively()
            repo.exportsDir.deleteRecursively()
            repo.cameraCacheDir.mkdirs()
            repo.shareCacheDir.mkdirs()
            repo.exportsDir.mkdirs()
            toast("Temporary cache cleared")
        }
    }

    // ---------------------------------------------------------------------
    // Universal File Hub (Word .docx, Excel .xlsx, CSV, PPTX, SVG, Text/MD)
    // ---------------------------------------------------------------------
    fun clearFilePreview() {
        _state.update { it.copy(filePreview = null, fileError = null) }
    }

    fun openUniversalFile(uri: Uri) {
        val ctx = appContext()
        val displayName = UniversalFileEngine.queryDisplayName(ctx, uri)
        val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
        val ext = displayName.substringAfterLast('.', "").lowercase()
        val initialKind = UniversalFileEngine.detectFormat(displayName, mime)

        if (initialKind == FileFormatKind.PDF) {
            importPdfAsDocument(uri)
            return
        }
        val lowerMime = mime.orEmpty().lowercase()
        if (ext in listOf("epub", "mobi", "prc", "azw") ||
            lowerMime.contains("epub") || lowerMime.contains("mobipocket") || lowerMime.contains("amazon.ebook")
        ) {
            importEbook(uri)
            return
        }
        // Regular raster image picked in File Hub -> import directly as a scan page!
        if ((mime.orEmpty().startsWith("image/") && mime != "image/svg+xml") ||
            ext in listOf("jpg", "jpeg", "png", "webp", "bmp", "heic")
        ) {
            importImageUris(listOf(uri))
            return
        }

        _state.update { it.copy(route = AppRoute.FileHub, fileError = null) }
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Reading $displayName…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val cached = UniversalFileEngine.copyUriToCache(ctx, uri, repo.cameraCacheDir, displayName)
                    val kind = UniversalFileEngine.detectFormatFromFile(cached, initialKind)
                    if (kind == FileFormatKind.PDF) return@runCatching null to cached
                    if (kind == FileFormatKind.UNKNOWN) {
                        error("Unsupported or unrecognized file ($displayName · ${mime ?: "unknown type"})")
                    }
                    UniversalFileEngine.parseFile(cached, displayName, kind, repo.cameraCacheDir) to cached
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            res.onSuccess { (preview, _) ->
                if (preview == null) {
                    importPdfAsDocument(uri)
                } else {
                    _state.update { it.copy(filePreview = preview, fileError = null) }
                }
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Could not open $displayName"
                _state.update { it.copy(filePreview = null, fileError = msg) }
                toast(msg)
            }
        }
    }

    private fun renderPreviewBitmaps(preview: ParsedFilePreview): List<Bitmap> {
        if (preview.renderedPagePaths.isNotEmpty()) {
            val loaded = preview.renderedPagePaths.mapNotNull { p ->
                File(p).takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.absolutePath) }
            }
            if (loaded.isNotEmpty()) return loaded
        }
        return when (preview.kind) {
            FileFormatKind.SVG -> listOf(UniversalFileEngine.renderSvgHighRes(preview.cachedPath, maxDim = 2600, transparentBg = false))
            FileFormatKind.DOCX, FileFormatKind.DOC, FileFormatKind.TEXT -> UniversalFileEngine.renderParagraphPages(
                preview.paragraphs.ifEmpty { listOf("(Empty document)" to false) },
                preview.fileName.substringBeforeLast('.')
            )
            FileFormatKind.XLSX, FileFormatKind.XLS, FileFormatKind.CSV -> preview.sheets.flatMap { UniversalFileEngine.renderSheetToPages(it) }
            FileFormatKind.PPTX, FileFormatKind.PPT -> UniversalFileEngine.renderSlidesToPages(preview.slides)
            else -> emptyList()
        }
    }

    fun convertPreviewToDocument(preview: ParsedFilePreview) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Importing ${preview.kind.label} with full layout…") }
            val docId = withContext(Dispatchers.IO) {
                runCatching {
                    val id = UUID.randomUUID().toString()

                    // 1) Prefer true WYSIWYG pre-rendered slide/page image files copied directly (zero quality loss!)
                    val directPaths = when {
                        preview.renderedPagePaths.isNotEmpty() -> preview.renderedPagePaths.filter { File(it).exists() }
                        preview.kind == FileFormatKind.PPTX -> {
                            val fromSlides = preview.slides.mapNotNull { it.embeddedImagePath }.filter { File(it).exists() }
                            if (fromSlides.isNotEmpty()) fromSlides
                            else {
                                val src = File(preview.cachedPath)
                                if (src.exists()) {
                                    PptxCanvasRenderer.renderPresentation(src, repo.cameraCacheDir, outWidthPx = 1600)
                                        .map { it.imagePath }
                                } else emptyList()
                            }
                        }
                        else -> emptyList()
                    }

                    val pages = if (directPaths.isNotEmpty()) {
                        directPaths.mapIndexed { idx, srcPath ->
                            val pid = UUID.randomUUID().toString()
                            val orig = repo.newPageFile(id, pid, "orig")
                            val proc = repo.newPageFile(id, pid, "proc")
                            File(srcPath).copyTo(orig, overwrite = true)
                            orig.copyTo(proc, overwrite = true)
                            val slideOcr = preview.slides.getOrNull(idx)?.let { s ->
                                (listOf(s.title) + s.bullets).filter { it.isNotBlank() }.joinToString("\n")
                            }.orEmpty()
                            ScanPage(
                                id = pid,
                                originalPath = orig.absolutePath,
                                processedPath = proc.absolutePath,
                                filter = DocFilter.ORIGINAL,
                                ocrText = slideOcr
                            )
                        }
                    } else {
                        val bmps = renderPreviewBitmaps(preview)
                        if (bmps.isEmpty()) error("Nothing to convert")
                        bmps.map { bmp ->
                            val pid = UUID.randomUUID().toString()
                            val orig = repo.newPageFile(id, pid, "orig")
                            val proc = repo.newPageFile(id, pid, "proc")
                            ImageProcessor.saveJpeg(bmp, orig, 95)
                            orig.copyTo(proc, overwrite = true)
                            bmp.recycle()
                            ScanPage(
                                id = pid,
                                originalPath = orig.absolutePath,
                                processedPath = proc.absolutePath,
                                filter = DocFilter.ORIGINAL
                            )
                        }
                    }

                    val doc = ScanDocument(
                        id = id,
                        title = preview.fileName.substringBeforeLast('.').ifBlank { repo.defaultTitle(preview.kind.ext.uppercase()) },
                        folder = "General",
                        pages = pages
                    )
                    persistDocs(listOf(doc) + _state.value.documents)
                    id
                }.getOrNull()
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            if (docId != null) {
                navigate(AppRoute.DocDetail(docId))
                toast("Imported with full formatting!")
            } else {
                toast("Conversion failed")
            }
        }
    }

    fun exportPreviewAsPdf(preview: ParsedFilePreview) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Exporting crisp PDF…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bmps = renderPreviewBitmaps(preview)
                    if (bmps.isEmpty()) error("No pages to export")
                    val out = File(repo.exportsDir, safeFileName(preview.fileName.substringBeforeLast('.'), "pdf"))
                    val pdf = com.tom_roush.pdfbox.pdmodel.PDDocument()
                    try {
                        bmps.forEachIndexed { idx, bmp ->
                            val tmpJpg = File(repo.cameraCacheDir, "uni_pdf_${System.currentTimeMillis()}_$idx.jpg")
                            ImageProcessor.saveJpeg(bmp, tmpJpg, 94)
                            val w = bmp.width.toFloat()
                            val h = bmp.height.toFloat()
                            bmp.recycle()
                            val ptW = if (w >= h) 842f else 595f
                            val ptH = ptW * (h / w)
                            val pg = com.tom_roush.pdfbox.pdmodel.PDPage(
                                com.tom_roush.pdfbox.pdmodel.common.PDRectangle(ptW, ptH)
                            )
                            pdf.addPage(pg)
                            val pdImg = java.io.FileInputStream(tmpJpg).use { fis ->
                                com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory.createFromStream(pdf, fis)
                            }
                            com.tom_roush.pdfbox.pdmodel.PDPageContentStream(pdf, pg).use { cs ->
                                cs.drawImage(pdImg, 0f, 0f, ptW, ptH)
                            }
                            tmpJpg.delete()
                        }
                        pdf.save(out)
                    } finally {
                        pdf.close()
                    }
                    PdfEngine.saveToDownloads(appContext(), out, out.name, "application/pdf")
                    out
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            res.onSuccess { pdf ->
                toast("Saved ${pdf.name} to Downloads/Dayscanner")
            }.onFailure { err ->
                toast("PDF export failed: ${err.localizedMessage ?: "error"}")
            }
        }
    }

    fun exportSvgPng(preview: ParsedFilePreview, transparent: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Rendering HD PNG…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = UniversalFileEngine.renderSvgHighRes(preview.cachedPath, maxDim = 2800, transparentBg = transparent)
                    val suffix = if (transparent) "_clear" else "_white"
                    val out = File(repo.exportsDir, safeFileName(preview.fileName.substringBeforeLast('.') + suffix, "png"))
                    ImageProcessor.savePng(bmp, out)
                    bmp.recycle()
                    PdfEngine.saveToGallery(appContext(), out, out.name, "image/png")
                    out
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            res.onSuccess {
                toast("Saved HD PNG to Pictures/Dayscanner")
            }.onFailure { err ->
                toast("SVG render failed: ${err.localizedMessage ?: "error"}")
            }
        }
    }

    fun exportSheetAsCsv(sheet: ParsedSheet, baseName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val csv = sheet.rows.joinToString("\n") { row ->
                    row.joinToString(",") { cell ->
                        if (cell.contains(",") || cell.contains("\"") || cell.contains("\n")) {
                            "\"${cell.replace("\"", "\"\"")}\""
                        } else cell
                    }
                }
                val file = File(repo.exportsDir, safeFileName("${baseName}_${sheet.name}", "csv"))
                file.writeText(csv)
                PdfEngine.saveToDownloads(appContext(), file, file.name, "text/csv")
                file
            }.onSuccess {
                toast("Saved ${it.name} to Downloads/Dayscanner")
            }.onFailure {
                toast("CSV export failed")
            }
        }
    }

    fun exportDocumentAsDocx(docId: String) {
        val doc = getDocument(docId) ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Building Word (.docx)…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val out = File(repo.exportsDir, safeFileName(doc.title, "docx"))
                    UniversalFileEngine.exportDocumentToDocx(doc, out)
                    PdfEngine.saveToDownloads(
                        appContext(),
                        out,
                        out.name,
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                    )
                    out
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            res.onSuccess { file ->
                toast("Saved Word file to Downloads/Dayscanner")
                shareFile(file, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
            }.onFailure { err ->
                toast("DOCX export failed: ${err.localizedMessage ?: "error"}")
            }
        }
    }

    fun exportDocumentText(docId: String) {
        val doc = getDocument(docId) ?: return
        val text = doc.combinedOcrText.trim()
        if (text.isBlank()) {
            toast("No OCR text yet — run OCR on a page first")
            return
        }
        saveTextToDownloads(doc.title, text)
    }

    // ---------------------------------------------------------------------
    // Offline eBook Reader & Library (EPUB 2/3, MOBI/PRC/AZW)
    // ---------------------------------------------------------------------
    fun importEbook(uri: Uri) {
        val ctx = appContext()
        val displayName = UniversalFileEngine.queryDisplayName(ctx, uri)
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Opening eBook…", ebookError = null) }
            val res = withContext(Dispatchers.IO) {
                runCatching { ebookRepo.importFromUri(ctx, uri, displayName) }
            }
            res.onSuccess { book ->
                val updated = listOf(book) + _state.value.ebooks
                _state.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        ebooks = updated,
                        ebookError = null,
                        route = AppRoute.EbookReader(book.id)
                    )
                }
                withContext(Dispatchers.IO) { ebookRepo.saveLibrary(updated) }
                toast("Loaded \"${book.title}\" (${book.chapters.size} chapters)")
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Could not open ebook file"
                _state.update {
                    it.copy(
                        isBusy = false,
                        busyMessage = "",
                        ebookError = msg,
                        route = AppRoute.EbookLibrary
                    )
                }
                toast(msg)
            }
        }
    }

    fun openEbook(bookId: String) {
        val now = System.currentTimeMillis()
        val updated = _state.value.ebooks.map {
            if (it.id == bookId) it.copy(lastOpenedAt = now) else it
        }
        _state.update { it.copy(ebooks = updated, ebookError = null, route = AppRoute.EbookReader(bookId)) }
        viewModelScope.launch(Dispatchers.IO) { ebookRepo.saveLibrary(updated) }
    }

    fun deleteEbook(bookId: String) {
        val target = _state.value.ebooks.firstOrNull { it.id == bookId } ?: return
        val updated = _state.value.ebooks.filterNot { it.id == bookId }
        _state.update { it.copy(ebooks = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            ebookRepo.deleteBookFiles(target)
            ebookRepo.saveLibrary(updated)
        }
        toast("Removed \"${target.title}\"")
    }

    fun updateReaderSettings(newSettings: ReaderSettings) {
        _state.update { it.copy(readerSettings = newSettings) }
        viewModelScope.launch(Dispatchers.IO) {
            ebookRepo.saveReaderSettings(newSettings)
        }
    }

    private fun mutateBook(bookId: String, transform: (EbookMeta) -> EbookMeta) {
        val updated = _state.value.ebooks.map { if (it.id == bookId) transform(it) else it }
        _state.update { it.copy(ebooks = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            ebookRepo.saveLibrary(updated)
        }
    }

    fun updateBookProgress(bookId: String, chapterIdx: Int, scrollFraction: Float) {
        mutateBook(bookId) {
            it.copy(
                lastChapterIdx = chapterIdx.coerceIn(0, (it.chapters.size - 1).coerceAtLeast(0)),
                lastScrollFraction = scrollFraction.coerceIn(0f, 1f),
                lastOpenedAt = System.currentTimeMillis()
            )
        }
    }

    fun addBookmark(bookId: String, chapterIdx: Int, chapterTitle: String, scrollFraction: Float, snippet: String) {
        val bm = EbookBookmark(
            chapterIdx = chapterIdx,
            chapterTitle = chapterTitle,
            scrollFraction = scrollFraction.coerceIn(0f, 1f),
            snippet = snippet
        )
        mutateBook(bookId) { book ->
            val exists = book.bookmarks.firstOrNull {
                it.chapterIdx == chapterIdx && kotlin.math.abs(it.scrollFraction - scrollFraction) < 0.08f
            }
            if (exists != null) {
                toast("Bookmark removed")
                book.copy(bookmarks = book.bookmarks.filterNot { it.id == exists.id })
            } else {
                toast("Bookmarked $chapterTitle")
                book.copy(bookmarks = book.bookmarks + bm)
            }
        }
    }

    fun deleteBookmark(bookId: String, bookmarkId: String) {
        mutateBook(bookId) { it.copy(bookmarks = it.bookmarks.filterNot { bm -> bm.id == bookmarkId }) }
    }

    fun addAnnotation(
        bookId: String,
        chapterIdx: Int,
        chapterTitle: String,
        selectedText: String,
        colorHex: String,
        style: String,
        note: String
    ) {
        val clean = selectedText.trim()
        if (clean.isEmpty()) return
        val ann = EbookAnnotation(
            chapterIdx = chapterIdx,
            chapterTitle = chapterTitle,
            selectedText = clean,
            colorHex = colorHex,
            style = style,
            note = note
        )
        mutateBook(bookId) { it.copy(annotations = it.annotations + ann) }
    }

    fun deleteAnnotation(bookId: String, annotationId: String) {
        mutateBook(bookId) { it.copy(annotations = it.annotations.filterNot { a -> a.id == annotationId }) }
    }

    fun exportBookNotes(bookId: String) {
        val book = _state.value.ebooks.firstOrNull { it.id == bookId } ?: return
        if (book.annotations.isEmpty() && book.bookmarks.isEmpty()) {
            toast("No highlights or bookmarks yet")
            return
        }
        val sb = StringBuilder()
        sb.append(book.title).append(" — ").append(book.author).append("\n")
        sb.append("=".repeat(42)).append("\n\n")
        if (book.annotations.isNotEmpty()) {
            sb.append("HIGHLIGHTS & UNDERLINES (${book.annotations.size})\n")
            sb.append("-".repeat(32)).append("\n")
            book.annotations.forEach { a ->
                sb.append("[").append(a.chapterTitle).append(" · ").append(a.style).append("]\n")
                sb.append("\"").append(a.selectedText).append("\"\n")
                if (a.note.isNotBlank()) sb.append("Note: ").append(a.note).append("\n")
                sb.append("\n")
            }
        }
        if (book.bookmarks.isNotEmpty()) {
            sb.append("BOOKMARKS (${book.bookmarks.size})\n")
            sb.append("-".repeat(32)).append("\n")
            book.bookmarks.forEach { bm ->
                sb.append("• ").append(bm.chapterTitle)
                    .append(" (").append((bm.scrollFraction * 100).toInt()).append("%)\n")
            }
        }
        val text = sb.toString()
        saveTextToDownloads("${book.title}_notes", text)
        sharePlainText(text)
    }

    // ---------------------------------------------------------------------
    // Offline Universal File Converter
    // ---------------------------------------------------------------------
    fun selectFilesToConvert(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val ctx = appContext()
        viewModelScope.launch(Dispatchers.IO) {
            val src = FileConverterEngine.inspectSelection(ctx, uris)
            _state.update { it.copy(convertSource = src, convertOutput = null) }
        }
    }

    fun runFileConversion(source: ConverterSource, target: ConvertTarget, quality: Int, transparentSvg: Boolean) {
        val ctx = appContext()
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, busyMessage = "Converting to ${target.label}…", convertOutput = null) }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    FileConverterEngine.convert(
                        context = ctx,
                        source = source,
                        target = target,
                        workDir = repo.cameraCacheDir,
                        outDir = repo.exportsDir,
                        quality = quality,
                        transparentSvg = transparentSvg
                    )
                }
            }
            _state.update { it.copy(isBusy = false, busyMessage = "") }
            res.onSuccess { out ->
                _state.update { it.copy(convertOutput = out) }
                toast("Converted ${out.files.size} file(s) to ${target.label}!")
            }.onFailure { err ->
                toast("Conversion failed: ${err.localizedMessage ?: "error"}")
            }
        }
    }

    fun shareConvertedFiles(files: List<File>, mime: String) {
        val existing = files.filter { it.exists() }
        if (existing.isEmpty()) return
        if (existing.size == 1) {
            shareFile(existing.first(), mime)
            return
        }
        val ctx = appContext()
        val uris = ArrayList(
            existing.map { FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", it) }
        )
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share converted files").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(chooser)
    }
}
