package com.dayscanner.app.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.engine.FileFormatKind
import com.dayscanner.app.engine.ParsedFilePreview
import com.dayscanner.app.engine.ParsedSheet
import com.dayscanner.app.engine.ParsedSlide
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.FormatBadge
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors
import java.io.File

private val ALL_SUPPORTED_MIMES = arrayOf(
    "image/svg+xml",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.ms-excel",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-powerpoint",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/pdf",
    "text/csv",
    "text/tab-separated-values",
    "text/plain",
    "text/markdown",
    "application/json",
    "application/octet-stream",
    "*/*"
)

@Composable
fun UniversalFilesScreen(
    preview: ParsedFilePreview?,
    errorMessage: String? = null,
    onBack: () -> Unit,
    onOpenUri: (Uri) -> Unit,
    onImportPdf: (Uri) -> Unit,
    onClearPreview: () -> Unit,
    onConvertToDoc: (ParsedFilePreview) -> Unit,
    onExportPdf: (ParsedFilePreview) -> Unit,
    onExportSvgPng: (ParsedFilePreview, Boolean) -> Unit,
    onExportSheetCsv: (ParsedSheet, String) -> Unit,
    onSaveText: (String, String) -> Unit,
    onShareText: (String) -> Unit,
    onOpenEbookLibrary: () -> Unit = {},
    onOpenCodeStudio: () -> Unit = {},
    onOpenConverter: () -> Unit = {},
    onSaveEditedText: (ParsedFilePreview, String) -> Unit = { _, _ -> },
    onSaveEditedSheets: (ParsedFilePreview, List<ParsedSheet>) -> Unit = { _, _ -> },
    onSaveEditedDocx: (ParsedFilePreview, List<Pair<String, Boolean>>) -> Unit = { _, _ -> },
    onSaveEditedPptx: (ParsedFilePreview, List<ParsedSlide>) -> Unit = { _, _ -> }
) {
    val openAnyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { onOpenUri(it) } }

    val openPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { onImportPdf(it) } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))

        // Top header
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                onClick = {
                    if (preview != null) onClearPreview() else onBack()
                }
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (preview != null) preview.fileName else "Universal File Hub",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    preview?.summary ?: "Word · Excel · PowerPoint · SVG · CSV · TXT · PDF",
                    style = MaterialTheme.typography.labelMedium,
                    color = DayColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (preview != null) {
                GlassIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close file",
                    onClick = onClearPreview
                )
            } else {
                GlassIconButton(
                    icon = Icons.Rounded.FolderOpen,
                    contentDescription = "Open any file",
                    tint = DayColors.CyanPrimary,
                    onClick = { openAnyLauncher.launch(ALL_SUPPORTED_MIMES) }
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        AnimatedContent(
            targetState = preview,
            transitionSpec = {
                (fadeIn() + slideInVertically { it / 16 }) togetherWith
                    (fadeOut() + slideOutVertically { -it / 16 })
            },
            label = "fileHubSwap",
            modifier = Modifier.weight(1f)
        ) { active ->
            if (active == null) {
                FileHubPickerView(
                    errorMessage = errorMessage,
                    onOpenAny = { openAnyLauncher.launch(ALL_SUPPORTED_MIMES) },
                    onPickWord = {
                        openAnyLauncher.launch(
                            arrayOf(
                                "application/msword",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "application/octet-stream",
                                "*/*"
                            )
                        )
                    },
                    onPickExcel = {
                        openAnyLauncher.launch(
                            arrayOf(
                                "application/vnd.ms-excel",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "text/csv",
                                "text/tab-separated-values",
                                "application/octet-stream",
                                "*/*"
                            )
                        )
                    },
                    onPickPpt = {
                        openAnyLauncher.launch(
                            arrayOf(
                                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                "application/octet-stream",
                                "*/*"
                            )
                        )
                    },
                    onPickSvg = { openAnyLauncher.launch(arrayOf("image/svg+xml", "*/*")) },
                    onPickText = { openAnyLauncher.launch(arrayOf("text/*", "application/json", "*/*")) },
                    onPickPdf = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                    onOpenEbooks = onOpenEbookLibrary,
                    onOpenCodeStudio = onOpenCodeStudio,
                    onOpenConverter = onOpenConverter
                )
            } else {
                FilePreviewContent(
                    preview = active,
                    onConvertToDoc = { onConvertToDoc(active) },
                    onExportPdf = { onExportPdf(active) },
                    onExportSvgPng = { transparent -> onExportSvgPng(active, transparent) },
                    onExportSheetCsv = { sheet ->
                        onExportSheetCsv(sheet, active.fileName.substringBeforeLast('.'))
                    },
                    onSaveText = { onSaveText(active.fileName.substringBeforeLast('.'), active.plainText) },
                    onShareText = { onShareText(active.plainText) },
                    onSaveEditedText = { txt -> onSaveEditedText(active, txt) },
                    onSaveEditedSheets = { sh -> onSaveEditedSheets(active, sh) },
                    onSaveEditedDocx = { ps -> onSaveEditedDocx(active, ps) },
                    onSaveEditedPptx = { sl -> onSaveEditedPptx(active, sl) }
                )
            }
        }
    }
}

