package com.dayscanner.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dayscanner.app.ui.components.CyanGradientButton
import com.dayscanner.app.ui.components.GlassCard
import com.dayscanner.app.ui.components.GlassChip
import com.dayscanner.app.ui.components.GlassIconButton
import com.dayscanner.app.ui.theme.DayColors

@Composable
fun IdCardCollageScreen(
    isIdCard: Boolean,
    onBack: () -> Unit,
    onCreateIdCard: (Uri?, Uri?, String) -> Unit,
    onCreateCollage: (List<Uri>, Int, Int) -> Unit
) {
    var frontUri by remember { mutableStateOf<Uri?>(null) }
    var backUri by remember { mutableStateOf<Uri?>(null) }
    var watermark by remember { mutableStateOf("") }

    var collageUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var layoutCols by remember { mutableIntStateOf(2) }
    var layoutRows by remember { mutableIntStateOf(2) }

    val pickFront = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) frontUri = uri }

    val pickBack = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) backUri = uri }

    val pickMultiple = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(4)
    ) { uris -> collageUris = uris }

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
                Text(
                    if (isIdCard) "ID Card Mode" else "Collage Sheet",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    if (isIdCard) "Place front & back onto one clean A4 page" else "Arrange multiple scans onto one A4 sheet",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        if (isIdCard) {
            GlassCard(shape = RoundedCornerShape(24.dp), strong = true, contentPadding = PaddingValues(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Front Side", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (frontUri == null) "Not selected" else "Ready",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (frontUri == null) DayColors.InkMuted else DayColors.Success
                            )
                        }
                        GlassChip(
                            if (frontUri == null) "Pick Front" else "Change",
                            selected = frontUri != null,
                            icon = Icons.Rounded.Badge
                        ) {
                            pickFront.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Back Side", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (backUri == null) "Not selected" else "Ready",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (backUri == null) DayColors.InkMuted else DayColors.Success
                            )
                        }
                        GlassChip(
                            if (backUri == null) "Pick Back" else "Change",
                            selected = backUri != null,
                            icon = Icons.Rounded.Badge
                        ) {
                            pickBack.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    }

                    OutlinedTextField(
                        value = watermark,
                        onValueChange = { watermark = it },
                        label = { Text("Optional security watermark (e.g. For KYC only)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    CyanGradientButton(
                        text = "Generate A4 ID Sheet",
                        icon = Icons.Rounded.Check,
                        enabled = frontUri != null || backUri != null,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onCreateIdCard(frontUri, backUri, watermark.trim()) }
                    )
                }
            }
        } else {
            GlassCard(shape = RoundedCornerShape(24.dp), strong = true, contentPadding = PaddingValues(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Grid Layout", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassChip("2-in-1 (Vertical)", layoutCols == 1 && layoutRows == 2, Icons.Rounded.Dashboard) {
                            layoutCols = 1; layoutRows = 2
                        }
                        GlassChip("2-in-1 (Side)", layoutCols == 2 && layoutRows == 1, Icons.Rounded.Dashboard) {
                            layoutCols = 2; layoutRows = 1
                        }
                        GlassChip("4-in-1 Grid", layoutCols == 2 && layoutRows == 2, Icons.Rounded.Dashboard) {
                            layoutCols = 2; layoutRows = 2
                        }
                    }

                    Text(
                        if (collageUris.isEmpty()) "Select up to ${layoutCols * layoutRows} images." else "${collageUris.size} image(s) selected",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (collageUris.isEmpty()) DayColors.InkMuted else DayColors.CyanPrimary
                    )

                    GlassChip("Pick Images", selected = false, icon = Icons.Rounded.Image) {
                        pickMultiple.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }

                    CyanGradientButton(
                        text = "Build Collage Sheet",
                        icon = Icons.Rounded.Check,
                        enabled = collageUris.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onCreateCollage(collageUris, layoutCols, layoutRows) }
                    )
                }
            }
        }
        Spacer(Modifier.height(100.dp))
    }
}
