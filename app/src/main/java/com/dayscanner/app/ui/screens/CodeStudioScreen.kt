package com.dayscanner.app.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dayscanner.app.engine.CodeFile
import com.dayscanner.app.engine.CodeLanguage
import com.dayscanner.app.engine.CodeRunResult
import com.dayscanner.app.engine.CodeRunner
import com.dayscanner.app.engine.MiniPythonRunner
import com.dayscanner.app.engine.SyntaxHighlighter
import com.dayscanner.app.ui.components.FormatBadge
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

private val QUICK_SYMBOLS = listOf(
    "    " to "Tab",
    "{" to "{", "}" to "}", "(" to "(", ")" to ")", "[" to "[", "]" to "]",
    ";" to ";", ":" to ":", "=" to "=", "\"" to "\"", "'" to "'",
    "#" to "#", "_" to "_", "->" to "->", "<<" to "<<", "==" to "==", "!=" to "!="
)

private class JsConsoleBridge(
    private val mainHandler: Handler,
    private val onDone: (String, String, Long) -> Unit
) {
    @JavascriptInterface
    fun finish(out: String, err: String, elapsedMs: Long) {
        mainHandler.post { onDone(out, err, elapsedMs) }
    }
}

private fun parseLangColor(hex: String): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(DayColors.CyanPrimary)

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CodeStudioScreen(
    files: List<CodeFile>,
    onBack: () -> Unit,
    onSaveFile: (CodeFile) -> Unit,
    onCreateFile: (String, CodeLanguage, String) -> Unit,
    onDeleteFile: (String) -> Unit,
    onExportFile: (CodeFile) -> Unit,
    onShareFile: (CodeFile) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val isDark = DayColors.isDark

    var activeFileId by remember(files.firstOrNull()?.id) {
        mutableStateOf(files.firstOrNull()?.id ?: "")
    }
    val activeFile = files.firstOrNull { it.id == activeFileId } ?: files.firstOrNull()

    var editorValue by remember(activeFile?.id) {
        mutableStateOf(TextFieldValue(activeFile?.content.orEmpty()))
    }
    var activeLang by remember(activeFile?.id) {
        mutableStateOf(activeFile?.language ?: CodeLanguage.PYTHON)
    }
    var fontSizeSp by remember { mutableIntStateOf(13) }
    var stdinText by remember { mutableStateOf("") }
    var bottomTab by remember { mutableIntStateOf(0) } // 0=Console, 1=Preview, 2=Input
    var runResult by remember { mutableStateOf<CodeRunResult?>(null) }
    var isRunning by remember { mutableStateOf(false) }
    var htmlPreviewData by remember { mutableStateOf("") }

    var showFilesSheet by remember { mutableStateOf(false) }
    var showNewDialog by remember { mutableStateOf(false) }
    var newFileName by remember { mutableStateOf("script.py") }
    var newFileLang by remember { mutableStateOf(CodeLanguage.PYTHON) }

    var jsWebView by remember { mutableStateOf<WebView?>(null) }

    val importCodeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val name = uri.lastPathSegment?.substringAfterLast('/') ?: "imported.txt"
                val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val lang = CodeLanguage.fromFileName(name)
                onCreateFile(name, lang, content)
            }.onFailure {
                Toast.makeText(context, "Could not read file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun persistActive() {
        activeFile?.let {
            onSaveFile(it.copy(language = activeLang, content = editorValue.text, updatedAt = System.currentTimeMillis()))
        }
    }

    fun runCurrentCode() {
        persistActive()
        val code = editorValue.text
        when (activeLang) {
            CodeLanguage.PYTHON -> {
                isRunning = true
                bottomTab = 0
                scope.launch {
                    val res = withContext(Dispatchers.Default) {
                        MiniPythonRunner.run(code, stdinText)
                    }
                    runResult = res
                    isRunning = false
                }
            }
            CodeLanguage.JAVASCRIPT -> {
                isRunning = true
                bottomTab = 0
                val wv = jsWebView
                if (wv == null) {
                    isRunning = false
                    runResult = CodeRunResult("", "JS engine initializing, tap Run again")
                    return
                }
                val escapedCode = org.json.JSONObject.quote(code)
                val html = """
                    <!DOCTYPE html><html><body><script>
                    (function() {
                      var logs = [];
                      var errs = [];
                      var t0 = Date.now();
                      function fmt(a) {
                        if (typeof a === 'object' && a !== null) {
                          try { return JSON.stringify(a); } catch(e) { return String(a); }
                        }
                        return String(a);
                      }
                      console.log = function() { logs.push(Array.prototype.slice.call(arguments).map(fmt).join(' ')); };
                      console.info = console.log;
                      console.warn = function() { logs.push('[warn] ' + Array.prototype.slice.call(arguments).map(fmt).join(' ')); };
                      console.error = function() { errs.push(Array.prototype.slice.call(arguments).map(fmt).join(' ')); };
                      try {
                        var userCode = $escapedCode;
                        eval(userCode);
                      } catch (e) {
                        errs.push((e && e.name ? e.name + ': ' : '') + (e && e.message ? e.message : String(e)));
                      }
                      if (window.DayJs) window.DayJs.finish(logs.join('\n'), errs.join('\n'), Date.now() - t0);
                    })();
                    </script></body></html>
                """.trimIndent()
                wv.loadDataWithBaseURL("about:blank", html, "text/html", "UTF-8", null)
            }
            CodeLanguage.HTML -> {
                htmlPreviewData = code
                bottomTab = 1
                runResult = CodeRunResult("Live HTML/CSS/JS preview updated.", "", 0L, isInfo = true)
            }
            CodeLanguage.SQL -> {
                isRunning = true
                bottomTab = 0
                scope.launch {
                    val res = withContext(Dispatchers.Default) { CodeRunner.runSqlOffline(code) }
                    runResult = res
                    isRunning = false
                }
            }
            CodeLanguage.JSON -> {
                bottomTab = 0
                runResult = CodeRunner.validateJson(code)
            }
            else -> {
                bottomTab = 0
                val toolHint = when (activeLang) {
                    CodeLanguage.C -> "clang / gcc"
                    CodeLanguage.CPP -> "clang++ / g++"
                    CodeLanguage.JAVA -> "javac + java"
                    CodeLanguage.KOTLIN -> "kotlinc"
                    CodeLanguage.BASH -> "sh / bash"
                    else -> "external compiler"
                }
                runResult = CodeRunResult(
                    output = "${activeLang.label} editing, syntax highlighting, and saving are built in!\n\n" +
                        "Dayscanner stays 100% offline with zero INTERNET permission and does not bundle the large native $toolHint toolchain (~200–400 MB).\n\n" +
                        "Tap Save or Share below to compile/run this .${activeLang.ext} file in Termux or another local compiler app.",
                    isInfo = true
                )
            }
        }
    }

    fun insertSymbol(text: String) {
        val cur = editorValue
        val start = cur.selection.min.coerceIn(0, cur.text.length)
        val end = cur.selection.max.coerceIn(start, cur.text.length)
        val nextText = cur.text.substring(0, start) + text + cur.text.substring(end)
        val newCursor = start + text.length
        editorValue = TextFieldValue(nextText, TextRange(newCursor))
    }

    val highlighter = remember(activeLang, isDark) {
        VisualTransformation { annotated ->
            TransformedText(SyntaxHighlighter.highlight(annotated.text, activeLang, isDark), OffsetMapping.Identity)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            persistActive()
            jsWebView?.destroy()
        }
    }

    // Invisible strictly-offline JS execution sandbox
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.apply {
                    javaScriptEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    blockNetworkLoads = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    cacheMode = WebSettings.LOAD_NO_CACHE
                }
                addJavascriptInterface(
                    JsConsoleBridge(mainHandler) { out, err, ms ->
                        isRunning = false
                        runResult = CodeRunResult(out, err, ms)
                    },
                    "DayJs"
                )
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? =
                        WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(msg: ConsoleMessage?): Boolean = true
                }
                jsWebView = this
            }
        },
        modifier = Modifier.size(0.dp)
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp)
    ) {
        Spacer(Modifier.height(10.dp))

        // Header Bar
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back") {
                persistActive()
                onBack()
            }
            Spacer(Modifier.width(8.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { showFilesSheet = true }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        activeFile?.name ?: "Code Studio",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    FormatBadge(activeLang.label.uppercase(), parseLangColor(activeLang.accentHex))
                }
                Text(
                    activeLang.runHint,
                    fontSize = 10.sp,
                    color = DayColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { showFilesSheet = true }) {
                Icon(Icons.Rounded.FolderOpen, "Files", tint = DayColors.DeepTeal)
            }
            IconButton(onClick = {
                persistActive()
                activeFile?.let { onExportFile(it.copy(language = activeLang, content = editorValue.text)) }
            }) {
                Icon(Icons.Rounded.Download, "Save to Downloads", tint = DayColors.DeepTeal)
            }
            IconButton(onClick = {
                persistActive()
                activeFile?.let { onShareFile(it.copy(language = activeLang, content = editorValue.text)) }
            }) {
                Icon(Icons.Rounded.Share, "Share", tint = DayColors.DeepTeal)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (activeLang.canRunOffline) DayColors.CyanPrimary else Color(0xFF475569))
                    .clickable(enabled = !isRunning) { runCurrentCode() }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (activeLang.canRunOffline) Icons.Rounded.PlayArrow else Icons.Rounded.Code,
                        contentDescription = "Run",
                        tint = if (isDark && activeLang.canRunOffline) Color(0xFF04222B) else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        if (isRunning) "…" else if (activeLang.canRunOffline) "Run" else "Info",
                        color = if (isDark && activeLang.canRunOffline) Color(0xFF04222B) else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Language picker bar
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CodeLanguage.entries.forEach { lang ->
                val lbl = if (lang.canRunOffline) "● ${lang.label}" else lang.label
                GlassChip(lbl, selected = activeLang == lang) {
                    activeLang = lang
                    if (lang == CodeLanguage.HTML) htmlPreviewData = editorValue.text
                }
            }
            GlassChip("A-", false) { fontSizeSp = (fontSizeSp - 1).coerceAtLeast(10) }
            GlassChip("A+", false) { fontSizeSp = (fontSizeSp + 1).coerceAtMost(22) }
        }

        Spacer(Modifier.height(8.dp))

        // Code Editor Card (Line Numbers + Live Syntax Highlighting)
        val editorBg = if (isDark) Color(0xFF0B1620) else Color(0xFFF9FCFE)
        val gutterBg = if (isDark) Color(0xFF0E1D29) else Color(0xFFEEF6F9)
        val lineCount = editorValue.text.count { it == '\n' } + 1
        val vScroll = rememberScrollState()
        val hScroll = rememberScrollState()

        GlassCard(
            shape = RoundedCornerShape(18.dp),
            strong = true,
            elevation = 6.dp,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.weight(0.58f).fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxSize().background(editorBg)) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(vScroll)
                ) {
                    // Gutter line numbers
                    Column(
                        modifier = Modifier
                            .width(38.dp)
                            .background(gutterBg)
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        for (ln in 1..lineCount) {
                            Text(
                                "$ln",
                                fontFamily = FontFamily.Monospace,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp + 6).sp,
                                color = DayColors.InkMuted,
                                textAlign = TextAlign.End
                            )
                        }
                    }
                    // Editable syntax-highlighted text area
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(hScroll)
                            .padding(10.dp)
                    ) {
                        if (editorValue.text.isEmpty()) {
                            Text(
                                "Write ${activeLang.label} code here…",
                                fontFamily = FontFamily.Monospace,
                                fontSize = fontSizeSp.sp,
                                color = DayColors.InkMuted
                            )
                        }
                        BasicTextField(
                            value = editorValue,
                            onValueChange = { editorValue = it },
                            visualTransformation = highlighter,
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp + 6).sp,
                                color = DayColors.DeepTeal
                            ),
                            cursorBrush = SolidColor(DayColors.CyanPrimary),
                            modifier = Modifier.widthIn(min = 600.dp)
                        )
                    }
                }

                // Quick coding symbol strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(gutterBg)
                        .border(0.5.dp, DayColors.GlassHairline)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    QUICK_SYMBOLS.forEach { (ins, label) ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isDark) Color(0xFF172D3B) else Color.White)
                                .border(0.5.dp, DayColors.GlassHairline, RoundedCornerShape(8.dp))
                                .clickable { insertSymbol(ins) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                label,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = DayColors.CyanPrimary
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Bottom Console / HTML Preview / Stdin Panel
        GlassCard(
            shape = RoundedCornerShape(18.dp),
            strong = true,
            elevation = 6.dp,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.weight(0.42f).fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                TabRow(selectedTabIndex = bottomTab) {
                    Tab(selected = bottomTab == 0, onClick = { bottomTab = 0 }, text = { Text("Console", fontSize = 12.sp) })
                    Tab(selected = bottomTab == 1, onClick = {
                        bottomTab = 1
                        if (activeLang == CodeLanguage.HTML) htmlPreviewData = editorValue.text
                    }, text = { Text("Preview", fontSize = 12.sp) })
                    Tab(selected = bottomTab == 2, onClick = { bottomTab = 2 }, text = { Text("Input", fontSize = 12.sp) })
                }

                when (bottomTab) {
                    0 -> {
                        val res = runResult
                        Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.Terminal, null, tint = DayColors.CyanPrimary, modifier = Modifier.size(16.dp))
                                    Text(
                                        if (res != null && res.elapsedMs > 0) "Output · ${res.elapsedMs} ms" else "Output",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = DayColors.InkMuted
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (res != null && (res.output.isNotEmpty() || res.error.isNotEmpty())) {
                                        Text(
                                            "Copy",
                                            fontSize = 11.sp,
                                            color = DayColors.CyanPrimary,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clickable {
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                val txt = listOf(res.output, res.error).filter { it.isNotBlank() }.joinToString("\n")
                                                cm.setPrimaryClip(ClipData.newPlainText("Console", txt))
                                                Toast.makeText(context, "Copied output", Toast.LENGTH_SHORT).show()
                                            }
                                        )
                                        Text(
                                            "Clear",
                                            fontSize = 11.sp,
                                            color = DayColors.InkMuted,
                                            modifier = Modifier.clickable { runResult = null }
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .horizontalScroll(rememberScrollState())
                            ) {
                                if (res == null) {
                                    Text(
                                        "Tap ▶ Run to execute Python, JS, SQL, JSON or preview HTML offline.",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = DayColors.InkMuted
                                    )
                                } else {
                                    if (res.output.isNotEmpty()) {
                                        Text(
                                            res.output,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = if (res.isInfo) DayColors.InkSecondary else DayColors.DeepTeal
                                        )
                                    }
                                    if (res.error.isNotEmpty()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            res.error,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = DayColors.Danger
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        if (activeLang != CodeLanguage.HTML && htmlPreviewData.isBlank()) {
                            Box(Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.Center) {
                                Text("Switch to HTML to see live offline web preview.", fontSize = 12.sp, color = DayColors.InkMuted)
                            }
                        } else {
                            AndroidView(
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        settings.apply {
                                            javaScriptEnabled = true
                                            blockNetworkLoads = true
                                            allowFileAccess = false
                                            allowContentAccess = false
                                        }
                                        webViewClient = object : WebViewClient() {
                                            override fun shouldInterceptRequest(v: WebView?, r: WebResourceRequest?): WebResourceResponse? =
                                                WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                                        }
                                    }
                                },
                                update = { wv ->
                                    wv.loadDataWithBaseURL("about:blank", htmlPreviewData.ifBlank { editorValue.text }, "text/html", "UTF-8", null)
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    2 -> {
                        Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                            Text("Standard Input (stdin for Python input())", fontSize = 11.sp, color = DayColors.InkMuted)
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = stdinText,
                                onValueChange = { stdinText = it },
                                placeholder = { Text("Enter one input per line…", fontSize = 12.sp) },
                                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }

    // Saved Code Files Drawer Sheet
    if (showFilesSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFilesSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.65f).padding(horizontal = 18.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Code Workspace (${files.size})", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassChip("Import", false, Icons.Rounded.FolderOpen) {
                            showFilesSheet = false
                            importCodeLauncher.launch(arrayOf("text/*", "application/json", "application/javascript", "*/*"))
                        }
                        GlassChip("New", true, Icons.Rounded.Add) {
                            newFileLang = activeLang
                            newFileName = "untitled.${activeLang.ext}"
                            showNewDialog = true
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(files.sortedByDescending { it.updatedAt }, key = { it.id }) { f ->
                        val isCur = f.id == activeFile?.id
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isCur) DayColors.CyanContainer else Color(0x1000899D))
                                .clickable {
                                    persistActive()
                                    activeFileId = f.id
                                    editorValue = TextFieldValue(f.content)
                                    activeLang = f.language
                                    showFilesSheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (f.language.canRunOffline) Color(0xFF10B981) else DayColors.InkMuted)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(f.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(
                                    "${f.language.label} · ${f.content.lines().size} lines",
                                    fontSize = 11.sp,
                                    color = DayColors.InkMuted
                                )
                            }
                            if (files.size > 1) {
                                IconButton(onClick = { onDeleteFile(f.id) }) {
                                    Icon(Icons.Rounded.Delete, "Delete", tint = DayColors.Danger, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // New File Dialog
    if (showNewDialog) {
        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text("New Code File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newFileName,
                        onValueChange = { newFileName = it },
                        label = { Text("File name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CodeLanguage.entries.forEach { lang ->
                            GlassChip(lang.label, selected = newFileLang == lang) {
                                newFileLang = lang
                                val stem = newFileName.substringBeforeLast('.').ifBlank { "script" }
                                newFileName = "$stem.${lang.ext}"
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = newFileName.trim().ifBlank { "script.${newFileLang.ext}" }
                    onCreateFile(clean, newFileLang, newFileLang.template)
                    showNewDialog = false
                    showFilesSheet = false
                }) { Text("Create", color = DayColors.CyanPrimary, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showNewDialog = false }) { Text("Cancel") }
            }
        )
    }
}
