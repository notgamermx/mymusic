package com.mymusic.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontFamily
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
    downloadedCount: Int,
    updateInfo: UpdateInfo?,
    isCheckingUpdate: Boolean,
    updateDownloadProgress: Float?,
    downloadedUpdatePath: String?,
    updateStatusMessage: String?,
    onSelectThemeStyle: (AppThemeStyle) -> Unit,
    onSelectSurface: (String) -> Unit,
    onSelectAccent: (String) -> Unit,
    onSelectRadius: (Int) -> Unit,
    onToggleCompact: () -> Unit,
    onOpenImporter: () -> Unit,
    onToggleAutoUpdates: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    onClearDownloads: () -> Unit,
    onSelectQuality: (String) -> Unit,
    onCrossfadeChange: (Float) -> Unit,
    onToggleGapless: () -> Unit,
    onToggleNormalize: () -> Unit,
    onToggleDataSaver: () -> Unit,
    onToggleExplicit: () -> Unit,
    onOpenSession: () -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val accentContrast = theme.accentContrast
    val radius = theme.cornerRadiusDp

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Text("Theme Changer, Imports, Updates & Audio Engine", fontSize = 12.sp, color = palette.textSecondary)
        }

        // Theme Changer
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(radius.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Palette, null, tint = accent, modifier = Modifier.size(18.dp))
                    Text("Theme Changer", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                }
                AppThemeStyle.entries.forEach { style ->
                    val selected = prefs.themeStyleId == style.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(radius.dp))
                            .background(if (selected) accent.copy(alpha = 0.14f) else palette.appBg)
                            .border(1.dp, if (selected) accent else palette.border, RoundedCornerShape(radius.dp))
                            .clickable { onSelectThemeStyle(style) }
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(style.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text(style.description, fontSize = 11.sp, color = palette.textSecondary)
                        }
                        if (selected) {
                            Icon(Icons.Default.CheckCircle, null, tint = accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                if (prefs.themeStyleId == AppThemeStyle.DEFAULT.id) {
                    Spacer(Modifier.height(4.dp))
                    ThemeStudioFineTuning(
                        palette = palette,
                        accent = accent,
                        accentContrast = accentContrast,
                        surfaceId = prefs.surfaceId,
                        accentId = prefs.accentId,
                        radius = prefs.cornerRadiusDp,
                        compactRows = prefs.compactRows,
                        onSelectSurface = onSelectSurface,
                        onSelectAccent = onSelectAccent,
                        onSelectRadius = onSelectRadius,
                        onToggleCompact = onToggleCompact
                    )
                }
            }
        }

        // Import Liked Songs
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(radius.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                    .clickable(onClick = onOpenImporter)
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.FileUpload, null, tint = accent)
                    Column {
                        Text("Import Liked Songs", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                        Text("Import from JSON, CSV, or track list files", fontSize = 11.sp, color = palette.textSecondary)
                    }
                }
                Icon(Icons.Default.ChevronRight, null, tint = palette.textSecondary)
            }
        }

        // Automatic Application Updates
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(radius.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.SystemUpdate, null, tint = accent, modifier = Modifier.size(18.dp))
                    Text("App Updates", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                }
                Text(
                    "Installed version: ${PlatformServices.getInstalledVersion()}",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = palette.textSecondary
                )
                SettingToggleRow(
                    title = "Automatic Updates",
                    subtitle = "Periodically check for new releases",
                    checked = prefs.autoUpdatesEnabled,
                    palette = palette,
                    onToggle = onToggleAutoUpdates
                )
                if (updateStatusMessage != null) {
                    Text(updateStatusMessage, fontSize = 12.sp, color = accent)
                }
                if (updateDownloadProgress != null) {
                    LinearProgressIndicator(
                        progress = { updateDownloadProgress },
                        modifier = Modifier.fillMaxWidth(),
                        color = accent
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onCheckForUpdates,
                        enabled = !isCheckingUpdate,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(radius.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (isCheckingUpdate) "Checking..." else "Check for Updates",
                            color = accentContrast,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (updateInfo?.isUpdateAvailable == true && updateInfo.downloadUrl != null && downloadedUpdatePath == null) {
                        OutlinedButton(onClick = onDownloadUpdate, shape = RoundedCornerShape(radius.dp), modifier = Modifier.weight(1f)) {
                            Text("Download v${updateInfo.latestVersion}", color = palette.textPrimary, fontSize = 12.sp)
                        }
                    }
                    if (downloadedUpdatePath != null) {
                        Button(
                            onClick = onInstallUpdate,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                            shape = RoundedCornerShape(radius.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Install Update", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Session & Offline Downloads
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(radius.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Offline Downloads", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Text("$downloadedCount tracks saved locally", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Session", color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onOpenSession))
                    Text("Clear", color = Color(0xFFEF4444), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onClearDownloads))
                }
            }
        }

        // Audio Engine
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(radius.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Streaming Audio Quality", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                Text(
                    when {
                        prefs.dataSaver -> "Data Saver active: streaming lowest-bitrate audio"
                        prefs.audioQuality == "Lossless" -> "Lossless mode: prioritizes FLAC/WAV lossless streams when available, otherwise highest-bitrate master audio"
                        prefs.audioQuality == "High" -> "High mode: highest-bitrate compressed audio"
                        prefs.audioQuality == "Normal" -> "Normal mode: balanced ~128 kbps audio"
                        else -> "Low mode: minimal bandwidth usage"
                    },
                    fontSize = 11.sp,
                    color = palette.textSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("Low", "Normal", "High", "Lossless").forEach { q ->
                        val active = q == prefs.audioQuality
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(radius.dp))
                                .background(if (active) accent else palette.appBg)
                                .clickable { onSelectQuality(q) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(q, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (active) accentContrast else palette.textSecondary)
                        }
                    }
                }
                Text("Crossfade: ${prefs.crossfadeSec.toInt()}s", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                Slider(value = prefs.crossfadeSec, onValueChange = onCrossfadeChange, valueRange = 0f..12f)
                SettingToggleRow("Gapless Playback", "Eliminate silence between tracks", prefs.gapless, palette, onToggleGapless)
                SettingToggleRow("Normalize Volume", "Consistent -14 LUFS loudness", prefs.normalizeVolume, palette, onToggleNormalize)
                SettingToggleRow("Data Saver", "Cap stream bitrate on cellular", prefs.dataSaver, palette, onToggleDataSaver)
                SettingToggleRow("Allow Explicit Content", "Show tracks labeled [E]", prefs.allowExplicit, palette, onToggleExplicit)
            }
        }
    }
}

