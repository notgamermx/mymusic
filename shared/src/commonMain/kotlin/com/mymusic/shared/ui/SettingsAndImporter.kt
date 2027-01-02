package com.mymusic.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mymusic.shared.data.*
import com.mymusic.shared.platform.PlatformServices
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    theme: ResolvedTheme,
    prefs: AppPreferences,
    onSelectThemeStyle: (AppThemeStyle) -> Unit,
    onSelectSurface: (String) -> Unit,
    onSelectQuality: (String) -> Unit,
    onCrossfadeChange: (Float) -> Unit,
    onToggleGapless: () -> Unit,
    onToggleNormalize: () -> Unit,
    onOpenImporter: () -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val cardShape = remember(theme.cornerRadiusDp) { RoundedCornerShape(14.dp) }

    var showThemePicker by remember { mutableStateOf(false) }
    var showPalettePicker by remember { mutableStateOf(false) }
    var showQualityPicker by remember { mutableStateOf(false) }

    val qualityTier = remember(prefs.audioQuality) {
        AudioQualityTier.fromPreferences(prefs.audioQuality, dataSaver = false)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                Text(
                    text = "Settings",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
            }

            // APPEARANCE
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSectionHeader("APPEARANCE", palette)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .themedSurface(theme, cardShape)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showThemePicker = true }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Theme",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = theme.style.label,
                                    fontSize = 13.sp,
                                    color = palette.textSecondary
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = palette.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        SettingsDivider(palette)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showPalettePicker = true }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Surface Palette",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = palette.name,
                                    fontSize = 13.sp,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }
            }

            // AUDIO & PLAYBACK
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSectionHeader("AUDIO & PLAYBACK", palette)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .themedSurface(theme, cardShape)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showQualityPicker = true }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Streaming Quality",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = qualityTier.displayLabel,
                                    fontSize = 13.sp,
                                    color = palette.textSecondary
                                )
                            }
                        }

                        SettingsDivider(palette)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Crossfade",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "${prefs.crossfadeSec.toInt()}s",
                                    fontSize = 13.sp,
                                    color = palette.textSecondary
                                )
                            }
                            Slider(
                                value = prefs.crossfadeSec,
                                onValueChange = onCrossfadeChange,
                                valueRange = 0f..12f,
                                colors = SliderDefaults.colors(
                                    thumbColor = accent,
                                    activeTrackColor = accent.copy(alpha = 0.7f),
                                    inactiveTrackColor = palette.border
                                ),
                                modifier = Modifier.fillMaxWidth().height(28.dp)
                            )
                        }

                        SettingsDivider(palette)

                        MinimalSettingToggleRow(
                            title = "Gapless Playback",
                            checked = prefs.gapless,
                            theme = theme,
                            onToggle = onToggleGapless
                        )

                        SettingsDivider(palette)

                        MinimalSettingToggleRow(
                            title = "Normalize Volume",
                            checked = prefs.normalizeVolume,
                            theme = theme,
                            onToggle = onToggleNormalize
                        )
                    }
                }
            }

            // LIBRARY & DATA
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSectionHeader("LIBRARY & DATA", palette)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .themedSurface(theme, cardShape)
                            .clickable(onClick = onOpenImporter)
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Import Liked Songs (JSON/CSV)",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }

        if (showThemePicker) {
            ModalBottomOverlay(
                theme = theme,
                title = "Theme",
                onDismiss = { showThemePicker = false }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppThemeStyle.entries.forEach { style ->
                        val selected = prefs.themeStyleId == style.id
                        val itemShape = RoundedCornerShape(12.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(itemShape)
                                .background(if (selected) accent.copy(alpha = 0.14f) else palette.appBg.copy(alpha = 0.6f))
                                .border(1.dp, if (selected) accent else palette.border, itemShape)
                                .clickable {
                                    onSelectThemeStyle(style)
                                    if (style == AppThemeStyle.GLASSY) {
                                        onSelectSurface("frosted_glass")
                                    } else if (style == AppThemeStyle.OLED_BLACK) {
                                        onSelectSurface("true_black")
                                    }
                                    showThemePicker = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(style.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                Text(style.description, fontSize = 12.sp, color = palette.textSecondary)
                            }
                            if (selected) {
                                Icon(Icons.Default.Check, null, tint = accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        if (showPalettePicker) {
            ModalBottomOverlay(
                theme = theme,
                title = "Surface Palette",
                onDismiss = { showPalettePicker = false }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SurfacePalettes.forEach { sp ->
                        val selected = prefs.surfaceId == sp.id
                        val itemShape = RoundedCornerShape(12.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(itemShape)
                                .background(if (selected) accent.copy(alpha = 0.14f) else palette.appBg.copy(alpha = 0.6f))
                                .border(1.dp, if (selected) accent else palette.border, itemShape)
                                .clickable {
                                    onSelectSurface(sp.id)
                                    showPalettePicker = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(sp.appBg)
                                        .border(1.dp, palette.border, CircleShape)
                                )
                                Text(sp.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            }
                            if (selected) {
                                Icon(Icons.Default.Check, null, tint = accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        if (showQualityPicker) {
            ModalBottomOverlay(
                theme = theme,
                title = "Streaming Quality",
                onDismiss = { showQualityPicker = false }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Lossless" to "Lossless FLAC",
                        "High" to "High",
                        "Normal" to "Normal",
                        "Low" to "Low"
                    ).forEach { (key, label) ->
                        val selected = prefs.audioQuality.equals(key, ignoreCase = true)
                        val itemShape = RoundedCornerShape(12.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(itemShape)
                                .background(if (selected) accent.copy(alpha = 0.14f) else palette.appBg.copy(alpha = 0.6f))
                                .border(1.dp, if (selected) accent else palette.border, itemShape)
                                .clickable {
                                    onSelectQuality(key)
                                    showQualityPicker = false
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                Text(
                                    when (key) {
                                        "Lossless" -> "Streams lossless FLAC/WAV when genuinely available"
                                        "High" -> "Highest available audio bitrate"
                                        "Normal" -> "Balanced streaming (~128 kbps)"
                                        else -> "Reduced data usage"
                                    },
                                    fontSize = 11.5.sp,
                                    color = palette.textSecondary
                                )
                            }
                            if (selected) {
                                Icon(Icons.Default.Check, null, tint = accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String, palette: SurfacePalette) {
    Text(
        text = title,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = palette.textSecondary,
        letterSpacing = 0.9.sp,
        modifier = Modifier.padding(start = 4.dp)
    )
}

@Composable
private fun SettingsDivider(palette: SurfacePalette) {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = palette.border.copy(alpha = 0.55f)
    )
}

@Composable
private fun MinimalSettingToggleRow(
    title: String,
    checked: Boolean,
    theme: ResolvedTheme,
    onToggle: () -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textPrimary,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.appBg,
                checkedTrackColor = accent,
                checkedBorderColor = accent,
                uncheckedThumbColor = palette.textSecondary,
                uncheckedTrackColor = palette.elevated,
                uncheckedBorderColor = palette.border
            )
        )
    }
}

@Composable
fun ImportLikedSongsModal(
    theme: ResolvedTheme,
    importer: LikedSongsImporter,
    existingLiked: List<Track>,
    onImported: (List<Track>) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val radius = theme.cornerRadiusDp
    val scope = rememberCoroutineScope()

    var rawInput by remember { mutableStateOf("") }
    var parseError by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<ImportProgress?>(null) }
    var summary by remember { mutableStateOf<ImportSummary?>(null) }

    ModalBottomOverlay(theme = theme, title = "Import Liked Songs", onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Pick a JSON/CSV/TXT file or paste tracks below (JSON array or 'Artist - Title' lines).",
                fontSize = 12.sp,
                color = palette.textSecondary
            )

            OutlinedButton(
                onClick = {
                    PlatformServices.pickTextFile { content ->
                        if (content != null) {
                            rawInput = content
                            parseError = null
                        }
                    }
                },
                shape = RoundedCornerShape(radius.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.FolderOpen, null, tint = accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Choose File (.json / .csv / .txt)", color = palette.textPrimary, fontSize = 12.sp)
            }

            OutlinedTextField(
                value = rawInput,
                onValueChange = {
                    rawInput = it
                    parseError = null
                },
                placeholder = {
                    Text(
                        "[{\"title\": \"Country Roads\", \"artist\": \"Hermes House Band\"}]",
                        fontSize = 11.sp,
                        color = palette.textSecondary
                    )
                },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )

            parseError?.let { err ->
                Text(err, color = Color(0xFFEF4444), fontSize = 12.sp)
            }

            progress?.let { p ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Matching ${p.current}/${p.total}: ${p.currentTitle}", fontSize = 11.sp, color = accent)
                    LinearProgressIndicator(
                        progress = { p.current.toFloat() / p.total.coerceAtLeast(1).toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                        color = accent
                    )
                }
            }

            summary?.let { s ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(radius.dp))
                        .background(palette.appBg)
                        .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Import Complete", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = accent)
                    Text(
                        "Matched: ${s.matchedCount} • Duplicates skipped: ${s.duplicateCount} • Failed: ${s.failedCount}",
                        fontSize = 12.sp,
                        color = palette.textPrimary
                    )
                }
            }

            Button(
                onClick = {
                    val parsed = importer.parseInput(rawInput)
                    parsed.onFailure { parseError = it.message ?: "Invalid format" }
                    parsed.onSuccess { queries ->
                        scope.launch {
                            parseError = null
                            summary = null
                            val res = importer.importTracks(queries, existingLiked) { p ->
                                progress = p
                            }
                            progress = null
                            summary = res
                            if (res.matchedTracks.isNotEmpty()) {
                                onImported(res.matchedTracks)
                            }
                        }
                    }
                },
                enabled = progress == null && rawInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                shape = RoundedCornerShape(radius.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (progress != null) "Importing..." else "Start Import",
                    color = theme.accentContrast,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }
    }
}
