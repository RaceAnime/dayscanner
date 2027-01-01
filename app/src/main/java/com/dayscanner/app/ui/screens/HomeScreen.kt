package com.dayscanner.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Portrait
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.data.ScanDocument
import com.dayscanner.app.data.SortOrder
import com.dayscanner.app.ui.AppRoute
import com.dayscanner.app.ui.MainUiState
import com.dayscanner.app.ui.components.FormatBadge
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.components.QuickActionOrb
import com.dayscanner.app.ui.theme.DayColors
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    state: MainUiState,
    docs: List<ScanDocument>,
    onScanClick: () -> Unit,
    onImportImagesClick: () -> Unit,
    onImportPdfClick: () -> Unit,
    onSearchChange: (String) -> Unit,
    onFolderSelect: (String) -> Unit,
    onAddFolder: (String) -> Unit,
    onSortChange: (SortOrder) -> Unit,
    onToggleGrid: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
    onToggleStar: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onDuplicate: (String) -> Unit,
    onQuickShare: (ScanDocument) -> Unit = {},
    onQuickCollage: (ScanDocument) -> Unit = {},
    onQuickPrint: (ScanDocument) -> Unit = {},
    onQuickMoveIdFolder: (ScanDocument) -> Unit = {},
    onMergeDocs: (List<String>, String, Boolean) -> Unit = { _, _, _ -> },
    onDeleteDocs: (Set<String>) -> Unit = {},
    onMoveDocsFolder: (Set<String>, String) -> Unit = { _, _ -> },
    onShareDocs: (List<String>, Boolean) -> Unit = { _, _ -> }
) {
    var showSortMenu by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var folderInput by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<ScanDocument?>(null) }
    var renameText by remember { mutableStateOf("") }

    // Long-press multi-select state (for merging, moving, or bulk deleting documents!)
    var selectMode by remember { mutableStateOf(false) }
    var selectedDocIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var showMergeDialog by remember { mutableStateOf(false) }
    var mergeTitle by remember { mutableStateOf("") }
    var mergeDeleteOriginals by remember { mutableStateOf(false) }
    var showBulkMoveDialog by remember { mutableStateOf(false) }
    var showBulkShareDialog by remember { mutableStateOf(false) }
    var confirmBulkDelete by remember { mutableStateOf(false) }

    fun toggleDocSelect(docId: String) {
        selectedDocIds = if (docId in selectedDocIds) selectedDocIds - docId else selectedDocIds + docId
        if (selectedDocIds.isEmpty()) selectMode = false
    }

    val allSelected = docs.isNotEmpty() && selectedDocIds.size == docs.size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp)
    ) {
        Spacer(Modifier.height(14.dp))

        // Header bar (adapts cleanly for multi-select merge mode!)
        if (selectMode) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                GlassIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Cancel selection",
                    onClick = {
                        selectMode = false
                        selectedDocIds = emptyList()
                    }
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${selectedDocIds.size} selected",
                        style = MaterialTheme.typography.headlineMedium,
                        fontSize = 21.sp
                    )
                    Text(
                        "Tap more docs to merge, move, or delete",
                        style = MaterialTheme.typography.labelMedium,
                        color = DayColors.InkMuted
                    )
                }
                GlassChip(if (allSelected) "None" else "All", selected = allSelected) {
                    selectedDocIds = if (allSelected) emptyList() else docs.map { it.id }
                    if (selectedDocIds.isEmpty()) selectMode = false
                }
            }
            Spacer(Modifier.height(10.dp))
            GlassCard(
                shape = RoundedCornerShape(20.dp),
                strong = true,
                elevation = 8.dp,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    QuickActionOrb(
                        icon = Icons.Rounded.Share,
                        label = "Share (${selectedDocIds.size})",
                        accent = DayColors.CyanPrimary,
                        containerColor = DayColors.CyanContainer,
                        modifier = Modifier.weight(1f),
                        onClick = { showBulkShareDialog = true }
                    )
                    QuickActionOrb(
                        icon = Icons.Rounded.MergeType,
                        label = "Merge",
                        accent = if (selectedDocIds.size >= 2) Color(0xFF0D9488) else DayColors.InkMuted,
                        containerColor = if (selectedDocIds.size >= 2) Color(0xFFCCFBF1) else Color(0xFFE5EEF0),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (selectedDocIds.size >= 2) {
                                val firstTitle = docs.firstOrNull { it.id == selectedDocIds.first() }?.title ?: "Documents"
                                mergeTitle = "Merged $firstTitle"
                                mergeDeleteOriginals = false
                                showMergeDialog = true
                            }
                        }
                    )
                    QuickActionOrb(
                        icon = Icons.Rounded.DriveFileMove,
                        label = "Folder",
                        accent = Color(0xFF0284C7),
                        containerColor = Color(0xFFE0F2FE),
                        modifier = Modifier.weight(1f),
                        onClick = { showBulkMoveDialog = true }
                    )
                    QuickActionOrb(
                        icon = Icons.Rounded.Delete,
                        label = "Delete",
                        accent = DayColors.Danger,
                        containerColor = DayColors.DangerSoft,
                        modifier = Modifier.weight(1f),
                        onClick = { confirmBulkDelete = true }
                    )
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(DayColors.CyanBright, DayColors.CyanPrimary))),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.DocumentScanner,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Dayscanner",
                    style = MaterialTheme.typography.headlineMedium,
                    fontSize = 23.sp
                )
                Text(
                    "${state.documents.size} document${if (state.documents.size == 1) "" else "s"} · Offline & private",
                    style = MaterialTheme.typography.labelMedium,
                    color = DayColors.InkMuted
                )
            }
            Box {
                GlassIconButton(
                    icon = Icons.Rounded.Sort,
                    contentDescription = "Sort",
                    onClick = { showSortMenu = true }
                )
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false }
                ) {
                    SortOrder.entries.forEach { order ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    order.label,
                                    fontWeight = if (order == state.settings.sortOrder) FontWeight.Bold else FontWeight.Normal,
                                    color = if (order == state.settings.sortOrder) DayColors.CyanPrimary else DayColors.DeepTeal
                                )
                            },
                            onClick = {
                                onSortChange(order)
                                showSortMenu = false
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            GlassIconButton(
                icon = if (state.settings.gridView) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView,
                contentDescription = "Toggle layout",
                onClick = onToggleGrid
            )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Frosted search bar
        GlassCard(
            shape = RoundedCornerShape(18.dp),
            strong = true,
            elevation = 6.dp,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = DayColors.CyanPrimary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (state.searchQuery.isEmpty()) {
                        Text(
                            "Search docs or OCR text…",
                            color = DayColors.InkMuted,
                            fontSize = 14.sp
                        )
                    }
                    BasicTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = DayColors.DeepTeal),
                        cursorBrush = SolidColor(DayColors.CyanPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (state.searchQuery.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Clear",
                        tint = DayColors.InkMuted,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { onSearchChange("") }
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Quick action glass card
        GlassCard(
            shape = RoundedCornerShape(24.dp),
            elevation = 8.dp,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    QuickActionOrb(
                        icon = Icons.Rounded.DocumentScanner,
                        label = "Scan",
                        accent = DayColors.CyanPrimary,
                        containerColor = Color(0xFFD6F4F9),
                        modifier = Modifier.weight(1f),
                        onClick = onScanClick
                    )
                    QuickActionOrb(
                        icon = Icons.Rounded.Image,
                        label = "Import",
                        accent = Color(0xFF0284C7),
                        containerColor = Color(0xFFE0F2FE),
                        modifier = Modifier.weight(1f),
                        onClick = onImportImagesClick
                    )
                    QuickActionOrb(
                        icon = Icons.Rounded.Badge,
                        label = "ID Card",
                        accent = Color(0xFF0D9488),
                        containerColor = Color(0xFFCCFBF1),
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(AppRoute.IdCardOrCollage(isIdCard = true)) }
                    )
                    QuickActionOrb(
                        icon = Icons.Rounded.Dashboard,
                        label = "Collage",
                        accent = Color(0xFF4F46E5),
                        containerColor = Color(0xFFE0E7FF),
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(AppRoute.IdCardOrCollage(isIdCard = false)) }
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    QuickActionOrb(
                        icon = Icons.Rounded.PictureAsPdf,
                        label = "Import PDF",
                        accent = Color(0xFF0E7490),
                        containerColor = Color(0xFFCFFAFE),
                        modifier = Modifier.weight(1f),
                        onClick = onImportPdfClick
                    )
                    QuickActionOrb(
                        icon = Icons.Rounded.MergeType,
                        label = "PDF Tools",
                        accent = Color(0xFF0369A1),
                        containerColor = Color(0xFFE0F2FE),
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(AppRoute.PdfTools) }
                    )
                    QuickActionOrb(
                        icon = Icons.Rounded.Draw,
                        label = "Sign",
                        accent = Color(0xFF0F766E),
                        containerColor = Color(0xFFCCFBF1),
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(AppRoute.Signature()) }
                    )
                    QuickActionOrb(
                        icon = Icons.Rounded.Portrait,
                        label = "Passport",
                        accent = Color(0xFF00899D),
                        containerColor = Color(0xFFD7F4F8),
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(AppRoute.PassportStudio) }
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Universal File Hub glass banner
        GlassCard(
            shape = RoundedCornerShape(20.dp),
            strong = true,
            elevation = 6.dp,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
            onClick = { onNavigate(AppRoute.FileHub) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(
                            Brush.linearGradient(listOf(Color(0xFF0EA5E9), DayColors.CyanPrimary))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = Color.White, modifier = Modifier.size(21.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Universal File Hub",
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        FormatBadge("DOC", Color(0xFF2563EB))
                        FormatBadge("DOCX", Color(0xFF2563EB))
                        FormatBadge("XLS", Color(0xFF059669))
                        FormatBadge("XLSX", Color(0xFF059669))
                        FormatBadge("PPT", Color(0xFFEA580C))
                        FormatBadge("PPTX", Color(0xFFEA580C))
                        FormatBadge("SVG", Color(0xFF0D9488))
                        FormatBadge("CSV", Color(0xFF10B981))
                        FormatBadge("TXT", Color(0xFF4F46E5))
                        FormatBadge("EPUB", Color(0xFF0D9488))
                        FormatBadge("MOBI", Color(0xFF4F46E5))
                    }
                }
                Spacer(Modifier.width(6.dp))
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowForwardIos,
                    contentDescription = "Open File Hub",
                    tint = DayColors.CyanPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Folder chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassChip("All", selected = state.selectedFolder == "All") { onFolderSelect("All") }
            GlassChip(
                "Starred",
                selected = state.selectedFolder == "Starred",
                icon = Icons.Rounded.Star
            ) { onFolderSelect("Starred") }
            state.settings.customFolders.forEach { folder ->
                GlassChip(folder, selected = state.selectedFolder == folder) { onFolderSelect(folder) }
            }
            GlassChip(
                "Folder",
                selected = false,
                icon = Icons.Rounded.Add
            ) {
                folderInput = ""
                showNewFolder = true
            }
        }

        Spacer(Modifier.height(10.dp))

        // Recents quick-action strip directly under latest doc (1-tap Share / Collage / Print / ID Folder)
        val latestDoc = docs.firstOrNull()
        if (latestDoc != null && state.searchQuery.isBlank()) {
            GlassCard(
                shape = RoundedCornerShape(18.dp),
                strong = true,
                elevation = 4.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Latest: ${latestDoc.title}",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${latestDoc.pages.size}p",
                            style = MaterialTheme.typography.labelMedium,
                            color = DayColors.CyanPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GlassChip("Share", selected = false) { onQuickShare(latestDoc) }
                        GlassChip("Collage", selected = false) { onQuickCollage(latestDoc) }
                        GlassChip("Print A4", selected = false) { onQuickPrint(latestDoc) }
                        GlassChip("Add to ID Folder", selected = false) { onQuickMoveIdFolder(latestDoc) }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // Documents list / grid
        if (docs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = 96.dp),
                contentAlignment = Alignment.Center
            ) {
                GlassCard(
                    shape = RoundedCornerShape(26.dp),
                    contentPadding = PaddingValues(28.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(DayColors.CyanContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.DocumentScanner,
                                contentDescription = null,
                                tint = DayColors.CyanPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            if (state.searchQuery.isNotBlank()) "No matching documents" else "Ready to scan",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Tap the cyan Scan button below to capture notes, receipts, books, or ID cards with auto edge detection.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DayColors.InkMuted
                        )
                    }
                }
            }
        } else if (state.settings.gridView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 110.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(docs, key = { it.id }) { doc ->
                    val isSelected = doc.id in selectedDocIds
                    DocumentGridCard(
                        doc = doc,
                        selectMode = selectMode,
                        selected = isSelected,
                        onOpen = {
                            if (selectMode) toggleDocSelect(doc.id)
                            else onNavigate(AppRoute.DocDetail(doc.id))
                        },
                        onLongPress = {
                            if (!selectMode) {
                                selectMode = true
                                selectedDocIds = listOf(doc.id)
                            } else {
                                toggleDocSelect(doc.id)
                            }
                        },
                        onToggleStar = { onToggleStar(doc.id) },
                        onRename = {
                            renameTarget = doc
                            renameText = doc.title
                        },
                        onDuplicate = { onDuplicate(doc.id) },
                        onDelete = { onDelete(doc.id) }
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 110.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(docs, key = { it.id }) { doc ->
                    val isSelected = doc.id in selectedDocIds
                    DocumentListCard(
                        doc = doc,
                        selectMode = selectMode,
                        selected = isSelected,
                        onOpen = {
                            if (selectMode) toggleDocSelect(doc.id)
                            else onNavigate(AppRoute.DocDetail(doc.id))
                        },
                        onLongPress = {
                            if (!selectMode) {
                                selectMode = true
                                selectedDocIds = listOf(doc.id)
                            } else {
                                toggleDocSelect(doc.id)
                            }
                        },
                        onToggleStar = { onToggleStar(doc.id) },
                        onRename = {
                            renameTarget = doc
                            renameText = doc.title
                        },
                        onDuplicate = { onDuplicate(doc.id) },
                        onDelete = { onDelete(doc.id) }
                    )
                }
            }
        }
    }

    if (showNewFolder) {
        AlertDialog(
            onDismissRequest = { showNewFolder = false },
            title = { Text("New Folder") },
            text = {
                OutlinedTextField(
                    value = folderInput,
                    onValueChange = { folderInput = it },
                    label = { Text("Folder name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onAddFolder(folderInput)
                    showNewFolder = false
                }) { Text("Create", color = DayColors.CyanPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolder = false }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Document") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRename(target.id, renameText)
                    renameTarget = null
                }) { Text("Save", color = DayColors.CyanPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    if (showMergeDialog) {
        val totalPages = selectedDocIds.sumOf { id -> docs.firstOrNull { it.id == id }?.pages?.size ?: 0 }
        AlertDialog(
            onDismissRequest = { showMergeDialog = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Merge ${selectedDocIds.size} Documents") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Combines $totalPages pages in the order you selected them.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DayColors.InkMuted
                    )
                    OutlinedTextField(
                        value = mergeTitle,
                        onValueChange = { mergeTitle = it },
                        label = { Text("Merged document name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Delete originals after merging",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = mergeDeleteOriginals,
                            onCheckedChange = { mergeDeleteOriginals = it }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ids = selectedDocIds
                    val title = mergeTitle
                    val drop = mergeDeleteOriginals
                    showMergeDialog = false
                    selectMode = false
                    selectedDocIds = emptyList()
                    onMergeDocs(ids, title, drop)
                }) { Text("Merge", color = DayColors.CyanPrimary, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showMergeDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showBulkMoveDialog) {
        AlertDialog(
            onDismissRequest = { showBulkMoveDialog = false },
            title = { Text("Move ${selectedDocIds.size} Doc(s) to Folder") },
            text = {
                Column {
                    state.settings.customFolders.forEach { folder ->
                        TextButton(
                            onClick = {
                                val ids = selectedDocIds.toSet()
                                showBulkMoveDialog = false
                                selectMode = false
                                selectedDocIds = emptyList()
                                onMoveDocsFolder(ids, folder)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(folder, color = DayColors.DeepTeal) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBulkMoveDialog = false }) { Text("Close") } }
        )
    }

    if (showBulkShareDialog) {
        AlertDialog(
            onDismissRequest = { showBulkShareDialog = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Share ${selectedDocIds.size} Document(s)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Choose how to export and share locally via the system share sheet:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    GlassChip("Share Separate PDFs (${selectedDocIds.size})", true, Icons.Rounded.Share) {
                        val ids = selectedDocIds
                        showBulkShareDialog = false
                        selectMode = false
                        selectedDocIds = emptyList()
                        onShareDocs(ids, false)
                    }
                    if (selectedDocIds.size >= 2) {
                        GlassChip("Merge into 1 PDF & Share", false, Icons.Rounded.MergeType) {
                            val ids = selectedDocIds
                            showBulkShareDialog = false
                            selectMode = false
                            selectedDocIds = emptyList()
                            onShareDocs(ids, true)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBulkShareDialog = false }) { Text("Cancel") } }
        )
    }

    if (confirmBulkDelete) {
        AlertDialog(
            onDismissRequest = { confirmBulkDelete = false },
            title = { Text("Delete ${selectedDocIds.size} Documents?") },
            text = { Text("This permanently deletes the selected documents and all their pages.") },
            confirmButton = {
                TextButton(onClick = {
                    val ids = selectedDocIds.toSet()
                    confirmBulkDelete = false
                    selectMode = false
                    selectedDocIds = emptyList()
                    onDeleteDocs(ids)
                }) { Text("Delete", color = DayColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmBulkDelete = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentGridCard(
    doc: ScanDocument,
    selectMode: Boolean = false,
    selected: Boolean = false,
    onOpen: () -> Unit,
    onLongPress: () -> Unit = {},
    onToggleStar: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val thumbPath = doc.pages.firstOrNull()?.processedPath
    val bmp = remember(thumbPath) {
        thumbPath?.takeIf { File(it).exists() }?.let {
            BitmapFactory.Options().apply { inSampleSize = 4 }.let { opts ->
                BitmapFactory.decodeFile(it, opts)
            }
        }
    }
    val dateText = remember(doc.updatedAt) {
        SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(doc.updatedAt))
    }

    GlassCard(
        shape = RoundedCornerShape(20.dp),
        strong = true,
        elevation = if (selected) 10.dp else 6.dp,
        contentPadding = PaddingValues(8.dp),
        modifier = Modifier
            .then(
                if (selected) Modifier.border(2.5.dp, DayColors.CyanPrimary, RoundedCornerShape(20.dp))
                else Modifier
            )
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.78f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFFE7F2F5))
                    .border(1.dp, Color.White, RoundedCornerShape(14.dp))
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = doc.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                // Page count badge
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(DayColors.DeepTeal.copy(alpha = 0.72f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        "${doc.pages.size}p",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                // Star pill or multi-select checkmark
                if (selectMode) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (selected) DayColors.CyanPrimary else Color.White.copy(alpha = 0.85f))
                            .border(1.5.dp, if (selected) Color.White else DayColors.InkMuted, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(Icons.Rounded.CheckCircle, "Selected", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.85f))
                            .clickable { onToggleStar() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (doc.starred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = "Star",
                            tint = if (doc.starred) Color(0xFFF59E0B) else DayColors.InkMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (doc.combinedOcrText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(DayColors.CyanPrimary.copy(alpha = 0.88f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("OCR", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        doc.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "$dateText · ${doc.folder}",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = "Options",
                        tint = DayColors.InkMuted,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { menuOpen = true }
                    )
                    DocOptionsMenu(
                        expanded = menuOpen,
                        onDismiss = { menuOpen = false },
                        onRename = onRename,
                        onDuplicate = onDuplicate,
                        onDelete = onDelete
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentListCard(
    doc: ScanDocument,
    selectMode: Boolean = false,
    selected: Boolean = false,
    onOpen: () -> Unit,
    onLongPress: () -> Unit = {},
    onToggleStar: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val thumbPath = doc.pages.firstOrNull()?.processedPath
    val bmp = remember(thumbPath) {
        thumbPath?.takeIf { File(it).exists() }?.let {
            BitmapFactory.Options().apply { inSampleSize = 6 }.let { opts ->
                BitmapFactory.decodeFile(it, opts)
            }
        }
    }
    val dateText = remember(doc.updatedAt) {
        SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(doc.updatedAt))
    }

    GlassCard(
        shape = RoundedCornerShape(20.dp),
        strong = true,
        elevation = if (selected) 8.dp else 4.dp,
        contentPadding = PaddingValues(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (selected) Modifier.border(2.5.dp, DayColors.CyanPrimary, RoundedCornerShape(20.dp))
                else Modifier
            )
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selectMode) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (selected) DayColors.CyanPrimary else Color.White.copy(alpha = 0.85f))
                        .border(1.5.dp, if (selected) DayColors.CyanPrimary else DayColors.InkMuted, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Icon(Icons.Rounded.CheckCircle, "Selected", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.width(10.dp))
            }
            Box(
                modifier = Modifier
                    .size(width = 56.dp, height = 72.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFE7F2F5))
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = doc.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    doc.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "$dateText · ${doc.pages.size} page${if (doc.pages.size == 1) "" else "s"} · ${doc.folder}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                if (doc.starred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                contentDescription = "Star",
                tint = if (doc.starred) Color(0xFFF59E0B) else DayColors.InkMuted,
                modifier = Modifier
                    .size(22.dp)
                    .clickable { onToggleStar() }
            )
            Spacer(Modifier.width(6.dp))
            Box {
                Icon(
                    Icons.Rounded.MoreVert,
                    contentDescription = "More",
                    tint = DayColors.InkMuted,
                    modifier = Modifier
                        .size(22.dp)
                        .clickable { menuOpen = true }
                )
                DocOptionsMenu(
                    expanded = menuOpen,
                    onDismiss = { menuOpen = false },
                    onRename = onRename,
                    onDuplicate = onDuplicate,
                    onDelete = onDelete
                )
            }
        }
    }
}

@Composable
private fun DocOptionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("Rename") },
            leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
            onClick = { onDismiss(); onRename() }
        )
        DropdownMenuItem(
            text = { Text("Duplicate") },
            leadingIcon = { Icon(Icons.Rounded.Dashboard, null) },
            onClick = { onDismiss(); onDuplicate() }
        )
        DropdownMenuItem(
            text = { Text("Delete", color = DayColors.Danger) },
            leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = DayColors.Danger) },
            onClick = { onDismiss(); onDelete() }
        )
    }
}
