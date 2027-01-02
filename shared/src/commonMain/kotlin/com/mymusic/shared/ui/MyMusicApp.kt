package com.mymusic.shared.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mymusic.shared.data.*
import com.mymusic.shared.platform.PlatformServices
import com.mymusic.shared.player.AudioPlayer
import com.mymusic.shared.player.PlaybackMetadata
import com.mymusic.shared.player.PlaybackState
import com.mymusic.shared.player.isRealLosslessFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class MainNavTab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Default.Home),
    Search("Search", Icons.Default.Search),
    Library("Library", Icons.Default.LibraryMusic),
    Settings("Settings", Icons.Default.Settings)
}

private sealed interface DetailOverlay {
    data class Playlist(val playlistId: String) : DetailOverlay
    data object LikedSongs : DetailOverlay
    data class TrackList(val title: String, val tracks: List<Track>) : DetailOverlay
    data class ArtistList(val title: String, val artists: List<Track>) : DetailOverlay
}

@Composable
fun MyMusicApp() {
    val api = remember { AudiusApi() }
    val youtubeApi = remember { PipedApi() }
    val catalog = remember { MusicCatalog(api, youtubeApi) }
    val repository = remember { AppRepository() }
    val lyricsService = remember { LyricsService() }
    val importer = remember { LikedSongsImporter(api, primaryBackend = catalog.youtubeBackend) }
    val player = remember { AudioPlayer() }

    val playbackState by player.state.collectAsState()
    val isPlaying by remember(player) {
        player.state.map { it.isPlaying }.distinctUntilChanged()
    }.collectAsState(initial = false)
    val isPlaybackCompleted by remember(player) {
        player.state.map { it.isCompleted }.distinctUntilChanged()
    }.collectAsState(initial = false)
    val playbackError by remember(player) {
        player.state.map { it.error }.distinctUntilChanged()
    }.collectAsState(initial = null)

    val scope = rememberCoroutineScope()

    fun persistAsync(block: () -> Unit) {
        scope.launch(Dispatchers.IO) {
            runCatching(block)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            player.release()
            catalog.close()
            lyricsService.close()
        }
    }

    // Persisted State
    var prefs by remember { mutableStateOf(AppPreferences()) }
    var favorites by remember { mutableStateOf<List<Track>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<AppPlaylist>>(emptyList()) }
    var listeningHistory by remember { mutableStateOf<List<Track>>(emptyList()) }
    var recentSearches by remember { mutableStateOf<List<RecentSearchEntry>>(emptyList()) }
    var downloads by remember { mutableStateOf<Map<String, DownloadedTrackEntry>>(emptyMap()) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            listOf(
                repository.loadPreferences(),
                repository.loadLikedSongs(),
                repository.loadPlaylists(),
                repository.loadListeningHistory(),
                repository.loadSearchHistory(),
                repository.loadDownloads()
            )
        }
        prefs = loaded[0] as AppPreferences
        @Suppress("UNCHECKED_CAST")
        favorites = loaded[1] as List<Track>
        @Suppress("UNCHECKED_CAST")
        playlists = loaded[2] as List<AppPlaylist>
        @Suppress("UNCHECKED_CAST")
        listeningHistory = loaded[3] as List<Track>
        @Suppress("UNCHECKED_CAST")
        recentSearches = loaded[4] as List<RecentSearchEntry>
        @Suppress("UNCHECKED_CAST")
        downloads = loaded[5] as Map<String, DownloadedTrackEntry>
    }

    fun updatePrefs(transform: (AppPreferences) -> AppPreferences) {
        val updated = transform(prefs)
        prefs = updated
        persistAsync { repository.savePreferences(updated) }
    }

    val favoriteIds = remember(favorites) { favorites.mapTo(HashSet(favorites.size)) { it.id } }
    val effectiveQuality = remember(prefs.audioQuality) {
        AudioQualityTier.fromPreferences(prefs.audioQuality, dataSaver = false)
    }

    val theme = remember(prefs.themeStyleId, prefs.surfaceId, prefs.accentId, prefs.cornerRadiusDp, prefs.compactRows) {
        resolveAppTheme(
            themeStyleId = prefs.themeStyleId,
            surfaceId = prefs.surfaceId,
            accentId = prefs.accentId,
            cornerRadiusDp = prefs.cornerRadiusDp,
            compactRows = prefs.compactRows
        )
    }
    val palette = theme.palette
    val accent = theme.accent
    val accentContrast = theme.accentContrast

    // Navigation & Catalog State
    var selectedTab by remember { mutableStateOf(MainNavTab.Home) }
    var activeDetail by remember { mutableStateOf<DetailOverlay?>(null) }
    var trendingTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<SearchResultsGroup?>(null) }
    var selectedMood by remember { mutableStateOf("All") }
    var libraryFilter by remember { mutableStateOf("playlists") }
    var librarySort by remember { mutableStateOf("recent") }

    // Player, Queue & Resilient Multi-Candidate Failover State
    var currentTrack by remember { mutableStateOf<Track?>(null) }
    var isResolvingStream by remember { mutableStateOf(false) }
    var playbackRequestId by remember { mutableStateOf(0) }
    var candidateStreams by remember { mutableStateOf<List<ResolvedAudioStream>>(emptyList()) }
    var candidateIndex by remember { mutableStateOf(0) }
    var failedUrlsForTrack by remember { mutableStateOf<Set<String>>(emptySet()) }
    var recoveryStage by remember { mutableStateOf(0) } // 0 = initial candidates, 1 = refreshed mirrors, 2 = cross-provider
    var currentResolvedStream by remember { mutableStateOf<ResolvedAudioStream?>(null) }
    var queue by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isShuffle by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableStateOf("all") }
    var showNowPlaying by remember { mutableStateOf(false) }
    var playerSubView by remember { mutableStateOf("artwork") }

    // Real lossless verification: true ONLY when actual decoded audio (or verified lossless file/stream) is lossless
    val isCurrentRealLossless = remember(playbackState.isLosslessStream, playbackState.audioFormatLabel, currentResolvedStream) {
        if (playbackState.audioFormatLabel != null) {
            playbackState.isLosslessStream
        } else {
            currentResolvedStream?.isLossless == true
        }
    }

    // Lyrics State (for Now Playing)
    var lyricsResult by remember { mutableStateOf<LyricsResult?>(null) }
    var translatedLines by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    var isLoadingLyrics by remember { mutableStateOf(false) }
    var targetLanguage by remember {
        mutableStateOf(
            TranslationLanguage.entries.firstOrNull { it.code == prefs.lyricsTargetLangCode }
                ?: TranslationLanguage.NONE
        )
    }

    // Downloads, Modals & Feedback
    var downloadProgressMap by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var showCreatePlaylistModal by remember { mutableStateOf(false) }
    var showImporterModal by remember { mutableStateOf(false) }
    var addToPlaylistTrack by remember { mutableStateOf<Track?>(null) }

    var isLoadingTrending by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    // Auto-dismiss transient status banners after 4 seconds
    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            delay(4000)
            statusBanner = null
        }
    }

    // Initial catalog load
    LaunchedEffect(Unit) {
        isLoadingTrending = true
        try {
            val loadedTracks = catalog.getTrendingTracks(30)
            trendingTracks = loadedTracks
            if (queue.isEmpty()) queue = loadedTracks
        } catch (_: Exception) {
            // Silently recover; user can still search or play cached/local tracks
        } finally {
            isLoadingTrending = false
        }
    }

    // Fetch lyrics lazily only when Lyrics sub-view is open
    LaunchedEffect(currentTrack?.id, targetLanguage, showNowPlaying, playerSubView) {
        val track = currentTrack ?: return@LaunchedEffect
        if (!showNowPlaying || playerSubView != "lyrics") return@LaunchedEffect
        isLoadingLyrics = true
        val fetched = lyricsService.getLyrics(track)
        lyricsResult = fetched
        translatedLines = if (targetLanguage != TranslationLanguage.NONE && fetched.lines.isNotEmpty()) {
            lyricsService.translateLines(track.id, fetched.lines, targetLanguage)
        } else {
            fetched.lines
        }
        isLoadingLyrics = false
    }

    fun startStreamCandidate(track: Track, stream: ResolvedAudioStream, requestId: Int) {
        if (requestId != playbackRequestId) return
        currentResolvedStream = stream
        isResolvingStream = false
        player.play(
            stream.url,
            PlaybackMetadata(
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                artworkUrl = track.artworkUrl
            )
        )
    }

    // Multi-stage automatic playback recovery whenever AudioPlayer reports an error
    LaunchedEffect(playbackError, currentTrack?.id, playbackRequestId) {
        val err = playbackError ?: return@LaunchedEffect
        val failedTrack = currentTrack ?: return@LaunchedEffect
        val requestId = playbackRequestId

        val failedStream = currentResolvedStream
        var updatedFailedUrls = failedUrlsForTrack
        if (failedStream != null) {
            updatedFailedUrls = updatedFailedUrls + failedStream.url
            failedUrlsForTrack = updatedFailedUrls
            catalog.reportStreamFailure(failedTrack, failedStream)
        }

        // Stage 0: Try next already-resolved candidate stream immediately
        val nextIdx = candidateIndex + 1
        if (nextIdx < candidateStreams.size) {
            val nextCandidate = candidateStreams[nextIdx]
            candidateIndex = nextIdx
            startStreamCandidate(failedTrack, nextCandidate, requestId)
            return@LaunchedEffect
        }

        // Stage 1: Force-refresh from alternate healthy mirrors (broken mirror is now in cooldown)
        if (recoveryStage == 0) {
            recoveryStage = 1
            isResolvingStream = true
            val refreshed = runCatching {
                catalog.resolveStreamCandidates(
                    track = failedTrack,
                    forceRefresh = true,
                    quality = effectiveQuality,
                    excludedUrls = updatedFailedUrls
                )
            }.getOrDefault(emptyList())

            if (requestId != playbackRequestId) return@LaunchedEffect
            if (refreshed.isNotEmpty()) {
                candidateStreams = refreshed
                candidateIndex = 0
                startStreamCandidate(failedTrack, refreshed.first(), requestId)
                return@LaunchedEffect
            }
        }

        // Stage 2: Cross-provider fallback (YouTube <-> Audius) so every track plays reliably
        if (recoveryStage <= 1) {
            recoveryStage = 2
            isResolvingStream = true
            val fallbackStreams = runCatching {
                catalog.resolveCrossProviderFallback(
                    track = failedTrack,
                    quality = effectiveQuality,
                    excludedUrls = updatedFailedUrls
                )
            }.getOrDefault(emptyList())

            if (requestId != playbackRequestId) return@LaunchedEffect
            if (fallbackStreams.isNotEmpty()) {
                candidateStreams = fallbackStreams
                candidateIndex = 0
                startStreamCandidate(failedTrack, fallbackStreams.first(), requestId)
                return@LaunchedEffect
            }
        }

        if (requestId == playbackRequestId) {
            isResolvingStream = false
            statusBanner = "Could not play \"${failedTrack.title}\": $err"
        }
    }

    fun recordRecentSearch(entry: RecentSearchEntry) {
        val clean = entry.query.trim()
        if (clean.isBlank()) return
        val updated = (listOf(entry.copy(query = clean)) + recentSearches.filterNot {
            it.query.equals(clean, ignoreCase = true)
        }).take(8)
        recentSearches = updated
        persistAsync { repository.saveSearchHistory(updated) }
    }

    fun removeRecentSearch(entry: RecentSearchEntry) {
        val updated = recentSearches.filterNot { it.query.equals(entry.query, ignoreCase = true) }
        recentSearches = updated
        persistAsync { repository.saveSearchHistory(updated) }
    }

    fun playTrack(track: Track, sourceQueue: List<Track> = trendingTracks) {
        currentTrack = track
        playbackRequestId += 1
        val requestId = playbackRequestId
        candidateStreams = emptyList()
        candidateIndex = 0
        failedUrlsForTrack = emptySet()
        recoveryStage = 0
        currentResolvedStream = null
        isResolvingStream = true

        if (sourceQueue.isNotEmpty()) queue = sourceQueue

        val updatedHistory = (listOf(track) + listeningHistory.filterNot { it.id == track.id }).take(50)
        listeningHistory = updatedHistory
        persistAsync { repository.saveListeningHistory(updatedHistory) }

        val localEntry = downloads[track.id]
        player.stop()
        scope.launch {
            try {
                val streams = if (localEntry != null && PlatformServices.localFileExists(localEntry.localPath)) {
                    listOf(
                        ResolvedAudioStream(
                            url = localEntry.localPath,
                            isLossless = isRealLosslessFormat(urlOrPath = localEntry.localPath)
                        )
                    )
                } else {
                    catalog.resolveStreamCandidates(
                        track = track,
                        forceRefresh = false,
                        quality = effectiveQuality
                    )
                }

                if (requestId != playbackRequestId) return@launch
                if (streams.isEmpty()) {
                    isResolvingStream = false
                    statusBanner = "Stream unavailable for \"${track.title}\""
                    return@launch
                }

                candidateStreams = streams
                candidateIndex = 0
                startStreamCandidate(track, streams.first(), requestId)

                // Prefetch next track's candidates in background for instant gapless skipping
                val activeQueue = if (sourceQueue.isNotEmpty()) sourceQueue else queue
                val nextIdx = activeQueue.indexOfFirst { it.id == track.id } + 1
                val nextTrack = activeQueue.getOrNull(nextIdx)
                if (nextTrack != null && downloads[nextTrack.id] == null) {
                    launch(Dispatchers.IO) {
                        runCatching { catalog.resolveStreamCandidates(nextTrack, quality = effectiveQuality) }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (requestId == playbackRequestId) {
                    isResolvingStream = false
                    statusBanner = "Could not play \"${track.title}\": ${e.message ?: "stream unavailable"}"
                }
            }
        }
    }

    fun playNext() {
        val list = queue.ifEmpty { trendingTracks }
        if (list.isEmpty()) return
        val next = if (isShuffle) {
            val candidates = list.filterNot { it.id == currentTrack?.id }
            (candidates.ifEmpty { list }).random()
        } else {
            val idx = list.indexOfFirst { it.id == currentTrack?.id }
            list[(idx + 1) % list.size]
        }
        playTrack(next, list)
    }

    fun playPrev() {
        val list = queue.ifEmpty { trendingTracks }
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == currentTrack?.id }
        val prevIdx = if (idx <= 0) list.lastIndex else idx - 1
        playTrack(list[prevIdx], list)
    }

    SideEffect {
        player.setTransportCallbacks(
            onNext = { playNext() },
            onPrevious = { playPrev() }
        )
    }

    // Auto-advance or repeat on track completion
    LaunchedEffect(isPlaybackCompleted, currentTrack?.id) {
        if (isPlaybackCompleted && currentTrack != null) {
            when (repeatMode) {
                "one" -> playTrack(currentTrack!!, queue)
                "all" -> playNext()
                else -> {
                    val list = queue.ifEmpty { trendingTracks }
                    val idx = list.indexOfFirst { it.id == currentTrack?.id }
                    if (idx in 0 until list.lastIndex) {
                        playTrack(list[idx + 1], list)
                    }
                }
            }
        }
    }

    fun togglePlayPauseFor(track: Track) {
        if (isResolvingStream) return
        val state = player.state.value
        if (state.isPlaying) {
            player.pause()
        } else if (state.error == null && !state.isCompleted && state.currentPositionMs > 0L) {
            player.resume()
        } else {
            playTrack(track, queue)
        }
    }

    fun toggleFavorite(track: Track) {
        val updated = if (track.id in favoriteIds) {
            favorites.filterNot { it.id == track.id }
        } else {
            listOf(track) + favorites
        }
        favorites = updated
        persistAsync { repository.saveLikedSongs(updated) }
    }

    fun executeSearch(q: String, recordHistory: Boolean) {
        val clean = q.trim()
        searchJob?.cancel()
        if (clean.isBlank()) {
            isSearching = false
            return
        }
        if (recordHistory) {
            recordRecentSearch(RecentSearchEntry(query = clean))
        }
        val job = scope.launch {
            isSearching = true
            try {
                val res = catalog.searchTracks(clean, 35)
                searchResults = res
                if (recordHistory) {
                    val top = (res.originals + res.youtubeMusic).firstOrNull()
                    if (top != null) {
                        recordRecentSearch(
                            RecentSearchEntry(
                                query = clean,
                                subtitle = top.artist,
                                artworkUrl = top.artworkUrl
                            )
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                statusBanner = "Search failed: ${e.message ?: "Unable to reach music provider"}"
            } finally {
                if (searchJob == coroutineContext[Job]) {
                    isSearching = false
                }
            }
        }
        searchJob = job
    }

    fun toggleDownload(track: Track) {
        if (downloadProgressMap.containsKey(track.id)) return
        val existing = downloads[track.id]
        if (existing != null) {
            PlatformServices.deleteLocalFile(existing.localPath)
            val updated = downloads - track.id
            downloads = updated
            persistAsync { repository.saveDownloads(updated) }
            statusBanner = "Removed download for \"${track.title}\""
            return
        }

        scope.launch {
            downloadProgressMap = downloadProgressMap + (track.id to 0.05f)
            val result: Result<String> = try {
                val candidates = catalog.resolveStreamCandidates(track, forceRefresh = true, quality = effectiveQuality)
                require(candidates.isNotEmpty()) { "No download URL is available" }
                var lastResult: Result<String> = Result.failure(IllegalStateException("Download failed"))
                for (cand in candidates.take(3)) {
                    val fileExt = when {
                        cand.mimeType.contains("flac", true) -> "flac"
                        cand.mimeType.contains("wav", true) -> "wav"
                        cand.mimeType.contains("mpeg", true) || track.provider == "audius" -> "mp3"
                        else -> "m4a"
                    }
                    lastResult = PlatformServices.downloadFile(
                        url = cand.url,
                        fileName = "${track.id}.$fileExt"
                    ) { progress ->
                        downloadProgressMap = downloadProgressMap + (track.id to progress)
                    }
                    if (lastResult.isSuccess) break
                }
                lastResult
            } catch (error: Exception) {
                Result.failure(error)
            }
            downloadProgressMap = downloadProgressMap - track.id
            result.onSuccess { path ->
                val updated = downloads + (track.id to DownloadedTrackEntry(track, path))
                downloads = updated
                persistAsync { repository.saveDownloads(updated) }
                statusBanner = "Downloaded \"${track.title}\""
            }.onFailure { err ->
                statusBanner = "Download failed: ${err.message}"
            }
        }
    }

    val colorScheme = remember(palette, accent, accentContrast) {
        if (palette.isLight) {
            lightColorScheme(
                background = palette.appBg,
                surface = palette.surface,
                surfaceContainer = palette.elevated,
                primary = accent,
                onPrimary = accentContrast
            )
        } else {
            darkColorScheme(
                background = palette.appBg,
                surface = palette.surface,
                surfaceContainer = palette.elevated,
                primary = accent,
                onPrimary = accentContrast
            )
        }
    }

    MaterialTheme(colorScheme = colorScheme) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            ThemedAppBackdrop(theme = theme)
            val isWideScreen = maxWidth >= 760.dp

            @Composable
            fun MainTabContent(modifier: Modifier = Modifier) {
                Box(modifier = modifier.fillMaxSize()) {
                    val detail = activeDetail
                    if (detail != null) {
                        when (detail) {
                            is DetailOverlay.Playlist -> {
                                val pl = playlists.firstOrNull { it.id == detail.playlistId }
                                if (pl != null) {
                                    TrackCollectionDetailScreen(
                                        title = pl.name,
                                        subtitle = "Playlist • ${pl.tracks.size} tracks",
                                        tracks = pl.tracks,
                                        theme = theme,
                                        currentTrack = currentTrack,
                                        isPlaying = isPlaying,
                                        favoriteIds = favoriteIds,
                                        downloads = downloads,
                                        downloadProgressMap = downloadProgressMap,
                                        onBack = { activeDetail = null },
                                        onPlayTrack = { t -> playTrack(t, pl.tracks) },
                                        onToggleFavorite = ::toggleFavorite,
                                        onToggleDownload = ::toggleDownload
                                    )
                                } else {
                                    activeDetail = null
                                }
                            }
                            is DetailOverlay.LikedSongs -> {
                                TrackCollectionDetailScreen(
                                    title = "Liked Songs",
                                    subtitle = "${favorites.size} tracks",
                                    tracks = favorites,
                                    theme = theme,
                                    currentTrack = currentTrack,
                                    isPlaying = isPlaying,
                                    favoriteIds = favoriteIds,
                                    downloads = downloads,
                                    downloadProgressMap = downloadProgressMap,
                                    onBack = { activeDetail = null },
                                    onPlayTrack = { t -> playTrack(t, favorites) },
                                    onToggleFavorite = ::toggleFavorite,
                                    onToggleDownload = ::toggleDownload
                                )
                            }
                            is DetailOverlay.TrackList -> {
                                TrackCollectionDetailScreen(
                                    title = detail.title,
                                    subtitle = "${detail.tracks.size} tracks",
                                    tracks = detail.tracks,
                                    theme = theme,
                                    currentTrack = currentTrack,
                                    isPlaying = isPlaying,
                                    favoriteIds = favoriteIds,
                                    downloads = downloads,
                                    downloadProgressMap = downloadProgressMap,
                                    onBack = { activeDetail = null },
                                    onPlayTrack = { t -> playTrack(t, detail.tracks) },
                                    onToggleFavorite = ::toggleFavorite,
                                    onToggleDownload = ::toggleDownload
                                )
                            }
                            is DetailOverlay.ArtistList -> {
                                ArtistCollectionDetailScreen(
                                    title = detail.title,
                                    artists = detail.artists,
                                    theme = theme,
                                    onBack = { activeDetail = null },
                                    onSelectArtist = { artistTrack ->
                                        playTrack(artistTrack, detail.artists)
                                    }
                                )
                            }
                        }
                    } else {
                        when (selectedTab) {
                            MainNavTab.Home -> MinimalHomeScreen(
                                trendingTracks = trendingTracks,
                                listeningHistory = listeningHistory,
                                playlists = playlists,
                                favoritesCount = favorites.size,
                                selectedMood = selectedMood,
                                onSelectMood = { selectedMood = it },
                                theme = theme,
                                isLoading = isLoadingTrending,
                                onOpenLikedSongs = { activeDetail = DetailOverlay.LikedSongs },
                                onOpenPlaylist = { activeDetail = DetailOverlay.Playlist(it.id) },
                                onSeeAllRecent = { list ->
                                    activeDetail = DetailOverlay.TrackList("Recently Played", list)
                                },
                                onSeeAllArtists = { list ->
                                    activeDetail = DetailOverlay.ArtistList("Recommended Artists", list)
                                },
                                onPlayTrack = { t, list -> playTrack(t, list) }
                            )
                            MainNavTab.Search -> MinimalSearchScreen(
                                query = searchQuery,
                                recentSearches = recentSearches,
                                onRemoveRecent = ::removeRecentSearch,
                                onQueryChange = { searchQuery = it },
                                onResetToPreSearch = {
                                    searchJob?.cancel()
                                    isSearching = false
                                    searchResults = null
                                },
                                onSearch = { q -> executeSearch(q, recordHistory = true) },
                                onLiveSearch = { q -> executeSearch(q, recordHistory = false) },
                                results = searchResults,
                                theme = theme,
                                currentTrack = currentTrack,
                                isPlaying = isPlaying,
                                favoriteIds = favoriteIds,
                                downloads = downloads,
                                downloadProgressMap = downloadProgressMap,
                                isLoading = isSearching,
                                onPlayTrack = { t, list ->
                                    recordRecentSearch(
                                        RecentSearchEntry(
                                            query = t.title,
                                            subtitle = t.artist,
                                            artworkUrl = t.artworkUrl
                                        )
                                    )
                                    playTrack(t, list)
                                },
                                onToggleFavorite = ::toggleFavorite,
                                onToggleDownload = ::toggleDownload
                            )
                            MainNavTab.Library -> MinimalLibraryScreen(
                                trendingTracks = trendingTracks,
                                playlists = playlists,
                                favorites = favorites,
                                favoriteIds = favoriteIds,
                                downloads = downloads,
                                downloadProgressMap = downloadProgressMap,
                                filter = libraryFilter,
                                sortBy = librarySort,
                                onSelectFilter = { libraryFilter = it },
                                onCycleSort = {
                                    librarySort = when (librarySort) {
                                        "recent" -> "title"
                                        "title" -> "artist"
                                        else -> "recent"
                                    }
                                },
                                theme = theme,
                                currentTrack = currentTrack,
                                isPlaying = isPlaying,
                                onOpenCreatePlaylist = { showCreatePlaylistModal = true },
                                onOpenLikedSongs = { activeDetail = DetailOverlay.LikedSongs },
                                onOpenPlaylist = { activeDetail = DetailOverlay.Playlist(it.id) },
                                onPlayTrack = { t, list -> playTrack(t, list) },
                                onToggleFavorite = ::toggleFavorite,
                                onToggleDownload = ::toggleDownload
                            )
                            MainNavTab.Settings -> SettingsScreen(
                                theme = theme,
                                prefs = prefs,
                                onSelectThemeStyle = { style -> updatePrefs { it.copy(themeStyleId = style.id) } },
                                onSelectSurface = { sid -> updatePrefs { it.copy(surfaceId = sid) } },
                                onSelectQuality = { q -> updatePrefs { it.copy(audioQuality = q) } },
                                onCrossfadeChange = { c -> updatePrefs { it.copy(crossfadeSec = c) } },
                                onToggleGapless = { updatePrefs { it.copy(gapless = !it.gapless) } },
                                onToggleNormalize = { updatePrefs { it.copy(normalizeVolume = !it.normalizeVolume) } },
                                onOpenImporter = { showImporterModal = true }
                            )
                        }
                    }
                }
            }

            if (isWideScreen) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        MinimalDesktopSidebar(
                            theme = theme,
                            selectedTab = selectedTab,
                            playlists = playlists,
                            activeDetail = activeDetail,
                            onSelectTab = { tab ->
                                selectedTab = tab
                                activeDetail = null
                            },
                            onOpenPlaylist = { pl -> activeDetail = DetailOverlay.Playlist(pl.id) },
                            onOpenCreatePlaylist = { showCreatePlaylistModal = true }
                        )
                        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            statusBanner?.let { msg ->
                                StatusBannerBar(
                                    message = msg,
                                    theme = theme,
                                    onDismiss = { statusBanner = null }
                                )
                            }
                            MainTabContent(modifier = Modifier.weight(1f))
                        }
                    }

                    currentTrack?.let { track ->
                        MinimalMiniPlayer(
                            track = track,
                            theme = theme,
                            playbackStateFlow = player.state,
                            isResolving = isResolvingStream,
                            isFavorite = track.id in favoriteIds,
                            isRealLossless = isCurrentRealLossless,
                            onClick = { showNowPlaying = true },
                            onToggleFavorite = { toggleFavorite(track) },
                            onPlayPause = { togglePlayPauseFor(track) }
                        )
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                    statusBanner?.let { msg ->
                        StatusBannerBar(
                            message = msg,
                            theme = theme,
                            onDismiss = { statusBanner = null }
                        )
                    }

                    MainTabContent(modifier = Modifier.weight(1f))

                    currentTrack?.let { track ->
                        MinimalMiniPlayer(
                            track = track,
                            theme = theme,
                            playbackStateFlow = player.state,
                            isResolving = isResolvingStream,
                            isFavorite = track.id in favoriteIds,
                            isRealLossless = isCurrentRealLossless,
                            onClick = { showNowPlaying = true },
                            onToggleFavorite = { toggleFavorite(track) },
                            onPlayPause = { togglePlayPauseFor(track) }
                        )
                    }

                    MinimalBottomNavigationBar(
                        selectedTab = selectedTab,
                        theme = theme,
                        onSelectTab = { tab ->
                            selectedTab = tab
                            activeDetail = null
                        }
                    )
                }
            }

            // Full-Screen Now Playing Sheet
            AnimatedVisibility(
                visible = showNowPlaying && currentTrack != null,
                enter = slideInVertically(initialOffsetY = { it / 2 }, animationSpec = tween(250, easing = FastOutSlowInEasing)) + fadeIn(tween(200)),
                exit = slideOutVertically(targetOffsetY = { it / 2 }, animationSpec = tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(180))
            ) {
                currentTrack?.let { track ->
                    NowPlayingScreen(
                        track = track,
                        queue = queue,
                        theme = theme,
                        playbackStateFlow = player.state,
                        isResolving = isResolvingStream,
                        isFavorite = track.id in favoriteIds,
                        isDownloaded = downloads.containsKey(track.id),
                        isRealLossless = isCurrentRealLossless,
                        downloadProgress = downloadProgressMap[track.id],
                        isShuffle = isShuffle,
                        repeatMode = repeatMode,
                        subView = playerSubView,
                        lyricsLines = translatedLines,
                        isSyncedLyrics = lyricsResult?.isSynced ?: false,
                        isLoadingLyrics = isLoadingLyrics,
                        targetLanguage = targetLanguage,
                        onSelectLanguage = { lang ->
                            targetLanguage = lang
                            updatePrefs { it.copy(lyricsTargetLangCode = lang.code) }
                        },
                        onSeekTo = { ms -> player.seekTo(ms) },
                        onClose = { showNowPlaying = false },
                        onOpenAddToPlaylist = { addToPlaylistTrack = track },
                        onSelectSubView = { playerSubView = it },
                        onToggleFavorite = { toggleFavorite(track) },
                        onToggleDownload = { toggleDownload(track) },
                        onPlayPause = { togglePlayPauseFor(track) },
                        onRetry = { playTrack(track, queue) },
                        onVolumeChange = { vol -> player.setVolume(vol) },
                        onNext = ::playNext,
                        onPrev = ::playPrev,
                        onToggleShuffle = { isShuffle = !isShuffle },
                        onToggleRepeat = {
                            repeatMode = when (repeatMode) {
                                "off" -> "all"
                                "all" -> "one"
                                else -> "off"
                            }
                        },
                        onSelectQueueTrack = { t -> playTrack(t, queue) },
                        onMoveQueueItem = { idx, dir ->
                            val target = idx + dir
                            if (target in queue.indices) {
                                val copy = queue.toMutableList()
                                val item = copy.removeAt(idx)
                                copy.add(target, item)
                                queue = copy
                            }
                        }
                    )
                }
            }

            if (showImporterModal) {
                ImportLikedSongsModal(
                    theme = theme,
                    importer = importer,
                    existingLiked = favorites,
                    onImported = { newlyMatched ->
                        val updated = newlyMatched + favorites
                        favorites = updated
                        persistAsync { repository.saveLikedSongs(updated) }
                    },
                    onDismiss = { showImporterModal = false }
                )
            }

            if (showCreatePlaylistModal) {
                var newName by remember { mutableStateOf("") }
                var newDesc by remember { mutableStateOf("") }
                ModalBottomOverlay(theme = theme, title = "New Playlist", onDismiss = { showCreatePlaylistModal = false }) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            label = { Text("Playlist Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = newDesc,
                            onValueChange = { newDesc = it },
                            label = { Text("Description") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                val title = newName.trim().ifBlank { "Playlist #${playlists.size + 1}" }
                                val nextId = (playlists.mapNotNull { it.id.removePrefix("p").toIntOrNull() }.maxOrNull() ?: 0) + 1
                                val created = AppPlaylist("p$nextId", title, newDesc.trim().ifBlank { "Custom playlist" })
                                val updatedPlaylists = listOf(created) + playlists
                                playlists = updatedPlaylists
                                persistAsync { repository.savePlaylists(updatedPlaylists) }
                                showCreatePlaylistModal = false
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Create Playlist", color = accentContrast, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            addToPlaylistTrack?.let { targetTrack ->
                ModalBottomOverlay(theme = theme, title = "Add to Playlist", onDismiss = { addToPlaylistTrack = null }) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        playlists.forEach { pl ->
                            val alreadyIn = pl.tracks.any { it.id == targetTrack.id }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .themedSurface(theme, RoundedCornerShape(12.dp))
                                    .clickable {
                                        if (!alreadyIn) {
                                            val updatedPlaylists = playlists.map {
                                                if (it.id == pl.id) it.copy(tracks = it.tracks + targetTrack) else it
                                            }
                                            playlists = updatedPlaylists
                                            persistAsync { repository.savePlaylists(updatedPlaylists) }
                                        }
                                        addToPlaylistTrack = null
                                    }
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(pl.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                Text(
                                    if (alreadyIn) "Added" else "+ Add",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (alreadyIn) palette.textSecondary else accent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalHomeScreen(
    trendingTracks: List<Track>,
    listeningHistory: List<Track>,
    playlists: List<AppPlaylist>,
    favoritesCount: Int,
    selectedMood: String,
    onSelectMood: (String) -> Unit,
    theme: ResolvedTheme,
    isLoading: Boolean,
    onOpenLikedSongs: () -> Unit,
    onOpenPlaylist: (AppPlaylist) -> Unit,
    onSeeAllRecent: (List<Track>) -> Unit,
    onSeeAllArtists: (List<Track>) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val accentContrast = theme.accentContrast
    val moods = remember { listOf("All", "Music", "Focus", "Lo-Fi", "Pop") }

    val filteredPool = remember(trendingTracks, listeningHistory, selectedMood) {
        val base = (listeningHistory + trendingTracks).distinctBy { it.id }
        when (selectedMood) {
            "All", "Music" -> base
            else -> base.filter {
                it.genre.contains(selectedMood, ignoreCase = true) ||
                    it.title.contains(selectedMood, ignoreCase = true) ||
                    it.artist.contains(selectedMood, ignoreCase = true)
            }.ifEmpty { base }
        }
    }

    val recentlyPlayed = remember(listeningHistory, filteredPool, selectedMood) {
        if (selectedMood == "All" && listeningHistory.isNotEmpty()) {
            (listeningHistory + filteredPool).distinctBy { it.id }.take(12)
        } else {
            filteredPool.take(12)
        }
    }

    val recommendedArtists = remember(listeningHistory, filteredPool) {
        (listeningHistory + filteredPool).distinctBy { it.artist }.take(12)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Header: "Home" + circular user avatar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Home",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF4F46E5), Color(0xFF7C3AED))
                            )
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = "Profile",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Filter Chips: All, Music, Focus, Lo-Fi, Pop
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(moods) { mood ->
                    val active = mood == selectedMood
                    val chipShape = RoundedCornerShape(50)
                    Box(
                        modifier = if (active) {
                            Modifier
                                .clip(chipShape)
                                .background(accent)
                                .clickable { onSelectMood(mood) }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        } else {
                            Modifier
                                .themedSurface(theme, chipShape)
                                .clickable { onSelectMood(mood) }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        }
                    ) {
                        Text(
                            text = mood,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) accentContrast else palette.textPrimary.copy(alpha = 0.86f)
                        )
                    }
                }
            }
        }

        // 2x2 Quick-Access Grid (Liked Songs + 3 Playlists)
        item {
            val gridPlaylists = playlists.take(3)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickAccessTile(
                        title = "Liked Songs",
                        artworkUrl = null,
                        isLikedTile = true,
                        paletteIndex = 0,
                        theme = theme,
                        onClick = onOpenLikedSongs,
                        modifier = Modifier.weight(1f)
                    )
                    val firstPl = gridPlaylists.getOrNull(0)
                    if (firstPl != null) {
                        QuickAccessTile(
                            title = firstPl.name,
                            artworkUrl = firstPl.tracks.firstOrNull()?.artworkUrl,
                            isLikedTile = false,
                            paletteIndex = 1,
                            theme = theme,
                            onClick = { onOpenPlaylist(firstPl) },
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }

                if (gridPlaylists.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val secondPl = gridPlaylists[1]
                        QuickAccessTile(
                            title = secondPl.name,
                            artworkUrl = secondPl.tracks.firstOrNull()?.artworkUrl,
                            isLikedTile = false,
                            paletteIndex = 2,
                            theme = theme,
                            onClick = { onOpenPlaylist(secondPl) },
                            modifier = Modifier.weight(1f)
                        )
                        val thirdPl = gridPlaylists.getOrNull(2)
                        if (thirdPl != null) {
                            QuickAccessTile(
                                title = thirdPl.name,
                                artworkUrl = thirdPl.tracks.firstOrNull()?.artworkUrl,
                                isLikedTile = false,
                                paletteIndex = 3,
                                theme = theme,
                                onClick = { onOpenPlaylist(thirdPl) },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Recently Played Section
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recently Played",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    if (recentlyPlayed.isNotEmpty()) {
                        Row(
                            modifier = Modifier.clickable { onSeeAllRecent(recentlyPlayed) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "See all",
                                fontSize = 13.sp,
                                color = palette.textSecondary
                            )
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = palette.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (isLoading && recentlyPlayed.isEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        repeat(3) {
                            Box(
                                modifier = Modifier
                                    .size(120.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.surface)
                            )
                        }
                    }
                } else if (recentlyPlayed.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(recentlyPlayed, key = { "recent_${it.id}" }) { track ->
                            Column(
                                modifier = Modifier
                                    .width(120.dp)
                                    .clickable { onPlayTrack(track, recentlyPlayed) },
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TrackArtwork(
                                    artworkUrl = track.artworkUrl,
                                    accent = accent,
                                    elevated = palette.elevated,
                                    modifier = Modifier.size(120.dp),
                                    cornerRadius = 10,
                                    iconSize = 32
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = track.title,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artist,
                                        fontSize = 11.5.sp,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recommended Artists Section
        if (recommendedArtists.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recommended Artists",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "See all artists",
                            tint = palette.textSecondary,
                            modifier = Modifier
                                .size(20.dp)
                                .clickable { onSeeAllArtists(recommendedArtists) }
                        )
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(recommendedArtists, key = { "rec_art_${it.id}" }) { track ->
                            Column(
                                modifier = Modifier
                                    .width(78.dp)
                                    .clickable { onPlayTrack(track, recommendedArtists) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                TrackArtwork(
                                    artworkUrl = track.artworkUrl,
                                    accent = accent,
                                    elevated = palette.elevated,
                                    modifier = Modifier.size(74.dp),
                                    cornerRadius = 37,
                                    iconSize = 24
                                )
                                Text(
                                    text = track.artist,
                                    fontSize = 11.5.sp,
                                    color = palette.textPrimary.copy(alpha = 0.88f),
                                    maxLines = 2,
                                    lineHeight = 14.sp,
                                    textAlign = TextAlign.Center,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun QuickAccessTile(
    title: String,
    artworkUrl: String?,
    isLikedTile: Boolean,
    paletteIndex: Int,
    theme: ResolvedTheme,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = theme.palette
    val tileShape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .height(56.dp)
            .themedSurface(theme, tileShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isLikedTile) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.elevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = null,
                    tint = palette.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        } else {
            PlaylistThumbnail(
                artworkUrl = artworkUrl,
                paletteIndex = paletteIndex,
                modifier = Modifier.size(40.dp),
                cornerRadius = 8
            )
        }
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
            maxLines = 2,
            lineHeight = 16.sp,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PlaylistThumbnail(
    artworkUrl: String?,
    paletteIndex: Int,
    modifier: Modifier = Modifier,
    cornerRadius: Int = 10
) {
    if (!artworkUrl.isNullOrBlank()) {
        TrackArtwork(
            artworkUrl = artworkUrl,
            accent = Color.White,
            elevated = Color(0xFF1F1F24),
            modifier = modifier,
            cornerRadius = cornerRadius,
            iconSize = 20
        )
    } else {
        val gradients = listOf(
            listOf(Color(0xFF581C87), Color(0xFF1E1B4B)),
            listOf(Color(0xFF6B21A8), Color(0xFF0F172A)),
            listOf(Color(0xFF1E3A5F), Color(0xFF0F172A)),
            listOf(Color(0xFFB45309), Color(0xFF451A03))
        )
        val icons = listOf(
            Icons.Default.Favorite,
            Icons.Default.Nightlight,
            Icons.Default.Landscape,
            Icons.Default.WbTwilight
        )
        val colors = gradients[paletteIndex % gradients.size]
        val icon = icons[paletteIndex % icons.size]
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(cornerRadius.dp))
                .background(Brush.linearGradient(colors)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.82f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun MinimalSearchScreen(
    query: String,
    recentSearches: List<RecentSearchEntry>,
    onRemoveRecent: (RecentSearchEntry) -> Unit,
    onQueryChange: (String) -> Unit,
    onResetToPreSearch: () -> Unit,
    onSearch: (String) -> Unit,
    onLiveSearch: (String) -> Unit,
    results: SearchResultsGroup?,
    theme: ResolvedTheme,
    currentTrack: Track?,
    isPlaying: Boolean,
    favoriteIds: Set<String>,
    downloads: Map<String, DownloadedTrackEntry>,
    downloadProgressMap: Map<String, Float>,
    isLoading: Boolean,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onToggleDownload: (Track) -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val radius = theme.cornerRadiusDp
    val focusManager = LocalFocusManager.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    var lastUserEditedQuery by remember { mutableStateOf("") }

    LaunchedEffect(lastUserEditedQuery) {
        val clean = lastUserEditedQuery.trim()
        if (clean.length >= 2) {
            delay(350)
            onLiveSearch(clean)
        }
    }

    LaunchedEffect(isFocused) {
        if (isFocused && results != null && query.isBlank()) {
            onResetToPreSearch()
        }
    }

    val categories = remember {
        listOf(
            Triple("Lo-Fi & Beats", listOf(Color(0xFF4F46E5), Color(0xFF1E1B4B)), Icons.Default.Headphones),
            Triple("Instrumental", listOf(Color(0xFF334155), Color(0xFF0F172A)), Icons.Default.Piano),
            Triple("Acoustic", listOf(Color(0xFF92400E), Color(0xFF451A03)), Icons.Default.MusicNote),
            Triple("Deep Focus", listOf(Color(0xFF1E3A8A), Color(0xFF0F172A)), Icons.Default.Landscape),
            Triple("Electronic", listOf(Color(0xFF831843), Color(0xFF3B0764)), Icons.Default.Bolt),
            Triple("Ambient", listOf(Color(0xFF0E7490), Color(0xFF082F49)), Icons.Default.Waves)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Text(
            text = "Search",
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary
        )
        Spacer(Modifier.height(14.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { updated ->
                onQueryChange(updated)
                lastUserEditedQuery = updated
                if (updated.isBlank()) {
                    onResetToPreSearch()
                }
            },
            interactionSource = interactionSource,
            placeholder = {
                Text(
                    "Songs, artists, or links",
                    color = palette.textSecondary,
                    fontSize = 14.sp
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    focusManager.clearFocus()
                    lastUserEditedQuery = ""
                    onSearch(query)
                }
            ),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = if (theme.isGlassy) Color.White.copy(alpha = 0.12f) else palette.surface,
                unfocusedContainerColor = if (theme.isGlassy) Color.White.copy(alpha = 0.08f) else palette.surface,
                focusedBorderColor = accent.copy(alpha = 0.65f),
                unfocusedBorderColor = palette.border.copy(alpha = 0.6f),
                focusedTextColor = palette.textPrimary,
                unfocusedTextColor = palette.textPrimary,
                cursorColor = accent
            ),
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = palette.textSecondary
                )
            },
            trailingIcon = {
                if (query.isNotBlank()) {
                    IconButton(onClick = {
                        lastUserEditedQuery = ""
                        onQueryChange("")
                        onResetToPreSearch()
                    }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = palette.textSecondary)
                    }
                } else {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier.padding(end = 4.dp).size(20.dp)
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        if (isLoading && results == null) {
            Spacer(Modifier.height(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(6) { ShimmerTrackRow(palette = palette, radius = radius) }
            }
        } else if (results == null) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 18.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (recentSearches.isNotEmpty()) {
                    item {
                        Text(
                            text = "Recent Searches",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                    }
                    items(recentSearches.take(4), key = { "rec_q_${it.query}" }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    focusManager.clearFocus()
                                    onQueryChange(entry.query)
                                    onSearch(entry.query)
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TrackArtwork(
                                artworkUrl = entry.artworkUrl,
                                accent = accent,
                                elevated = palette.elevated,
                                modifier = Modifier.size(44.dp),
                                cornerRadius = 8,
                                iconSize = 18
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.query,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (entry.subtitle.isNotBlank()) {
                                    Text(
                                        text = entry.subtitle,
                                        fontSize = 12.sp,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onRemoveRecent(entry) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove",
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "Browse Categories",
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        categories.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { (name, colors, icon) ->
                                    val cardShape = RoundedCornerShape(12.dp)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(82.dp)
                                            .themedSurface(theme, cardShape)
                                            .clickable {
                                                focusManager.clearFocus()
                                                onQueryChange(name)
                                                onSearch(name)
                                            }
                                    ) {
                                        Text(
                                            text = name,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            color = palette.textPrimary,
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(start = 12.dp, top = 12.dp, end = 48.dp)
                                        )
                                        // Tilted square artwork card peeking from bottom-right
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .offset(x = 8.dp, y = 10.dp)
                                                .rotate(22f)
                                                .size(54.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Brush.linearGradient(colors))
                                                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = null,
                                                tint = Color.White.copy(alpha = 0.85f),
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Spacer(Modifier.height(12.dp))
            if (isLoading) {
                LinearProgressIndicator(
                    color = accent,
                    trackColor = palette.border,
                    modifier = Modifier.fillMaxWidth().height(2.dp)
                )
                Spacer(Modifier.height(8.dp))
            }
            val combined = remember(results) { results.originals + results.alternates + results.youtubeMusic }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(combined, key = { "res_${it.id}" }, contentType = { "track_row" }) { track ->
                    StudioTrackRow(
                        track = track,
                        theme = theme,
                        isCurrent = currentTrack?.id == track.id,
                        isPlaying = currentTrack?.id == track.id && isPlaying,
                        isFavorite = track.id in favoriteIds,
                        isDownloaded = downloads.containsKey(track.id),
                        downloadProgress = downloadProgressMap[track.id],
                        onClick = { onPlayTrack(track, combined) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onToggleDownload = { onToggleDownload(track) }
                    )
                }
                if (combined.isEmpty() && !isLoading) {
                    item {
                        Text(
                            text = "No matching tracks found.",
                            fontSize = 13.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(top = 24.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalLibraryScreen(
    trendingTracks: List<Track>,
    playlists: List<AppPlaylist>,
    favorites: List<Track>,
    favoriteIds: Set<String>,
    downloads: Map<String, DownloadedTrackEntry>,
    downloadProgressMap: Map<String, Float>,
    filter: String,
    sortBy: String,
    onSelectFilter: (String) -> Unit,
    onCycleSort: () -> Unit,
    theme: ResolvedTheme,
    currentTrack: Track?,
    isPlaying: Boolean,
    onOpenCreatePlaylist: () -> Unit,
    onOpenLikedSongs: () -> Unit,
    onOpenPlaylist: (AppPlaylist) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onToggleDownload: (Track) -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val accentContrast = theme.accentContrast

    val filters = remember {
        listOf(
            "playlists" to "Playlists",
            "artists" to "Artists",
            "albums" to "Albums",
            "downloaded" to "Downloaded"
        )
    }

    val sortLabel = when (sortBy) {
        "title" -> "Title"
        "artist" -> "Artist"
        else -> "Recent"
    }

    fun sortTracks(list: List<Track>): List<Track> = when (sortBy) {
        "title" -> list.sortedBy { it.title.lowercase() }
        "artist" -> list.sortedBy { it.artist.lowercase() }
        else -> list
    }

    val sortedPlaylists = remember(playlists, sortBy) {
        when (sortBy) {
            "title" -> playlists.sortedBy { it.name.lowercase() }
            else -> playlists
        }
    }
    val allSavedSongs = remember(favorites, downloads, trendingTracks) {
        (favorites + downloads.values.map { it.track } + trendingTracks).distinctBy { it.id }
    }
    val sortedDownloads = remember(downloads, sortBy) { sortTracks(downloads.values.map { it.track }) }
    val groupedArtists = remember(allSavedSongs, sortBy) {
        val grouped = allSavedSongs.groupBy { it.artist }.entries.toList()
        if (sortBy == "title" || sortBy == "artist") grouped.sortedBy { it.key.lowercase() } else grouped
    }
    val groupedAlbums = remember(allSavedSongs, sortBy) {
        val grouped = allSavedSongs.groupBy { it.genre.ifBlank { "Singles" } }.entries.toList()
        if (sortBy == "title") grouped.sortedBy { it.key.lowercase() } else grouped
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header: "Library" + clean "+" button
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Library",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                IconButton(onClick = onOpenCreatePlaylist, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "New Playlist",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }

        // Filter Chips: Playlists, Artists, Albums, Downloaded
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filters) { (id, label) ->
                    val active = filter == id
                    val chipShape = RoundedCornerShape(50)
                    Box(
                        modifier = if (active) {
                            Modifier
                                .clip(chipShape)
                                .background(accent)
                                .clickable { onSelectFilter(id) }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        } else {
                            Modifier
                                .themedSurface(theme, chipShape)
                                .clickable { onSelectFilter(id) }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        }
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) accentContrast else palette.textPrimary.copy(alpha = 0.86f)
                        )
                    }
                }
            }
        }

        // Sort Bar: "Recent ↓" .... "v"
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onCycleSort)
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$sortLabel ↓",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Sort",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        when (filter) {
            "downloaded" -> {
                if (sortedDownloads.isEmpty()) {
                    item {
                        Text(
                            text = "No downloaded tracks yet.",
                            fontSize = 13.sp,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                } else {
                    items(sortedDownloads, key = { "dl_${it.id}" }) { track ->
                        StudioTrackRow(
                            track = track,
                            theme = theme,
                            isCurrent = currentTrack?.id == track.id,
                            isPlaying = currentTrack?.id == track.id && isPlaying,
                            isFavorite = track.id in favoriteIds,
                            isDownloaded = true,
                            downloadProgress = null,
                            onClick = { onPlayTrack(track, sortedDownloads) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onToggleDownload = { onToggleDownload(track) }
                        )
                    }
                }
            }
            "artists" -> {
                items(groupedArtists, key = { "lib_art_${it.key}" }) { (artistName, artistTracks) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPlayTrack(artistTracks.first(), artistTracks) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        TrackArtwork(
                            artworkUrl = artistTracks.first().artworkUrl,
                            accent = accent,
                            elevated = palette.elevated,
                            modifier = Modifier.size(54.dp),
                            cornerRadius = 27,
                            iconSize = 22
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = artistName,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Artist • ${artistTracks.size} tracks",
                                fontSize = 12.5.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }
            "albums" -> {
                items(groupedAlbums, key = { "lib_alb_${it.key}" }) { (albumName, albumTracks) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPlayTrack(albumTracks.first(), albumTracks) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        TrackArtwork(
                            artworkUrl = albumTracks.first().artworkUrl,
                            accent = accent,
                            elevated = palette.elevated,
                            modifier = Modifier.size(54.dp),
                            cornerRadius = 10,
                            iconSize = 22
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = albumName,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Album • ${albumTracks.size} tracks",
                                fontSize = 12.5.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }
            else -> {
                // Pinned Liked Songs Row
                item(key = "pinned_liked") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenLikedSongs)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .themedSurface(theme, RoundedCornerShape(10.dp), elevated = true),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Liked Songs",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "${favorites.size} tracks",
                                fontSize = 12.5.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                }

                // Playlists List
                itemsIndexed(sortedPlaylists, key = { _, pl -> pl.id }) { idx, pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenPlaylist(pl) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        PlaylistThumbnail(
                            artworkUrl = pl.tracks.firstOrNull()?.artworkUrl,
                            paletteIndex = idx + 1,
                            modifier = Modifier.size(54.dp),
                            cornerRadius = 10
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = pl.name,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Playlist • ${pl.tracks.size} tracks",
                                fontSize = 12.5.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackCollectionDetailScreen(
    title: String,
    subtitle: String,
    tracks: List<Track>,
    theme: ResolvedTheme,
    currentTrack: Track?,
    isPlaying: Boolean,
    favoriteIds: Set<String>,
    downloads: Map<String, DownloadedTrackEntry>,
    downloadProgressMap: Map<String, Float>,
    onBack: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onToggleDownload: (Track) -> Unit
) {
    val palette = theme.palette
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = palette.textPrimary
                    )
                }
                Column {
                    Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    Text(subtitle, fontSize = 12.5.sp, color = palette.textSecondary)
                }
            }
        }
        if (tracks.isEmpty()) {
            item {
                Text(
                    text = "No tracks yet.",
                    fontSize = 13.sp,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(top = 16.dp, start = 8.dp)
                )
            }
        } else {
            items(tracks, key = { "col_${it.id}" }) { track ->
                StudioTrackRow(
                    track = track,
                    theme = theme,
                    isCurrent = currentTrack?.id == track.id,
                    isPlaying = currentTrack?.id == track.id && isPlaying,
                    isFavorite = track.id in favoriteIds,
                    isDownloaded = downloads.containsKey(track.id),
                    downloadProgress = downloadProgressMap[track.id],
                    onClick = { onPlayTrack(track) },
                    onToggleFavorite = { onToggleFavorite(track) },
                    onToggleDownload = { onToggleDownload(track) }
                )
            }
        }
    }
}

@Composable
private fun ArtistCollectionDetailScreen(
    title: String,
    artists: List<Track>,
    theme: ResolvedTheme,
    onBack: () -> Unit,
    onSelectArtist: (Track) -> Unit
) {
    val palette = theme.palette
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = palette.textPrimary
                    )
                }
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            }
        }
        items(artists, key = { "all_art_${it.id}" }) { track ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelectArtist(track) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                TrackArtwork(
                    artworkUrl = track.artworkUrl,
                    accent = theme.accent,
                    elevated = palette.elevated,
                    modifier = Modifier.size(52.dp),
                    cornerRadius = 26,
                    iconSize = 20
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.artist, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Text(track.title, fontSize = 12.5.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun MinimalMiniPlayer(
    track: Track,
    theme: ResolvedTheme,
    playbackStateFlow: StateFlow<PlaybackState>,
    isResolving: Boolean,
    isFavorite: Boolean,
    isRealLossless: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayPause: () -> Unit
) {
    val playbackState by playbackStateFlow.collectAsState()
    val palette = theme.palette
    val accent = theme.accent
    val durationMs = playbackState.durationMs.takeIf { it > 0L } ?: (track.durationSeconds * 1000L).coerceAtLeast(1000L)
    val progress = (playbackState.currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val isBusy = isResolving || playbackState.isLoading
    val miniShape = RoundedCornerShape(14.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .themedSurface(theme, miniShape, elevated = true)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackArtwork(
                artworkUrl = track.artworkUrl,
                accent = accent,
                elevated = palette.surface,
                modifier = Modifier.size(44.dp),
                cornerRadius = 8,
                iconSize = 18
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = track.title,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isRealLossless) {
                        LosslessBadge(theme = theme)
                    }
                }
                Text(
                    text = if (isBusy) "Loading..." else track.artist,
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Favorite",
                    tint = if (isFavorite) accent else palette.textSecondary,
                    modifier = Modifier.size(21.dp)
                )
            }
            if (isBusy) {
                Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = accent
                    )
                }
            } else {
                IconButton(onClick = onPlayPause, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play or Pause",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(palette.border.copy(alpha = 0.3f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(accent.copy(alpha = 0.85f))
            )
        }
    }
}

@Composable
private fun MinimalBottomNavigationBar(
    selectedTab: MainNavTab,
    theme: ResolvedTheme,
    onSelectTab: (MainNavTab) -> Unit
) {
    val palette = theme.palette
    val navBg = if (theme.isGlassy) {
        if (palette.isLight) Color(0xB8FFFFFF) else Color(0xB8080E1B)
    } else {
        palette.appBg
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(navBg)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.5f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MainNavTab.entries.forEach { tab ->
                val selected = selectedTab == tab
                val tint = if (selected) palette.textPrimary else palette.textSecondary.copy(alpha = 0.72f)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelectTab(tab) }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = tint,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = tab.label,
                        fontSize = 10.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = tint
                    )
                }
            }
        }
    }
}

@Composable
private fun MinimalDesktopSidebar(
    theme: ResolvedTheme,
    selectedTab: MainNavTab,
    playlists: List<AppPlaylist>,
    activeDetail: DetailOverlay?,
    onSelectTab: (MainNavTab) -> Unit,
    onOpenPlaylist: (AppPlaylist) -> Unit,
    onOpenCreatePlaylist: () -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val sidebarBg = if (theme.isGlassy) {
        if (palette.isLight) Color(0x99FFFFFF) else Color(0x990A1120)
    } else {
        palette.surface
    }

    Column(
        modifier = Modifier
            .width(224.dp)
            .fillMaxHeight()
            .background(sidebarBg)
            .border(0.5.dp, palette.border.copy(alpha = 0.6f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MainNavTab.entries.forEach { tab ->
                val selected = activeDetail == null && selectedTab == tab
                val shape = RoundedCornerShape(10.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(if (selected) palette.elevated else Color.Transparent)
                        .clickable { onSelectTab(tab) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) accent else palette.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = tab.label,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) palette.textPrimary else palette.textSecondary
                    )
                }
            }
        }

        HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PLAYLISTS",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textSecondary,
                letterSpacing = 0.9.sp
            )
            IconButton(onClick = onOpenCreatePlaylist, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Add, contentDescription = "New Playlist", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(playlists, key = { "side_${it.id}" }) { pl ->
                val active = (activeDetail as? DetailOverlay.Playlist)?.playlistId == pl.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) palette.elevated else Color.Transparent)
                        .clickable { onOpenPlaylist(pl) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = null,
                        tint = if (active) accent else palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = pl.name,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) palette.textPrimary else palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBannerBar(
    message: String,
    theme: ResolvedTheme,
    onDismiss: () -> Unit
) {
    val palette = theme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .themedSurface(theme, RoundedCornerShape(12.dp), elevated = true)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(message, fontSize = 12.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
        IconButton(onClick = onDismiss, modifier = Modifier.size(22.dp)) {
            Icon(Icons.Default.Close, null, tint = palette.textSecondary, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun NowPlayingScreen(
    track: Track,
    queue: List<Track>,
    theme: ResolvedTheme,
    playbackStateFlow: StateFlow<PlaybackState>,
    isResolving: Boolean,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    isRealLossless: Boolean,
    downloadProgress: Float?,
    isShuffle: Boolean,
    repeatMode: String,
    subView: String,
    lyricsLines: List<LyricLine>,
    isSyncedLyrics: Boolean,
    isLoadingLyrics: Boolean,
    targetLanguage: TranslationLanguage,
    onSelectLanguage: (TranslationLanguage) -> Unit,
    onSeekTo: (Long) -> Unit,
    onClose: () -> Unit,
    onOpenAddToPlaylist: () -> Unit,
    onSelectSubView: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleDownload: () -> Unit,
    onPlayPause: () -> Unit,
    onRetry: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onSelectQueueTrack: (Track) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit
) {
    val playbackState by playbackStateFlow.collectAsState()
    val palette = theme.palette
    val accent = theme.accent
    val radius = theme.cornerRadiusDp
    val durationMs = playbackState.durationMs.takeIf { it > 0L } ?: (track.durationSeconds * 1000L).coerceAtLeast(1000L)
    val liveProgress = (playbackState.currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val isBusy = isResolving || playbackState.isLoading

    var isSeeking by remember(track.id) { mutableStateOf(false) }
    var seekFraction by remember(track.id) { mutableStateOf(liveProgress) }
    val displayProgress = if (isSeeking) seekFraction else liveProgress

    val artworkScale by animateFloatAsState(
        targetValue = if (playbackState.isPlaying) 1f else 0.94f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ThemedAppBackdrop(theme = theme)
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmallIconBox(Icons.Default.KeyboardArrowDown, palette.textPrimary, palette, radius, onClose)
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = when {
                            isBusy -> "LOADING"
                            playbackState.isPlaying -> "NOW PLAYING"
                            playbackState.error != null -> "PLAYBACK ERROR"
                            else -> "PAUSED"
                        },
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = if (playbackState.error != null) Color(0xFFEF4444) else palette.textSecondary,
                        letterSpacing = 1.2.sp
                    )
                    // ONLY show LOSSLESS badge if the current track's actual stream is verified real lossless
                    if (isRealLossless) {
                        LosslessBadge(theme = theme, formatLabel = playbackState.audioFormatLabel)
                    }
                }
                SmallIconBox(Icons.AutoMirrored.Filled.PlaylistAdd, palette.textSecondary, palette, radius, onOpenAddToPlaylist)
            }

            playbackState.error?.let { err ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFEF4444).copy(alpha = 0.14f))
                        .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(err, fontSize = 11.5.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Retry",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.clickable(onClick = onRetry)
                    )
                }
            }

            // Center view: Artwork | Lyrics | Queue
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                when (subView) {
                    "lyrics" -> LyricsViewer(
                        lines = lyricsLines,
                        isSynced = isSyncedLyrics,
                        isLoading = isLoadingLyrics,
                        currentPositionMs = playbackState.currentPositionMs,
                        targetLanguage = targetLanguage,
                        onSelectLanguage = onSelectLanguage,
                        onSeekToLine = onSeekTo,
                        theme = theme
                    )
                    "queue" -> LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .themedSurface(theme, RoundedCornerShape(14.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        item {
                            Text(
                                "Up Next (${queue.size})",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = palette.textPrimary,
                                modifier = Modifier.padding(4.dp)
                            )
                        }
                        itemsIndexed(queue) { idx, qTrack ->
                            val isCurrent = qTrack.id == track.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isCurrent) palette.elevated else Color.Transparent)
                                    .clickable { onSelectQueueTrack(qTrack) }
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        qTrack.title,
                                        fontSize = 13.sp,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isCurrent) accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        qTrack.artist,
                                        fontSize = 11.sp,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onMoveQueueItem(idx, -1) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.KeyboardArrowUp, null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onMoveQueueItem(idx, 1) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.KeyboardArrowDown, null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    else -> Box(
                        modifier = Modifier
                            .size(284.dp)
                            .scale(artworkScale)
                            .clip(RoundedCornerShape(18.dp))
                            .border(1.dp, palette.border.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                    ) {
                        TrackArtwork(
                            artworkUrl = track.artworkUrl,
                            accent = accent,
                            elevated = palette.elevated,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 18,
                            iconSize = 68
                        )
                    }
                }
            }

            // Track Info & Transport Controls
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            track.title,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            track.artist,
                            fontSize = 14.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (downloadProgress != null) {
                            Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    progress = { downloadProgress },
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = accent
                                )
                            }
                        } else {
                            SmallIconBox(
                                if (isDownloaded) Icons.Default.CheckCircle else Icons.Default.Download,
                                if (isDownloaded) accent else palette.textSecondary,
                                palette,
                                radius,
                                onToggleDownload
                            )
                        }
                        SmallIconBox(
                            if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            if (isFavorite) accent else palette.textSecondary,
                            palette,
                            radius,
                            onToggleFavorite
                        )
                    }
                }

                // Seek bar
                Column {
                    Slider(
                        value = displayProgress,
                        onValueChange = { frac ->
                            isSeeking = true
                            seekFraction = frac
                        },
                        onValueChangeFinished = {
                            isSeeking = false
                            onSeekTo((seekFraction * durationMs).toLong())
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = accent,
                            activeTrackColor = accent,
                            inactiveTrackColor = palette.border
                        )
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            formatDurationSeconds(((displayProgress * durationMs) / 1000f).toInt()),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary
                        )
                        Text(
                            formatDurationSeconds((durationMs / 1000L).toInt()),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary
                        )
                    }
                }

                // Play/Pause/Skip/Shuffle/Repeat
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onToggleShuffle) {
                        Icon(Icons.Default.Shuffle, null, tint = if (isShuffle) accent else palette.textSecondary)
                    }
                    IconButton(onClick = onPrev) {
                        Icon(Icons.Default.SkipPrevious, null, tint = palette.textPrimary, modifier = Modifier.size(34.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(accent)
                            .clickable(onClick = onPlayPause),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(color = theme.accentContrast, modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                        } else {
                            Icon(
                                if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                null,
                                tint = theme.accentContrast,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    IconButton(onClick = onNext) {
                        Icon(Icons.Default.SkipNext, null, tint = palette.textPrimary, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = onToggleRepeat) {
                        Icon(
                            if (repeatMode == "one") Icons.Default.RepeatOne else Icons.Default.Repeat,
                            null,
                            tint = if (repeatMode != "off") accent else palette.textSecondary
                        )
                    }
                }

                // Volume Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        if (playbackState.volume <= 0.01f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Volume",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Slider(
                        value = playbackState.volume,
                        onValueChange = onVolumeChange,
                        colors = SliderDefaults.colors(
                            thumbColor = accent,
                            activeTrackColor = accent,
                            inactiveTrackColor = palette.border
                        ),
                        modifier = Modifier.weight(1f).height(24.dp)
                    )
                }

                // Segmented switcher: Artwork | Lyrics | Queue
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .themedSurface(theme, RoundedCornerShape(50))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("artwork" to "Artwork", "lyrics" to "Lyrics", "queue" to "Queue (${queue.size})").forEach { (id, label) ->
                        val active = subView == id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(if (active) accent else Color.Transparent)
                                .clickable { onSelectSubView(id) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) theme.accentContrast else palette.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}
