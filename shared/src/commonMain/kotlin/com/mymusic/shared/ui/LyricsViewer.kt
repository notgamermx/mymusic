package com.mymusic.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mymusic.shared.data.LyricLine
import com.mymusic.shared.data.TranslationLanguage

@Composable
fun LyricsViewer(
    lines: List<LyricLine>,
    isSynced: Boolean,
    isLoading: Boolean,
    currentPositionMs: Long,
    targetLanguage: TranslationLanguage,
    onSelectLanguage: (TranslationLanguage) -> Unit,
    onSeekToLine: (Long) -> Unit,
    theme: ResolvedTheme,
    modifier: Modifier = Modifier
) {
    val palette = theme.palette
    val accent = theme.accent
    val radius = theme.cornerRadiusDp
    val listState = rememberLazyListState()

    val activeIndex = remember(lines, currentPositionMs, isSynced) {
        if (!isSynced || lines.isEmpty()) -1
        else lines.indexOfLast { it.timeMs <= currentPositionMs }.coerceAtLeast(0)
    }

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0 && activeIndex < lines.size) {
            listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(radius.dp))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Translate, null, tint = accent, modifier = Modifier.size(16.dp))
                Text(
                    if (isSynced) "Synced Lyrics" else "Lyrics",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = palette.textPrimary
                )
            }
            Text(
                if (targetLanguage == TranslationLanguage.NONE) "Translate" else targetLanguage.label,
                fontSize = 11.sp,
                color = accent,
                fontWeight = FontWeight.SemiBold
            )
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(TranslationLanguage.entries) { lang ->
                val selected = lang == targetLanguage
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(radius.dp))
                        .background(if (selected) accent else palette.appBg)
                        .border(1.dp, if (selected) accent else palette.border, RoundedCornerShape(radius.dp))
                        .clickable { onSelectLanguage(lang) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        lang.label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) theme.accentContrast else palette.textSecondary
                    )
                }
            }
        }

        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accent)
            }
        } else if (lines.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No lyrics found for this track.",
                    fontSize = 13.sp,
                    color = palette.textSecondary
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                itemsIndexed(lines) { idx, line ->
                    val isActive = idx == activeIndex
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(radius.dp))
                            .background(if (isActive) accent.copy(alpha = 0.14f) else palette.appBg.copy(alpha = 0.4f))
                            .clickable(enabled = isSynced) { onSeekToLine(line.timeMs) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = line.text,
                            fontSize = if (isActive) 15.sp else 13.sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            color = if (isActive) accent else palette.textPrimary
                        )
                        if (!line.translatedText.isNullOrBlank()) {
                            Text(
                                text = line.translatedText,
                                fontSize = 12.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}
