package com.dayscanner.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dayscanner.app.engine.PdfEngine
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfToolsScreen(
    onBack: () -> Unit,
    onImportPdfToEdit: (Uri) -> Unit,
    onMerge: (List<Uri>, String, Boolean) -> Unit,
    onSplit: (Uri, List<Int>, String, String, Boolean) -> Unit,
    onSplitOddEven: (Uri, String, Boolean, String) -> Unit,
    onLock: (Uri, String, String, Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mergeUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var mergeName by remember { mutableStateOf("Merged_Document") }

    var splitUri by remember { mutableStateOf<Uri?>(null) }
    var splitPageCount by remember { mutableIntStateOf(0) }
    val splitSelected = remember { mutableStateListOf<Int>() }
    var splitName by remember { mutableStateOf("Extracted_Pages") }
    var splitPass by remember { mutableStateOf("") }

    var lockUri by remember { mutableStateOf<Uri?>(null) }
    var lockPassword by remember { mutableStateOf("") }
    var lockName by remember { mutableStateOf("Protected_PDF") }

    var bookUri by remember { mutableStateOf<Uri?>(null) }
    var bookPageCount by remember { mutableIntStateOf(0) }
    var bookName by remember { mutableStateOf("Book_Print") }
    var reverseEven by remember { mutableStateOf(true) }

    val bookLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            bookUri = uri
            scope.launch {
                bookPageCount = withContext(Dispatchers.IO) { PdfEngine.getPdfPageCount(context, uri) }
            }
        }
    }

    val importPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(onImportPdfToEdit) }

    val mergeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> mergeUris = uris }

    val splitLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            splitUri = uri
            splitSelected.clear()
            scope.launch {
                val count = withContext(Dispatchers.IO) { PdfEngine.getPdfPageCount(context, uri) }
                splitPageCount = count
            }
        }
    }

    val lockLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> lockUri = uri }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("PDF Tools", style = MaterialTheme.typography.titleLarge)
                Text("Merge, split, import & AES-128 lock offline", style = MaterialTheme.typography.labelMedium)
            }
        }

        Spacer(Modifier.height(16.dp))

        // 1-Tap Book Print: Odd / Even PDF Split (manual duplex!)
        GlassCard(shape = RoundedCornerShape(22.dp), strong = true, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Book Print: Odd & Even Split", style = MaterialTheme.typography.titleMedium)
                val oddCount = if (bookPageCount > 0) (bookPageCount + 1) / 2 else 0
                val evenCount = bookPageCount / 2
                Text(
                    if (bookUri == null) "Split any book PDF into Odd (1,3,5…) and Even (2,4,6…) for easy double-sided printing."
                    else "$bookPageCount pages → $oddCount Odd · $evenCount Even",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (bookUri == null) DayColors.InkMuted else DayColors.CyanPrimary
                )
                GlassChip("Choose Book PDF", selected = bookUri != null, icon = Icons.Rounded.MenuBook) {
                    bookLauncher.launch(arrayOf("application/pdf"))
                }
                if (bookUri != null) {
                    OutlinedTextField(
                        value = bookName,
                        onValueChange = { bookName = it },
                        label = { Text("Base output name") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Reverse Even pages", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Recommended: flip the printed Odd stack straight into the tray so page 2 prints behind page 1.",
                                style = MaterialTheme.typography.labelMedium,
                                color = DayColors.InkMuted
                            )
                        }
                        Switch(checked = reverseEven, onCheckedChange = { reverseEven = it })
                    }
                    CyanGradientButton(
                        text = "Split Both (ODD + EVEN)",
                        icon = Icons.Rounded.CallSplit,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { bookUri?.let { onSplitOddEven(it, bookName, reverseEven, "save_both") } }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        GlassChip("Print Odd", false, Icons.Rounded.Print) {
                            bookUri?.let { onSplitOddEven(it, bookName, reverseEven, "print_odd") }
                        }
                        GlassChip(if (reverseEven) "Print Even (Rev)" else "Print Even", false, Icons.Rounded.Print) {
                            bookUri?.let { onSplitOddEven(it, bookName, reverseEven, "print_even") }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Import PDF as editable doc
        GlassCard(shape = RoundedCornerShape(22.dp), strong = true, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("Import PDF to Edit", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Convert any PDF into editable pages so you can filter, reorder, OCR, sign, or re-export.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(12.dp))
                CyanGradientButton(
                    text = "Choose PDF File",
                    icon = Icons.Rounded.PictureAsPdf,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { importPdfLauncher.launch(arrayOf("application/pdf")) }
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Merge PDFs
        GlassCard(shape = RoundedCornerShape(22.dp), strong = true, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("Merge Multiple PDFs", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (mergeUris.isEmpty()) "Combine 2 or more PDF files in order." else "${mergeUris.size} PDF(s) selected",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (mergeUris.isEmpty()) DayColors.InkMuted else DayColors.CyanPrimary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = mergeName,
                    onValueChange = { mergeName = it },
                    label = { Text("Output name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip("Pick PDFs", selected = false, icon = Icons.Rounded.MergeType) {
                        mergeLauncher.launch(arrayOf("application/pdf"))
                    }
                    CyanGradientButton(
                        text = "Merge & Save",
                        enabled = mergeUris.size >= 2,
                        modifier = Modifier.weight(1f),
                        onClick = { onMerge(mergeUris, mergeName, false) }
                    )
                    GlassIconButton(Icons.Rounded.Share, "Share merged") {
                        onMerge(mergeUris, mergeName, true)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Split / Extract pages
        GlassCard(shape = RoundedCornerShape(22.dp), strong = true, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("Split / Extract Pages", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (splitUri == null) "Select a PDF to pick specific pages." else "$splitPageCount pages detected · ${splitSelected.size} selected",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(10.dp))
                GlassChip("Choose PDF", selected = false, icon = Icons.Rounded.CallSplit) {
                    splitLauncher.launch(arrayOf("application/pdf"))
                }
                if (splitPageCount > 0) {
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GlassChip("All Odd", false) {
                            splitSelected.clear()
                            for (i in 0 until splitPageCount step 2) splitSelected.add(i)
                        }
                        GlassChip("All Even", false) {
                            splitSelected.clear()
                            for (i in 1 until splitPageCount step 2) splitSelected.add(i)
                        }
                        GlassChip("Clear", false) { splitSelected.clear() }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (splitPageCount <= 60) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            for (i in 0 until splitPageCount) {
                                val sel = splitSelected.contains(i)
                                GlassChip("P${i + 1}", selected = sel) {
                                    if (sel) splitSelected.remove(i) else splitSelected.add(i)
                                }
                            }
                        }
                    } else {
                        var rangeInput by remember(splitPageCount) { mutableStateOf("") }
                        Text(
                            "Large PDF ($splitPageCount pages) — enter ranges like 1-25, 40, 61-$splitPageCount:",
                            style = MaterialTheme.typography.labelMedium,
                            color = DayColors.CyanPrimary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                        ) {
                            OutlinedTextField(
                                value = rangeInput,
                                onValueChange = { rangeInput = it },
                                label = { Text("Pages / ranges") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                            GlassChip("Apply", true) {
                                splitSelected.clear()
                                rangeInput.split(',', ';', ' ').forEach { tok ->
                                    val t = tok.trim()
                                    if (t.contains('-')) {
                                        val parts = t.split('-')
                                        val a = parts.getOrNull(0)?.toIntOrNull() ?: return@forEach
                                        val b = parts.getOrNull(1)?.toIntOrNull() ?: return@forEach
                                        for (p in minOf(a, b)..maxOf(a, b)) {
                                            if (p in 1..splitPageCount) splitSelected.add(p - 1)
                                        }
                                    } else {
                                        t.toIntOrNull()?.let { p ->
                                            if (p in 1..splitPageCount) splitSelected.add(p - 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = splitName,
                        onValueChange = { splitName = it },
                        label = { Text("Output name") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = splitPass,
                        onValueChange = { splitPass = it },
                        label = { Text("Optional password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CyanGradientButton(
                            text = "Extract & Save",
                            enabled = splitSelected.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            onClick = { splitUri?.let { onSplit(it, splitSelected.toList(), splitName, splitPass, false) } }
                        )
                        GlassIconButton(Icons.Rounded.Share, "Share split") {
                            splitUri?.let { onSplit(it, splitSelected.toList(), splitName, splitPass, true) }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Lock PDF with password
        GlassCard(shape = RoundedCornerShape(22.dp), strong = true, contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("Password Protect PDF", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (lockUri == null) "Encrypt any PDF with AES-128 password protection." else "PDF ready to lock",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (lockUri == null) DayColors.InkMuted else DayColors.CyanPrimary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = lockName,
                    onValueChange = { lockName = it },
                    label = { Text("Output name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = lockPassword,
                    onValueChange = { lockPassword = it },
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip("Choose PDF", selected = false, icon = Icons.Rounded.Lock) {
                        lockLauncher.launch(arrayOf("application/pdf"))
                    }
                    CyanGradientButton(
                        text = "Lock & Save",
                        enabled = lockUri != null && lockPassword.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        onClick = { lockUri?.let { onLock(it, lockPassword, lockName, false) } }
                    )
                }
            }
        }
        Spacer(Modifier.height(100.dp))
    }
}
