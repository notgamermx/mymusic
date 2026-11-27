package com.mymusic.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mymusic.shared.data.AppThemeStyle
import com.mymusic.shared.data.Track

data class SurfacePalette(
    val id: String,
    val name: String,
    val appBg: Color,
    val surface: Color,
    val elevated: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val isLight: Boolean = false
)

val SurfacePalettes = listOf(
    SurfacePalette("slate", "Studio Slate", Color(0xFF0B0D10), Color(0xFF12151B), Color(0xFF191D26), Color(0xFF262C38), Color(0xFFF3F4F6), Color(0xFF9CA3AF)),
    SurfacePalette("oled", "OLED Black", Color(0xFF000000), Color(0xFF09090B), Color(0xFF141417), Color(0xFF222226), Color(0xFFFAFAFA), Color(0xFFA1A1AA)),
    SurfacePalette("nordic", "Nordic Carbon", Color(0xFF0D1117), Color(0xFF161B22), Color(0xFF21262D), Color(0xFF30363D), Color(0xFFF0F6FC), Color(0xFF8B949E)),
    SurfacePalette("espresso", "Warm Espresso", Color(0xFF12100E), Color(0xFF1A1715), Color(0xFF24201D), Color(0xFF332E29), Color(0xFFF5F2EB), Color(0xFFA8A29E)),
    SurfacePalette("daylight", "Daylight Paper", Color(0xFFF4F5F7), Color(0xFFFFFFFF), Color(0xFFEBEEF2), Color(0xFFD8DEE6), Color(0xFF111827), Color(0xFF4B5563), isLight = true)
)

data class AccentOption(val id: String, val name: String, val color: Color)

val AccentOptions = listOf(
    AccentOption("amber", "Amber", Color(0xFFF59E0B)),
    AccentOption("lime", "Lime", Color(0xFF84CC16)),
    AccentOption("emerald", "Emerald", Color(0xFF10B981)),
    AccentOption("cobalt", "Cobalt", Color(0xFF3B82F6)),
    AccentOption("terracotta", "Terracotta", Color(0xFFEA580C)),
    AccentOption("crimson", "Crimson", Color(0xFFEF4444))
)

data class ResolvedTheme(
    val style: AppThemeStyle,
    val palette: SurfacePalette,
    val accent: Color,
    val accentContrast: Color,
    val cornerRadiusDp: Int,
    val pillButtons: Boolean,
    val compactRows: Boolean,
    val brandTag: String
)

fun resolveAppTheme(
    themeStyleId: String,
    surfaceId: String,
    accentId: String,
    cornerRadiusDp: Int,
    compactRows: Boolean
): ResolvedTheme {
    val style = AppThemeStyle.entries.firstOrNull { it.id == themeStyleId } ?: AppThemeStyle.DEFAULT
    return when (style) {
        AppThemeStyle.YOUTUBE_MUSIC -> ResolvedTheme(
            style = style,
            palette = SurfacePalette(
                id = "ytm",
                name = "YouTube Music",
                appBg = Color(0xFF030303),
                surface = Color(0xFF121212),
                elevated = Color(0xFF212121),
                border = Color(0xFF2A2A2A),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFFAAAAAA)
            ),
            accent = Color(0xFFFF0033),
            accentContrast = Color.White,
            cornerRadiusDp = 8,
            pillButtons = true,
            compactRows = true,
            brandTag = "STREAMING • YTM STYLE"
        )
        AppThemeStyle.SPOTIFY -> ResolvedTheme(
            style = style,
            palette = SurfacePalette(
                id = "spotify",
                name = "Spotify",
                appBg = Color(0xFF121212),
                surface = Color(0xFF181818),
                elevated = Color(0xFF282828),
                border = Color(0xFF2E2E2E),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFFB3B3B3)
            ),
            accent = Color(0xFF1DB954),
            accentContrast = Color(0xFF000000),
            cornerRadiusDp = 12,
            pillButtons = true,
            compactRows = false,
            brandTag = "MUSIC • SPOTIFY STYLE"
        )
        AppThemeStyle.AMAZON_MUSIC -> ResolvedTheme(
            style = style,
            palette = SurfacePalette(
                id = "amazon",
                name = "Amazon Music",
                appBg = Color(0xFF0A111A),
                surface = Color(0xFF111C29),
                elevated = Color(0xFF192738),
                border = Color(0xFF24364B),
                textPrimary = Color(0xFFF5F8FA),
                textSecondary = Color(0xFF9FB3C8)
            ),
            accent = Color(0xFF00A8E1),
            accentContrast = Color(0xFF041019),
            cornerRadiusDp = 6,
            pillButtons = false,
            compactRows = false,
            brandTag = "HD AUDIO • AMAZON STYLE"
        )
        AppThemeStyle.DEFAULT -> {
            val pal = SurfacePalettes.firstOrNull { it.id == surfaceId } ?: SurfacePalettes.first()
            val acc = AccentOptions.firstOrNull { it.id == accentId }?.color ?: AccentOptions.first().color
            val contrast = if (accentId == "lime" || accentId == "amber") Color(0xFF0B0D10) else Color.White
            ResolvedTheme(
                style = style,
                palette = pal,
                accent = acc,
                accentContrast = contrast,
                cornerRadiusDp = cornerRadiusDp,
                pillButtons = false,
                compactRows = compactRows,
                brandTag = "AURA STUDIO"
            )
        }
    }
}