@Composable
fun ThemeStudioFineTuning(
    palette: SurfacePalette,
    accent: Color,
    accentContrast: Color,
    surfaceId: String,
    accentId: String,
    radius: Int,
    compactRows: Boolean,
    onSelectSurface: (String) -> Unit,
    onSelectAccent: (String) -> Unit,
    onSelectRadius: (Int) -> Unit,
    onToggleCompact: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("SURFACE PALETTE", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(SurfacePalettes) { sp ->
                val active = sp.id == surfaceId
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(radius.dp))
                        .background(if (active) palette.elevated else palette.appBg)
                        .border(1.dp, if (active) accent else palette.border, RoundedCornerShape(radius.dp))
                        .clickable { onSelectSurface(sp.id) }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(sp.appBg).border(1.dp, palette.border, CircleShape))
                    Text(sp.name, fontSize = 11.sp, color = palette.textPrimary)
                }
            }
        }

        Text("ACCENT COLOR", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(AccentOptions) { opt ->
                val active = opt.id == accentId
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(radius.dp))
                        .background(if (active) palette.elevated else palette.appBg)
                        .border(1.dp, if (active) accent else palette.border, RoundedCornerShape(radius.dp))
                        .clickable { onSelectAccent(opt.id) }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(opt.color))
                    Text(opt.name, fontSize = 11.sp, color = palette.textPrimary)
                }
            }
        }

        Text("CORNER GEOMETRY", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(4 to "Sharp", 10 to "Balanced", 16 to "Soft").forEach { (r, label) ->
                val active = radius == r
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(r.dp))
                        .background(if (active) accent else palette.appBg)
                        .clickable { onSelectRadius(r) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (active) accentContrast else palette.textSecondary)
                }
            }
        }

        SettingToggleRow("Compact Track Rows", "Tighter vertical spacing", compactRows, palette, onToggleCompact)
    }
}

@Composable
fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    palette: SurfacePalette,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            Text(subtitle, fontSize = 11.sp, color = palette.textSecondary)
        }
        Switch(checked = checked, onCheckedChange = { onToggle() })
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

    ModalBottomOverlay(palette = palette, radius = radius, title = "Import Liked Songs", onDismiss = onDismiss) {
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
                        "[{\"title\": \"Sweater Weather\", \"artist\": \"ZEVY\"}]",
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
                    Text("Matched: ${s.matchedCount} • Duplicates skipped: ${s.duplicateCount} • Failed: ${s.failedCount}", fontSize = 12.sp, color = palette.textPrimary)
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
