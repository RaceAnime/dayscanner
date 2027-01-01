package com.dayscanner.app.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.dayscanner.app.engine.EbookAnnotation
import com.dayscanner.app.engine.EbookMeta
import com.dayscanner.app.engine.ReaderFont
import com.dayscanner.app.engine.ReaderSettings
import com.dayscanner.app.engine.ReaderTheme
import com.dayscanner.app.ui.theme.DayColors
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.roundToInt

private val HIGHLIGHT_COLORS = listOf(
    "#FEF08A" to "Yellow",
    "#A5F3FC" to "Cyan",
    "#BBF7D0" to "Green",
    "#FBCFE8" to "Pink"
)

private fun parseHexColor(hex: String, fallback: Color = Color.White): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(fallback)

private class ReaderBridge(
    private val mainHandler: Handler,
    private val onTap: (String) -> Unit,
    private val onProgressUpdate: (Float, Int, Int) -> Unit,
    private val onSelection: (String) -> Unit,
    private val onAnnotationTap: (String) -> Unit,
    private val onLayoutReady: () -> Unit
) {
    @JavascriptInterface
    fun onTapZone(zone: String) {
        mainHandler.post { onTap(zone) }
    }

    @JavascriptInterface
    fun onProgress(fraction: Float, curPage: Int, totalPages: Int) {
        mainHandler.post { onProgressUpdate(fraction, curPage, totalPages) }
    }

    @JavascriptInterface
    fun onSelectionChanged(text: String) {
        mainHandler.post { onSelection(text) }
    }

    @JavascriptInterface
    fun onAnnotationClicked(id: String) {
        mainHandler.post { onAnnotationTap(id) }
    }

    @JavascriptInterface
    fun onChapterReady() {
        mainHandler.post { onLayoutReady() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun EbookReaderScreen(
    book: EbookMeta,
    settings: ReaderSettings,
    onBack: () -> Unit,
    onUpdateSettings: (ReaderSettings) -> Unit,
    onUpdateProgress: (Int, Float) -> Unit,
    onAddBookmark: (Int, String, Float, String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onAddAnnotation: (Int, String, String, String, String, String) -> Unit,
    onDeleteAnnotation: (String) -> Unit,
    onExportNotes: () -> Unit
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var chapterIdx by remember(book.id) {
        mutableIntStateOf(book.lastChapterIdx.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0)))
    }
    var pendingScrollFraction by remember(book.id) { mutableFloatStateOf(book.lastScrollFraction) }
    var scrollFraction by remember { mutableFloatStateOf(book.lastScrollFraction) }
    var curPage by remember { mutableIntStateOf(1) }
    var totalPages by remember { mutableIntStateOf(1) }

    var hudVisible by remember { mutableStateOf(true) }
    var showFormatSheet by remember { mutableStateOf(false) }
    var showDrawerSheet by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchActiveIdx by remember { mutableIntStateOf(0) }
    var searchTotalCount by remember { mutableIntStateOf(0) }

    var selectedText by remember { mutableStateOf("") }
    var noteDialogText by remember { mutableStateOf<String?>(null) }
    var noteInput by remember { mutableStateOf("") }
    var noteColor by remember { mutableStateOf("#FEF08A") }
    var noteStyle by remember { mutableStateOf("highlight") }
    var inspectedAnn by remember { mutableStateOf<EbookAnnotation?>(null) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedKey by remember { mutableStateOf("") }
    var pageReady by remember { mutableStateOf(false) }
    var chapterRevealed by remember { mutableStateOf(false) }
    var chapterSwitchSeq by remember { mutableIntStateOf(0) }
    var lastSaveMs by remember { mutableStateOf(0L) }
    val readerScope = rememberCoroutineScope()
    // Pre-parsed raw chapter HTML cache (keeps prev / current / next chapters ready off-thread!)
    val rawChapterCache = remember(book.id) { mutableMapOf<Int, String>() }

    val latestSettings by rememberUpdatedState(settings)
    val latestBook by rememberUpdatedState(book)
    val latestChapterIdx by rememberUpdatedState(chapterIdx)

    val activeChapter = book.chapters.getOrNull(chapterIdx)
    val chapterTitle = activeChapter?.title ?: "Chapter ${chapterIdx + 1}"
    val canonicalRoot = remember(book.rootDir) {
        runCatching { File(book.rootDir).canonicalPath }.getOrDefault(book.rootDir)
    }

    val themeBg = parseHexColor(settings.theme.bgHex, Color.White)
    val themeFg = parseHexColor(settings.theme.fgHex, Color(0xFF1E293B))
    val isDarkTheme = settings.theme == ReaderTheme.SLATE || settings.theme == ReaderTheme.AMOLED
    val hudBg = if (isDarkTheme) Color(0xE8121923) else Color(0xF0FFFFFF)
    val hudBorder = if (isDarkTheme) Color(0x33FFFFFF) else Color(0x6600899D)

    val isCurrentBookmarked = book.bookmarks.any {
        it.chapterIdx == chapterIdx && kotlin.math.abs(it.scrollFraction - scrollFraction) < 0.08f
    }

    // True immersive full-screen toggle (hides status & navigation bars while reading!)
    DisposableEffect(settings.fullScreen) {
        val activity = context as? android.app.Activity
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (settings.fullScreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            val w = (context as? android.app.Activity)?.window
            if (w != null) {
                WindowCompat.getInsetsController(w, w.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    fun saveProgressThrottled(ch: Int, frac: Float, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (force || now - lastSaveMs > 900L) {
            lastSaveMs = now
            onUpdateProgress(ch, frac.coerceIn(0f, 1f))
        }
    }

    fun buildAnnotationsJson(chIdx: Int): String {
        val arr = JSONArray()
        book.annotations.filter { it.chapterIdx == chIdx }.forEach { a ->
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("text", a.selectedText)
                    .put("color", a.colorHex)
                    .put("style", a.style)
            )
        }
        return arr.toString()
    }

    fun injectReaderJs(wv: WebView, jumpFraction: Float? = null) {
        val s = latestSettings
        val css = buildString {
            append("@font-face { font-family: 'OpenDyslexic'; src: url('file:///android_asset/fonts/OpenDyslexic-Regular.otf') format('opentype'); font-weight: normal; font-style: normal; } ")
            append("html, body { background: ").append(s.theme.bgHex)
            append(" !important; color: ").append(s.theme.fgHex)
            append(" !important; font-family: ").append(s.font.cssFamily)
            append(" !important; font-size: ").append(s.fontSizePx)
            append("px !important; line-height: ").append(s.lineHeight)
            append(" !important; margin: 0 !important; padding: 0 !important; -webkit-text-size-adjust: 100%; } ")
            if (s.pagedMode) {
                append("html, body { width: 100vw !important; height: 100vh !important; overflow: hidden !important; position: relative !important; } ")
                append("#__day_paged_viewport { position: fixed; inset: 0; overflow: hidden; box-sizing: border-box; background: ").append(s.theme.bgHex).append("; } ")
                append("#__day_paged_wrap { box-sizing: border-box; will-change: transform; transition: transform 0.22s cubic-bezier(0.22, 0.61, 0.36, 1); } ")
            } else {
                append("body { box-sizing: border-box !important; overflow-x: hidden !important; overflow-y: auto !important; ")
                append("padding: 20px ").append(s.marginPx).append("px 76px ").append(s.marginPx).append("px !important; } ")
            }
            append("p, li, blockquote, dd, div, span { font-family: ").append(s.font.cssFamily).append(" !important; } ")
            append("p, li, blockquote, dd, div { color: inherit !important; background-color: transparent !important; ")
            append("text-align: ").append(if (s.justify) "justify" else "left").append("; ")
            append("word-wrap: break-word; overflow-wrap: break-word; } ")
            append("p { margin-top: 0 !important; margin-bottom: ").append(s.paragraphGapEm).append("em !important; } ")
            append("h1, h2, h3, h4, h5, h6 { color: ").append(s.theme.fgHex).append(" !important; line-height: 1.3 !important; break-after: avoid; } ")
            append("a { color: ").append(s.theme.linkHex).append(" !important; } ")
            append("img, svg, canvas, video { max-width: 100% !important; height: auto !important; break-inside: avoid; } ")
            append("pre, code { white-space: pre-wrap !important; font-family: 'Courier New', monospace !important; } ")
            append("table { max-width: 100% !important; border-collapse: collapse !important; display: block; overflow-x: auto; } ")
            append("mark.day-hl { border-radius: 3px; padding: 0 1px; color: #0F172A !important; } ")
            append("span.day-ul { border-bottom-width: 2.5px; border-bottom-style: solid; text-decoration: none; } ")
        }

        val annJson = buildAnnotationsJson(latestChapterIdx)
        val cssEsc = JSONObject.quote(css)
        val jumpVal = jumpFraction?.let { String.format(java.util.Locale.US, "%.4f", it.coerceIn(0f, 1f)) } ?: "null"

        val js = """
            (function() {
              try {
                var paged = ${s.pagedMode};
                var margin = ${s.marginPx};
                var styleId = '__day_reader_style';
                var st = document.getElementById(styleId);
                if (!st) {
                  st = document.createElement('style');
                  st.id = styleId;
                  (document.head || document.documentElement).appendChild(st);
                }
                st.textContent = $cssEsc;

                // Ensure viewport meta prevents WebView desktop-width zoom breaking pagination!
                var vpMeta = document.querySelector('meta[name="viewport"]');
                if (!vpMeta) {
                  vpMeta = document.createElement('meta');
                  vpMeta.name = 'viewport';
                  (document.head || document.documentElement).appendChild(vpMeta);
                }
                vpMeta.content = 'width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no';

                // Wrap or unwrap body children inside transform-translated multi-column viewport
                var vp = document.getElementById('__day_paged_viewport');
                var wrap = document.getElementById('__day_paged_wrap');
                if (paged) {
                  if (!vp || !wrap) {
                    vp = document.createElement('div');
                    vp.id = '__day_paged_viewport';
                    wrap = document.createElement('div');
                    wrap.id = '__day_paged_wrap';
                    while (document.body.firstChild) { wrap.appendChild(document.body.firstChild); }
                    vp.appendChild(wrap);
                    document.body.appendChild(vp);
                  }
                  window.scrollTo(0, 0);
                } else if (vp && wrap) {
                  while (wrap.firstChild) { document.body.insertBefore(wrap.firstChild, vp); }
                  vp.remove();
                  vp = null; wrap = null;
                }

                // Clear old annotations before re-applying
                var oldAnns = document.querySelectorAll('mark.day-hl, span.day-ul');
                for (var oi = 0; oi < oldAnns.length; oi++) {
                  var el = oldAnns[oi];
                  var parent = el.parentNode;
                  if (parent) {
                    while (el.firstChild) parent.insertBefore(el.firstChild, el);
                    parent.removeChild(el);
                    parent.normalize();
                  }
                }

                // Safely apply saved highlights & underlines using TreeWalker (never touches scripts/styles)
                var anns = $annJson;
                for (var ai = 0; ai < anns.length; ai++) {
                  var a = anns[ai];
                  if (!a.text || a.text.length < 2) continue;
                  var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
                  var node;
                  while ((node = walker.nextNode())) {
                    var pTag = node.parentNode && node.parentNode.tagName ? node.parentNode.tagName.toLowerCase() : '';
                    if (pTag === 'script' || pTag === 'style' || pTag === 'mark') continue;
                    var idx = node.nodeValue.indexOf(a.text);
                    if (idx !== -1) {
                      try {
                        var range = document.createRange();
                        range.setStart(node, idx);
                        range.setEnd(node, idx + a.text.length);
                        var wrapper = document.createElement(a.style === 'underline' ? 'span' : 'mark');
                        wrapper.setAttribute('data-day-ann', a.id);
                        if (a.style === 'underline') {
                          wrapper.className = 'day-ul';
                          wrapper.style.borderBottomColor = a.color;
                        } else {
                          wrapper.className = 'day-hl';
                          wrapper.style.backgroundColor = a.color;
                        }
                        range.surroundContents(wrapper);
                        break;
                      } catch (e) {}
                    }
                  }
                }

                // Configure rock-solid transform-based pagination geometry
                var curPageIdx = window.__dayCurPageIdx || 0;
                var pageStep = 1;
                var totalPages = 1;

                function layoutPages(keepIdx) {
                  if (!paged || !vp || !wrap) return;
                  var w = Math.max(window.innerWidth || document.documentElement.clientWidth || 360, 200);
                  var h = Math.max(window.innerHeight || document.documentElement.clientHeight || 600, 300);
                  var topPad = 20;
                  var botPad = 24;
                  var colW = Math.max(120, w - margin * 2);
                  var gap = Math.max(24, margin * 2);
                  var colH = Math.max(180, h - topPad - botPad);

                  vp.style.padding = topPad + 'px ' + margin + 'px ' + botPad + 'px ' + margin + 'px';
                  vp.style.width = w + 'px';
                  vp.style.height = h + 'px';

                  wrap.style.transform = 'none';
                  wrap.style.width = colW + 'px';
                  wrap.style.height = colH + 'px';
                  wrap.style.columnWidth = colW + 'px';
                  wrap.style.webkitColumnWidth = colW + 'px';
                  wrap.style.columnGap = gap + 'px';
                  wrap.style.webkitColumnGap = gap + 'px';
                  wrap.style.columnFill = 'auto';
                  wrap.style.webkitColumnFill = 'auto';

                  pageStep = colW + gap;
                  var sw = Math.max(wrap.scrollWidth, colW);
                  totalPages = Math.max(1, Math.round((sw + gap) / pageStep));
                  // Extra check if trailing text spilled slightly into an extra column
                  if (wrap.scrollWidth > totalPages * pageStep - gap + 8) totalPages += 1;

                  if (typeof keepIdx === 'number') curPageIdx = keepIdx;
                  curPageIdx = Math.max(0, Math.min(totalPages - 1, curPageIdx));
                  window.__dayCurPageIdx = curPageIdx;
                  window.__dayPageStep = pageStep;
                  window.__dayTotalPages = totalPages;

                  wrap.style.transition = 'none';
                  wrap.style.transform = 'translate3d(' + (-curPageIdx * pageStep) + 'px, 0, 0)';
                  void wrap.offsetWidth;
                  wrap.style.transition = 'transform 0.22s cubic-bezier(0.22, 0.61, 0.36, 1)';
                }

                function computeProgress() {
                  if (paged) {
                    var tot = window.__dayTotalPages || 1;
                    var cur = (window.__dayCurPageIdx || 0) + 1;
                    var frac = tot <= 1 ? 0 : (cur - 1) / (tot - 1);
                    if (window.DayReader) window.DayReader.onProgress(frac, cur, tot);
                  } else {
                    var maxS = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
                    var curS = Math.max(0, window.scrollY || document.documentElement.scrollTop);
                    var f = Math.min(1, curS / maxS);
                    if (window.DayReader) window.DayReader.onProgress(f, 1, 1);
                  }
                }

                window.__dayJumpFraction = function(frac) {
                  if (paged) {
                    layoutPages();
                    var tot = window.__dayTotalPages || 1;
                    var targetPage = Math.round(Math.max(0, Math.min(1, frac)) * (tot - 1));
                    window.__dayCurPageIdx = targetPage;
                    var w2 = document.getElementById('__day_paged_wrap');
                    if (w2) w2.style.transform = 'translate3d(' + (-targetPage * (window.__dayPageStep || 1)) + 'px, 0, 0)';
                    computeProgress();
                  } else {
                    var maxS = Math.max(0, document.documentElement.scrollHeight - window.innerHeight);
                    window.scrollTo(0, frac * maxS);
                    setTimeout(computeProgress, 60);
                  }
                };

                window.__dayTurnPage = function(dir) {
                  if (!paged) {
                    var step = window.innerHeight * 0.82;
                    window.scrollBy({ top: dir * step, behavior: 'smooth' });
                    setTimeout(computeProgress, 240);
                    return;
                  }
                  var tot = window.__dayTotalPages || 1;
                  var cur = window.__dayCurPageIdx || 0;
                  var next = cur + dir;
                  if (next < 0) {
                    if (window.DayReader) window.DayReader.onTapZone('prevChapter');
                    return;
                  }
                  if (next >= tot) {
                    if (window.DayReader) window.DayReader.onTapZone('nextChapter');
                    return;
                  }
                  window.__dayCurPageIdx = next;
                  var w2 = document.getElementById('__day_paged_wrap');
                  if (w2) w2.style.transform = 'translate3d(' + (-next * (window.__dayPageStep || 1)) + 'px, 0, 0)';
                  computeProgress();
                };

                window.__dayClearSelection = function() {
                  var sel = window.getSelection();
                  if (sel) sel.removeAllRanges();
                  if (window.DayReader) window.DayReader.onSelectionChanged('');
                };

                if (!window.__dayListenersBound) {
                  window.__dayListenersBound = true;
                  var scrollTimer = null;
                  window.addEventListener('scroll', function() {
                    if (window.__dayPagedMode) return;
                    clearTimeout(scrollTimer);
                    scrollTimer = setTimeout(computeProgress, 110);
                  }, { passive: true });

                  document.addEventListener('selectionchange', function() {
                    var sel = window.getSelection();
                    var txt = sel ? sel.toString().trim() : '';
                    if (window.DayReader) window.DayReader.onSelectionChanged(txt.length >= 2 ? txt.slice(0, 1200) : '');
                  });

                  var tsX = 0, tsY = 0, tsTime = 0;
                  document.addEventListener('touchstart', function(e) {
                    if (e.touches.length === 1) {
                      tsX = e.touches[0].clientX;
                      tsY = e.touches[0].clientY;
                      tsTime = Date.now();
                    }
                  }, { passive: true });

                  document.addEventListener('touchend', function(e) {
                    if (e.changedTouches.length !== 1) return;
                    var dx = e.changedTouches[0].clientX - tsX;
                    var dy = e.changedTouches[0].clientY - tsY;
                    var dt = Date.now() - tsTime;
                    var sel = window.getSelection();
                    if (sel && sel.toString().trim().length >= 2) return;

                    // Horizontal swipe in paged mode
                    if (window.__dayPagedMode && Math.abs(dx) > 40 && Math.abs(dx) > Math.abs(dy) * 1.25 && dt < 650) {
                      window.__dayTurnPage(dx < 0 ? 1 : -1);
                      return;
                    }
                    // Tap detection
                    if (Math.abs(dx) < 14 && Math.abs(dy) < 14 && dt < 380) {
                      var target = e.target;
                      if (target && target.closest && target.closest('a, button, input, select')) return;
                      var annEl = target && target.closest ? target.closest('[data-day-ann]') : null;
                      if (annEl) {
                        if (window.DayReader) window.DayReader.onAnnotationClicked(annEl.getAttribute('data-day-ann'));
                        return;
                      }
                      var x = e.changedTouches[0].clientX;
                      var w = window.innerWidth || 1;
                      if (x < w * 0.28) {
                        if (window.DayReader) window.DayReader.onTapZone('left');
                      } else if (x > w * 0.72) {
                        if (window.DayReader) window.DayReader.onTapZone('right');
                      } else {
                        if (window.DayReader) window.DayReader.onTapZone('center');
                      }
                    }
                  }, { passive: true });
                }

                window.__dayPagedMode = paged;
                if (paged) {
                  var j = $jumpVal;
                  setTimeout(function() {
                    layoutPages(j !== null ? undefined : window.__dayCurPageIdx);
                    if (j !== null) window.__dayJumpFraction(j);
                    else computeProgress();
                    if (window.DayReader && window.DayReader.onChapterReady) window.DayReader.onChapterReady();
                  }, 50);
                  // Re-measure quietly once images/fonts settle (without flashing curtain)
                  setTimeout(function() { layoutPages(); computeProgress(); }, 320);
                } else {
                  var j2 = $jumpVal;
                  if (j2 !== null) setTimeout(function() {
                    window.__dayJumpFraction(j2);
                    if (window.DayReader && window.DayReader.onChapterReady) window.DayReader.onChapterReady();
                  }, 45);
                  else setTimeout(function() {
                    computeProgress();
                    if (window.DayReader && window.DayReader.onChapterReady) window.DayReader.onChapterReady();
                  }, 45);
                }
              } catch (err) {
                if (window.DayReader && window.DayReader.onChapterReady) window.DayReader.onChapterReady();
              }
            })();
        """.trimIndent()
        wv.evaluateJavascript(js, null)
    }

    fun buildInlineStyleTag(s: ReaderSettings): String {
        val baseCss = buildString {
            append("@font-face { font-family: 'OpenDyslexic'; src: url('file:///android_asset/fonts/OpenDyslexic-Regular.otf') format('opentype'); font-weight: normal; font-style: normal; } ")
            append("html, body { background: ").append(s.theme.bgHex)
            append(" !important; color: ").append(s.theme.fgHex)
            append(" !important; font-family: ").append(s.font.cssFamily)
            append(" !important; font-size: ").append(s.fontSizePx)
            append("px !important; line-height: ").append(s.lineHeight)
            append(" !important; margin: 0 !important; padding: 0 !important; -webkit-text-size-adjust: 100%; } ")
            if (s.pagedMode) {
                append("html, body { width: 100vw !important; height: 100vh !important; overflow: hidden !important; } ")
            } else {
                append("body { box-sizing: border-box !important; overflow-x: hidden !important; overflow-y: auto !important; padding: 20px ").append(s.marginPx).append("px 76px ").append(s.marginPx).append("px !important; } ")
            }
            append("a { color: ").append(s.theme.linkHex).append(" !important; } ")
            append("img, svg, canvas, video { max-width: 100% !important; height: auto !important; } ")
        }
        return "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no\">" +
            "<style id=\"__day_reader_style\">$baseCss</style>"
    }

    fun readAndPrepareChapter(chIdx: Int, s: ReaderSettings): Pair<String, String>? {
        val ch = book.chapters.getOrNull(chIdx) ?: return null
        val file = File(book.rootDir, ch.relativePath)
        if (!file.exists()) return null
        val raw = rawChapterCache[chIdx] ?: runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.also {
            if (rawChapterCache.size >= 4) {
                val oldest = rawChapterCache.keys.firstOrNull { kotlin.math.abs(it - chIdx) > 1 }
                if (oldest != null) rawChapterCache.remove(oldest)
            }
            rawChapterCache[chIdx] = it
        } ?: return null
        val clean = if (s.enableChapterJs) raw else raw.replace(Regex("(?is)<script[^>]*>.*?</script>"), "")
        val styleTag = buildInlineStyleTag(s)
        val styled = when {
            Regex("(?i)</head>").containsMatchIn(clean) -> clean.replaceFirst(Regex("(?i)</head>"), "$styleTag</head>")
            Regex("(?i)<body").containsMatchIn(clean) -> clean.replaceFirst(Regex("(?i)<body"), "<head>$styleTag</head><body")
            else -> "<!DOCTYPE html><html><head>$styleTag</head><body>$clean</body></html>"
        }
        return Uri.fromFile(file).toString() to styled
    }

    fun preloadAdjacentChapters(centerIdx: Int) {
        readerScope.launch(Dispatchers.IO) {
            listOf(centerIdx + 1, centerIdx - 1).forEach { adj ->
                if (adj in book.chapters.indices && !rawChapterCache.containsKey(adj)) {
                    val ch = book.chapters[adj]
                    val f = File(book.rootDir, ch.relativePath)
                    if (f.exists()) {
                        runCatching { f.readText(Charsets.UTF_8) }.getOrNull()?.let { txt ->
                            rawChapterCache[adj] = txt
                        }
                    }
                }
            }
        }
    }

    fun loadChapter(wv: WebView, chIdx: Int, targetFraction: Float) {
        pendingScrollFraction = targetFraction
        pageReady = false
        chapterRevealed = false
        val mySeq = ++chapterSwitchSeq
        val sSnapshot = latestSettings
        lastLoadedKey = "$chIdx:${sSnapshot.enableChapterJs}"

        readerScope.launch {
            val prepared = withContext(Dispatchers.IO) {
                readAndPrepareChapter(chIdx, sSnapshot)
            }
            if (prepared != null && mySeq == chapterSwitchSeq) {
                val (fileUrl, styledHtml) = prepared
                wv.setBackgroundColor(android.graphics.Color.parseColor(sSnapshot.theme.bgHex))
                wv.loadDataWithBaseURL(fileUrl, styledHtml, "text/html", "UTF-8", null)
                preloadAdjacentChapters(chIdx)
            } else if (mySeq == chapterSwitchSeq) {
                chapterRevealed = true
            }
            // Safety fallback: never keep the theme curtain closed longer than 550ms
            delay(550L)
            if (mySeq == chapterSwitchSeq && !chapterRevealed) {
                chapterRevealed = true
            }
        }
    }

    fun goToChapter(newIdx: Int, startFraction: Float = 0f) {
        val clamped = newIdx.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))
        if (clamped == chapterIdx && startFraction == scrollFraction) return
        chapterIdx = clamped
        scrollFraction = startFraction
        saveProgressThrottled(clamped, startFraction, force = true)
        webViewRef?.let { loadChapter(it, clamped, startFraction) }
    }

    // Re-apply CSS / Pagination / Annotations whenever formatting or annotations change
    LaunchedEffect(
        pageReady,
        settings.theme,
        settings.font,
        settings.fontSizePx,
        settings.lineHeight,
        settings.paragraphGapEm,
        settings.marginPx,
        settings.justify,
        settings.pagedMode,
        book.annotations.size
    ) {
        if (pageReady) {
            webViewRef?.let { injectReaderJs(it, null) }
        }
    }

    // Reload chapter cleanly if Chapter JS toggle changes
    LaunchedEffect(settings.enableChapterJs) {
        val wv = webViewRef ?: return@LaunchedEffect
        val key = "$chapterIdx:${settings.enableChapterJs}"
        if (lastLoadedKey.isNotEmpty() && lastLoadedKey != key) {
            loadChapter(wv, chapterIdx, scrollFraction)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            saveProgressThrottled(chapterIdx, scrollFraction, force = true)
            webViewRef?.destroy()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(themeBg)) {
        // Offline WebView Surface
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.parseColor(settings.theme.bgHex))
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = WebView.OVER_SCROLL_NEVER
                    this.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = true
                        allowContentAccess = false
                        @Suppress("DEPRECATION")
                        allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        allowUniversalAccessFromFileURLs = false
                        blockNetworkLoads = true
                        blockNetworkImage = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        builtInZoomControls = false
                        displayZoomControls = false
                        cacheMode = WebSettings.LOAD_NO_CACHE
                    }

                    addJavascriptInterface(
                        ReaderBridge(
                            mainHandler = mainHandler,
                            onTap = { zone ->
                                when (zone) {
                                    "center" -> hudVisible = !hudVisible
                                    "left" -> {
                                        if (latestSettings.pagedMode) {
                                            evaluateJavascript("window.__dayTurnPage && window.__dayTurnPage(-1);", null)
                                        } else {
                                            hudVisible = !hudVisible
                                        }
                                    }
                                    "right" -> {
                                        if (latestSettings.pagedMode) {
                                            evaluateJavascript("window.__dayTurnPage && window.__dayTurnPage(1);", null)
                                        } else {
                                            hudVisible = !hudVisible
                                        }
                                    }
                                    "prevChapter" -> if (latestChapterIdx > 0) goToChapter(latestChapterIdx - 1, 1f)
                                    "nextChapter" -> if (latestChapterIdx < latestBook.chapters.lastIndex) goToChapter(latestChapterIdx + 1, 0f)
                                }
                            },
                            onProgressUpdate = { frac, cp, tp ->
                                scrollFraction = frac.coerceIn(0f, 1f)
                                curPage = cp.coerceAtLeast(1)
                                totalPages = tp.coerceAtLeast(1)
                                saveProgressThrottled(latestChapterIdx, scrollFraction, force = false)
                            },
                            onSelection = { txt -> selectedText = txt },
                            onAnnotationTap = { id ->
                                inspectedAnn = latestBook.annotations.firstOrNull { it.id == id }
                            },
                            onLayoutReady = {
                                chapterRevealed = true
                            }
                        ),
                        "DayReader"
                    )

                    setFindListener { activeOrdinal, numberOfMatches, isDone ->
                        if (isDone) {
                            searchTotalCount = numberOfMatches
                            searchActiveIdx = if (numberOfMatches > 0) activeOrdinal + 1 else 0
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val url = request?.url ?: return emptyResponse()
                            val scheme = url.scheme?.lowercase().orEmpty()
                            // Allow bundled offline OpenDyslexic font from app assets!
                            if (url.toString() == "file:///android_asset/fonts/OpenDyslexic-Regular.otf") {
                                return runCatching {
                                    WebResourceResponse(
                                        "font/otf",
                                        null,
                                        context.assets.open("fonts/OpenDyslexic-Regular.otf")
                                    )
                                }.getOrNull() ?: emptyResponse()
                            }
                            // Strict 100% offline boundary: allow ONLY local files inside this book's folder!
                            if (scheme != "file") return emptyResponse()
                            val path = url.path ?: return emptyResponse()
                            val canonical = runCatching { File(path).canonicalPath }.getOrNull() ?: return emptyResponse()
                            if (!canonical.startsWith(canonicalRoot + File.separator)) return emptyResponse()
                            if (!latestSettings.enableChapterJs && canonical.endsWith(".js", true)) return emptyResponse()
                            return null
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val url = request?.url ?: return true
                            val scheme = url.scheme?.lowercase().orEmpty()
                            if (scheme == "file") {
                                val targetPath = url.path ?: return true
                                val targetCanonical = runCatching { File(targetPath).canonicalPath }.getOrNull() ?: return true
                                val matchedIdx = book.chapters.indexOfFirst {
                                    runCatching { File(book.rootDir, it.relativePath).canonicalPath }.getOrNull() == targetCanonical
                                }
                                if (matchedIdx != -1) {
                                    goToChapter(matchedIdx, 0f)
                                    return true
                                }
                            }
                            // Block any external http/https links cleanly offline
                            return true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            pageReady = true
                            val jump = pendingScrollFraction
                            view?.let { injectReaderJs(it, jump) }
                        }
                    }

                    webViewRef = this
                    loadChapter(this, chapterIdx, pendingScrollFraction)
                }
            },
            update = { wv ->
                wv.setBackgroundColor(android.graphics.Color.parseColor(settings.theme.bgHex))
            },
            modifier = Modifier.fillMaxSize()
        )

        // Opaque theme-matched crossfade curtain (eliminates white/unstyled flash on chapter switches!)
        val curtainAlpha by animateFloatAsState(
            targetValue = if (chapterRevealed) 0f else 1f,
            animationSpec = tween(durationMillis = if (chapterRevealed) 160 else 60),
            label = "chapterCurtain"
        )
        if (curtainAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(curtainAlpha)
                    .background(themeBg)
            )
        }

        // Subtle software brightness dimmer overlay (non-touch-intercepting)
        val dimAlpha = (1f - settings.brightness).coerceIn(0f, 0.65f)
        if (dimAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = dimAlpha))
            )
        }

        // Top HUD Bar
        AnimatedVisibility(
            visible = hudVisible || searchOpen,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(hudBg)
                    .border(0.5.dp, hudBorder)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    IconButton(onClick = {
                        saveProgressThrottled(chapterIdx, scrollFraction, force = true)
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = themeFg)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            book.title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = themeFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            chapterTitle,
                            fontSize = 11.sp,
                            color = themeFg.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onUpdateSettings(settings.copy(fullScreen = !settings.fullScreen)) }) {
                        Icon(
                            if (settings.fullScreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            "Full screen",
                            tint = if (settings.fullScreen) DayColors.CyanPrimary else themeFg
                        )
                    }
                    IconButton(onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) {
                            searchQuery = ""
                            webViewRef?.clearMatches()
                        }
                    }) {
                        Icon(Icons.Rounded.Search, "Search", tint = themeFg)
                    }
                    IconButton(onClick = {
                        onAddBookmark(chapterIdx, chapterTitle, scrollFraction, chapterTitle)
                    }) {
                        Icon(
                            if (isCurrentBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            "Bookmark",
                            tint = if (isCurrentBookmarked) DayColors.CyanPrimary else themeFg
                        )
                    }
                    IconButton(onClick = { showDrawerSheet = true }) {
                        Icon(Icons.AutoMirrored.Rounded.List, "Contents", tint = themeFg)
                    }
                }

                // In-Chapter Search Strip
                if (searchOpen) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isDarkTheme) Color(0xFF1E293B) else Color(0xFFF1F5F9))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text("Search in chapter…", fontSize = 13.sp, color = themeFg.copy(alpha = 0.5f))
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { q ->
                                    searchQuery = q
                                    if (q.isNotBlank()) webViewRef?.findAllAsync(q)
                                    else {
                                        webViewRef?.clearMatches()
                                        searchTotalCount = 0; searchActiveIdx = 0
                                    }
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = themeFg),
                                cursorBrush = SolidColor(DayColors.CyanPrimary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchQuery.isNotBlank()) {
                            Text(
                                "$searchActiveIdx/$searchTotalCount",
                                fontSize = 11.sp,
                                color = themeFg.copy(alpha = 0.7f),
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                            Icon(
                                Icons.Rounded.KeyboardArrowUp,
                                "Previous match",
                                tint = themeFg,
                                modifier = Modifier
                                    .size(22.dp)
                                    .clickable { webViewRef?.findNext(false) }
                            )
                            Icon(
                                Icons.Rounded.KeyboardArrowDown,
                                "Next match",
                                tint = themeFg,
                                modifier = Modifier
                                    .size(22.dp)
                                    .clickable { webViewRef?.findNext(true) }
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Rounded.Close,
                            "Close search",
                            tint = themeFg,
                            modifier = Modifier
                                .size(20.dp)
                                .clickable {
                                    searchOpen = false
                                    searchQuery = ""
                                    webViewRef?.clearMatches()
                                }
                        )
                    }
                }
            }
        }

        // Custom Floating Selection Action Bar (Highlights, Underline, Note, Copy)
        AnimatedVisibility(
            visible = selectedText.isNotBlank(),
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = if (hudVisible) 136.dp else 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (isDarkTheme) Color(0xF51E293B) else Color(0xFAFFFFFF))
                    .border(1.dp, DayColors.CyanPrimary.copy(alpha = 0.35f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                HIGHLIGHT_COLORS.forEach { (hex, label) ->
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(parseHexColor(hex))
                            .border(1.dp, Color.Black.copy(alpha = 0.15f), CircleShape)
                            .clickable {
                                val snippet = selectedText
                                onAddAnnotation(chapterIdx, chapterTitle, snippet, hex, "highlight", "")
                                webViewRef?.evaluateJavascript("window.__dayClearSelection && window.__dayClearSelection();", null)
                                selectedText = ""
                                Toast.makeText(context, "$label highlight saved", Toast.LENGTH_SHORT).show()
                            }
                    )
                }
                Icon(
                    Icons.Rounded.FormatUnderlined,
                    "Underline",
                    tint = DayColors.CyanPrimary,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable {
                            val snippet = selectedText
                            onAddAnnotation(chapterIdx, chapterTitle, snippet, "#00899D", "underline", "")
                            webViewRef?.evaluateJavascript("window.__dayClearSelection && window.__dayClearSelection();", null)
                            selectedText = ""
                            Toast.makeText(context, "Underline saved", Toast.LENGTH_SHORT).show()
                        }
                        .padding(3.dp)
                )
                Icon(
                    Icons.Rounded.EditNote,
                    "Add note",
                    tint = themeFg,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable {
                            noteDialogText = selectedText
                            noteInput = ""
                            noteColor = "#FEF08A"
                            noteStyle = "highlight"
                        }
                        .padding(3.dp)
                )
                Icon(
                    Icons.Rounded.ContentCopy,
                    "Copy",
                    tint = themeFg,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Quote", selectedText))
                            webViewRef?.evaluateJavascript("window.__dayClearSelection && window.__dayClearSelection();", null)
                            selectedText = ""
                            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                        }
                        .padding(3.dp)
                )
            }
        }

        // Bottom HUD Bar
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(hudBg)
                    .border(0.5.dp, hudBorder)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    IconButton(
                        enabled = chapterIdx > 0,
                        onClick = { goToChapter(chapterIdx - 1, 0f) }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            "Previous chapter",
                            tint = if (chapterIdx > 0) themeFg else themeFg.copy(alpha = 0.25f)
                        )
                    }
                    Slider(
                        value = scrollFraction.coerceIn(0f, 1f),
                        onValueChange = { scrollFraction = it },
                        onValueChangeFinished = {
                            val f = String.format(java.util.Locale.US, "%.4f", scrollFraction)
                            webViewRef?.evaluateJavascript("window.__dayJumpFraction && window.__dayJumpFraction($f);", null)
                            saveProgressThrottled(chapterIdx, scrollFraction, force = true)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = DayColors.CyanPrimary,
                            activeTrackColor = DayColors.CyanPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        enabled = chapterIdx < book.chapters.lastIndex,
                        onClick = { goToChapter(chapterIdx + 1, 0f) }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowForward,
                            "Next chapter",
                            tint = if (chapterIdx < book.chapters.lastIndex) themeFg else themeFg.copy(alpha = 0.25f)
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)
                ) {
                    val statusText = if (settings.pagedMode) {
                        "Ch ${chapterIdx + 1}/${book.chapters.size} · Page $curPage/$totalPages"
                    } else {
                        "Ch ${chapterIdx + 1}/${book.chapters.size} · ${(scrollFraction * 100f).roundToInt()}%"
                    }
                    Text(statusText, fontSize = 11.sp, color = themeFg.copy(alpha = 0.75f))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(DayColors.CyanPrimary.copy(alpha = 0.14f))
                                .clickable { onUpdateSettings(settings.copy(pagedMode = !settings.pagedMode)) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                if (settings.pagedMode) Icons.Rounded.SwapHoriz else Icons.Rounded.SwapVert,
                                null,
                                tint = DayColors.CyanPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (settings.pagedMode) "Paged" else "Scroll",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = DayColors.CyanPrimary
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(DayColors.CyanPrimary.copy(alpha = 0.14f))
                                .clickable { showFormatSheet = true }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Icon(Icons.Rounded.FormatSize, null, tint = DayColors.CyanPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Aa", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DayColors.CyanPrimary)
                        }
                    }
                }
            }
        }
    }

    // Add Highlight/Underline Note Dialog
    noteDialogText?.let { targetText ->
        AlertDialog(
            onDismissRequest = { noteDialogText = null },
            title = { Text("Save Highlight & Note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "\"${targetText.take(140)}${if (targetText.length > 140) "…" else ""}\"",
                        fontSize = 12.sp,
                        color = DayColors.InkMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        HIGHLIGHT_COLORS.forEach { (hex, _) ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(parseHexColor(hex))
                                    .border(
                                        if (noteColor == hex) 2.5.dp else 1.dp,
                                        if (noteColor == hex) DayColors.CyanPrimary else Color.Gray,
                                        CircleShape
                                    )
                                    .clickable { noteColor = hex }
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (noteStyle == "highlight") "Highlight" else "Underline",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = DayColors.CyanPrimary,
                            textDecoration = if (noteStyle == "underline") TextDecoration.Underline else TextDecoration.None,
                            modifier = Modifier.clickable {
                                noteStyle = if (noteStyle == "highlight") "underline" else "highlight"
                            }
                        )
                    }
                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        label = { Text("Optional note") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onAddAnnotation(chapterIdx, chapterTitle, targetText, noteColor, noteStyle, noteInput.trim())
                    webViewRef?.evaluateJavascript("window.__dayClearSelection && window.__dayClearSelection();", null)
                    selectedText = ""
                    noteDialogText = null
                }) { Text("Save", color = DayColors.CyanPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { noteDialogText = null }) { Text("Cancel") }
            }
        )
    }

    // Inspect clicked annotation dialog
    inspectedAnn?.let { ann ->
        AlertDialog(
            onDismissRequest = { inspectedAnn = null },
            title = { Text(if (ann.style == "underline") "Underline" else "Highlight") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(parseHexColor(ann.colorHex).copy(alpha = 0.35f))
                            .padding(10.dp)
                    ) {
                        Text(ann.selectedText, fontSize = 13.sp, color = Color(0xFF0F172A))
                    }
                    if (ann.note.isNotBlank()) {
                        Text("Note: ${ann.note}", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Highlight", ann.selectedText))
                    inspectedAnn = null
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy") }
            },
            dismissButton = {
                TextButton(onClick = {
                    onDeleteAnnotation(ann.id)
                    inspectedAnn = null
                }) { Text("Delete", color = Color(0xFFDC2626)) }
            }
        )
    }

    // Aa Formatting Sheet
    if (showFormatSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFormatSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Reading Style", style = MaterialTheme.typography.titleLarge)

                // Theme swatches
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    ReaderTheme.entries.forEach { t ->
                        val active = settings.theme == t
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(parseHexColor(t.bgHex))
                                .border(
                                    if (active) 2.5.dp else 1.dp,
                                    if (active) DayColors.CyanPrimary else Color(0x3364748B),
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable { onUpdateSettings(settings.copy(theme = t)) }
                                .padding(vertical = 10.dp)
                        ) {
                            Text("Aa", color = parseHexColor(t.fgHex), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(t.label, color = parseHexColor(t.mutedHex), fontSize = 10.sp)
                        }
                    }
                }

                // Font selector
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    ReaderFont.entries.forEach { f ->
                        val active = settings.font == f
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (active) DayColors.CyanPrimary else Color(0x1800899D))
                                .clickable { onUpdateSettings(settings.copy(font = f)) }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                f.label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) Color.White else DayColors.DeepTeal
                            )
                        }
                    }
                }

                // Font size
                SliderSettingRow(
                    label = "Font Size",
                    valueText = "${settings.fontSizePx} px",
                    value = settings.fontSizePx.toFloat(),
                    range = 12f..34f,
                    onChange = { onUpdateSettings(settings.copy(fontSizePx = it.roundToInt())) }
                )
                SliderSettingRow(
                    label = "Line Spacing",
                    valueText = String.format("%.2f×", settings.lineHeight),
                    value = settings.lineHeight,
                    range = 1.2f..2.2f,
                    onChange = { onUpdateSettings(settings.copy(lineHeight = it)) }
                )
                SliderSettingRow(
                    label = "Paragraph Gap",
                    valueText = String.format("%.2f em", settings.paragraphGapEm),
                    value = settings.paragraphGapEm,
                    range = 0.3f..2.0f,
                    onChange = { onUpdateSettings(settings.copy(paragraphGapEm = it)) }
                )
                SliderSettingRow(
                    label = "Side Margins",
                    valueText = "${settings.marginPx} px",
                    value = settings.marginPx.toFloat(),
                    range = 10f..56f,
                    onChange = { onUpdateSettings(settings.copy(marginPx = it.roundToInt())) }
                )
                SliderSettingRow(
                    label = "Screen Dimmer",
                    valueText = "${(settings.brightness * 100f).roundToInt()}%",
                    value = settings.brightness,
                    range = 0.35f..1.0f,
                    onChange = { onUpdateSettings(settings.copy(brightness = it)) }
                )

                ToggleSettingRow(
                    label = "Full-Screen Mode",
                    subtitle = "Hide status & navigation bars while reading",
                    checked = settings.fullScreen,
                    onChange = { onUpdateSettings(settings.copy(fullScreen = it)) }
                )
                ToggleSettingRow(
                    label = "Paged Reading Mode",
                    subtitle = "Swipe or tap edges like a printed book",
                    checked = settings.pagedMode,
                    onChange = { onUpdateSettings(settings.copy(pagedMode = it)) }
                )
                ToggleSettingRow(
                    label = "Justify Text",
                    subtitle = "Even left and right paragraph edges",
                    checked = settings.justify,
                    onChange = { onUpdateSettings(settings.copy(justify = it)) }
                )
                ToggleSettingRow(
                    label = "Interactive Chapter JS",
                    subtitle = "Run embedded offline scripts inside EPUBs",
                    checked = settings.enableChapterJs,
                    onChange = { onUpdateSettings(settings.copy(enableChapterJs = it)) }
                )
            }
        }
    }

    // TOC / Bookmarks / Highlights Drawer Sheet
    if (showDrawerSheet) {
        var tabIdx by remember { mutableIntStateOf(0) }
        ModalBottomSheet(
            onDismissRequest = { showDrawerSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.75f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.AutoStories, null, tint = DayColors.CyanPrimary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        book.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onExportNotes) {
                        Icon(Icons.Rounded.Share, "Export highlights", tint = DayColors.CyanPrimary)
                    }
                }
                TabRow(selectedTabIndex = tabIdx) {
                    Tab(selected = tabIdx == 0, onClick = { tabIdx = 0 }, text = { Text("TOC (${book.chapters.size})") })
                    Tab(selected = tabIdx == 1, onClick = { tabIdx = 1 }, text = { Text("Marks (${book.bookmarks.size})") })
                    Tab(selected = tabIdx == 2, onClick = { tabIdx = 2 }, text = { Text("Notes (${book.annotations.size})") })
                }
                when (tabIdx) {
                    0 -> LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(book.chapters, key = { it.index }) { ch ->
                            val isCurrent = ch.index == chapterIdx
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isCurrent) DayColors.CyanPrimary.copy(alpha = 0.14f) else Color.Transparent)
                                    .clickable {
                                        showDrawerSheet = false
                                        goToChapter(ch.index, 0f)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 11.dp)
                            ) {
                                Text(
                                    "${ch.index + 1}.",
                                    fontSize = 12.sp,
                                    color = DayColors.InkMuted,
                                    modifier = Modifier.width(34.dp)
                                )
                                Text(
                                    ch.title,
                                    fontSize = 14.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isCurrent) DayColors.CyanPrimary else DayColors.DeepTeal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    1 -> if (book.bookmarks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No bookmarks yet. Tap the ribbon icon while reading.", color = DayColors.InkMuted, fontSize = 13.sp)
                        }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(book.bookmarks.sortedByDescending { it.createdAt }, key = { it.id }) { bm ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(0x0D00899D))
                                        .clickable {
                                            showDrawerSheet = false
                                            goToChapter(bm.chapterIdx, bm.scrollFraction)
                                        }
                                        .padding(12.dp)
                                ) {
                                    Icon(Icons.Rounded.Bookmark, null, tint = DayColors.CyanPrimary, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bm.chapterTitle, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                        Text("At ${(bm.scrollFraction * 100f).roundToInt()}%", fontSize = 11.sp, color = DayColors.InkMuted)
                                    }
                                    IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                        Icon(Icons.Rounded.Delete, "Delete", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                    2 -> if (book.annotations.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Select any sentence while reading to highlight or underline it.", color = DayColors.InkMuted, fontSize = 13.sp)
                        }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(book.annotations.sortedByDescending { it.createdAt }, key = { it.id }) { ann ->
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(parseHexColor(ann.colorHex).copy(alpha = 0.22f))
                                        .clickable {
                                            showDrawerSheet = false
                                            goToChapter(ann.chapterIdx, 0f)
                                        }
                                        .padding(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            ann.selectedText,
                                            fontSize = 13.sp,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                            color = Color(0xFF0F172A)
                                        )
                                        if (ann.note.isNotBlank()) {
                                            Spacer(Modifier.height(3.dp))
                                            Text("Note: ${ann.note}", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = DayColors.DeepTeal)
                                        }
                                        Spacer(Modifier.height(2.dp))
                                        Text("${ann.chapterTitle} · ${ann.style}", fontSize = 10.sp, color = DayColors.InkMuted)
                                    }
                                    IconButton(onClick = { onDeleteAnnotation(ann.id) }) {
                                        Icon(Icons.Rounded.Delete, "Delete", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SliderSettingRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(valueText, fontSize = 12.sp, color = DayColors.CyanPrimary, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = DayColors.CyanPrimary,
                activeTrackColor = DayColors.CyanPrimary
            )
        )
    }
}

@Composable
private fun ToggleSettingRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 11.sp, color = DayColors.InkMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = DayColors.CyanPrimary)
        )
    }
}

private fun emptyResponse(): WebResourceResponse =
    WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
