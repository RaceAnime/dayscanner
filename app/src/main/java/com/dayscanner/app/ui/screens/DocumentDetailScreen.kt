package com.dayscanner.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CropRotate
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.data.DocFilter
import com.dayscanner.app.data.ScanDocument
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.components.QuickActionOrb
import com.dayscanner.app.ui.theme.DayColors
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun DocumentDetailScreen(
    doc: ScanDocument,
    folders: List<String>,
    onBack: () -> Unit,
    onAddPageScan: () -> Unit,
    onEditPage: (String) -> Unit,
    onOcrPage: (String) -> Unit,
    onSignPage: (String) -> Unit,
    onRotatePage: (String) -> Unit,
    onDeletePage: (String) -> Unit,
    onMovePage: (Int, Int) -> Unit,
    onApplyFilterAll: (DocFilter) -> Unit,
    onRename: (String) -> Unit,
    onMoveFolder: (String) -> Unit,
    onExportPdf: () -> Unit,
    onShareImages: () -> Unit,
    onPrint: () -> Unit,
    onDeleteDoc: () -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { doc.pages.size.coerceAtLeast(1) })
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var renameText by remember(doc.title) { mutableStateOf(doc.title) }
    var showMoveFolder by remember { mutableStateOf(false) }
    var showFilterAll by remember { mutableStateOf(false) }
    var confirmDeleteDoc by remember { mutableStateOf(false) }

    val currentIdx = pagerState.currentPage.coerceIn(0, (doc.pages.size - 1).coerceAtLeast(0))
    val currentPage = doc.pages.getOrNull(currentIdx)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))

        // Top bar
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f).clickable { showRename = true }) {
                Text(
                    doc.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "Page ${currentIdx + 1} of ${doc.pages.size} · ${doc.folder}",
                    style = MaterialTheme.typography.labelMedium,
                    color = DayColors.InkMuted
                )
            }
            GlassIconButton(Icons.Rounded.PictureAsPdf, "Export PDF", tint = DayColors.CyanPrimary, onClick = onExportPdf)
            Spacer(Modifier.width(6.dp))
            Box {
                GlassIconButton(Icons.Rounded.MoreVert, "More", onClick = { menuOpen = true })
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                        onClick = { menuOpen = false; showRename = true }
                    )
                    DropdownMenuItem(
                        text = { Text("Move to Folder") },
                        leadingIcon = { Icon(Icons.Rounded.DriveFileMove, null) },
                        onClick = { menuOpen = false; showMoveFolder = true }
                    )
                    DropdownMenuItem(
                        text = { Text("Apply Filter to All") },
                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null) },
                        onClick = { menuOpen = false; showFilterAll = true }
                    )
                    DropdownMenuItem(
                        text = { Text("Share as Images") },
                        leadingIcon = { Icon(Icons.Rounded.Share, null) },
                        onClick = { menuOpen = false; onShareImages() }
                    )
                    DropdownMenuItem(
                        text = { Text("Print (A4)") },
                        leadingIcon = { Icon(Icons.Rounded.Print, null) },
                        onClick = { menuOpen = false; onPrint() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete Document", color = DayColors.Danger) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = DayColors.Danger) },
                        onClick = { menuOpen = false; confirmDeleteDoc = true }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Main swipeable page viewer
        GlassCard(
            shape = RoundedCornerShape(24.dp),
            strong = true,
            elevation = 10.dp,
            contentPadding = PaddingValues(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { idx ->
                val page = doc.pages.getOrNull(idx)
                val bmp = remember(page?.processedPath) {
                    page?.processedPath?.takeIf { File(it).exists() }?.let { path ->
                        BitmapFactory.Options().apply { inSampleSize = 1 }.let {
                            BitmapFactory.decodeFile(path, it)
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFFF6FAFB)),
                    contentAlignment = Alignment.Center
                ) {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Page ${idx + 1}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Thumbnail strip + reorder
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                itemsIndexed(doc.pages, key = { _, p -> p.id }) { idx, p ->
                    val selected = idx == currentIdx
                    val tb = remember(p.processedPath) {
                        BitmapFactory.Options().apply { inSampleSize = 6 }.let {
                            BitmapFactory.decodeFile(p.processedPath, it)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(width = 50.dp, height = 64.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) DayColors.CyanPrimary else Color.White,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { scope.launch { pagerState.animateScrollToPage(idx) } }
                    ) {
                        if (tb != null) {
                            Image(
                                bitmap = tb.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(DayColors.DeepTeal.copy(alpha = 0.65f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("${idx + 1}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            if (doc.pages.size > 1) {
                GlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Move page left",
                    modifier = Modifier.size(36.dp),
                    onClick = {
                        if (currentIdx > 0) {
                            onMovePage(currentIdx, -1)
                            scope.launch { pagerState.scrollToPage(currentIdx - 1) }
                        }
                    }
                )
                Spacer(Modifier.width(4.dp))
                GlassIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Move page right",
                    modifier = Modifier.size(36.dp),
                    onClick = {
                        if (currentIdx < doc.pages.lastIndex) {
                            onMovePage(currentIdx, 1)
                            scope.launch { pagerState.scrollToPage(currentIdx + 1) }
                        }
                    }
                )
                Spacer(Modifier.width(4.dp))
            }
            GlassIconButton(
                icon = Icons.Rounded.AddAPhoto,
                contentDescription = "Add page",
                tint = DayColors.CyanPrimary,
                modifier = Modifier.size(40.dp),
                onClick = onAddPageScan
            )
        }

        Spacer(Modifier.height(10.dp))

        // Bottom frosted toolbar
        GlassCard(
            shape = RoundedCornerShape(24.dp),
            strong = true,
            elevation = 10.dp,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                QuickActionOrb(
                    icon = Icons.Rounded.CropRotate,
                    label = "Edit",
                    modifier = Modifier.weight(1f),
                    onClick = { currentPage?.let { onEditPage(it.id) } }
                )
                QuickActionOrb(
                    icon = Icons.Rounded.RotateRight,
                    label = "Rotate",
                    accent = Color(0xFF0284C7),
                    containerColor = Color(0xFFE0F2FE),
                    modifier = Modifier.weight(1f),
                    onClick = { currentPage?.let { onRotatePage(it.id) } }
                )
                QuickActionOrb(
                    icon = Icons.Rounded.TextFields,
                    label = "OCR",
                    accent = Color(0xFF0D9488),
                    containerColor = Color(0xFFCCFBF1),
                    modifier = Modifier.weight(1f),
                    onClick = { currentPage?.let { onOcrPage(it.id) } }
                )
                QuickActionOrb(
                    icon = Icons.Rounded.Draw,
                    label = "Sign",
                    accent = Color(0xFF4F46E5),
                    containerColor = Color(0xFFE0E7FF),
                    modifier = Modifier.weight(1f),
                    onClick = { currentPage?.let { onSignPage(it.id) } }
                )
                QuickActionOrb(
                    icon = Icons.Rounded.Delete,
                    label = "Remove",
                    accent = DayColors.Danger,
                    containerColor = DayColors.DangerSoft,
                    modifier = Modifier.weight(1f),
                    onClick = { currentPage?.let { onDeletePage(it.id) } }
                )
            }
        }
        Spacer(Modifier.height(14.dp))
    }

    if (showRename) {
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Rename Document") },
            text = { OutlinedTextField(renameText, { renameText = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { onRename(renameText); showRename = false }) {
                    Text("Save", color = DayColors.CyanPrimary)
                }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Cancel") } }
        )
    }

    if (showMoveFolder) {
        AlertDialog(
            onDismissRequest = { showMoveFolder = false },
            title = { Text("Move to Folder") },
            text = {
                Column {
                    folders.forEach { f ->
                        TextButton(
                            onClick = { onMoveFolder(f); showMoveFolder = false },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(f, color = if (f == doc.folder) DayColors.CyanPrimary else DayColors.DeepTeal)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMoveFolder = false }) { Text("Close") } }
        )
    }

    if (showFilterAll) {
        AlertDialog(
            onDismissRequest = { showFilterAll = false },
            title = { Text("Apply Filter to All Pages") },
            text = {
                Column {
                    DocFilter.entries.forEach { flt ->
                        TextButton(
                            onClick = { onApplyFilterAll(flt); showFilterAll = false },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(flt.label, color = DayColors.DeepTeal) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFilterAll = false }) { Text("Cancel") } }
        )
    }

    if (confirmDeleteDoc) {
        AlertDialog(
            onDismissRequest = { confirmDeleteDoc = false },
            title = { Text("Delete \"${doc.title}\"?") },
            text = { Text("This permanently deletes all ${doc.pages.size} page(s) from Dayscanner.") },
            confirmButton = {
                TextButton(onClick = { confirmDeleteDoc = false; onDeleteDoc() }) {
                    Text("Delete", color = DayColors.Danger)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteDoc = false }) { Text("Cancel") } }
        )
    }
}
