package com.mymusic.shared.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
    SurfacePalette(
        id = "true_black",
        name = "True Black",
        appBg = Color(0xFF000000),
        surface = Color(0xFF141416),
        elevated = Color(0xFF1C1C1F),
        border = Color(0xFF26262A),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFF9A9AA2)
    ),
    SurfacePalette(
        id = "frosted_glass",
        name = "Frosted Glass",
        appBg = Color(0xFF060A13),
        surface = Color(0x22FFFFFF),
        elevated = Color(0x30FFFFFF),
        border = Color(0x40FFFFFF),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFFB3C2D8)
    ),
    SurfacePalette(
        id = "slate",
        name = "Studio Slate",
        appBg = Color(0xFF0B0D10),
        surface = Color(0xFF14171E),
        elevated = Color(0xFF1C212B),
        border = Color(0xFF282F3D),
        textPrimary = Color(0xFFF3F4F6),
        textSecondary = Color(0xFF9CA3AF)
    ),
    SurfacePalette(
        id = "nordic",
        name = "Nordic Carbon",
        appBg = Color(0xFF0D1117),
        surface = Color(0xFF161B22),
        elevated = Color(0xFF21262D),
        border = Color(0xFF30363D),
        textPrimary = Color(0xFFF0F6FC),
        textSecondary = Color(0xFF8B949E)
    ),
    SurfacePalette(
        id = "espresso",
        name = "Warm Espresso",
        appBg = Color(0xFF12100E),
        surface = Color(0xFF1A1715),
        elevated = Color(0xFF24201D),
        border = Color(0xFF332E29),
        textPrimary = Color(0xFFF5F2EB),
        textSecondary = Color(0xFFA8A29E)
    ),
    SurfacePalette(
        id = "daylight",
        name = "Daylight Paper",
        appBg = Color(0xFFF4F5F7),
        surface = Color(0xFFFFFFFF),
        elevated = Color(0xFFEBEEF2),
        border = Color(0xFFD8DEE6),
        textPrimary = Color(0xFF111827),
        textSecondary = Color(0xFF4B5563),
        isLight = true
    )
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
    val isGlassy: Boolean = false
)

