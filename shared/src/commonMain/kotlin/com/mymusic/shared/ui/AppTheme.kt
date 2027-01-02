package com.mymusic.shared.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.mymusic.shared.data.AppThemeStyle
import com.mymusic.shared.data.Track

@Immutable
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

@Immutable
data class AccentOption(val id: String, val name: String, val color: Color)

val AccentOptions = listOf(
    AccentOption("amber", "Amber", Color(0xFFF59E0B)),
    AccentOption("lime", "Lime", Color(0xFF84CC16)),
    AccentOption("emerald", "Emerald", Color(0xFF10B981)),
    AccentOption("cobalt", "Cobalt", Color(0xFF3B82F6)),
    AccentOption("terracotta", "Terracotta", Color(0xFFEA580C)),
    AccentOption("crimson", "Crimson", Color(0xFFEF4444))
)

@Immutable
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
            brandTag = "HI-FI AUDIO"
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
            brandTag = "HI-FI AUDIO"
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
            brandTag = "LOSSLESS AUDIO"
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
                brandTag = "LOSSLESS STUDIO"
            )
        }
    }
}

@Composable
fun PlayingEqualizerBars(
    color: Color,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    if (!isPlaying) {
        Row(
            modifier = modifier.height(14.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Box(Modifier.width(3.dp).fillMaxHeight(0.3f).clip(RoundedCornerShape(2.dp)).background(color))
            Box(Modifier.width(3.dp).fillMaxHeight(0.45f).clip(RoundedCornerShape(2.dp)).background(color))
            Box(Modifier.width(3.dp).fillMaxHeight(0.3f).clip(RoundedCornerShape(2.dp)).background(color))
        }
        return
    }

    val transition = rememberInfiniteTransition()
    val bar1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse)
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(340, easing = FastOutSlowInEasing), RepeatMode.Reverse)
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(500, easing = FastOutSlowInEasing), RepeatMode.Reverse)
    )

    Row(
        modifier = modifier.height(14.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight(bar1).clip(RoundedCornerShape(2.dp)).background(color))
        Box(Modifier.width(3.dp).fillMaxHeight(bar2).clip(RoundedCornerShape(2.dp)).background(color))
        Box(Modifier.width(3.dp).fillMaxHeight(bar3).clip(RoundedCornerShape(2.dp)).background(color))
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
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius.dp) }
    val placeholderBrush = remember(accent, elevated) {
        Brush.linearGradient(colors = listOf(accent.copy(alpha = 0.20f), elevated))
    }
    val platformContext = LocalPlatformContext.current
    val imageRequest = remember(artworkUrl, platformContext) {
        if (artworkUrl.isNullOrBlank()) null
        else ImageRequest.Builder(platformContext)
            .data(artworkUrl)
            .crossfade(150)
            .build()
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(placeholderBrush),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            tint = accent.copy(alpha = 0.85f),
            modifier = Modifier.size(iconSize.dp)
        )
        if (imageRequest != null) {
            AsyncImage(
                model = imageRequest,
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
    onToggleDownload: () -> Unit,
    isPlaying: Boolean = false
) {
    val palette = theme.palette
    val accent = theme.accent
    val radius = theme.cornerRadiusDp
    val compact = theme.compactRows
    val rowShape = remember(radius) { RoundedCornerShape((radius + 2).dp) }
    val artworkRadius = remember(radius) { radius.coerceAtLeast(6) }
    val artworkOverlayShape = remember(artworkRadius) { RoundedCornerShape(artworkRadius.dp) }
    val subtitle = remember(track.artist, track.genre, track.durationSeconds) {
        val cleanGenre = track.genre.takeUnless {
            it.isBlank() ||
                it.equals("YouTube Music", ignoreCase = true) ||
                it.equals("Spotify", ignoreCase = true) ||
                it.equals("Spotify -> YouTube", ignoreCase = true) ||
                it.equals("Audius", ignoreCase = true)
        }
        buildString {
            append(track.artist)
            if (cleanGenre != null) {
                append(" • ")
                append(cleanGenre)
            }
            if (track.durationSeconds > 0) {
                append(" • ")
                append(formatDurationSeconds(track.durationSeconds))
            }
        }
    }
    val currentBrush = if (isCurrent) {
        remember(accent, palette.elevated) {
            Brush.horizontalGradient(listOf(accent.copy(alpha = 0.18f), palette.elevated.copy(alpha = 0.92f)))
        }
    } else null

    val rowBackgroundModifier = if (currentBrush != null) {
        Modifier
            .background(currentBrush)
            .border(1.dp, accent.copy(alpha = 0.45f), rowShape)
    } else {
        Modifier.background(palette.surface.copy(alpha = 0.55f))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .then(rowBackgroundModifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = if (compact) 7.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(contentAlignment = Alignment.Center) {
            TrackArtwork(
                artworkUrl = track.artworkUrl,
                accent = accent,
                elevated = palette.elevated,
                modifier = Modifier.size(if (compact) 44.dp else 52.dp),
                cornerRadius = artworkRadius,
                iconSize = 19
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .size(if (compact) 44.dp else 52.dp)
                        .clip(artworkOverlayShape)
                        .background(Color.Black.copy(alpha = 0.52f)),
                    contentAlignment = Alignment.Center
                ) {
                    PlayingEqualizerBars(color = accent, isPlaying = isPlaying)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = 14.sp,
                color = if (isCurrent) accent else palette.textPrimary
            )
            Text(
                text = subtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.sp,
                color = palette.textSecondary
            )
        }
        if (downloadProgress != null) {
            Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { downloadProgress },
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = accent
                )
            }
        } else {
            IconButton(onClick = onToggleDownload, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (isDownloaded) Icons.Default.CheckCircle else Icons.Default.Download,
                    contentDescription = "Download",
                    tint = if (isDownloaded) accent else palette.textSecondary.copy(alpha = 0.78f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = "Favorite",
                tint = if (isFavorite) accent else palette.textSecondary.copy(alpha = 0.78f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun ShimmerTrackRow(
    palette: SurfacePalette,
    radius: Int
) {
    val transition = rememberInfiniteTransition()
    val alpha by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 0.62f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape((radius + 2).dp))
            .background(palette.surface.copy(alpha = 0.5f))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(radius.coerceAtLeast(6).dp))
                .background(palette.elevated.copy(alpha = alpha))
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.65f)
                    .height(13.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.elevated.copy(alpha = alpha))
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.42f)
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(palette.elevated.copy(alpha = alpha * 0.8f))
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
    val shape = remember(radius) { RoundedCornerShape((radius + 2).dp) }
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(shape)
            .background(palette.elevated.copy(alpha = 0.72f))
            .border(1.dp, palette.border.copy(alpha = 0.55f), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp))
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
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = (radius + 8).dp, topEnd = (radius + 8).dp))
                .background(palette.surface)
                .border(1.dp, palette.border, RoundedCornerShape(topStart = (radius + 8).dp, topEnd = (radius + 8).dp))
                .clickable(enabled = false) {}
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, null, tint = palette.textSecondary)
                }
            }
            content()
        }
    }
}

fun formatDurationSeconds(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "$mins:${secs.toString().padStart(2, '0')}"
}

fun formatClock(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}