@Composable
private fun FileHubPickerView(
    errorMessage: String? = null,
    onOpenAny: () -> Unit,
    onPickWord: () -> Unit,
    onPickExcel: () -> Unit,
    onPickPpt: () -> Unit,
    onPickSvg: () -> Unit,
    onPickText: () -> Unit,
    onPickPdf: () -> Unit,
    onOpenEbooks: () -> Unit = {},
    onOpenCodeStudio: () -> Unit = {},
    onOpenConverter: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Error feedback banner when a file could not be parsed
        if (!errorMessage.isNullOrBlank()) {
            GlassCard(
                shape = RoundedCornerShape(18.dp),
                strong = true,
                elevation = 4.dp,
                contentPadding = PaddingValues(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FormatBadge("INFO", Color(0xFFDC2626))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF991B1B),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Hero banner
        GlassCard(
            shape = RoundedCornerShape(26.dp),
            strong = true,
            elevation = 10.dp,
            contentPadding = PaddingValues(18.dp),
            onClick = onOpenAny,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.linearGradient(listOf(DayColors.CyanBright, DayColors.CyanPrimary))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Open Any Document",
                        style = MaterialTheme.typography.titleLarge,
                        fontSize = 18.sp
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "Preview, convert to crisp PDF, import as editable pages, or export transparent vectors — 100% offline.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DayColors.InkMuted,
                        fontSize = 12.sp
                    )
                }
            }
        }

        CyanGradientButton(
            text = "Browse & Open File",
            icon = Icons.Rounded.FolderOpen,
            modifier = Modifier.fillMaxWidth(),
            onClick = onOpenAny
        )

        Spacer(Modifier.height(2.dp))
        Text(
            "Supported Formats",
            style = MaterialTheme.typography.titleMedium,
            color = DayColors.DeepTeal,
            modifier = Modifier.padding(start = 4.dp)
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            FormatHubTile(
                icon = Icons.Rounded.Description,
                title = "Word Doc",
                ext = "DOC · DOCX · RTF",
                subtitle = "Read, paginate to A4 PDF & import",
                accent = Color(0xFF2563EB),
                modifier = Modifier.weight(1f),
                onClick = onPickWord
            )
            FormatHubTile(
                icon = Icons.Rounded.TableChart,
                title = "Excel & CSV",
                ext = "XLS · XLSX · CSV",
                subtitle = "Multi-sheet grid, PDF & CSV export",
                accent = Color(0xFF059669),
                modifier = Modifier.weight(1f),
                onClick = onPickExcel
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            FormatHubTile(
                icon = Icons.Rounded.Slideshow,
                title = "PowerPoint",
                ext = "PPT · PPTX",
                subtitle = "16:9 slides, images & text extract",
                accent = Color(0xFFEA580C),
                modifier = Modifier.weight(1f),
                onClick = onPickPpt
            )
            FormatHubTile(
                icon = Icons.Rounded.Image,
                title = "Vector SVG",
                ext = "SVG",
                subtitle = "Ultra-crisp PNG, transparent & PDF",
                accent = Color(0xFF0D9488),
                modifier = Modifier.weight(1f),
                onClick = onPickSvg
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            FormatHubTile(
                icon = Icons.Rounded.TextSnippet,
                title = "Text & Notes",
                ext = "TXT · MD · JSON",
                subtitle = "Format cleanly to printable A4",
                accent = Color(0xFF4F46E5),
                modifier = Modifier.weight(1f),
                onClick = onPickText
            )
            FormatHubTile(
                icon = Icons.Rounded.PictureAsPdf,
                title = "PDF to Pages",
                ext = "PDF",
                subtitle = "Import PDF to edit, sign & reorder",
                accent = Color(0xFFDC2626),
                modifier = Modifier.weight(1f),
                onClick = onPickPdf
            )
        }

        // Featured eBook Reader card (EPUB & MOBI)
        GlassCard(
            shape = RoundedCornerShape(22.dp),
            strong = true,
            elevation = 6.dp,
            contentPadding = PaddingValues(14.dp),
            onClick = onOpenEbooks,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            Brush.linearGradient(listOf(Color(0xFF14B8A6), Color(0xFF4F46E5)))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = Color.White, modifier = Modifier.size(25.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("eBook Reader", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        FormatBadge("EPUB", Color(0xFF0D9488))
                        FormatBadge("MOBI", Color(0xFF4F46E5))
                    }
                    Text(
                        "Large books, HTML+JS, Paged/Scroll, highlights, underlines, bookmarks & 5 themes — offline.",
                        fontSize = 11.sp,
                        color = DayColors.InkMuted
                    )
                }
            }
        }

        // Featured Code Studio card (Offline IDE & Runner)
        GlassCard(
            shape = RoundedCornerShape(22.dp),
            strong = true,
            elevation = 6.dp,
            contentPadding = PaddingValues(14.dp),
            onClick = onOpenCodeStudio,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            Brush.linearGradient(listOf(Color(0xFF0284C7), Color(0xFF7C3AED)))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Code, null, tint = Color.White, modifier = Modifier.size(25.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Code Studio", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        FormatBadge("PY", Color(0xFF0284C7))
                        FormatBadge("JS", Color(0xFFD97706))
                        FormatBadge("SQL", Color(0xFF0D9488))
                        FormatBadge("C/C++/JAVA", Color(0xFF7C3AED))
                    }
                    Text(
                        "Offline code editor & runner for Python, JS, HTML, SQL, JSON + syntax editor for C, C++, Java, Kotlin & Shell.",
                        fontSize = 11.sp,
                        color = DayColors.InkMuted
                    )
                }
            }
        }

        // Featured Offline File Converter card
        GlassCard(
            shape = RoundedCornerShape(22.dp),
            strong = true,
            elevation = 6.dp,
            contentPadding = PaddingValues(14.dp),
            onClick = onOpenConverter,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(
                            Brush.linearGradient(listOf(DayColors.CyanBright, Color(0xFF059669)))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.SwapHoriz, null, tint = Color.White, modifier = Modifier.size(25.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("File Converter", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        FormatBadge("PDF", Color(0xFFDC2626))
                        FormatBadge("IMG", Color(0xFF0D9488))
                        FormatBadge("OFFICE", Color(0xFF2563EB))
                    }
                    Text(
                        "Convert Images, SVG, PDF, Word, Excel, CSV, JSON, PPT, HTML, MD, EPUB & MOBI — 100% offline.",
                        fontSize = 11.sp,
                        color = DayColors.InkMuted
                    )
                }
            }
        }

        GlassCard(
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FormatBadge("TIP", DayColors.CyanPrimary)
                Spacer(Modifier.width(10.dp))
                Text(
                    "Open any scanned doc and tap Share → Export as Word (.docx) to edit your scans in MS Word or Google Docs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DayColors.DeepTeal,
                    fontSize = 12.sp
                )
            }
        }
        Spacer(Modifier.height(100.dp))
    }
}