fun resolveAppTheme(
    themeStyleId: String,
    surfaceId: String,
    accentId: String = "white",
    cornerRadiusDp: Int = 12,
    compactRows: Boolean = false
): ResolvedTheme {
    val style = AppThemeStyle.entries.firstOrNull { it.id == themeStyleId } ?: AppThemeStyle.OLED_BLACK
    val customPalette = SurfacePalettes.firstOrNull { it.id == surfaceId }

    return when (style) {
        AppThemeStyle.OLED_BLACK -> {
            val pal = customPalette ?: SurfacePalettes.first()
            ResolvedTheme(
                style = style,
                palette = pal,
                accent = if (pal.isLight) Color(0xFF111827) else Color(0xFFFFFFFF),
                accentContrast = if (pal.isLight) Color(0xFFFFFFFF) else Color(0xFF000000),
                cornerRadiusDp = 12,
                pillButtons = true,
                compactRows = false,
                isGlassy = pal.id == "frosted_glass"
            )
        }
        AppThemeStyle.GLASSY -> {
            val pal = customPalette?.takeIf { it.id != "true_black" } ?: SurfacePalettes[1]
            ResolvedTheme(
                style = style,
                palette = SurfacePalette(
                    id = pal.id,
                    name = pal.name,
                    appBg = if (pal.isLight) Color(0xFFE9EFF8) else Color(0xFF060B15),
                    surface = if (pal.isLight) Color(0x99FFFFFF) else Color(0x1CFFFFFF),
                    elevated = if (pal.isLight) Color(0xCCFFFFFF) else Color(0x2BFFFFFF),
                    border = if (pal.isLight) Color(0x99FFFFFF) else Color(0x3DFFFFFF),
                    textPrimary = if (pal.isLight) Color(0xFF0F172A) else Color(0xFFF8FAFC),
                    textSecondary = if (pal.isLight) Color(0xFF475569) else Color(0xFFB5C4DB),
                    isLight = pal.isLight
                ),
                accent = if (pal.isLight) Color(0xFF0F172A) else Color(0xFFFFFFFF),
                accentContrast = if (pal.isLight) Color(0xFFFFFFFF) else Color(0xFF060B15),
                cornerRadiusDp = 16,
                pillButtons = true,
                compactRows = false,
                isGlassy = true
            )
        }
        AppThemeStyle.YOUTUBE_MUSIC -> ResolvedTheme(
            style = style,
            palette = customPalette ?: SurfacePalette(
                id = "ytm",
                name = "YouTube Dark",
                appBg = Color(0xFF030303),
                surface = Color(0xFF141414),
                elevated = Color(0xFF212121),
                border = Color(0xFF2A2A2A),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFFAAAAAA)
            ),
            accent = Color(0xFFFF0033),
            accentContrast = Color.White,
            cornerRadiusDp = 12,
            pillButtons = true,
            compactRows = false,
            isGlassy = customPalette?.id == "frosted_glass"
        )
        AppThemeStyle.SPOTIFY -> ResolvedTheme(
            style = style,
            palette = customPalette ?: SurfacePalette(
                id = "spotify",
                name = "Spotify Dark",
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
            isGlassy = customPalette?.id == "frosted_glass"
        )
        AppThemeStyle.AMAZON_MUSIC -> ResolvedTheme(
            style = style,
            palette = customPalette ?: SurfacePalette(
                id = "amazon",
                name = "Deep Navy",
                appBg = Color(0xFF0A111A),
                surface = Color(0xFF111C29),
                elevated = Color(0xFF192738),
                border = Color(0xFF24364B),
                textPrimary = Color(0xFFF5F8FA),
                textSecondary = Color(0xFF9FB3C8)
            ),
            accent = Color(0xFF00A8E1),
            accentContrast = Color(0xFF041019),
            cornerRadiusDp = 12,
            pillButtons = true,
            compactRows = false,
            isGlassy = customPalette?.id == "frosted_glass"
        )
        AppThemeStyle.DEFAULT -> {
            val pal = customPalette ?: SurfacePalettes[2]
            ResolvedTheme(
                style = style,
                palette = pal,
                accent = if (pal.isLight) Color(0xFF111827) else Color(0xFFFFFFFF),
                accentContrast = if (pal.isLight) Color(0xFFFFFFFF) else Color(0xFF0B0D10),
                cornerRadiusDp = cornerRadiusDp,
                pillButtons = true,
                compactRows = compactRows,
                isGlassy = pal.id == "frosted_glass"
            )
        }
    }
}

/**
 * Renders the app backdrop. For Glassy theme, paints layered ambient radial glows
 * so frosted translucent cards and controls have luminous depth. For OLED Black and
 * standard themes, keeps the background crisp and pure.
 */
@Composable
fun ThemedAppBackdrop(
    theme: ResolvedTheme,
    modifier: Modifier = Modifier
) {
    if (!theme.isGlassy) {
        Box(modifier = modifier.fillMaxSize().background(theme.palette.appBg))
        return
    }
    val isLight = theme.palette.isLight
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = if (isLight) {
                        listOf(Color(0xFFDCE7F9), Color(0xFFEFF3FA), Color(0xFFE4EAF6))
                    } else {
                        listOf(Color(0xFF091428), Color(0xFF060B16), Color(0xFF040710))
                    }
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        if (isLight) Color(0x5538BDF8) else Color(0x4538BDF8),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.14f, h * 0.12f),
                    radius = w * 0.85f
                ),
                radius = w * 0.85f,
                center = Offset(w * 0.14f, h * 0.12f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        if (isLight) Color(0x45818CF8) else Color(0x3D6366F1),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.88f, h * 0.38f),
                    radius = w * 0.80f
                ),
                radius = w * 0.80f,
                center = Offset(w * 0.88f, h * 0.38f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        if (isLight) Color(0x350EA5E9) else Color(0x2E22D3EE),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.25f, h * 0.86f),
                    radius = w * 0.75f
                ),
                radius = w * 0.75f,
                center = Offset(w * 0.25f, h * 0.86f)
            )
        }
    }
}

