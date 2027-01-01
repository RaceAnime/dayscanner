package com.dayscanner.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropRotate
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FirstPage
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LastPage
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material.icons.rounded.ViewCarousel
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayscanner.app.data.DocFilter
import com.dayscanner.app.data.ScanDocument
import com.dayscanner.app.engine.ImageProcessor
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.components.QuickActionOrb
import com.dayscanner.app.ui.theme.DayColors
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocumentDetailScreen(
    doc: ScanDocument,
    allDocuments: List<ScanDocument> = emptyList(),
    folders: List<String>,
    onBack: () -> Unit,
    onAddPageScan: () -> Unit,
    onEditPage: (String) -> Unit,
    onAnnotatePage: (String) -> Unit = {},
    onOcrPage: (String) -> Unit,
    onSignPage: (String) -> Unit,
    onRotatePage: (String) -> Unit,
    onDeletePage: (String) -> Unit,
    onDeletePages: (Set<String>) -> Unit,
    onMovePage: (Int, Int) -> Unit,
    onMoveSelectedTo: (Set<String>, Int) -> Unit,
    onShiftSelected: (Set<String>, String) -> Unit,
    onTransferPagesToDoc: (Set<String>, String?, String?, Boolean) -> Unit = { _, _, _, _ -> },
    onSplitOddEven: (Boolean, String) -> Unit,
    onBatchTransform: (Set<String>, DocFilter?, Int, Boolean, Boolean, Boolean) -> Unit,
    onOpenCollage: (List<String>) -> Unit,
    onRename: (String) -> Unit,
    onMoveFolder: (String) -> Unit,
    onExportPdf: () -> Unit,
    onExportDocx: () -> Unit = {},
    onExportTxt: () -> Unit = {},
    onShareImages: (Set<String>) -> Unit,
    onShareLongImage: (Set<String>) -> Unit,
    onExportSeparatePdfs: (Set<String>) -> Unit,
    onSaveToGallery: (Set<String>) -> Unit,
    onPrint: () -> Unit,
    onDeleteDoc: () -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { doc.pages.size.coerceAtLeast(1) })
    val scope = rememberCoroutineScope()
    var gridMode by remember { mutableStateOf(doc.pages.size >= 4) }
    var selectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var menuOpen by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var renameText by remember(doc.title) { mutableStateOf(doc.title) }
    var showMoveFolder by remember { mutableStateOf(false) }
    var showTransferDialog by remember { mutableStateOf(false) }
    var transferMoveMode by remember { mutableStateOf(true) }
    var transferPageIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var transferNewDocTitle by remember { mutableStateOf("") }
    var showBatchEdit by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var showBookSplit by remember { mutableStateOf(false) }
    var reverseEven by remember { mutableStateOf(true) }
    var confirmDeleteDoc by remember { mutableStateOf(false) }

    val gridState = rememberLazyGridState()
    var draggingPageId by remember { mutableStateOf<String?>(null) }
    var dragFinger by remember { mutableStateOf(Offset.Zero) }
    var dropTargetIdx by remember { mutableIntStateOf(-1) }

    val currentIdx = pagerState.currentPage.coerceIn(0, (doc.pages.size - 1).coerceAtLeast(0))
    val currentPage = doc.pages.getOrNull(currentIdx)
    val allSelected = doc.pages.isNotEmpty() && selectedIds.size == doc.pages.size
    var pageZoomActive by remember { mutableStateOf(false) }

    fun toggleSelect(pageId: String) {
        selectedIds = if (pageId in selectedIds) selectedIds - pageId else selectedIds + pageId
        if (selectedIds.isEmpty()) selectMode = false
    }

    fun targetPagePaths(): List<String> =
        if (selectedIds.isNotEmpty()) doc.pages.filter { it.id in selectedIds }.map { it.processedPath }
        else doc.pages.map { it.processedPath }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))

        // Top bar (adapts cleanly for multi-select mode!)
        if (selectMode) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                GlassIconButton(Icons.Rounded.Close, "Cancel selection") {
                    selectMode = false
                    selectedIds = emptySet()
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "${selectedIds.size} selected",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                GlassChip(if (allSelected) "Deselect All" else "Select All", selected = allSelected) {
                    selectedIds = if (allSelected) emptySet() else doc.pages.map { it.id }.toSet()
                }
            }
        } else {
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
                        "${doc.pages.size} page${if (doc.pages.size == 1) "" else "s"} · ${doc.folder}",
                        style = MaterialTheme.typography.labelMedium,
                        color = DayColors.InkMuted
                    )
                }
                GlassIconButton(
                    icon = if (gridMode) Icons.Rounded.ViewCarousel else Icons.Rounded.GridView,
                    contentDescription = "Toggle grid",
                    onClick = { gridMode = !gridMode }
                )
                Spacer(Modifier.width(6.dp))
                GlassIconButton(
                    icon = Icons.Rounded.Share,
                    contentDescription = "Share options",
                    tint = DayColors.CyanPrimary,
                    onClick = { showShareSheet = true }
                )
                Spacer(Modifier.width(6.dp))
                Box {
                    GlassIconButton(Icons.Rounded.MoreVert, "More", onClick = { menuOpen = true })
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Create Collage / ID Sheet") },
                            leadingIcon = { Icon(Icons.Rounded.Dashboard, null, tint = DayColors.CyanPrimary) },
                            onClick = { menuOpen = false; onOpenCollage(doc.pages.map { it.processedPath }) }
                        )
                        DropdownMenuItem(
                            text = { Text("Batch Edit (Filters / Trim / Rotate)") },
                            leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null) },
                            onClick = { menuOpen = false; showBatchEdit = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Select Multiple Pages") },
                            leadingIcon = { Icon(Icons.Rounded.Checklist, null) },
                            onClick = {
                                menuOpen = false
                                gridMode = true
                                selectMode = true
                                selectedIds = doc.pages.map { it.id }.toSet()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Save All to Gallery") },
                            leadingIcon = { Icon(Icons.Rounded.SaveAlt, null) },
                            onClick = { menuOpen = false; onSaveToGallery(emptySet()) }
                        )
                        DropdownMenuItem(
                            text = { Text("Book Split: Odd & Even") },
                            leadingIcon = { Icon(Icons.Rounded.MenuBook, null, tint = DayColors.CyanPrimary) },
                            onClick = { menuOpen = false; showBookSplit = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Export PDF / Lock / Watermark") },
                            leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null) },
                            onClick = { menuOpen = false; onExportPdf() }
                        )
                        DropdownMenuItem(
                            text = { Text("Print (A4)") },
                            leadingIcon = { Icon(Icons.Rounded.Print, null) },
                            onClick = { menuOpen = false; onPrint() }
                        )
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                            onClick = { menuOpen = false; showRename = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Move Page to Another Doc") },
                            leadingIcon = { Icon(Icons.Rounded.DriveFileMove, null, tint = DayColors.CyanPrimary) },
                            onClick = {
                                menuOpen = false
                                transferPageIds = currentPage?.let { setOf(it.id) } ?: emptySet()
                                transferMoveMode = true
                                transferNewDocTitle = "${doc.title} (Part)"
                                showTransferDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Move to Folder") },
                            leadingIcon = { Icon(Icons.Rounded.DriveFileMove, null) },
                            onClick = { menuOpen = false; showMoveFolder = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Document", color = DayColors.Danger) },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = DayColors.Danger) },
                            onClick = { menuOpen = false; confirmDeleteDoc = true }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Main view: Multi-Page Grid (with multi-page drag & drop reorder!) OR Swipeable Pager
        if (gridMode) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 116.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .pointerInput(doc.pages, selectMode, selectedIds) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { startOffset ->
                                val hit = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                    startOffset.x >= info.offset.x &&
                                        startOffset.x <= info.offset.x + info.size.width &&
                                        startOffset.y >= info.offset.y &&
                                        startOffset.y <= info.offset.y + info.size.height
                                }
                                if (hit != null && hit.index in doc.pages.indices) {
                                    val hitPage = doc.pages[hit.index]
                                    draggingPageId = hitPage.id
                                    dropTargetIdx = hit.index
                                    dragFinger = startOffset
                                    if (!selectMode) {
                                        selectMode = true
                                        selectedIds = setOf(hitPage.id)
                                    } else if (hitPage.id !in selectedIds) {
                                        selectedIds = selectedIds + hitPage.id
                                    }
                                }
                            },
                            onDrag = { change, dragAmount ->
                                if (draggingPageId != null) {
                                    change.consume()
                                    dragFinger += dragAmount
                                    val over = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                        dragFinger.x >= info.offset.x &&
                                            dragFinger.x <= info.offset.x + info.size.width &&
                                            dragFinger.y >= info.offset.y &&
                                            dragFinger.y <= info.offset.y + info.size.height
                                    }
                                    if (over != null && over.index in doc.pages.indices) {
                                        dropTargetIdx = over.index
                                    }
                                }
                            },
                            onDragEnd = {
                                val target = dropTargetIdx
                                if (draggingPageId != null && target in doc.pages.indices) {
                                    val moveSet = if (selectedIds.isNotEmpty()) selectedIds else setOf(draggingPageId!!)
                                    onMoveSelectedTo(moveSet, target)
                                }
                                draggingPageId = null
                                dropTargetIdx = -1
                            },
                            onDragCancel = {
                                draggingPageId = null
                                dropTargetIdx = -1
                            }
                        )
                    }
            ) {
                itemsIndexed(doc.pages, key = { _, p -> p.id }) { idx, page ->
                    val isSel = page.id in selectedIds
                    val isDropTarget = draggingPageId != null && idx == dropTargetIdx
                    val isBeingDragged = draggingPageId != null && isSel
                    val tb = remember(page.processedPath) {
                        BitmapFactory.Options().apply { inSampleSize = 4 }.let {
                            BitmapFactory.decodeFile(page.processedPath, it)
                        }
                    }
                    GlassCard(
                        shape = RoundedCornerShape(16.dp),
                        strong = true,
                        elevation = if (isDropTarget) 10.dp else 4.dp,
                        contentPadding = PaddingValues(5.dp),
                        modifier = Modifier
                            .aspectRatio(0.76f)
                            .graphicsLayer {
                                alpha = if (isBeingDragged) 0.55f else 1f
                                scaleX = if (isDropTarget) 1.05f else 1f
                                scaleY = if (isDropTarget) 1.05f else 1f
                            }
                            .border(
                                width = if (isDropTarget) 3.dp else if (isSel) 2.5.dp else 0.dp,
                                color = if (isDropTarget) Color(0xFF00C2D1)
                                else if (isSel) DayColors.CyanPrimary
                                else Color.Transparent,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                if (selectMode) {
                                    toggleSelect(page.id)
                                } else {
                                    gridMode = false
                                    scope.launch { pagerState.scrollToPage(idx) }
                                }
                            }
                    ) {
                        Box(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(11.dp)).background(Color(0xFFF3F8FA))) {
                            if (tb != null) {
                                Image(
                                    bitmap = tb.asImageBitmap(),
                                    contentDescription = "Page ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(5.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DayColors.DeepTeal.copy(alpha = 0.72f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    String.format("%02d", idx + 1),
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (selectMode) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(5.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(if (isSel) DayColors.CyanPrimary else Color.White.copy(alpha = 0.85f))
                                        .border(1.5.dp, DayColors.CyanPrimary, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSel) {
                                        Icon(Icons.Rounded.CheckCircle, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            if (isDropTarget && selectedIds.size > 1) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(DayColors.CyanPrimary.copy(alpha = 0.92f))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Drop ${selectedIds.size} here", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            GlassCard(
                shape = RoundedCornerShape(24.dp),
                strong = true,
                elevation = 10.dp,
                contentPadding = PaddingValues(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !pageZoomActive,
                    modifier = Modifier.fillMaxSize()
                ) { idx ->
                    val page = doc.pages.getOrNull(idx)
                    val bmp = remember(page?.processedPath) {
                        page?.processedPath?.takeIf { File(it).exists() }?.let { path ->
                            ImageProcessor.decodeSampled(path, 2200)
                        }
                    }
                    var scale by remember(idx, page?.processedPath) { mutableFloatStateOf(1f) }
                    var offset by remember(idx, page?.processedPath) { mutableStateOf(Offset.Zero) }
                    if (idx == pagerState.currentPage) {
                        pageZoomActive = scale > 1.05f
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFFF6FAFB))
                            .pointerInput(idx, page?.processedPath) {
                                detectTapGestures(
                                    onDoubleTap = { tapPos ->
                                        if (scale > 1.05f) {
                                            scale = 1f
                                            offset = Offset.Zero
                                            pageZoomActive = false
                                        } else {
                                            val newScale = 2.4f
                                            val cx = size.width / 2f
                                            val cy = size.height / 2f
                                            val dx = (cx - tapPos.x) * (newScale - 1f)
                                            val dy = (cy - tapPos.y) * (newScale - 1f)
                                            val maxX = (size.width * (newScale - 1f)) / 2f
                                            val maxY = (size.height * (newScale - 1f)) / 2f
                                            scale = newScale
                                            offset = Offset(dx.coerceIn(-maxX, maxX), dy.coerceIn(-maxY, maxY))
                                            pageZoomActive = true
                                        }
                                    }
                                )
                            }
                            .pointerInput(idx, page?.processedPath) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    do {
                                        val event = awaitPointerEvent()
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        val pointerCount = event.changes.count { it.pressed }
                                        if (pointerCount >= 2 || scale > 1.05f) {
                                            val nextScale = (scale * zoomChange).coerceIn(1f, 4.5f)
                                            val maxX = (size.width * (nextScale - 1f)) / 2f
                                            val maxY = (size.height * (nextScale - 1f)) / 2f
                                            val nextOff = if (nextScale <= 1.02f) Offset.Zero else Offset(
                                                (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                                (offset.y + panChange.y).coerceIn(-maxY, maxY)
                                            )
                                            if (nextScale != scale || nextOff != offset) {
                                                scale = nextScale
                                                offset = nextOff
                                                pageZoomActive = scale > 1.05f
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Page ${idx + 1}",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                        translationX = offset.x
                                        translationY = offset.y
                                    }
                            )
                        }
                        if (scale > 1.05f) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(DayColors.DeepTeal.copy(alpha = 0.82f))
                                    .clickable {
                                        scale = 1f
                                        offset = Offset.Zero
                                        pageZoomActive = false
                                    }
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    "${String.format("%.1f", scale)}× · Reset",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Thumbnail strip + reorder
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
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
                                Image(bitmap = tb.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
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
                    GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Move left", modifier = Modifier.size(36.dp)) {
                        if (currentIdx > 0) {
                            onMovePage(currentIdx, -1)
                            scope.launch { pagerState.scrollToPage(currentIdx - 1) }
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    GlassIconButton(Icons.AutoMirrored.Rounded.ArrowForward, "Move right", modifier = Modifier.size(36.dp)) {
                        if (currentIdx < doc.pages.lastIndex) {
                            onMovePage(currentIdx, 1)
                            scope.launch { pagerState.scrollToPage(currentIdx + 1) }
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                }
                GlassIconButton(Icons.Rounded.AddAPhoto, "Add page", tint = DayColors.CyanPrimary, modifier = Modifier.size(40.dp), onClick = onAddPageScan)
            }
        }

        Spacer(Modifier.height(8.dp))

        // Multi-page reorder strip when selecting pages in Grid view!
        if (selectMode && selectedIds.isNotEmpty() && selectedIds.size < doc.pages.size) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Move ${selectedIds.size}:",
                    style = MaterialTheme.typography.labelLarge,
                    color = DayColors.CyanPrimary
                )
                GlassChip("Start", false, Icons.Rounded.FirstPage) { onShiftSelected(selectedIds, "start") }
                GlassChip("Left", false, Icons.AutoMirrored.Rounded.ArrowBack) { onShiftSelected(selectedIds, "left") }
                GlassChip("Right", false, Icons.AutoMirrored.Rounded.ArrowForward) { onShiftSelected(selectedIds, "right") }
                GlassChip("End", false, Icons.Rounded.LastPage) { onShiftSelected(selectedIds, "end") }
            }
            Text(
                "Tip: Long-press and drag any selected page onto another slot to move the whole group there.",
                style = MaterialTheme.typography.labelMedium,
                color = DayColors.InkMuted
            )
            Spacer(Modifier.height(6.dp))
        }

        // Bottom frosted toolbar (switches cleanly for multi-select!)
        GlassCard(
            shape = RoundedCornerShape(24.dp),
            strong = true,
            elevation = 10.dp,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (selectMode) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    QuickActionOrb(Icons.Rounded.Share, "Share", modifier = Modifier.weight(1f)) {
                        showShareSheet = true
                    }
                    QuickActionOrb(Icons.Rounded.DriveFileMove, "To Doc", accent = DayColors.CyanPrimary, containerColor = DayColors.CyanContainer, modifier = Modifier.weight(1f)) {
                        transferPageIds = selectedIds
                        transferMoveMode = true
                        transferNewDocTitle = "${doc.title} (Part)"
                        showTransferDialog = true
                    }
                    QuickActionOrb(Icons.Rounded.Dashboard, "Collage", accent = Color(0xFF4F46E5), containerColor = Color(0xFFE0E7FF), modifier = Modifier.weight(1f)) {
                        onOpenCollage(targetPagePaths())
                    }
                    QuickActionOrb(Icons.Rounded.AutoAwesome, "Edit", accent = Color(0xFF0284C7), containerColor = Color(0xFFE0F2FE), modifier = Modifier.weight(1f)) {
                        showBatchEdit = true
                    }
                    QuickActionOrb(Icons.Rounded.Delete, "Delete", accent = DayColors.Danger, containerColor = DayColors.DangerSoft, modifier = Modifier.weight(1f)) {
                        onDeletePages(selectedIds)
                        selectedIds = emptySet()
                        selectMode = false
                    }
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    QuickActionOrb(Icons.Rounded.CropRotate, "Edit", modifier = Modifier.weight(1f)) {
                        currentPage?.let { onEditPage(it.id) }
                    }
                    QuickActionOrb(Icons.Rounded.AutoAwesome, "Studio", accent = Color(0xFF0284C7), containerColor = Color(0xFFE0F2FE), modifier = Modifier.weight(1f)) {
                        currentPage?.let { onAnnotatePage(it.id) }
                    }
                    QuickActionOrb(Icons.Rounded.Dashboard, "Collage", accent = Color(0xFF4F46E5), containerColor = Color(0xFFE0E7FF), modifier = Modifier.weight(1f)) {
                        onOpenCollage(doc.pages.map { it.processedPath })
                    }
                    QuickActionOrb(Icons.Rounded.TextFields, "OCR", accent = Color(0xFF0D9488), containerColor = Color(0xFFCCFBF1), modifier = Modifier.weight(1f)) {
                        currentPage?.let { onOcrPage(it.id) }
                    }
                    QuickActionOrb(Icons.Rounded.Draw, "Sign", accent = Color(0xFF0F766E), containerColor = Color(0xFFCCFBF1), modifier = Modifier.weight(1f)) {
                        currentPage?.let { onSignPage(it.id) }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }

    // Batch Edit dialog (applies to selected pages or ALL pages)
    if (showBatchEdit) {
        val label = if (selectedIds.isNotEmpty()) "${selectedIds.size} selected page(s)" else "all ${doc.pages.size} page(s)"
        AlertDialog(
            onDismissRequest = { showBatchEdit = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Batch Edit · $label") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Quick Fixes", style = MaterialTheme.typography.labelLarge, color = DayColors.CyanPrimary)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        GlassChip("Clean Blur", false, Icons.Rounded.AutoAwesome) {
                            showBatchEdit = false
                            onBatchTransform(selectedIds, null, 0, false, true, false)
                        }
                        GlassChip("Auto Crop", false, Icons.Rounded.Crop) {
                            showBatchEdit = false
                            onBatchTransform(selectedIds, null, 0, false, false, true)
                        }
                        GlassChip("Rotate 90°", false, Icons.Rounded.RotateRight) {
                            showBatchEdit = false
                            onBatchTransform(selectedIds, null, 90, false, false, false)
                        }
                        GlassChip("Trim Bars", false, Icons.Rounded.Crop) {
                            showBatchEdit = false
                            onBatchTransform(selectedIds, null, 0, true, false, false)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Apply Filter", style = MaterialTheme.typography.labelLarge, color = DayColors.CyanPrimary)
                    DocFilter.entries.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { flt ->
                                GlassChip(flt.label, false) {
                                    showBatchEdit = false
                                    onBatchTransform(selectedIds, flt, 0, false, false, false)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBatchEdit = false }) { Text("Close") } }
        )
    }

    // Upgraded CamScanner-style Share Sheet (zero paywall crowns!)
    if (showShareSheet) {
        val count = if (selectedIds.isNotEmpty()) selectedIds.size else doc.pages.size
        AlertDialog(
            onDismissRequest = { showShareSheet = false },
            shape = RoundedCornerShape(26.dp),
            title = { Text("Share / Export ($count page${if (count == 1) "" else "s"})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ShareOptionRow(Icons.Rounded.PictureAsPdf, "Share / Save as PDF", "With watermark, password & page size") {
                        showShareSheet = false; onExportPdf()
                    }
                    ShareOptionRow(Icons.Rounded.Description, "Export as Word (.docx)", "Embedded page images + OCR text") {
                        showShareSheet = false; onExportDocx()
                    }
                    ShareOptionRow(Icons.Rounded.TextSnippet, "Export OCR Text (.txt)", "Save extracted text to Downloads") {
                        showShareSheet = false; onExportTxt()
                    }
                    ShareOptionRow(Icons.Rounded.Image, "Share as Images", "Send JPEGs directly") {
                        showShareSheet = false; onShareImages(selectedIds)
                    }
                    ShareOptionRow(Icons.Rounded.ViewCarousel, "Share as Long Image", "Stitch pages vertically into one image") {
                        showShareSheet = false; onShareLongImage(selectedIds)
                    }
                    ShareOptionRow(Icons.Rounded.MenuBook, "Book Split: Odd & Even", "Duplex printing (1,3,5… & 2,4,6…)") {
                        showShareSheet = false; showBookSplit = true
                    }
                    ShareOptionRow(Icons.Rounded.PictureAsPdf, "Export Separate PDFs", "One PDF per page to Downloads/Dayscanner") {
                        showShareSheet = false; onExportSeparatePdfs(selectedIds)
                    }
                    ShareOptionRow(Icons.Rounded.SaveAlt, "Save to Gallery", "Pictures/Dayscanner") {
                        showShareSheet = false; onSaveToGallery(selectedIds)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "1:1 ID Print Tip: Choose \"Actual Size\" (100% scale) in your printer dialog for exact card size.",
                        style = MaterialTheme.typography.labelMedium,
                        color = DayColors.CyanPrimary
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showShareSheet = false }) { Text("Close") } }
        )
    }

    if (showBookSplit) {
        val oddCount = (doc.pages.size + 1) / 2
        val evenCount = doc.pages.size / 2
        AlertDialog(
            onDismissRequest = { showBookSplit = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Book Split: Odd & Even") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${doc.pages.size} pages → $oddCount Odd (1,3,5…) · $evenCount Even (2,4,6…)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DayColors.CyanPrimary
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Reverse Even pages", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Flip the printed Odd stack into the tray so page 2 lands behind page 1.",
                                style = MaterialTheme.typography.labelMedium,
                                color = DayColors.InkMuted
                            )
                        }
                        Switch(checked = reverseEven, onCheckedChange = { reverseEven = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassChip("Save Both PDFs", true, Icons.Rounded.CallSplit) {
                            showBookSplit = false
                            onSplitOddEven(reverseEven, "save_both")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassChip("Print Odd", false, Icons.Rounded.Print) {
                            showBookSplit = false
                            onSplitOddEven(reverseEven, "print_odd")
                        }
                        GlassChip(if (reverseEven) "Print Even (Rev)" else "Print Even", false, Icons.Rounded.Print) {
                            showBookSplit = false
                            onSplitOddEven(reverseEven, "print_even")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBookSplit = false }) { Text("Close") } }
        )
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
                        TextButton(onClick = { onMoveFolder(f); showMoveFolder = false }, modifier = Modifier.fillMaxWidth()) {
                            Text(f, color = if (f == doc.folder) DayColors.CyanPrimary else DayColors.DeepTeal)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMoveFolder = false }) { Text("Close") } }
        )
    }

    if (showTransferDialog && transferPageIds.isNotEmpty()) {
        val otherDocs = allDocuments.filter { it.id != doc.id }
        AlertDialog(
            onDismissRequest = { showTransferDialog = false },
            shape = RoundedCornerShape(24.dp),
            title = {
                Text("${if (transferMoveMode) "Move" else "Copy"} ${transferPageIds.size} Page(s)")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassChip("Move", selected = transferMoveMode) { transferMoveMode = true }
                        GlassChip("Copy", selected = !transferMoveMode) { transferMoveMode = false }
                    }
                    OutlinedTextField(
                        value = transferNewDocTitle,
                        onValueChange = { transferNewDocTitle = it },
                        label = { Text("New document title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    GlassChip("+ Create New Document", selected = true) {
                        val ids = transferPageIds
                        val move = transferMoveMode
                        val title = transferNewDocTitle
                        showTransferDialog = false
                        selectMode = false
                        selectedIds = emptySet()
                        onTransferPagesToDoc(ids, null, title, move)
                    }
                    if (otherDocs.isNotEmpty()) {
                        Text(
                            "Or pick an existing document:",
                            style = MaterialTheme.typography.labelLarge,
                            color = DayColors.CyanPrimary
                        )
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().height((otherDocs.size * 58).coerceAtMost(240).dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(otherDocs, key = { it.id }) { target ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(DayColors.CyanContainer.copy(alpha = 0.55f))
                                        .clickable {
                                            val ids = transferPageIds
                                            val move = transferMoveMode
                                            showTransferDialog = false
                                            selectMode = false
                                            selectedIds = emptySet()
                                            onTransferPagesToDoc(ids, target.id, null, move)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Icon(Icons.Rounded.Description, null, tint = DayColors.CyanPrimary, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            target.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${target.pages.size}p · ${target.folder}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = DayColors.InkMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTransferDialog = false }) { Text("Close") }
            }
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

@Composable
private fun ShareOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(DayColors.CyanContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = DayColors.CyanPrimary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontSize = 14.sp)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = DayColors.InkMuted)
        }
    }
}
