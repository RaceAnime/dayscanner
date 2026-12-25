package com.dayscanner.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dayscanner.app.data.ScanPage
import com.dayscanner.app.engine.OcrLanguage
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors

@Composable
fun OcrScreen(
    docTitle: String,
    page: ScanPage,
    latestOcr: String,
    onBack: () -> Unit,
    onRunOcr: (OcrLanguage) -> Unit,
    onShare: (String) -> Unit,
    onSaveTxt: (String, String) -> Unit
) {
    val context = LocalContext.current
    var lang by remember { mutableStateOf(OcrLanguage.ENGLISH) }
    val displayText = if (page.ocrText.isNotBlank()) page.ocrText else latestOcr

    LaunchedEffect(page.id) {
        if (page.ocrText.isBlank()) {
            onRunOcr(lang)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Offline OCR Text", style = MaterialTheme.typography.titleLarge)
                Text("Runs 100% on-device · English & Hindi", style = MaterialTheme.typography.labelMedium)
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OcrLanguage.entries.forEach { option ->
                GlassChip(option.label, selected = lang == option) {
                    lang = option
                    onRunOcr(option)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        GlassCard(
            shape = RoundedCornerShape(24.dp),
            strong = true,
            contentPadding = PaddingValues(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (displayText.isBlank()) {
                Column(
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Text(
                        "No extracted text yet.",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Choose a language above or tap Extract Again.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DayColors.InkMuted
                    )
                }
            } else {
                SelectionContainer {
                    Text(
                        text = displayText,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CyanGradientButton(
                text = "Re-scan",
                icon = Icons.Rounded.AutoAwesome,
                modifier = Modifier.weight(1f),
                onClick = { onRunOcr(lang) }
            )
            GlassIconButton(Icons.Rounded.ContentCopy, "Copy") {
                if (displayText.isNotBlank()) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("OCR Text", displayText))
                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                }
            }
            GlassIconButton(Icons.Rounded.Share, "Share") {
                if (displayText.isNotBlank()) onShare(displayText)
            }
            GlassIconButton(Icons.Rounded.Download, "Save TXT") {
                if (displayText.isNotBlank()) onSaveTxt("${docTitle}_OCR", displayText)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
