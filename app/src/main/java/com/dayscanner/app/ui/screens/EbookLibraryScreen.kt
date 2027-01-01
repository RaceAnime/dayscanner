package com.dayscanner.app.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.dayscanner.app.engine.EbookMeta
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.FormatBadge
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.components.formatBytes
import com.dayscanner.app.ui.theme.DayColors
import java.io.File
import kotlin.math.roundToInt

private val EBOOK_MIMES = arrayOf(
    "application/epub+zip",
    "application/x-mobipocket-ebook",
    "application/vnd.amazon.ebook",
    "application/octet-stream",
    "*/*"
)

@Composable
fun EbookLibraryScreen(
    books: List<EbookMeta>,
    errorMessage: String? = null,
    onBack: () -> Unit,
    onImportBook: (Uri) -> Unit,
    onImportBooks: (List<Uri>) -> Unit = { uris -> uris.firstOrNull()?.let(onImportBook) },
    onOpenBook: (String) -> Unit,
    onExportNotes: (String) -> Unit,
    onDeleteBook: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<EbookMeta?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) onImportBooks(uris) }

    val filtered = remember(books, searchQuery) {
        val sorted = books.sortedByDescending { it.lastOpenedAt }
        if (searchQuery.isBlank()) sorted
        else {
            val q = searchQuery.trim().lowercase()
            sorted.filter {
                it.title.lowercase().contains(q) ||
                    it.author.lowercase().contains(q) ||
                    it.format.lowercase().contains(q)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))

        // Top Bar
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                onClick = onBack
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "eBook Library",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (books.isEmpty()) "Offline EPUB & MOBI Reader"
                    else "${books.size} book${if (books.size == 1) "" else "s"} · 100% offline",
                    style = MaterialTheme.typography.labelMedium,
                    color = DayColors.InkMuted
                )
            }
            GlassIconButton(
                icon = Icons.Rounded.Add,
                contentDescription = "Import eBook",
                tint = DayColors.CyanPrimary,
                onClick = { importLauncher.launch(EBOOK_MIMES) }
            )
        }

        Spacer(Modifier.height(12.dp))

        if (!errorMessage.isNullOrBlank()) {
            GlassCard(
                shape = RoundedCornerShape(16.dp),
                strong = true,
                elevation = 4.dp,
                contentPadding = PaddingValues(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FormatBadge("INFO", Color(0xFFDC2626))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        errorMessage,
                        fontSize = 12.sp,
                        color = Color(0xFF991B1B),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        if (books.isNotEmpty()) {
            GlassCard(
                shape = RoundedCornerShape(16.dp),
                strong = true,
                elevation = 4.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Search, null, tint = DayColors.CyanPrimary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text("Search title or author…", color = DayColors.InkMuted, fontSize = 13.sp)
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = DayColors.DeepTeal),
                            cursorBrush = SolidColor(DayColors.CyanPrimary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Clear",
                            tint = DayColors.InkMuted,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { searchQuery = "" }
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (books.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                GlassCard(
                    shape = RoundedCornerShape(28.dp),
                    strong = true,
                    elevation = 10.dp,
                    contentPadding = PaddingValues(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(
                                    Brush.linearGradient(listOf(DayColors.CyanBright, DayColors.CyanPrimary))
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.MenuBook,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Your Offline Reading Shelf",
                            style = MaterialTheme.typography.titleLarge,
                            fontSize = 20.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Open large EPUB 2/3 & MOBI/PRC/AZW books including rich HTML, CSS & interactive JS — zero internet required.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DayColors.InkMuted,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FormatBadge("EPUB 2/3", Color(0xFF0D9488))
                            FormatBadge("MOBI", Color(0xFF4F46E5))
                            FormatBadge("HTML + JS", Color(0xFF0284C7))
                            FormatBadge("OFFLINE", DayColors.CyanPrimary)
                        }
                        Spacer(Modifier.height(18.dp))
                        CyanGradientButton(
                            text = "Import EPUB / MOBI",
                            icon = Icons.Rounded.Add,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { importLauncher.launch(EBOOK_MIMES) }
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Includes Paged & Scroll modes, 5 themes, 4 fonts, highlights, underlines, notes, bookmarks & search.",
                            fontSize = 11.sp,
                            color = DayColors.InkMuted
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { book ->
                    EbookShelfCard(
                        book = book,
                        onOpen = { onOpenBook(book.id) },
                        onExportNotes = { onExportNotes(book.id) },
                        onDelete = { deleteCandidate = book }
                    )
                }
            }
        }
    }

    deleteCandidate?.let { book ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Remove eBook?") },
            text = {
                Text("Delete \"${book.title}\" along with its saved bookmarks and highlights from Dayscanner?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteBook(book.id)
                        deleteCandidate = null
                    }
                ) { Text("Delete", color = Color(0xFFDC2626)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun EbookShelfCard(
    book: EbookMeta,
    onOpen: () -> Unit,
    onExportNotes: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val coverBmp = remember(book.coverPath) {
        val p = book.coverPath ?: return@remember null
        val f = File(p)
        if (!f.exists()) return@remember null
        runCatching {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeFile(f.absolutePath, opts)?.asImageBitmap()
        }.getOrNull()
    }
    val pct = (book.overallProgress * 100f).roundToInt()
    val accent = if (book.format == "EPUB") Color(0xFF0D9488) else Color(0xFF4F46E5)

    GlassCard(
        shape = RoundedCornerShape(22.dp),
        strong = true,
        elevation = 6.dp,
        contentPadding = PaddingValues(12.dp),
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            // Cover art or clean generated spine cover
            Box(
                modifier = Modifier
                    .width(62.dp)
                    .height(88.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.verticalGradient(
                            if (book.format == "EPUB") listOf(Color(0xFF14B8A6), Color(0xFF0F766E))
                            else listOf(Color(0xFF6366F1), Color(0xFF3730A3))
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (coverBmp != null) {
                    Image(
                        bitmap = coverBmp,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(6.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.MenuBook,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            book.format,
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FormatBadge(book.format, accent)
                    Text(
                        "${book.chapters.size} ch · ${formatBytes(book.totalSizeBytes)}",
                        fontSize = 11.sp,
                        color = DayColors.InkMuted
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    book.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    book.author,
                    fontSize = 12.sp,
                    color = DayColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    LinearProgressIndicator(
                        progress = { book.overallProgress.coerceIn(0f, 1f) },
                        color = DayColors.CyanPrimary,
                        trackColor = DayColors.CyanPrimary.copy(alpha = 0.14f),
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "$pct%",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DayColors.DeepTeal
                    )
                }
                if (book.bookmarks.isNotEmpty() || book.annotations.isNotEmpty()) {
                    Spacer(Modifier.height(5.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (book.bookmarks.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Bookmark, null, tint = DayColors.CyanPrimary, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("${book.bookmarks.size}", fontSize = 11.sp, color = DayColors.InkMuted)
                            }
                        }
                        if (book.annotations.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.FormatQuote, null, tint = Color(0xFFD97706), modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("${book.annotations.size}", fontSize = 11.sp, color = DayColors.InkMuted)
                            }
                        }
                    }
                }
            }

            Box {
                Icon(
                    Icons.Rounded.MoreVert,
                    contentDescription = "More",
                    tint = DayColors.InkMuted,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { menuOpen = true }
                        .padding(6.dp)
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Read") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.MenuBook, null) },
                        onClick = { menuOpen = false; onOpen() }
                    )
                    DropdownMenuItem(
                        text = { Text("Export Highlights (.txt)") },
                        leadingIcon = { Icon(Icons.Rounded.Share, null) },
                        onClick = { menuOpen = false; onExportNotes() }
                    )
                    DropdownMenuItem(
                        text = { Text("Remove", color = Color(0xFFDC2626)) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = Color(0xFFDC2626)) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}
