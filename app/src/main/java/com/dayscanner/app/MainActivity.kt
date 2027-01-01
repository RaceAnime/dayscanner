package com.dayscanner.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.dayscanner.app.data.ExportOptions
import com.dayscanner.app.ui.AppRoute
import com.dayscanner.app.ui.MainViewModel
import com.dayscanner.app.ui.components.GlassBackdrop
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.bouncyClickable
import com.dayscanner.app.ui.screens.DocumentDetailScreen
import com.dayscanner.app.ui.screens.EbookLibraryScreen
import com.dayscanner.app.ui.screens.EbookReaderScreen
import com.dayscanner.app.ui.screens.ExportPdfDialog
import com.dayscanner.app.ui.screens.FileConverterScreen
import com.dayscanner.app.ui.screens.HomeScreen
import com.dayscanner.app.ui.screens.IdCardCollageScreen
import com.dayscanner.app.ui.screens.OcrScreen
import com.dayscanner.app.ui.screens.PageEditorScreen
import com.dayscanner.app.ui.screens.PassportStudioScreen
import com.dayscanner.app.ui.screens.PdfAnnotatorScreen
import com.dayscanner.app.ui.screens.PdfToolsScreen
import com.dayscanner.app.ui.screens.SettingsScreen
import com.dayscanner.app.ui.screens.SignatureScreen
import com.dayscanner.app.ui.screens.UniversalFilesScreen
import com.dayscanner.app.ui.theme.DayColors
import com.dayscanner.app.ui.theme.DayscannerTheme
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm.attachActivity(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        handleIncomingIntent(intent)

        setContent {
            val st by vm.state.collectAsState()
            val isDark = st.settings.darkMode
            androidx.compose.runtime.LaunchedEffect(isDark) {
                val style = if (isDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            DayscannerTheme(darkTheme = isDark) {
                DayscannerRoot(activity = this, vm = vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.attachActivity(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        vm.attachActivity(this)
        handleIncomingIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                val type = intent.type.orEmpty().lowercase()
                when {
                    type == "application/pdf" -> vm.importPdfAsDocument(uri)
                    type == "image/svg+xml" -> vm.openUniversalFile(uri)
                    type.contains("epub") || type.contains("mobipocket") || type.contains("amazon.ebook") -> vm.importEbook(uri)
                    type.startsWith("image/") -> vm.importImageUris(listOf(uri))
                    else -> vm.openUniversalFile(uri)
                }
            }
            Intent.ACTION_SEND -> {
                val type = intent.type.orEmpty().lowercase()
                val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri != null) {
                    when {
                        type.startsWith("application/pdf") -> vm.importPdfAsDocument(uri)
                        type == "image/svg+xml" -> vm.openUniversalFile(uri)
                        type.contains("epub") || type.contains("mobipocket") || type.contains("amazon.ebook") -> vm.importEbook(uri)
                        type.startsWith("image/") -> vm.importImageUris(listOf(uri))
                        else -> vm.openUniversalFile(uri)
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris: ArrayList<Uri>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (!uris.isNullOrEmpty()) vm.openMultipleUniversalFiles(uris)
            }
        }
    }
}

@Composable
private fun DayscannerRoot(activity: Activity, vm: MainViewModel) {
    val state by vm.state.collectAsState()
    var scanTargetDocId by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var exportDocId by remember { mutableStateOf<String?>(null) }

    // Fallback native camera capture
    val cameraFallbackLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            vm.importImageUris(listOf(uri), targetDocId = scanTargetDocId)
        }
        pendingCameraUri = null
    }

    // Google ML Kit Document Scanner (live edge detection, auto-capture, shadow/stain removal)
    val mlKitScannerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(res.data)
            val pageUris = scanResult?.pages?.map { it.imageUri }.orEmpty()
            if (pageUris.isNotEmpty()) {
                vm.importImageUris(
                    uris = pageUris,
                    targetDocId = scanTargetDocId,
                    applyDefaultFilter = false // ML Kit already auto-cleaned!
                )
            }
        }
    }

    val importImagesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(100)
    ) { uris ->
        if (uris.isNotEmpty()) vm.importImageUris(uris, targetDocId = null)
    }

    val importPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) vm.importMultiplePdfs(uris) }

    fun launchScanner(targetDocId: String? = null) {
        scanTargetDocId = targetDocId
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(100)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(activity)
            .addOnSuccessListener { intentSender ->
                mlKitScannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener {
                // Graceful fallback to direct camera if Play Services scanner unavailable
                val file = File(vm.repo.cameraCacheDir, "cam_${System.currentTimeMillis()}.jpg")
                val uri = FileProvider.getUriForFile(
                    activity,
                    "${activity.packageName}.fileprovider",
                    file
                )
                pendingCameraUri = uri
                runCatching { cameraFallbackLauncher.launch(uri) }
                    .onFailure {
                        Toast.makeText(activity, "Camera unavailable", Toast.LENGTH_SHORT).show()
                    }
            }
    }

    BackHandler(enabled = state.route != AppRoute.Home) {
        when (val r = state.route) {
            is AppRoute.PageEditor -> vm.navigate(AppRoute.DocDetail(r.docId))
            is AppRoute.PdfAnnotator -> vm.navigate(AppRoute.DocDetail(r.docId))
            is AppRoute.Ocr -> vm.navigate(AppRoute.DocDetail(r.docId))
            is AppRoute.FileHub -> {
                if (state.filePreview != null) vm.clearFilePreview()
                else vm.navigate(AppRoute.Home)
            }
            is AppRoute.EbookReader -> vm.navigate(AppRoute.EbookLibrary)
            is AppRoute.EbookLibrary -> vm.navigate(AppRoute.Home)
            is AppRoute.FileConverter -> vm.navigate(AppRoute.FileHub)
            is AppRoute.Signature -> {
                if (r.attachDocId != null) vm.navigate(AppRoute.DocDetail(r.attachDocId))
                else vm.navigate(AppRoute.Home)
            }
            else -> vm.navigate(AppRoute.Home)
        }
    }

    val showBottomBar = state.route is AppRoute.Home ||
        state.route is AppRoute.PdfTools ||
        state.route is AppRoute.Settings ||
        (state.route is AppRoute.Signature && (state.route as AppRoute.Signature).attachDocId == null)

    GlassBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (state.route is AppRoute.EbookReader && state.readerSettings.fullScreen) Modifier
                    else Modifier.statusBarsPadding().navigationBarsPadding()
                )
        ) {
            AnimatedContent(
                targetState = state.route,
                transitionSpec = {
                    (fadeIn(tween(240)) + scaleIn(initialScale = 0.975f, animationSpec = tween(240))) togetherWith
                        (fadeOut(tween(170)) + scaleOut(targetScale = 0.985f, animationSpec = tween(170)))
                },
                label = "routeTransition"
            ) { r ->
            when (r) {
                is AppRoute.Home -> {
                    HomeScreen(
                        state = state,
                        docs = vm.filteredDocuments(),
                        onScanClick = { launchScanner(null) },
                        onImportImagesClick = {
                            importImagesLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onImportPdfClick = { importPdfLauncher.launch(arrayOf("application/pdf")) },
                        onSearchChange = vm::setSearch,
                        onFolderSelect = vm::setFolder,
                        onAddFolder = vm::addFolder,
                        onSortChange = vm::setSortOrder,
                        onToggleGrid = vm::toggleGridView,
                        onNavigate = vm::navigate,
                        onToggleStar = vm::toggleStar,
                        onRename = vm::renameDocument,
                        onDelete = vm::deleteDocument,
                        onDuplicate = vm::duplicateDocument,
                        onQuickShare = { doc ->
                            exportDocId = doc.id
                        },
                        onQuickCollage = { doc ->
                            vm.navigate(
                                AppRoute.IdCardOrCollage(
                                    isIdCard = false,
                                    initialPaths = doc.pages.map { it.processedPath },
                                    suggestedTitle = "Collage - ${doc.title}"
                                )
                            )
                        },
                        onQuickPrint = { doc ->
                            vm.exportPdf(
                                doc.id,
                                ExportOptions(
                                    pageSize = state.settings.defaultPageSize,
                                    quality = state.settings.defaultQuality,
                                    addPageNumbers = state.settings.includePageNumbers
                                ),
                                share = false,
                                print = true
                            )
                        },
                        onQuickMoveIdFolder = { doc ->
                            vm.moveDocumentToFolder(doc.id, "ID Cards")
                        },
                        onMergeDocs = vm::mergeDocuments,
                        onDeleteDocs = vm::deleteDocuments,
                        onMoveDocsFolder = vm::moveDocumentsToFolder,
                        onShareDocs = vm::shareMultipleDocuments
                    )
                }
                is AppRoute.DocDetail -> {
                    val doc = state.documents.firstOrNull { it.id == r.docId }
                    if (doc != null) {
                        DocumentDetailScreen(
                            doc = doc,
                            allDocuments = state.documents,
                            folders = state.settings.customFolders,
                            onBack = { vm.navigate(AppRoute.Home) },
                            onAddPageScan = { launchScanner(doc.id) },
                            onEditPage = { pageId -> vm.navigate(AppRoute.PageEditor(doc.id, pageId)) },
                            onAnnotatePage = { pageId -> vm.navigate(AppRoute.PdfAnnotator(doc.id, pageId)) },
                            onOcrPage = { pageId -> vm.navigate(AppRoute.Ocr(doc.id, pageId)) },
                            onSignPage = { pageId -> vm.navigate(AppRoute.Signature(doc.id, pageId)) },
                            onRotatePage = { pageId -> vm.rotatePageQuick(doc.id, pageId) },
                            onDeletePage = { pageId -> vm.deletePage(doc.id, pageId) },
                            onDeletePages = { ids -> vm.deletePages(doc.id, ids) },
                            onMovePage = { idx, delta -> vm.movePage(doc.id, idx, delta) },
                            onMoveSelectedTo = { ids, target -> vm.moveSelectedPagesTo(doc.id, ids, target) },
                            onShiftSelected = { ids, dir -> vm.shiftSelectedPages(doc.id, ids, dir) },
                            onTransferPagesToDoc = { ids, targetId, newTitle, move ->
                                vm.transferPagesToDoc(doc.id, ids, targetId, newTitle, move)
                            },
                            onSplitOddEven = { rev, action -> vm.splitDocOddEven(doc.id, rev, action) },
                            onBatchTransform = { ids, flt, rot, trim, cleanBlur, autoCrop ->
                                vm.batchTransformPages(doc.id, ids, flt, rot, trim, cleanBlur, autoCrop)
                            },
                            onOpenCollage = { paths ->
                                vm.navigate(
                                    AppRoute.IdCardOrCollage(
                                        isIdCard = false,
                                        initialPaths = paths,
                                        suggestedTitle = "Collage - ${doc.title}"
                                    )
                                )
                            },
                            onRename = { vm.renameDocument(doc.id, it) },
                            onMoveFolder = { vm.moveDocumentToFolder(doc.id, it) },
                            onExportPdf = { exportDocId = doc.id },
                            onExportDocx = { vm.exportDocumentAsDocx(doc.id) },
                            onExportTxt = { vm.exportDocumentText(doc.id) },
                            onShareImages = { ids -> vm.sharePagesAsImages(doc.id, ids) },
                            onShareLongImage = { ids -> vm.sharePagesAsLongImage(doc.id, ids) },
                            onExportSeparatePdfs = { ids -> vm.exportSeparatePdfs(doc.id, ids) },
                            onSaveToGallery = { ids -> vm.savePagesToGallery(doc.id, ids) },
                            onPrint = {
                                vm.exportPdf(
                                    doc.id,
                                    ExportOptions(
                                        pageSize = state.settings.defaultPageSize,
                                        quality = state.settings.defaultQuality,
                                        addPageNumbers = state.settings.includePageNumbers
                                    ),
                                    share = false,
                                    print = true
                                )
                            },
                            onDeleteDoc = { vm.deleteDocument(doc.id) }
                        )
                    } else {
                        vm.navigate(AppRoute.Home)
                    }
                }
                is AppRoute.PageEditor -> {
                    val doc = state.documents.firstOrNull { it.id == r.docId }
                    val initIdx = doc?.pages?.indexOfFirst { it.id == r.pageId } ?: -1
                    if (doc != null && initIdx >= 0) {
                        PageEditorScreen(
                            pages = doc.pages,
                            initialPageIndex = initIdx,
                            onBack = { vm.navigate(AppRoute.DocDetail(doc.id)) },
                            onSaveEdits = { pageId, filter, rot, bright, contrast, sharp, closeAfter ->
                                vm.updatePageProcessing(doc.id, pageId, filter, rot, bright, contrast, sharp) {
                                    if (closeAfter) vm.navigate(AppRoute.DocDetail(doc.id))
                                }
                            },
                            onApplyCrop = { pageId, corners, rotDeg, onDone ->
                                vm.applyPerspectiveCrop(doc.id, pageId, corners, rotDeg, onDone)
                            }
                        )
                    } else {
                        vm.navigate(AppRoute.Home)
                    }
                }
                is AppRoute.PdfAnnotator -> {
                    val doc = state.documents.firstOrNull { it.id == r.docId }
                    val page = doc?.pages?.firstOrNull { it.id == r.pageId }
                    if (doc != null && page != null) {
                        PdfAnnotatorScreen(
                            page = page,
                            signatures = state.signatures,
                            onBack = { vm.navigate(AppRoute.DocDetail(doc.id)) },
                            onCommitBitmap = { baked -> vm.saveAnnotatedPageBitmap(doc.id, page.id, baked) }
                        )
                    } else {
                        vm.navigate(AppRoute.Home)
                    }
                }
                is AppRoute.Ocr -> {
                    val doc = state.documents.firstOrNull { it.id == r.docId }
                    val page = doc?.pages?.firstOrNull { it.id == r.pageId }
                    if (doc != null && page != null) {
                        OcrScreen(
                            docTitle = doc.title,
                            page = page,
                            latestOcr = state.ocrResult,
                            onBack = { vm.navigate(AppRoute.DocDetail(doc.id)) },
                            onRunOcr = { lang -> vm.runOcr(doc.id, page.id, lang) },
                            onShare = vm::sharePlainText,
                            onSaveTxt = vm::saveTextToDownloads
                        )
                    } else {
                        vm.navigate(AppRoute.Home)
                    }
                }
                is AppRoute.Signature -> {
                    val targetPagePath = if (r.attachDocId != null && r.attachPageId != null) {
                        state.documents.firstOrNull { it.id == r.attachDocId }
                            ?.pages?.firstOrNull { it.id == r.attachPageId }
                            ?.processedPath
                    } else null
                    SignatureScreen(
                        signatures = state.signatures,
                        attachMode = r.attachDocId != null && r.attachPageId != null && targetPagePath != null,
                        targetPagePath = targetPagePath,
                        onBack = {
                            if (r.attachDocId != null) vm.navigate(AppRoute.DocDetail(r.attachDocId))
                            else vm.navigate(AppRoute.Home)
                        },
                        onSaveNew = { name, bmp, onSaved ->
                            vm.saveSignature(name, bmp, r.attachDocId, r.attachPageId, onSaved)
                        },
                        onApplyPlaced = { sigPath, cx, cy, wf, rot ->
                            if (r.attachDocId != null && r.attachPageId != null) {
                                vm.stampSignatureOnPage(r.attachDocId, r.attachPageId, sigPath, cx, cy, wf, rot)
                                vm.navigate(AppRoute.DocDetail(r.attachDocId))
                            }
                        },
                        onDeleteExisting = vm::deleteSignature
                    )
                }
                is AppRoute.PdfTools -> {
                    PdfToolsScreen(
                        onBack = { vm.navigate(AppRoute.Home) },
                        onImportPdfToEdit = vm::importPdfAsDocument,
                        onMerge = vm::mergePdfFiles,
                        onSplit = vm::splitPdfFile,
                        onSplitOddEven = vm::splitPdfOddEven,
                        onLock = vm::lockPdfFile
                    )
                }
                is AppRoute.IdCardOrCollage -> {
                    IdCardCollageScreen(
                        isIdCard = r.isIdCard,
                        initialPaths = r.initialPaths,
                        suggestedTitle = r.suggestedTitle,
                        onBack = { vm.navigate(AppRoute.Home) },
                        onImportUris = vm::copyUrisToTilePaths,
                        onSaveCollage = vm::composeSmartCollageDocument
                    )
                }
                is AppRoute.PassportStudio -> {
                    PassportStudioScreen(
                        onBack = { vm.navigate(AppRoute.Home) },
                        onImportPhotos = vm::copyPassportUris,
                        onRemoveBackground = vm::removePortraitBg,
                        onUpscalePhoto = vm::upscalePassportPhoto,
                        onSaveCutoutBitmap = vm::saveCutoutBitmap,
                        onSavePortraitToGallery = { vm.savePortraitToGallery(it, false) },
                        onSaveTransparentPng = { vm.savePortraitToGallery(it, true) },
                        onExportSheet = vm::exportPassportSheet
                    )
                }
                is AppRoute.FileHub -> {
                    UniversalFilesScreen(
                        preview = state.filePreview,
                        errorMessage = state.fileError,
                        onBack = { vm.navigate(AppRoute.Home) },
                        onOpenUri = vm::openUniversalFile,
                        onOpenUris = vm::openMultipleUniversalFiles,
                        onImportPdf = vm::importPdfAsDocument,
                        onImportPdfs = vm::importMultiplePdfs,
                        onClearPreview = vm::clearFilePreview,
                        onConvertToDoc = vm::convertPreviewToDocument,
                        onExportPdf = vm::exportPreviewAsPdf,
                        onExportSvgPng = vm::exportSvgPng,
                        onExportSheetCsv = vm::exportSheetAsCsv,
                        onSaveText = vm::saveTextToDownloads,
                        onShareText = vm::sharePlainText,
                        onOpenEbookLibrary = { vm.navigate(AppRoute.EbookLibrary) },
                        onOpenConverter = { vm.navigate(AppRoute.FileConverter) }
                    )
                }
                is AppRoute.EbookLibrary -> {
                    EbookLibraryScreen(
                        books = state.ebooks,
                        errorMessage = state.ebookError,
                        onBack = { vm.navigate(AppRoute.Home) },
                        onImportBook = vm::importEbook,
                        onImportBooks = vm::importMultipleEbooks,
                        onOpenBook = vm::openEbook,
                        onExportNotes = vm::exportBookNotes,
                        onDeleteBook = vm::deleteEbook
                    )
                }
                is AppRoute.EbookReader -> {
                    val book = state.ebooks.firstOrNull { it.id == r.bookId }
                    if (book != null) {
                        EbookReaderScreen(
                            book = book,
                            settings = state.readerSettings,
                            onBack = { vm.navigate(AppRoute.EbookLibrary) },
                            onUpdateSettings = vm::updateReaderSettings,
                            onUpdateProgress = { ch, frac -> vm.updateBookProgress(book.id, ch, frac) },
                            onAddBookmark = { ch, title, frac, snip ->
                                vm.addBookmark(book.id, ch, title, frac, snip)
                            },
                            onDeleteBookmark = { bmId -> vm.deleteBookmark(book.id, bmId) },
                            onAddAnnotation = { ch, title, txt, col, style, note ->
                                vm.addAnnotation(book.id, ch, title, txt, col, style, note)
                            },
                            onDeleteAnnotation = { annId -> vm.deleteAnnotation(book.id, annId) },
                            onExportNotes = { vm.exportBookNotes(book.id) }
                        )
                    } else {
                        vm.navigate(AppRoute.EbookLibrary)
                    }
                }
                is AppRoute.FileConverter -> {
                    FileConverterScreen(
                        source = state.convertSource,
                        output = state.convertOutput,
                        onBack = { vm.navigate(AppRoute.FileHub) },
                        onPickFiles = vm::selectFilesToConvert,
                        onConvert = vm::runFileConversion,
                        onShareOutput = vm::shareConvertedFiles
                    )
                }
                is AppRoute.Settings -> {
                    SettingsScreen(
                        settings = state.settings,
                        storageBytes = state.storageBytes,
                        docCount = state.documents.size,
                        onUpdate = vm::updateSettings,
                        onClearCache = vm::clearAllCache
                    )
                }
            }
            }

            // Floating glass bottom navigation dock with glowing cyan Scan button
            if (showBottomBar) {
                GlassBottomDock(
                    currentRoute = state.route,
                    onNavigate = vm::navigate,
                    onScan = { launchScanner(null) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                )
            }

            // Busy frosted overlay
            if (state.isBusy) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x55083344))
                        .clickable(enabled = false) {},
                    contentAlignment = Alignment.Center
                ) {
                    GlassCard(
                        shape = RoundedCornerShape(24.dp),
                        strong = true,
                        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 22.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = DayColors.CyanPrimary)
                            Spacer(Modifier.height(14.dp))
                            Text(
                                state.busyMessage.ifBlank { "Working…" },
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }
        }
    }

    exportDocId?.let { id ->
        val doc = state.documents.firstOrNull { it.id == id }
        if (doc != null) {
            ExportPdfDialog(
                docTitle = doc.title,
                settings = state.settings,
                onDismiss = { exportDocId = null },
                onExport = { options, share, print -> vm.exportPdf(doc.id, options, share, print) }
            )
        }
    }
}