/**
 * Reusable surface modifier that renders crisp flat dark cards on OLED Black
 * and frosted translucent glass cards with specular rim highlights on Glassy theme.
 */
fun Modifier.themedSurface(
    theme: ResolvedTheme,
    shape: Shape,
    elevated: Boolean = false
): Modifier {
    val palette = theme.palette
    return if (theme.isGlassy) {
        val topAlpha = if (palette.isLight) (if (elevated) 0.78f else 0.62f) else (if (elevated) 0.20f else 0.12f)
        val bottomAlpha = if (palette.isLight) (if (elevated) 0.56f else 0.42f) else (if (elevated) 0.09f else 0.05f)
        val rimStart = if (palette.isLight) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.32f)
        val rimEnd = if (palette.isLight) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.07f)
        this
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = topAlpha),
                        Color.White.copy(alpha = bottomAlpha)
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(colors = listOf(rimStart, rimEnd)),
                shape = shape
            )
    } else {
        this
            .clip(shape)
            .background(if (elevated) palette.elevated else palette.surface)
            .border(0.75.dp, palette.border.copy(alpha = 0.65f), shape)
    }
}

@Composable
fun LosslessBadge(
    theme: ResolvedTheme,
    formatLabel: String? = null,
    modifier: Modifier = Modifier
) {
    val label = formatLabel?.takeIf { it.isNotBlank() }?.let { "LOSSLESS • $it" } ?: "LOSSLESS"
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .clip(shape)
            .background(
                if (theme.isGlassy) Color.White.copy(alpha = 0.16f)
                else theme.palette.elevated
            )
            .border(1.dp, theme.accent.copy(alpha = 0.45f), shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Default.GraphicEq,
            contentDescription = null,
            tint = theme.accent,
            modifier = Modifier.size(11.dp)
        )
        Text(
            text = label,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = theme.accent,
            letterSpacing = 0.7.sp
        )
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
        Brush.linearGradient(colors = listOf(Color(0xFF23252C), Color(0xFF15161B)))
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
            tint = Color.White.copy(alpha = 0.45f),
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
    val rowShape = remember(radius) { RoundedCornerShape(radius.dp) }
    val artworkOverlayShape = remember { RoundedCornerShape(8.dp) }

    val rowModifier = if (isCurrent) {
        Modifier
            .fillMaxWidth()
            .themedSurface(theme, rowShape, elevated = true)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp)
    }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(contentAlignment = Alignment.Center) {
            TrackArtwork(
                artworkUrl = track.artworkUrl,
                accent = accent,
                elevated = palette.elevated,
                modifier = Modifier.size(48.dp),
                cornerRadius = 8,
                iconSize = 18
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(artworkOverlayShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    PlayingEqualizerBars(color = accent, isPlaying = isPlaying)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = 14.sp,
                color = if (isCurrent) accent else palette.textPrimary
            )
            Text(
                text = track.artist,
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
            IconButton(onClick = onToggleDownload, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = if (isDownloaded) Icons.Default.CheckCircle else Icons.Default.Download,
                    contentDescription = "Download",
                    tint = if (isDownloaded) accent else palette.textSecondary.copy(alpha = 0.75f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = "Favorite",
                tint = if (isFavorite) accent else palette.textSecondary.copy(alpha = 0.75f),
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
        initialValue = 0.22f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(radius.dp))
            .background(palette.surface.copy(alpha = 0.5f))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.elevated.copy(alpha = alpha))
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.62f)
                    .height(13.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.elevated.copy(alpha = alpha))
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.40f)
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
    val shape = remember(radius) { RoundedCornerShape(radius.dp) }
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
    theme: ResolvedTheme,
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = theme.palette
    val sheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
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
                .clip(sheetShape)
                .background(
                    if (theme.isGlassy) {
                        if (palette.isLight) Color(0xEBFFFFFF) else Color(0xE6101829)
                    } else palette.surface
                )
                .border(1.dp, palette.border, sheetShape)
                .clickable(enabled = false) {}
                .navigationBarsPadding()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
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