@Composable
fun TrackArtwork(
    artworkUrl: String?,
    accent: Color,
    elevated: Color,
    modifier: Modifier = Modifier,
    cornerRadius: Int = 10,
    iconSize: Int = 22
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius.dp))
            .background(elevated),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            tint = accent.copy(alpha = 0.85f),
            modifier = Modifier.size(iconSize.dp)
        )
        if (!artworkUrl.isNullOrBlank()) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = "Track Artwork",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun StudioTrackRow(
    track: Track,
    theme: ResolvedTheme,
    isCurrent: Boolean,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleDownload: () -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val radius = theme.cornerRadiusDp
    val compact = theme.compactRows

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(radius.dp))
            .background(if (isCurrent) palette.elevated else palette.surface.copy(alpha = 0.7f))
            .border(1.dp, if (isCurrent) accent else palette.border.copy(alpha = 0.5f), RoundedCornerShape(radius.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = if (compact) 5.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackArtwork(
            artworkUrl = track.artworkUrl,
            accent = accent,
            elevated = palette.elevated,
            modifier = Modifier.size(if (compact) 40.dp else 48.dp),
            cornerRadius = (radius - 2).coerceAtLeast(4),
            iconSize = 18
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = if (isCurrent) accent else palette.textPrimary
            )
            Text(
                text = "${track.artist} • ${formatDurationSeconds(track.durationSeconds)}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 11.sp,
                color = palette.textSecondary
            )
        }
        if (downloadProgress != null) {
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { downloadProgress },
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = accent
                )
            }
        } else {
            IconButton(onClick = onToggleDownload, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = if (isDownloaded) Icons.Default.CheckCircle else Icons.Default.Download,
                    contentDescription = "Download",
                    tint = if (isDownloaded) accent else palette.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = "Favorite",
                tint = if (isFavorite) accent else palette.textSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
fun SmallIconBox(
    icon: ImageVector,
    tint: Color,
    palette: SurfacePalette,
    radius: Int,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(radius.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun ModalBottomOverlay(
    palette: SurfacePalette,
    radius: Int,
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = (radius + 6).dp, topEnd = (radius + 6).dp))
                .background(palette.surface)
                .border(1.dp, palette.border, RoundedCornerShape(topStart = (radius + 6).dp, topEnd = (radius + 6).dp))
                .clickable(enabled = false) {}
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, null, tint = palette.textSecondary)
                }
            }
            content()
        }
    }
}

fun formatDurationSeconds(seconds: Int): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return "$mins:${secs.toString().padStart(2, '0')}"
}

fun formatClock(totalSeconds: Int): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}