@Composable
private fun GlassBottomDock(
    currentRoute: AppRoute,
    onNavigate: (AppRoute) -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxWidth()) {
        GlassCard(
            shape = RoundedCornerShape(30.dp),
            strong = true,
            elevation = 14.dp,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .align(Alignment.BottomCenter)
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                DockItem(
                    icon = Icons.Rounded.Folder,
                    label = "Docs",
                    selected = currentRoute is AppRoute.Home,
                    onClick = { onNavigate(AppRoute.Home) },
                    modifier = Modifier.weight(1f)
                )
                DockItem(
                    icon = Icons.Rounded.Build,
                    label = "Tools",
                    selected = currentRoute is AppRoute.PdfTools,
                    onClick = { onNavigate(AppRoute.PdfTools) },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.weight(1f)) // Center hole for radiant Scan orb
                DockItem(
                    icon = Icons.Rounded.Draw,
                    label = "Sign",
                    selected = currentRoute is AppRoute.Signature,
                    onClick = { onNavigate(AppRoute.Signature()) },
                    modifier = Modifier.weight(1f)
                )
                DockItem(
                    icon = Icons.Rounded.Settings,
                    label = "Settings",
                    selected = currentRoute is AppRoute.Settings,
                    onClick = { onNavigate(AppRoute.Settings) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Elevated glowing cyan Scan Orb with gentle breathing halo
        val orbInf = rememberInfiniteTransition(label = "scanOrbPulse")
        val orbHalo by orbInf.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.12f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orbHaloScale"
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(bottom = 14.dp)
                .size(66.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(66.dp)
                    .graphicsLayer {
                        scaleX = orbHalo
                        scaleY = orbHalo
                    }
                    .clip(CircleShape)
                    .background(DayColors.CyanBright.copy(alpha = 0.24f))
            )
            Box(
                modifier = Modifier
                    .bouncyClickable(pressedScale = 0.90f, onClick = onScan)
                    .size(66.dp)
                    .shadow(
                        elevation = 16.dp,
                        shape = CircleShape,
                        ambientColor = Color(0x6600899D),
                        spotColor = Color(0x8800C2D1)
                    )
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(DayColors.CyanBright, DayColors.CyanPrimary)))
                    .border(2.5.dp, Color.White.copy(alpha = 0.92f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.DocumentScanner,
                    contentDescription = "Scan",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

@Composable
private fun DockItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint by animateColorAsState(
        if (selected) DayColors.CyanPrimary else DayColors.InkMuted,
        animationSpec = tween(220),
        label = "dockTint"
    )
    val pillBg by animateColorAsState(
        if (selected) DayColors.CyanContainer.copy(alpha = 0.85f) else Color.Transparent,
        animationSpec = tween(220),
        label = "dockPill"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .bouncyClickable(pressedScale = 0.92f, onClick = onClick)
            .clip(RoundedCornerShape(18.dp))
            .background(pillBg)
            .padding(vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(21.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