@Composable
private fun FormatHubTile(
    icon: ImageVector,
    title: String,
    ext: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    GlassCard(
        shape = RoundedCornerShape(22.dp),
        strong = true,
        elevation = 6.dp,
        contentPadding = PaddingValues(14.dp),
        onClick = onClick,
        modifier = modifier
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                }
                FormatBadge(ext, accent)
            }
            Text(title, style = MaterialTheme.typography.titleMedium, fontSize = 15.sp, maxLines = 1)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = DayColors.InkMuted,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FilePreviewContent(
    preview: ParsedFilePreview,
    onConvertToDoc: () -> Unit,
    onExportPdf: () -> Unit,
    onExportSvgPng: (Boolean) -> Unit,
    onExportSheetCsv: (ParsedSheet) -> Unit,
    onSaveText: () -> Unit,
    onShareText: () -> Unit,
    onSaveEditedText: (String) -> Unit = {},
    onSaveEditedSheets: (List<ParsedSheet>) -> Unit = {},
    onSaveEditedDocx: (List<Pair<String, Boolean>>) -> Unit = {},
    onSaveEditedPptx: (List<ParsedSlide>) -> Unit = {}
) {
    var activeSheetIdx by remember(preview.cachedPath) { mutableIntStateOf(0) }
    var darkChecker by remember { mutableStateOf(false) }
    var showEditor by remember(preview.cachedPath) { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Format badge row + quick actions
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            val accent = Color(android.graphics.Color.parseColor(preview.kind.accentHex))
            FormatBadge(preview.kind.label.uppercase(), accent)
            GlassChip("Edit", selected = true, icon = Icons.Rounded.Edit, onClick = { showEditor = true })
            GlassChip("Import to Docs", selected = false, icon = Icons.Rounded.AutoAwesome, onClick = onConvertToDoc)
            GlassChip("Export PDF", selected = false, icon = Icons.Rounded.PictureAsPdf, onClick = onExportPdf)
            if (preview.kind == FileFormatKind.SVG) {
                GlassChip("PNG (Clear)", selected = false, icon = Icons.Rounded.Download) { onExportSvgPng(true) }
                GlassChip("PNG (White)", selected = false, icon = Icons.Rounded.Image) { onExportSvgPng(false) }
                GlassChip(if (darkChecker) "Light BG" else "Dark BG", selected = darkChecker) { darkChecker = !darkChecker }
            }
            if ((preview.kind == FileFormatKind.XLSX || preview.kind == FileFormatKind.XLS || preview.kind == FileFormatKind.CSV) && preview.sheets.isNotEmpty()) {
                GlassChip("Export CSV", selected = false, icon = Icons.Rounded.Download) {
                    preview.sheets.getOrNull(activeSheetIdx)?.let(onExportSheetCsv)
                }
            }
            if (preview.plainText.isNotBlank()) {
                GlassChip("Save .txt", selected = false, icon = Icons.Rounded.Download, onClick = onSaveText)
                GlassChip("Share Text", selected = false, icon = Icons.Rounded.Share, onClick = onShareText)
            }
        }

        Spacer(Modifier.height(12.dp))

        // Main rich preview area — TRUE WYSIWYG rendered pages first!
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (preview.renderedPagePaths.isNotEmpty()) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 18.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(preview.renderedPagePaths.size) { idx ->
                        val path = preview.renderedPagePaths[idx]
                        val bmp = remember(path) {
                            File(path).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
                        }
                        GlassCard(
                            shape = RoundedCornerShape(16.dp),
                            strong = true,
                            elevation = 8.dp,
                            contentPadding = PaddingValues(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(Color.White)
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Page ${idx + 1}",
                                            contentScale = ContentScale.FillWidth,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(8.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xB3083344))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            "${idx + 1} / ${preview.renderedPagePaths.size}",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else when (preview.kind) {
                FileFormatKind.SVG -> {
                    val bmp = remember(preview.svgPreviewPath) {
                        preview.svgPreviewPath?.takeIf { File(it).exists() }?.let {
                            BitmapFactory.decodeFile(it)
                        }
                    }
                    GlassCard(
                        shape = RoundedCornerShape(24.dp),
                        strong = true,
                        contentPadding = PaddingValues(14.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (darkChecker) Color(0xFF0F172A) else Color(0xFFF4FAFC)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = preview.fileName,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(12.dp)
                                )
                            } else {
                                Text("Could not render SVG preview", color = DayColors.InkMuted)
                            }
                        }
                    }
                }

                FileFormatKind.DOCX, FileFormatKind.DOC, FileFormatKind.TEXT -> {
                    GlassCard(
                        shape = RoundedCornerShape(24.dp),
                        strong = true,
                        contentPadding = PaddingValues(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            items(preview.paragraphs) { (text, isHeading) ->
                                if (isHeading) {
                                    Text(
                                        text = text,
                                        color = DayColors.CyanPrimary,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        lineHeight = 23.sp
                                    )
                                } else {
                                    Text(
                                        text = text,
                                        color = DayColors.DeepTeal,
                                        fontSize = 14.sp,
                                        lineHeight = 21.sp
                                    )
                                }
                            }
                        }
                    }
                }

                FileFormatKind.XLSX, FileFormatKind.XLS, FileFormatKind.CSV -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (preview.sheets.size > 1) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(bottom = 8.dp)
                            ) {
                                preview.sheets.forEachIndexed { idx, s ->
                                    GlassChip(s.name, selected = idx == activeSheetIdx) {
                                        activeSheetIdx = idx
                                    }
                                }
                            }
                        }
                        val sheet = preview.sheets.getOrNull(activeSheetIdx)
                        GlassCard(
                            shape = RoundedCornerShape(22.dp),
                            strong = true,
                            contentPadding = PaddingValues(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (sheet == null || sheet.rows.isEmpty()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("Empty spreadsheet", color = DayColors.InkMuted)
                                }
                            } else {
                                val hScroll = rememberScrollState()
                                val cols = sheet.rows.maxOf { it.size }.coerceIn(1, 24)
                                val hasStyles = sheet.cellStyles.isNotEmpty()
                                val colDp = List(cols) { c ->
                                    val wChar = sheet.colWidths.getOrNull(c) ?: 14f
                                    (wChar * 9.5f).coerceIn(72f, 260f).dp
                                }
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .horizontalScroll(hScroll)
                                ) {
                                    items(sheet.rows.size) { rIdx ->
                                        val row = sheet.rows[rIdx]
                                        val isHeader = !hasStyles && rIdx == 0
                                        Row {
                                            // Row number gutter
                                            Box(
                                                modifier = Modifier
                                                    .width(38.dp)
                                                    .background(Color(0xFFF1F5F9))
                                                    .border(0.5.dp, Color(0xFFD5E5EA))
                                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    if (isHeader) "#" else "${rIdx + 1}",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = DayColors.InkMuted
                                                )
                                            }
                                            for (c in 0 until cols) {
                                                val st = sheet.cellStyles[rIdx to c]
                                                val cellBg = st?.bgColor?.let { Color(it) } ?: when {
                                                    isHeader -> DayColors.CyanPrimary
                                                    !hasStyles && rIdx % 2 == 1 -> Color(0xFFF0FAFC)
                                                    else -> Color.White
                                                }
                                                val cellFg = st?.textColor?.let { Color(it) } ?: when {
                                                    isHeader -> Color.White
                                                    else -> DayColors.DeepTeal
                                                }
                                                val boxAlign = when (st?.alignH) {
                                                    "center" -> Alignment.Center
                                                    "right" -> Alignment.CenterEnd
                                                    else -> Alignment.CenterStart
                                                }
                                                Box(
                                                    contentAlignment = boxAlign,
                                                    modifier = Modifier
                                                        .width(colDp[c])
                                                        .background(cellBg)
                                                        .border(0.5.dp, Color(0xFFD5E5EA))
                                                        .padding(horizontal = 8.dp, vertical = 8.dp)
                                                ) {
                                                    Text(
                                                        row.getOrNull(c).orEmpty(),
                                                        fontSize = (st?.sizeSp ?: 12f).sp,
                                                        fontWeight = if (st?.bold == true || isHeader) FontWeight.Bold else FontWeight.Normal,
                                                        color = cellFg,
                                                        maxLines = 3,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                FileFormatKind.PPTX, FileFormatKind.PPT -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 18.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(preview.slides, key = { it.index }) { slide ->
                            GlassCard(
                                shape = RoundedCornerShape(22.dp),
                                strong = true,
                                contentPadding = PaddingValues(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        FormatBadge("SLIDE ${slide.index}", Color(0xFFEA580C))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            slide.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    val slideImgs = slide.embeddedImagePaths.filter { File(it).exists() }
                                    if (slideImgs.size == 1) {
                                        val p = slideImgs.first()
                                        val img = remember(p) {
                                            BitmapFactory.Options().apply { inSampleSize = 2 }.let {
                                                BitmapFactory.decodeFile(p, it)
                                            }
                                        }
                                        if (img != null) {
                                            Image(
                                                bitmap = img.asImageBitmap(),
                                                contentDescription = null,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(16f / 9f)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(Color(0xFFF3F8FA))
                                            )
                                        }
                                    } else if (slideImgs.size > 1) {
                                        slideImgs.take(6).chunked(2).forEach { pair ->
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                pair.forEach { p ->
                                                    val img = remember(p) {
                                                        BitmapFactory.Options().apply { inSampleSize = 2 }.let {
                                                            BitmapFactory.decodeFile(p, it)
                                                        }
                                                    }
                                                    if (img != null) {
                                                        Image(
                                                            bitmap = img.asImageBitmap(),
                                                            contentDescription = null,
                                                            contentScale = ContentScale.Fit,
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .aspectRatio(4f / 3f)
                                                                .clip(RoundedCornerShape(12.dp))
                                                                .background(Color(0xFFF3F8FA))
                                                        )
                                                    }
                                                }
                                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                    slide.bullets.forEach { b ->
                                        Text(
                                            "• $b",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = DayColors.DeepTeal
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Preview unavailable", color = DayColors.InkMuted)
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }

    if (showEditor) {
        UniversalFileEditorDialog(
            preview = preview,
            activeSheetIdx = activeSheetIdx,
            onDismiss = { showEditor = false },
            onSaveText = { txt ->
                showEditor = false
                onSaveEditedText(txt)
            },
            onSaveSheets = { sh ->
                showEditor = false
                onSaveEditedSheets(sh)
            },
            onSaveDocx = { ps ->
                showEditor = false
                onSaveEditedDocx(ps)
            },
            onSavePptx = { sl ->
                showEditor = false
                onSaveEditedPptx(sl)
            }
        )
    }
}

@Composable
private fun UniversalFileEditorDialog(
    preview: ParsedFilePreview,
    activeSheetIdx: Int,
    onDismiss: () -> Unit,
    onSaveText: (String) -> Unit,
    onSaveSheets: (List<ParsedSheet>) -> Unit,
    onSaveDocx: (List<Pair<String, Boolean>>) -> Unit,
    onSavePptx: (List<ParsedSlide>) -> Unit
) {
    when (preview.kind) {
        FileFormatKind.SVG, FileFormatKind.TEXT -> {
            val initial = remember(preview.cachedPath) {
                if (preview.kind == FileFormatKind.SVG) {
                    runCatching { File(preview.cachedPath).readText(Charsets.UTF_8) }.getOrDefault(preview.plainText)
                } else {
                    preview.plainText
                }
            }
            var draft by remember(preview.cachedPath) { mutableStateOf(initial) }
            AlertDialog(
                onDismissRequest = onDismiss,
                shape = RoundedCornerShape(24.dp),
                title = { Text(if (preview.kind == FileFormatKind.SVG) "Edit SVG Source" else "Edit Text File") },
                text = {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.fillMaxWidth().height(320.dp),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                        label = { Text(preview.fileName) }
                    )
                },
                confirmButton = {
                    TextButton(onClick = { onSaveText(draft) }) {
                        Text(if (preview.kind == FileFormatKind.SVG) "Save & Render" else "Save File", color = DayColors.CyanPrimary)
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            )
        }

        FileFormatKind.XLSX, FileFormatKind.XLS, FileFormatKind.CSV -> {
            var sheetsDraft by remember(preview.cachedPath) {
                mutableStateOf(
                    preview.sheets.ifEmpty { listOf(ParsedSheet("Sheet1", listOf(listOf("", "")))) }
                        .map { s -> s.copy(rows = s.rows.map { it.toList() }.ifEmpty { listOf(listOf("")) }) }
                )
            }
            val safeIdx = activeSheetIdx.coerceIn(0, sheetsDraft.lastIndex)
            val sheet = sheetsDraft[safeIdx]
            var editCell by remember { mutableStateOf<Pair<Int, Int>?>(null) }
            var cellDraft by remember { mutableStateOf("") }

            fun updateCell(r: Int, c: Int, v: String) {
                sheetsDraft = sheetsDraft.mapIndexed { si, s ->
                    if (si != safeIdx) s else {
                        val newRows = s.rows.mapIndexed { ri, row ->
                            if (ri != r) row else row.mapIndexed { ci, old -> if (ci == c) v else old }
                        }
                        s.copy(rows = newRows)
                    }
                }
            }

            AlertDialog(
                onDismissRequest = onDismiss,
                shape = RoundedCornerShape(24.dp),
                title = { Text("Edit ${sheet.name}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassChip("+ Row", false, Icons.Rounded.Add) {
                                val cols = sheet.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 2
                                sheetsDraft = sheetsDraft.mapIndexed { si, s ->
                                    if (si != safeIdx) s else s.copy(rows = s.rows + listOf(List(cols) { "" }))
                                }
                            }
                            GlassChip("+ Col", false, Icons.Rounded.Add) {
                                sheetsDraft = sheetsDraft.mapIndexed { si, s ->
                                    if (si != safeIdx) s else s.copy(rows = s.rows.map { it + "" })
                                }
                            }
                        }
                        Text("Tap any cell to edit:", style = MaterialTheme.typography.labelMedium, color = DayColors.InkMuted)
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().height(260.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(sheet.rows.size.coerceAtMost(80)) { rIdx ->
                                val row = sheet.rows[rIdx]
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    row.forEachIndexed { cIdx, value ->
                                        Box(
                                            modifier = Modifier
                                                .width(96.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (rIdx == 0) DayColors.CyanContainer else Color(0x1800899D))
                                                .border(0.5.dp, DayColors.GlassHairline, RoundedCornerShape(8.dp))
                                                .clickable {
                                                    editCell = rIdx to cIdx
                                                    cellDraft = value
                                                }
                                                .padding(horizontal = 8.dp, vertical = 7.dp)
                                        ) {
                                            Text(
                                                value.ifBlank { "—" },
                                                fontSize = 11.sp,
                                                fontWeight = if (rIdx == 0) FontWeight.Bold else FontWeight.Normal,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = DayColors.DeepTeal
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { onSaveSheets(sheetsDraft) }) {
                        Text("Save .xlsx", color = DayColors.CyanPrimary, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            )

            editCell?.let { (r, c) ->
                AlertDialog(
                    onDismissRequest = { editCell = null },
                    title = { Text("Edit Cell R${r + 1}C${c + 1}") },
                    text = {
                        OutlinedTextField(
                            value = cellDraft,
                            onValueChange = { cellDraft = it },
                            singleLine = false,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            updateCell(r, c, cellDraft)
                            editCell = null
                        }) { Text("Apply", color = DayColors.CyanPrimary) }
                    },
                    dismissButton = {
                        TextButton(onClick = { editCell = null }) { Text("Cancel") }
                    }
                )
            }
        }

        FileFormatKind.DOCX, FileFormatKind.DOC -> {
            var paras by remember(preview.cachedPath) {
                val base = preview.paragraphs.ifEmpty {
                    preview.plainText.lines().filter { it.isNotBlank() }.map { it to false }
                }.ifEmpty { listOf("" to false) }
                mutableStateOf(base)
            }
            AlertDialog(
                onDismissRequest = onDismiss,
                shape = RoundedCornerShape(24.dp),
                title = { Text("Edit Word Document") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassChip("+ Paragraph", false, Icons.Rounded.Add) {
                            paras = paras + ("" to false)
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().height(290.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(paras.size) { idx ->
                                val (txt, isH) = paras[idx]
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0x1400899D))
                                        .padding(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        GlassChip(if (isH) "Heading" else "Body", selected = isH) {
                                            paras = paras.mapIndexed { i, p -> if (i == idx) p.copy(second = !p.second) else p }
                                        }
                                        if (paras.size > 1) {
                                            IconButton(onClick = { paras = paras.filterIndexed { i, _ -> i != idx } }) {
                                                Icon(Icons.Rounded.Delete, "Remove", tint = DayColors.Danger, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                    OutlinedTextField(
                                        value = txt,
                                        onValueChange = { v ->
                                            paras = paras.mapIndexed { i, p -> if (i == idx) p.copy(first = v) else p }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (isH) FontWeight.Bold else FontWeight.Normal
                                        ),
                                        maxLines = 5
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { onSaveDocx(paras) }) {
                        Text("Save .docx", color = DayColors.CyanPrimary, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            )
        }

        FileFormatKind.PPTX, FileFormatKind.PPT -> {
            var slidesDraft by remember(preview.cachedPath) {
                val base = preview.slides.ifEmpty {
                    listOf(ParsedSlide(1, preview.fileName.substringBeforeLast('.'), emptyList()))
                }
                mutableStateOf(base)
            }
            var activeIdx by remember { mutableIntStateOf(0) }
            val safeIdx = activeIdx.coerceIn(0, slidesDraft.lastIndex)
            val slide = slidesDraft[safeIdx]

            AlertDialog(
                onDismissRequest = onDismiss,
                shape = RoundedCornerShape(24.dp),
                title = { Text("Edit Presentation (${slidesDraft.size} slides)") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            slidesDraft.forEachIndexed { i, _ ->
                                GlassChip("S${i + 1}", selected = i == safeIdx) { activeIdx = i }
                            }
                            GlassChip("+ Slide", false, Icons.Rounded.Add) {
                                val next = ParsedSlide(slidesDraft.size + 1, "New Slide", listOf("Point 1"))
                                slidesDraft = slidesDraft + next
                                activeIdx = slidesDraft.lastIndex
                            }
                        }
                        OutlinedTextField(
                            value = slide.title,
                            onValueChange = { v ->
                                slidesDraft = slidesDraft.mapIndexed { i, s -> if (i == safeIdx) s.copy(title = v) else s }
                            },
                            label = { Text("Slide ${safeIdx + 1} Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = slide.bullets.joinToString("\n"),
                            onValueChange = { v ->
                                val lines = v.lines().map { it.trimStart('•', '-', ' ') }.filter { it.isNotBlank() }
                                slidesDraft = slidesDraft.mapIndexed { i, s -> if (i == safeIdx) s.copy(bullets = lines) else s }
                            },
                            label = { Text("Bullets (one per line)") },
                            modifier = Modifier.fillMaxWidth().height(170.dp)
                        )
                        if (slidesDraft.size > 1) {
                            TextButton(
                                onClick = {
                                    slidesDraft = slidesDraft.filterIndexed { i, _ -> i != safeIdx }
                                        .mapIndexed { i, s -> s.copy(index = i + 1) }
                                    activeIdx = (safeIdx - 1).coerceAtLeast(0)
                                }
                            ) {
                                Text("Delete This Slide", color = DayColors.Danger, fontSize = 12.sp)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { onSavePptx(slidesDraft) }) {
                        Text("Save .pptx", color = DayColors.CyanPrimary, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            )
        }

        else -> onDismiss()
    }
}
