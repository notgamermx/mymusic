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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mymusic.shared.data.*
import com.mymusic.shared.platform.PlatformServices
import com.mymusic.shared.player.AudioPlayer
import com.mymusic.shared.player.PlaybackMetadata
import com.mymusic.shared.player.PlaybackState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import io.ktor.http.encodeURLPathPart

private data class SessionLogEntry(val track: Track, val actor: String)

private enum class MainNavTab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Default.Home),
    Search("Search", Icons.Default.Search),
    Library("Library", Icons.Default.LibraryMusic),
    Settings("Settings", Icons.Default.Settings)
}

@Composable
fun MyMusicApp() {
    val api = remember { AudiusApi() }
    val youtubeApi = remember { PipedApi() }
    val catalog = remember { MusicCatalog(api, youtubeApi) }
    val repository = remember { AppRepository() }
    val lyricsService = remember { LyricsService() }
    val importer = remember { LikedSongsImporter(api, primaryBackend = catalog.youtubeBackend) }
    val updater = remember { AppUpdater() }
    val player = remember { AudioPlayer() }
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
            updater.close()
        }
    }

    // Persisted State (loaded asynchronously off the main thread for fast startup)
    var prefs by remember { mutableStateOf(AppPreferences()) }
    var favorites by remember { mutableStateOf<List<Track>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<AppPlaylist>>(emptyList()) }
    var listeningHistory by remember { mutableStateOf<List<Track>>(emptyList()) }
    var recentSearches by remember { mutableStateOf<List<String>>(emptyList()) }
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
        recentSearches = loaded[4] as List<String>
        @Suppress("UNCHECKED_CAST")
        downloads = loaded[5] as Map<String, DownloadedTrackEntry>
    }

    fun updatePrefs(transform: (AppPreferences) -> AppPreferences) {
        val updated = transform(prefs)
        prefs = updated
        persistAsync { repository.savePreferences(updated) }
    }

    val favoriteIds = remember(favorites) { favorites.mapTo(HashSet(favorites.size)) { it.id } }
    val effectiveQuality = remember(prefs.audioQuality, prefs.dataSaver) {
        AudioQualityTier.fromPreferences(prefs.audioQuality, prefs.dataSaver)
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
    val radius = theme.cornerRadiusDp

    // Navigation & Catalog State
    var selectedTab by remember { mutableStateOf(MainNavTab.Home) }
    var trendingTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<SearchResultsGroup?>(null) }
    var selectedMood by remember { mutableStateOf("All") }
    var libraryFilter by remember { mutableStateOf("all") }
    var librarySort by remember { mutableStateOf("recent") }

    // Player & Queue State
    var currentTrack by remember { mutableStateOf<Track?>(null) }
    var playbackRequestId by remember { mutableStateOf(0) }
    var autoRefreshedTrackId by remember { mutableStateOf<String?>(null) }
    var queue by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isShuffle by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableStateOf("all") }
    var showNowPlaying by remember { mutableStateOf(false) }
    var playerSubView by remember { mutableStateOf("artwork") } // artwork | lyrics | queue

    // Lyrics State
    var lyricsResult by remember { mutableStateOf<LyricsResult?>(null) }
    var translatedLines by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    var isLoadingLyrics by remember { mutableStateOf(false) }
    var targetLanguage by remember {
        mutableStateOf(
            TranslationLanguage.entries.firstOrNull { it.code == prefs.lyricsTargetLangCode }
                ?: TranslationLanguage.NONE
        )
    }

    // Download Progress & Feedback
    var downloadProgressMap by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Modals & Sheets
    var showThemeSheet by remember { mutableStateOf(false) }
    var showSessionSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showCreatePlaylistModal by remember { mutableStateOf(false) }
    var showImporterModal by remember { mutableStateOf(false) }
    var addToPlaylistTrack by remember { mutableStateOf<Track?>(null) }
    var activePlaylistId by remember { mutableStateOf<String?>(null) }
    val activePlaylistDetail = playlists.firstOrNull { it.id == activePlaylistId }

    // Session & Sleep Timer (isolated in StateFlow so 1s ticks never recompose the whole app)
    val sessionSecondsFlow = remember { MutableStateFlow(0) }
    var collaborativeSession by remember { mutableStateOf(false) }
    var sessionHistory by remember { mutableStateOf<List<SessionLogEntry>>(emptyList()) }
    var sleepTimerMinutes by remember { mutableStateOf(0) }
    val sleepRemainingSecFlow = remember { MutableStateFlow(0) }
    val sleepTimerActive by remember(sleepRemainingSecFlow) {
        sleepRemainingSecFlow.map { it > 0 }.distinctUntilChanged()
    }.collectAsState(initial = false)

    // App Update State
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateDownloadProgress by remember { mutableStateOf<Float?>(null) }
    var downloadedUpdatePath by remember { mutableStateOf<String?>(null) }
    var updateStatusMessage by remember { mutableStateOf<String?>(null) }

    var isLoadingTrending by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(playbackError, currentTrack?.id) {
        val failedTrack = currentTrack
        if (playbackError != null &&
            failedTrack != null &&
            (failedTrack.provider == "youtube" || failedTrack.provider == "spotify") &&
            autoRefreshedTrackId != failedTrack.id
        ) {
            autoRefreshedTrackId = failedTrack.id
            val requestId = playbackRequestId
            catalog.invalidateStreamUrl(failedTrack)
            runCatching { catalog.resolveStreamUrl(failedTrack, forceRefresh = true, quality = effectiveQuality) }
                .onSuccess { freshUrl ->
                    if (requestId == playbackRequestId) {
                        player.play(
                            freshUrl,
                            PlaybackMetadata(
                                trackId = failedTrack.id,
                                title = failedTrack.title,
                                artist = failedTrack.artist,
                                artworkUrl = failedTrack.artworkUrl
                            )
                        )
                    }
                }
                .onFailure { refreshError ->
                    if (requestId == playbackRequestId) {
                        errorMessage = "Playback failed after refreshing the stream: ${refreshError.message}"
                        statusBanner = errorMessage
                    }
                }
        } else if (playbackError != null) {
            statusBanner = "Playback error: $playbackError"
        }
    }

    // Session & sleep timer ticker (updates StateFlows without triggering root recomposition)
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            sessionSecondsFlow.value += 1
            val remaining = sleepRemainingSecFlow.value
            if (remaining > 0) {
                val next = remaining - 1
                sleepRemainingSecFlow.value = next
                if (next == 0) {
                    sleepTimerMinutes = 0
                    if (player.state.value.isPlaying) player.pause()
                }
            }
        }
    }

    // Initial catalog load + automatic update check
    LaunchedEffect(Unit) {
        isLoadingTrending = true
        errorMessage = null
        try {
            trendingTracks = api.getTrendingTracks(30)
            queue = trendingTracks
        } catch (e: Exception) {
            errorMessage = "Could not load tracks: ${e.message}"
        } finally {
            isLoadingTrending = false
        }

        if (prefs.autoUpdatesEnabled) {
            updater.checkForUpdates().onSuccess { info ->
                updateInfo = info
                if (info.isUpdateAvailable) {
                    statusBanner = "Update v${info.latestVersion} is available in Settings"
                }
            }
        }
    }

    // Fetch & translate lyrics lazily only when the Lyrics view is actually open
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

    suspend fun resolveTrackStreamUrl(track: Track, forceRefresh: Boolean = false): String =
        catalog.resolveStreamUrl(track, forceRefresh, effectiveQuality)

    fun playTrack(track: Track, sourceQueue: List<Track> = trendingTracks, actor: String = "You") {
        errorMessage = null
        currentTrack = track
        playbackRequestId += 1
        val requestId = playbackRequestId
        autoRefreshedTrackId = null
        if (sourceQueue.isNotEmpty()) queue = sourceQueue
        sessionHistory = (listOf(SessionLogEntry(track, actor)) + sessionHistory).take(25)

        val updatedHistory = (listOf(track) + listeningHistory.filterNot { it.id == track.id }).take(50)
        listeningHistory = updatedHistory
        persistAsync { repository.saveListeningHistory(updatedHistory) }

        val localEntry = downloads[track.id]
        val metadata = PlaybackMetadata(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            artworkUrl = track.artworkUrl
        )
        player.stop()
        scope.launch {
            try {
                val playableSource = if (localEntry != null && PlatformServices.localFileExists(localEntry.localPath)) {
                    localEntry.localPath
                } else {
                    resolveTrackStreamUrl(track)
                }
                if (requestId == playbackRequestId) {
                    player.play(playableSource, metadata)
                    // Prefetch the next queue track's stream URL in the background for instant skipping
                    val activeQueue = if (sourceQueue.isNotEmpty()) sourceQueue else queue
                    val nextIdx = activeQueue.indexOfFirst { it.id == track.id } + 1
                    val nextTrack = activeQueue.getOrNull(nextIdx)
                    if (nextTrack != null && nextTrack.provider == "youtube" && downloads[nextTrack.id] == null) {
                        launch(Dispatchers.IO) {
                            runCatching { catalog.resolveStreamUrl(nextTrack, quality = effectiveQuality) }
                        }
                    }
                }
            } catch (e: Exception) {
                if (requestId == playbackRequestId) {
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

    // Auto-advance or repeat when a track finishes naturally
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
            val updated = (listOf(clean) + recentSearches.filterNot { it.equals(clean, ignoreCase = true) }).take(8)
            recentSearches = updated
            persistAsync { repository.saveSearchHistory(updated) }
        }
        val job = scope.launch {
            isSearching = true
            errorMessage = null
            try {
                searchResults = catalog.searchTracks(clean, 35)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                errorMessage = "Search failed: ${e.message ?: "Unable to reach music provider"}"
                statusBanner = errorMessage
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
            statusBanner = "Removed offline copy of \"${track.title}\""
            return
        }

        scope.launch {
            downloadProgressMap = downloadProgressMap + (track.id to 0.05f)
            val result: Result<String> = try {
                val videoId = track.id.removePrefix("yt_")
                val fileExt = if (track.provider == "youtube") "m4a" else "mp3"
                var downloadUrl = resolveTrackStreamUrl(track, forceRefresh = true)
                require(downloadUrl.isNotBlank()) { "No download URL is available" }
                var attempt = PlatformServices.downloadFile(
                    url = downloadUrl,
                    fileName = "${track.id}.$fileExt"
                ) { progress ->
                    downloadProgressMap = downloadProgressMap + (track.id to progress)
                }
                if (attempt.isFailure && (track.provider == "youtube" || track.provider == "spotify")) {
                    catalog.invalidateStreamUrl(track)
                    downloadUrl = catalog.resolveStreamUrl(track, forceRefresh = true, quality = effectiveQuality)
                    attempt = PlatformServices.downloadFile(
                        url = downloadUrl,
                        fileName = "${track.id}.$fileExt"
                    ) { progress ->
                        downloadProgressMap = downloadProgressMap + (track.id to progress)
                    }
                }
                attempt
            } catch (error: Exception) {
                Result.failure(error)
            }
            downloadProgressMap = downloadProgressMap - track.id
            result.onSuccess { path ->
                val updated = downloads + (track.id to DownloadedTrackEntry(track, path))
                downloads = updated
                persistAsync { repository.saveDownloads(updated) }
                statusBanner = "Downloaded \"${track.title}\" for offline playback"
            }.onFailure { err ->
                statusBanner = "Download failed for \"${track.title}\": ${err.message}"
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
        BoxWithConstraints(modifier = Modifier.fillMaxSize().background(palette.appBg)) {
            val isWideScreen = maxWidth >= 760.dp

            @Composable
            fun MainTabContent(modifier: Modifier = Modifier) {
                Box(
                    modifier = modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    accent.copy(alpha = if (palette.isLight) 0.08f else 0.11f),
                                    palette.appBg,
                                    palette.appBg
                                )
                            )
                        )
                ) {
                    if (activePlaylistDetail != null) {
                        val pl = activePlaylistDetail!!
                        PlaylistDetailScreen(
                            playlist = pl,
                            theme = theme,
                            currentTrack = currentTrack,
                            isPlaying = isPlaying,
                            favoriteIds = favoriteIds,
                            downloads = downloads,
                            downloadProgressMap = downloadProgressMap,
                            onBack = { activePlaylistId = null },
                            onPlayAll = { shuffle ->
                                if (pl.tracks.isNotEmpty()) {
                                    isShuffle = shuffle
                                    val first = if (shuffle) pl.tracks.random() else pl.tracks.first()
                                    playTrack(first, pl.tracks)
                                }
                            },
                            onSaveAll = { pl.tracks.forEach { if (!downloads.containsKey(it.id)) toggleDownload(it) } },
                            onPlayTrack = { t -> playTrack(t, pl.tracks) },
                            onToggleFavorite = ::toggleFavorite,
                            onToggleDownload = ::toggleDownload
                        )
                    } else {
                        when (selectedTab) {
                            MainNavTab.Home -> PersonalizedHomeScreen(
                                trendingTracks = trendingTracks,
                                listeningHistory = listeningHistory,
                                playlists = playlists,
                                favorites = favorites,
                                favoriteIds = favoriteIds,
                                downloads = downloads,
                                downloadProgressMap = downloadProgressMap,
                                selectedMood = selectedMood,
                                onSelectMood = { selectedMood = it },
                                sessionSecondsFlow = sessionSecondsFlow,
                                collaborativeSession = collaborativeSession,
                                sleepTimerActive = sleepTimerActive,
                                theme = theme,
                                currentTrack = currentTrack,
                                isPlaying = isPlaying,
                                isLoading = isLoadingTrending,
                                errorMessage = errorMessage,
                                showTopBarBrand = !isWideScreen,
                                onOpenSession = { showSessionSheet = true },
                                onOpenTheme = { showThemeSheet = true },
                                onOpenSleepTimer = { showSleepTimerSheet = true },
                                onOpenPlaylist = { activePlaylistId = it.id },
                                onPlayTrack = { t, list -> playTrack(t, list) },
                                onToggleFavorite = ::toggleFavorite,
                                onToggleDownload = ::toggleDownload
                            )
                            MainNavTab.Search -> ImprovedSearchScreen(
                                query = searchQuery,
                                recentSearches = recentSearches,
                                onClearRecent = {
                                    recentSearches = emptyList()
                                    persistAsync { repository.saveSearchHistory(emptyList()) }
                                },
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
                                onPlayTrack = { t, list -> playTrack(t, list) },
                                onToggleFavorite = ::toggleFavorite,
                                onToggleDownload = ::toggleDownload
                            )
                            MainNavTab.Library -> CentralLibraryScreen(
                                trendingTracks = trendingTracks,
                                playlists = playlists,
                                favorites = favorites,
                                favoriteIds = favoriteIds,
                                downloads = downloads,
                                downloadProgressMap = downloadProgressMap,
                                filter = libraryFilter,
                                sortBy = librarySort,
                                onSelectFilter = { libraryFilter = it },
                                onSelectSort = { librarySort = it },
                                theme = theme,
                                currentTrack = currentTrack,
                                isPlaying = isPlaying,
                                onOpenCreatePlaylist = { showCreatePlaylistModal = true },
                                onOpenPlaylist = { activePlaylistId = it.id },
                                onPlayAllLiked = { shuffle ->
                                    if (favorites.isNotEmpty()) {
                                        isShuffle = shuffle
                                        val first = if (shuffle) favorites.random() else favorites.first()
                                        playTrack(first, favorites)
                                    }
                                },
                                onSaveAllLiked = { favorites.forEach { if (!downloads.containsKey(it.id)) toggleDownload(it) } },
                                onPlayTrack = { t, list -> playTrack(t, list) },
                                onToggleFavorite = ::toggleFavorite,
                                onToggleDownload = ::toggleDownload
                            )
                            MainNavTab.Settings -> SettingsScreen(
                                theme = theme,
                                prefs = prefs,
                                downloadedCount = downloads.size,
                                updateInfo = updateInfo,
                                isCheckingUpdate = isCheckingUpdate,
                                updateDownloadProgress = updateDownloadProgress,
                                downloadedUpdatePath = downloadedUpdatePath,
                                updateStatusMessage = updateStatusMessage,
                                onSelectThemeStyle = { style -> updatePrefs { it.copy(themeStyleId = style.id) } },
                                onSelectSurface = { sid -> updatePrefs { it.copy(surfaceId = sid) } },
                                onSelectAccent = { aid -> updatePrefs { it.copy(accentId = aid) } },
                                onSelectRadius = { r -> updatePrefs { it.copy(cornerRadiusDp = r) } },
                                onToggleCompact = { updatePrefs { it.copy(compactRows = !it.compactRows) } },
                                onOpenImporter = { showImporterModal = true },
                                onToggleAutoUpdates = { updatePrefs { it.copy(autoUpdatesEnabled = !it.autoUpdatesEnabled) } },
                                onCheckForUpdates = {
                                    scope.launch {
                                        isCheckingUpdate = true
                                        updateStatusMessage = null
                                        updater.checkForUpdates().onSuccess { info ->
                                            updateInfo = info
                                            updateStatusMessage = if (info.isUpdateAvailable) {
                                                "New version v${info.latestVersion} available!"
                                            } else {
                                                "You're up to date (v${info.currentVersion})."
                                            }
                                        }.onFailure { err ->
                                            updateStatusMessage = "Update check failed: ${err.message}"
                                        }
                                        isCheckingUpdate = false
                                    }
                                },
                                onDownloadUpdate = {
                                    val info = updateInfo ?: return@SettingsScreen
                                    scope.launch {
                                        updateDownloadProgress = 0.05f
                                        updater.downloadAndVerifyUpdate(info) { p ->
                                            updateDownloadProgress = p
                                        }.onSuccess { path ->
                                            downloadedUpdatePath = path
                                            updateStatusMessage = "Update verified and ready to install."
                                        }.onFailure { err ->
                                            updateStatusMessage = "Update download failed: ${err.message}"
                                        }
                                        updateDownloadProgress = null
                                    }
                                },
                                onInstallUpdate = {
                                    val path = downloadedUpdatePath ?: return@SettingsScreen
                                    val launched = updater.installUpdate(path)
                                    if (!launched) {
                                        updateStatusMessage = "Package installer not available on this platform."
                                    }
                                },
                                onClearDownloads = {
                                    downloads.values.forEach { PlatformServices.deleteLocalFile(it.localPath) }
                                    downloads = emptyMap()
                                    persistAsync { repository.saveDownloads(emptyMap()) }
                                    statusBanner = "Cleared all offline downloads"
                                },
                                onSelectQuality = { q -> updatePrefs { it.copy(audioQuality = q) } },
                                onCrossfadeChange = { c -> updatePrefs { it.copy(crossfadeSec = c) } },
                                onToggleGapless = { updatePrefs { it.copy(gapless = !it.gapless) } },
                                onToggleNormalize = { updatePrefs { it.copy(normalizeVolume = !it.normalizeVolume) } },
                                onToggleDataSaver = { updatePrefs { it.copy(dataSaver = !it.dataSaver) } },
                                onToggleExplicit = { updatePrefs { it.copy(allowExplicit = !it.allowExplicit) } },
                                onOpenSession = { showSessionSheet = true }
                            )
                        }
                    }
                }
            }

            if (isWideScreen) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        DesktopSidebar(
                            theme = theme,
                            selectedTab = selectedTab,
                            playlists = playlists,
                            activePlaylistId = activePlaylistDetail?.id,
                            favoritesCount = favorites.size,
                            downloadsCount = downloads.size,
                            sessionSecondsFlow = sessionSecondsFlow,
                            collaborativeSession = collaborativeSession,
                            sleepTimerActive = sleepTimerActive,
                            onSelectTab = { tab ->
                                selectedTab = tab
                                activePlaylistId = null
                            },
                            onOpenPlaylist = { pl -> activePlaylistId = pl.id },
                            onOpenCreatePlaylist = { showCreatePlaylistModal = true },
                            onOpenSession = { showSessionSheet = true },
                            onOpenTheme = { showThemeSheet = true },
                            onOpenSleepTimer = { showSleepTimerSheet = true }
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
                        DesktopPlayerBar(
                            track = track,
                            theme = theme,
                            playbackStateFlow = player.state,
                            isFavorite = track.id in favoriteIds,
                            isDownloaded = downloads.containsKey(track.id),
                            downloadProgress = downloadProgressMap[track.id],
                            isShuffle = isShuffle,
                            repeatMode = repeatMode,
                            onOpenNowPlaying = { showNowPlaying = true },
                            onOpenLyrics = {
                                playerSubView = "lyrics"
                                showNowPlaying = true
                            },
                            onOpenQueue = {
                                playerSubView = "queue"
                                showNowPlaying = true
                            },
                            onPlayPause = { togglePlayPauseFor(track) },
                            onNext = ::playNext,
                            onPrev = ::playPrev,
                            onSeekTo = { ms -> player.seekTo(ms) },
                            onVolumeChange = { vol -> player.setVolume(vol) },
                            onToggleShuffle = { isShuffle = !isShuffle },
                            onToggleRepeat = {
                                repeatMode = when (repeatMode) {
                                    "off" -> "all"
                                    "all" -> "one"
                                    else -> "off"
                                }
                            },
                            onToggleFavorite = { toggleFavorite(track) },
                            onToggleDownload = { toggleDownload(track) }
                        )
                    }
                }
            } else {
                Scaffold(
                    containerColor = palette.appBg,
                    bottomBar = {
                        Column {
                            statusBanner?.let { msg ->
                                StatusBannerBar(
                                    message = msg,
                                    theme = theme,
                                    onDismiss = { statusBanner = null }
                                )
                            }

                            currentTrack?.let { track ->
                                StudioMiniPlayer(
                                    track = track,
                                    theme = theme,
                                    playbackStateFlow = player.state,
                                    isFavorite = track.id in favoriteIds,
                                    isDownloaded = downloads.containsKey(track.id),
                                    downloadProgress = downloadProgressMap[track.id],
                                    onClick = { showNowPlaying = true },
                                    onToggleDownload = { toggleDownload(track) },
                                    onToggleFavorite = { toggleFavorite(track) },
                                    onPlayPause = { togglePlayPauseFor(track) },
                                    onNext = ::playNext
                                )
                            }

                            NavigationBar(
                                containerColor = palette.surface,
                                tonalElevation = 0.dp
                            ) {
                                MainNavTab.entries.forEach { tab ->
                                    val selected = selectedTab == tab
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            selectedTab = tab
                                            activePlaylistId = null
                                        },
                                        icon = {
                                            Icon(
                                                tab.icon,
                                                contentDescription = tab.label,
                                                tint = if (selected) accent else palette.textSecondary
                                            )
                                        },
                                        label = {
                                            Text(
                                                tab.label,
                                                fontSize = 10.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) accent else palette.textSecondary
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            indicatorColor = accent.copy(alpha = 0.14f)
                                        )
                                    )
                                }
                            }
                        }
                    }
                ) { padding ->
                    MainTabContent(modifier = Modifier.padding(padding))
                }
            }

            // Full-Screen Now Playing Sheet (with Artwork, Lyrics Viewer & Queue)
            AnimatedVisibility(
                visible = showNowPlaying && currentTrack != null,
                enter = slideInVertically(initialOffsetY = { it / 2 }, animationSpec = tween(260, easing = FastOutSlowInEasing)) + fadeIn(tween(220)),
                exit = slideOutVertically(targetOffsetY = { it / 2 }, animationSpec = tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(180))
            ) {
                currentTrack?.let { track ->
                    NowPlayingScreen(
                        track = track,
                        queue = queue,
                        theme = theme,
                        playbackStateFlow = player.state,
                        isFavorite = track.id in favoriteIds,
                        isDownloaded = downloads.containsKey(track.id),
                        audioQualityLabel = effectiveQuality.label,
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
                        onOpenSession = { showSessionSheet = true },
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

            if (showThemeSheet) {
                ModalBottomOverlay(palette = palette, radius = radius, title = "Theme Changer", onDismiss = { showThemeSheet = false }) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppThemeStyle.entries.forEach { style ->
                            val selected = prefs.themeStyleId == style.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(radius.dp))
                                    .background(if (selected) accent.copy(alpha = 0.14f) else palette.appBg)
                                    .border(1.dp, if (selected) accent else palette.border, RoundedCornerShape(radius.dp))
                                    .clickable { updatePrefs { it.copy(themeStyleId = style.id) } }
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(style.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                    Text(style.description, fontSize = 11.sp, color = palette.textSecondary)
                                }
                                if (selected) Icon(Icons.Default.CheckCircle, null, tint = accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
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

            if (showSessionSheet) {
                val sheetSessionSeconds by sessionSecondsFlow.collectAsState()
                ModalBottomOverlay(palette = palette, radius = radius, title = "Listening Session", onDismiss = { showSessionSheet = false }) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            StatBox("DURATION", formatClock(sheetSessionSeconds), palette, accent, radius, Modifier.weight(1f))
                            StatBox("PLAYED", "${sessionHistory.size}", palette, accent, radius, Modifier.weight(1f))
                            StatBox("STREAM", "48kHz/24b", palette, accent, radius, Modifier.weight(1f))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(radius.dp))
                                .background(palette.appBg)
                                .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Live Collaborative Mode", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                Text(if (collaborativeSession) "Invite Code: AUR-7294" else "Sync queue with guests", fontSize = 11.sp, color = palette.textSecondary)
                            }
                            Switch(checked = collaborativeSession, onCheckedChange = { collaborativeSession = it })
                        }
                        Text("SESSION ACTIVITY LOG", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                        sessionHistory.take(5).forEach { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(radius.dp))
                                    .background(palette.appBg)
                                    .clickable {
                                        playTrack(entry.track, queue)
                                        showSessionSheet = false
                                    }
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.track.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${entry.track.artist} • Queued by ${entry.actor}", fontSize = 10.sp, color = palette.textSecondary)
                                }
                                Icon(Icons.Default.PlayArrow, null, tint = accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            if (showSleepTimerSheet) {
                ModalBottomOverlay(palette = palette, radius = radius, title = "Sleep Timer", onDismiss = { showSleepTimerSheet = false }) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "Off", 15 to "15 mins", 30 to "30 mins", 45 to "45 mins", 60 to "60 mins").forEach { (mins, label) ->
                            val active = sleepTimerMinutes == mins
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(radius.dp))
                                    .background(if (active) accent.copy(alpha = 0.15f) else palette.elevated)
                                    .border(1.dp, if (active) accent else palette.border, RoundedCornerShape(radius.dp))
                                    .clickable {
                                        sleepTimerMinutes = mins
                                        sleepRemainingSecFlow.value = mins * 60
                                        showSleepTimerSheet = false
                                    }
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(label, fontSize = 13.sp, fontFamily = FontFamily.Monospace, color = palette.textPrimary)
                                if (active) Text("✓", color = accent, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (showCreatePlaylistModal) {
                var newName by remember { mutableStateOf("") }
                var newDesc by remember { mutableStateOf("") }
                ModalBottomOverlay(palette = palette, radius = radius, title = "New Playlist", onDismiss = { showCreatePlaylistModal = false }) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Playlist Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = newDesc, onValueChange = { newDesc = it }, label = { Text("Description") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(
                            onClick = {
                                val title = newName.trim().ifBlank { "Playlist #${playlists.size + 1}" }
                                val nextId = (playlists.mapNotNull { it.id.removePrefix("p").toIntOrNull() }.maxOrNull() ?: 0) + 1
                                val created = AppPlaylist("p$nextId", title, newDesc.trim().ifBlank { "Custom playlist" }, trendingTracks.take(4))
                                val updatedPlaylists = listOf(created) + playlists
                                playlists = updatedPlaylists
                                persistAsync { repository.savePlaylists(updatedPlaylists) }
                                showCreatePlaylistModal = false
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            shape = RoundedCornerShape(radius.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Create Playlist", color = accentContrast, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            addToPlaylistTrack?.let { targetTrack ->
                ModalBottomOverlay(palette = palette, radius = radius, title = "Add to Playlist", onDismiss = { addToPlaylistTrack = null }) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        playlists.forEach { pl ->
                            val alreadyIn = pl.tracks.any { it.id == targetTrack.id }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(radius.dp))
                                    .background(palette.appBg)
                                    .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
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
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(pl.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                                Text(if (alreadyIn) "ADDED" else "+ ADD", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = accent)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionClockText(
    sessionSecondsFlow: StateFlow<Int>,
    collaborativeSession: Boolean,
    textColor: Color
) {
    val sessionSeconds by sessionSecondsFlow.collectAsState()
    Text(
        if (collaborativeSession) "Live · 3" else formatClock(sessionSeconds),
        fontSize = 11.sp,
        fontFamily = FontFamily.Monospace,
        color = textColor
    )
}

@Composable
private fun PersonalizedHomeScreen(
    trendingTracks: List<Track>,
    listeningHistory: List<Track>,
    playlists: List<AppPlaylist>,
    favorites: List<Track>,
    favoriteIds: Set<String>,
    downloads: Map<String, DownloadedTrackEntry>,
    downloadProgressMap: Map<String, Float>,
    selectedMood: String,
    onSelectMood: (String) -> Unit,
    sessionSecondsFlow: StateFlow<Int>,
    collaborativeSession: Boolean,
    sleepTimerActive: Boolean,
    theme: ResolvedTheme,
    currentTrack: Track?,
    isPlaying: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    showTopBarBrand: Boolean,
    onOpenSession: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenPlaylist: (AppPlaylist) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onToggleDownload: (Track) -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val accentContrast = theme.accentContrast
    val radius = theme.cornerRadiusDp
    val moods = remember { listOf("All", "Electronic", "Hip-Hop", "Pop", "Lo-Fi", "Rock", "Ambient") }

    val filtered = remember(trendingTracks, selectedMood) {
        if (selectedMood == "All") trendingTracks
        else trendingTracks.filter { it.genre.contains(selectedMood, ignoreCase = true) || it.title.contains(selectedMood, ignoreCase = true) }
    }

    // Dynamic Personalized Sections derived from listeningHistory (without duplicating tracks)
    val recentlyPlayed = remember(listeningHistory, trendingTracks) {
        listeningHistory.take(8)
    }
    val topGenres = remember(listeningHistory, favorites) {
        (listeningHistory + favorites)
            .mapNotNull { it.genre.takeIf { g -> g.isNotBlank() } }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
    }
    val basedOnHistory = remember(trendingTracks, listeningHistory, topGenres) {
        val playedIds = listeningHistory.map { it.id }.toSet()
        val matched = if (topGenres.isNotEmpty()) {
            trendingTracks.filter { t -> !playedIds.contains(t.id) && topGenres.any { g -> t.genre.equals(g, ignoreCase = true) } }
        } else emptyList()
        matched.ifEmpty { trendingTracks.filterNot { playedIds.contains(it.id) } }.take(8)
    }
    val madeForYou = remember(trendingTracks, favorites, basedOnHistory) {
        val usedIds = (recentlyPlayed.map { it.id } + basedOnHistory.map { it.id }).toSet()
        (favorites + trendingTracks.filterNot { usedIds.contains(it.id) }).distinctBy { it.id }.take(8)
    }
    val recommendedArtists = remember(listeningHistory, trendingTracks) {
        (listeningHistory + trendingTracks).distinctBy { it.artist }.take(8)
    }
    val similarMusic = remember(trendingTracks, recentlyPlayed, basedOnHistory, madeForYou) {
        val usedIds = (recentlyPlayed + basedOnHistory + madeForYou).map { it.id }.toSet()
        trendingTracks.filterNot { usedIds.contains(it.id) }.take(8)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (showTopBarBrand) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(if (theme.pillButtons) 14.dp else 8.dp))
                                    .background(accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.GraphicEq, null, tint = accentContrast, modifier = Modifier.size(18.dp))
                            }
                            Text("MyMusic", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                        }
                        Text(theme.brandTag, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = accent, letterSpacing = 1.2.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(if (theme.pillButtons) 20.dp else radius.dp))
                                .background(palette.surface)
                                .border(1.dp, palette.border, RoundedCornerShape(if (theme.pillButtons) 20.dp else radius.dp))
                                .clickable(onClick = onOpenSession)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF10B981)))
                            SessionClockText(
                                sessionSecondsFlow = sessionSecondsFlow,
                                collaborativeSession = collaborativeSession,
                                textColor = palette.textPrimary
                            )
                        }
                        SmallIconBox(Icons.Default.Palette, accent, palette, radius, onOpenTheme)
                        SmallIconBox(Icons.Default.AccessTime, if (sleepTimerActive) accent else palette.textSecondary, palette, radius, onOpenSleepTimer)
                    }
                }
            }
        }

        val heroTrack = currentTrack ?: listeningHistory.firstOrNull() ?: filtered.firstOrNull()
        if (heroTrack != null) {
            item {
                val heroBadge = when {
                    currentTrack?.id == heroTrack.id && isPlaying -> "NOW PLAYING"
                    listeningHistory.firstOrNull()?.id == heroTrack.id -> "CONTINUE LISTENING"
                    else -> "FEATURED"
                }
                val heroShape = RoundedCornerShape((radius + 8).dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(heroShape)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    accent.copy(alpha = if (palette.isLight) 0.22f else 0.30f),
                                    palette.elevated.copy(alpha = 0.95f),
                                    palette.surface
                                )
                            )
                        )
                        .border(1.dp, accent.copy(alpha = 0.32f), heroShape)
                        .clickable { onPlayTrack(heroTrack, filtered.ifEmpty { listOf(heroTrack) }) }
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        TrackArtwork(
                            artworkUrl = heroTrack.artworkUrl,
                            accent = accent,
                            elevated = palette.surface,
                            modifier = Modifier.size(90.dp),
                            cornerRadius = radius + 4,
                            iconSize = 34
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(accent.copy(alpha = 0.16f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (currentTrack?.id == heroTrack.id && isPlaying) {
                                    PlayingEqualizerBars(color = accent, isPlaying = true)
                                }
                                Text(
                                    heroBadge,
                                    fontSize = 9.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = accent,
                                    letterSpacing = 1.sp
                                )
                            }
                            Text(
                                heroTrack.title,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                buildString {
                                    append(heroTrack.artist)
                                    val cleanGenre = heroTrack.genre.takeUnless {
                                        it.isBlank() ||
                                            it.equals("YouTube Music", ignoreCase = true) ||
                                            it.equals("Spotify", ignoreCase = true) ||
                                            it.equals("Audius", ignoreCase = true)
                                    }
                                    if (cleanGenre != null) append(" • $cleanGenre")
                                },
                                fontSize = 13.sp,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(accent)
                                .clickable { onPlayTrack(heroTrack, filtered.ifEmpty { listOf(heroTrack) }) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (currentTrack?.id == heroTrack.id && isPlaying) Icons.Default.GraphicEq else Icons.Default.PlayArrow,
                                contentDescription = "Play Featured",
                                tint = accentContrast,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(moods) { mood ->
                    val active = mood == selectedMood
                    val chipShape = RoundedCornerShape(50)
                    Box(
                        modifier = Modifier
                            .clip(chipShape)
                            .background(if (active) accent else palette.surface.copy(alpha = 0.85f))
                            .clickable { onSelectMood(mood) }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(mood, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = if (active) accentContrast else palette.textSecondary)
                    }
                }
            }
        }

        if (playlists.isNotEmpty()) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    playlists.take(2).forEach { pl ->
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(radius.dp))
                                .background(palette.surface)
                                .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                                .clickable { onOpenPlaylist(pl) }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier.size(36.dp).clip(RoundedCornerShape((radius - 2).coerceAtLeast(4).dp)).background(palette.elevated),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.AutoMirrored.Filled.QueueMusic, null, tint = accent, modifier = Modifier.size(18.dp))
                            }
                            Text(pl.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        if (recentlyPlayed.isNotEmpty()) {
            item {
                CarouselSection("Recently Played", recentlyPlayed, theme) { t -> onPlayTrack(t, recentlyPlayed) }
            }
        }

        if (madeForYou.isNotEmpty()) {
            item {
                CarouselSection("Made for You", madeForYou, theme) { t -> onPlayTrack(t, madeForYou) }
            }
        }

        if (basedOnHistory.isNotEmpty()) {
            item {
                val subtitle = if (topGenres.isNotEmpty()) "Based on Your Listening History (${topGenres.first()})" else "Based on Your Listening History"
                CarouselSection(subtitle, basedOnHistory, theme) { t -> onPlayTrack(t, basedOnHistory) }
            }
        }

        if (recommendedArtists.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Recommended Artists", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(recommendedArtists, key = { "artist_${it.id}" }) { track ->
                            Column(
                                modifier = Modifier.width(88.dp).clickable { onPlayTrack(track, recommendedArtists) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TrackArtwork(track.artworkUrl, accent, palette.elevated, Modifier.size(76.dp), cornerRadius = 38, iconSize = 24)
                                Text(track.artist, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        if (similarMusic.isNotEmpty()) {
            item {
                CarouselSection("Similar Music", similarMusic, theme) { t -> onPlayTrack(t, similarMusic) }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Trending Tracks", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                    Text("${filtered.size} Tracks", fontSize = 11.sp, color = palette.textSecondary)
                }
                if (filtered.isNotEmpty()) {
                    Button(
                        onClick = { onPlayTrack(filtered.first(), filtered) },
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(if (theme.pillButtons) 20.dp else radius.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, null, tint = accentContrast, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play All", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = accentContrast)
                    }
                }
            }
        }

        errorMessage?.let { msg ->
            item { Text(msg, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        }

        if (isLoading && trendingTracks.isEmpty()) {
            items(6) {
                ShimmerTrackRow(palette = palette, radius = radius)
            }
        } else {
            items(filtered, key = { it.id }, contentType = { "track_row" }) { track ->
                StudioTrackRow(
                    track = track,
                    theme = theme,
                    isCurrent = currentTrack?.id == track.id,
                    isPlaying = currentTrack?.id == track.id && isPlaying,
                    isFavorite = track.id in favoriteIds,
                    isDownloaded = downloads.containsKey(track.id),
                    downloadProgress = downloadProgressMap[track.id],
                    onClick = { onPlayTrack(track, filtered) },
                    onToggleFavorite = { onToggleFavorite(track) },
                    onToggleDownload = { onToggleDownload(track) }
                )
            }
        }
    }
}

@Composable
private fun CarouselSection(
    title: String,
    tracks: List<Track>,
    theme: ResolvedTheme,
    onPlayTrack: (Track) -> Unit
) {
    val palette = theme.palette
    val cardRadius = (theme.cornerRadiusDp + 2).coerceAtLeast(10)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(tracks, key = { "${title}_${it.id}" }) { track ->
                Column(
                    modifier = Modifier
                        .width(138.dp)
                        .clip(RoundedCornerShape(cardRadius.dp))
                        .clickable { onPlayTrack(track) },
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(modifier = Modifier.size(138.dp)) {
                        TrackArtwork(
                            artworkUrl = track.artworkUrl,
                            accent = theme.accent,
                            elevated = palette.elevated,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = cardRadius,
                            iconSize = 36
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.65f))
                                .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = "Play ${track.title}",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(track.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, fontSize = 11.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun ImprovedSearchScreen(
    query: String,
    recentSearches: List<String>,
    onClearRecent: () -> Unit,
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
    val uriHandler = LocalUriHandler.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    var lastUserEditedQuery by remember { mutableStateOf("") }

    // Debounced live search when the user types >= 2 characters
    LaunchedEffect(lastUserEditedQuery) {
        val clean = lastUserEditedQuery.trim()
        if (clean.length >= 2) {
            delay(350)
            onLiveSearch(clean)
        }
    }

    // When user clicks the search bar again after searching, restore pre-search screen
    LaunchedEffect(isFocused) {
        if (isFocused && results != null) {
            onResetToPreSearch()
        }
    }

    val categories = remember {
        listOf(
            Triple("Lo-Fi & Beats", listOf(Color(0xFF92400E), Color(0xFF451A03)), Icons.Default.Headphones),
            Triple("Instrumental", listOf(Color(0xFF334155), Color(0xFF0F172A)), Icons.Default.Piano),
            Triple("Acoustic", listOf(Color(0xFF065F46), Color(0xFF022C22)), Icons.Default.MusicNote),
            Triple("Deep Focus", listOf(Color(0xFF1D4ED8), Color(0xFF1E3A8A)), Icons.Default.AutoAwesome),
            Triple("Electronic", listOf(Color(0xFFC2410C), Color(0xFF7C2D12)), Icons.Default.Bolt),
            Triple("Ambient", listOf(Color(0xFF6D28D9), Color(0xFF2E1065)), Icons.Default.Waves)
        )
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("Search", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
        Spacer(Modifier.height(12.dp))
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
            placeholder = { Text("Search songs, artists, or paste a music link...", color = palette.textSecondary, fontSize = 13.5.sp) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    focusManager.clearFocus()
                    lastUserEditedQuery = ""
                    onSearch(query)
                }
            ),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = palette.surface,
                unfocusedContainerColor = palette.surface,
                focusedBorderColor = accent,
                unfocusedBorderColor = palette.border.copy(alpha = 0.45f),
                cursorColor = accent
            ),
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = if (isFocused) accent else palette.textSecondary)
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
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        if (isLoading && results == null) {
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(6) {
                    ShimmerTrackRow(palette = palette, radius = radius)
                }
            }
        } else if (results == null) {
            if (recentSearches.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("RECENT SEARCHES", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                    Text("Clear", fontSize = 11.sp, color = palette.textSecondary, modifier = Modifier.clickable(onClick = onClearRecent))
                }
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(recentSearches) { term ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(radius.dp))
                                .background(palette.surface)
                                .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                                .clickable {
                                    focusManager.clearFocus()
                                    onQueryChange(term)
                                    onSearch(term)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(term, fontSize = 12.sp, color = palette.textSecondary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("BROWSE CATEGORIES", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
            Spacer(Modifier.height(8.dp))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(categories) { (name, colors, icon) ->
                    Box(
                        modifier = Modifier
                            .height(86.dp)
                            .clip(RoundedCornerShape((radius + 2).dp))
                            .background(Brush.linearGradient(colors))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape((radius + 2).dp))
                            .clickable {
                                focusManager.clearFocus()
                                onQueryChange(name)
                                onSearch(name)
                            }
                            .padding(14.dp)
                    ) {
                        Text(
                            name,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = Color.White,
                            modifier = Modifier.align(Alignment.TopStart)
                        )
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.28f),
                            modifier = Modifier.size(34.dp).align(Alignment.BottomEnd)
                        )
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
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (results.originals.isNotEmpty()) {
                    item(key = "hdr_orig") {
                        Text("Original & Official Results", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = accent)
                    }
                    items(results.originals, key = { "orig_${it.id}" }, contentType = { "track_row" }) { track ->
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
                }
                if (results.alternates.isNotEmpty()) {
                    item(key = "hdr_alt") {
                        Spacer(Modifier.height(6.dp))
                        Text("Remixes, Covers & Live Versions", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                    }
                    items(results.alternates, key = { "alt_${it.id}" }, contentType = { "track_row" }) { track ->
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
                }
                if (results.youtubeMusic.isNotEmpty()) {
                    item(key = "hdr_ytm") {
                        Spacer(Modifier.height(6.dp))
                        Text("Songs", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                    }
                    items(results.youtubeMusic, key = { "ytm_${it.id}" }, contentType = { "track_row" }) { track ->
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
                }
                if (combined.isEmpty() && !isLoading) {
                    item {
                        Text("No matching tracks found.", fontSize = 13.sp, color = palette.textSecondary, modifier = Modifier.padding(top = 24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CentralLibraryScreen(
    trendingTracks: List<Track>,
    playlists: List<AppPlaylist>,
    favorites: List<Track>,
    favoriteIds: Set<String>,
    downloads: Map<String, DownloadedTrackEntry>,
    downloadProgressMap: Map<String, Float>,
    filter: String,
    sortBy: String,
    onSelectFilter: (String) -> Unit,
    onSelectSort: (String) -> Unit,
    theme: ResolvedTheme,
    currentTrack: Track?,
    isPlaying: Boolean,
    onOpenCreatePlaylist: () -> Unit,
    onOpenPlaylist: (AppPlaylist) -> Unit,
    onPlayAllLiked: (Boolean) -> Unit,
    onSaveAllLiked: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onToggleDownload: (Track) -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val accentContrast = theme.accentContrast
    val radius = theme.cornerRadiusDp

    val filters = remember {
        listOf(
            "all" to "All",
            "liked" to "Liked Songs",
            "playlists" to "Playlists",
            "artists" to "Artists",
            "albums" to "Albums",
            "songs" to "Songs",
            "downloaded" to "Downloaded"
        )
    }
    val sorts = remember { listOf("recent" to "Recent", "title" to "Title", "artist" to "Artist", "duration" to "Duration") }

    fun sortTracks(list: List<Track>): List<Track> = when (sortBy) {
        "title" -> list.sortedBy { it.title.lowercase() }
        "artist" -> list.sortedBy { it.artist.lowercase() }
        "duration" -> list.sortedByDescending { it.durationSeconds }
        else -> list
    }

    val allSavedSongs = remember(favorites, downloads, trendingTracks) {
        (favorites + downloads.values.map { it.track } + trendingTracks).distinctBy { it.id }
    }
    val sortedFavorites = remember(favorites, sortBy) { sortTracks(favorites) }
    val sortedDownloads = remember(downloads, sortBy) { sortTracks(downloads.values.map { it.track }) }
    val sortedAllSongs = remember(allSavedSongs, sortBy) { sortTracks(allSavedSongs) }
    val groupedArtists = remember(allSavedSongs) { allSavedSongs.groupBy { it.artist }.entries.toList() }
    val groupedAlbums = remember(allSavedSongs) { allSavedSongs.groupBy { it.genre.ifBlank { "Single" } }.entries.toList() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Your Library", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Button(
                    onClick = onOpenCreatePlaylist,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(if (theme.pillButtons) 20.dp else radius.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Add, null, tint = accentContrast, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New Playlist", color = accentContrast, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Filter Chips
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filters) { (id, label) ->
                    val active = filter == id
                    val shape = RoundedCornerShape(if (theme.pillButtons) 20.dp else radius.dp)
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(if (active) accent else palette.surface)
                            .border(1.dp, if (active) accent else palette.border, shape)
                            .clickable { onSelectFilter(id) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (active) accentContrast else palette.textSecondary)
                    }
                }
            }
        }

        // Sort Chips
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                item {
                    Text("Sort:", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                }
                items(sorts) { (id, label) ->
                    val active = sortBy == id
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(radius.dp))
                            .background(if (active) palette.elevated else Color.Transparent)
                            .border(1.dp, if (active) accent else palette.border, RoundedCornerShape(radius.dp))
                            .clickable { onSelectSort(id) }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(label, fontSize = 11.sp, color = if (active) accent else palette.textSecondary)
                    }
                }
            }
        }

        // Pinned Liked Songs Card (shown in All & Liked)
        if (filter == "all" || filter == "liked") {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(radius.dp))
                        .background(palette.elevated)
                        .border(1.dp, accent, RoundedCornerShape(radius.dp))
                        .clickable { onSelectFilter("liked") }
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(radius.dp)).background(accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Favorite, null, tint = accentContrast)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Liked Songs", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                            Text("${favorites.size} saved tracks", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                        }
                    }
                    if (favorites.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { onPlayAllLiked(false) },
                                colors = ButtonDefaults.buttonColors(containerColor = accent),
                                shape = RoundedCornerShape(radius.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("Play All", color = accentContrast, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                            OutlinedButton(onClick = { onPlayAllLiked(true) }, shape = RoundedCornerShape(radius.dp), modifier = Modifier.weight(1f)) {
                                Text("Shuffle", color = palette.textPrimary, fontSize = 12.sp)
                            }
                            OutlinedButton(onClick = onSaveAllLiked, shape = RoundedCornerShape(radius.dp), modifier = Modifier.weight(1f)) {
                                Text("Save All", color = accent, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        when (filter) {
            "liked" -> {
                items(sortedFavorites, key = { "liked_${it.id}" }, contentType = { "track_row" }) { track ->
                    StudioTrackRow(
                        track = track,
                        theme = theme,
                        isCurrent = currentTrack?.id == track.id,
                        isPlaying = currentTrack?.id == track.id && isPlaying,
                        isFavorite = true,
                        isDownloaded = downloads.containsKey(track.id),
                        downloadProgress = downloadProgressMap[track.id],
                        onClick = { onPlayTrack(track, sortedFavorites) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onToggleDownload = { onToggleDownload(track) }
                    )
                }
            }
            "downloaded" -> {
                if (sortedDownloads.isEmpty()) {
                    item {
                        Text("No downloaded tracks yet. Tap the download icon on any song.", fontSize = 12.sp, color = palette.textSecondary)
                    }
                } else {
                    items(sortedDownloads, key = { "dl_${it.id}" }, contentType = { "track_row" }) { track ->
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
                items(groupedArtists, key = { "art_${it.key}" }, contentType = { "artist_row" }) { (artistName, artistTracks) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(radius.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                            .clickable { onPlayTrack(artistTracks.first(), artistTracks) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TrackArtwork(artistTracks.first().artworkUrl, accent, palette.elevated, Modifier.size(46.dp), cornerRadius = 23)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(artistName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text("${artistTracks.size} tracks", fontSize = 11.sp, color = palette.textSecondary)
                        }
                        Icon(Icons.Default.PlayArrow, null, tint = accent)
                    }
                }
            }
            "albums" -> {
                items(groupedAlbums, key = { "alb_${it.key}" }, contentType = { "album_row" }) { (albumName, albumTracks) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(radius.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                            .clickable { onPlayTrack(albumTracks.first(), albumTracks) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TrackArtwork(albumTracks.first().artworkUrl, accent, palette.elevated, Modifier.size(46.dp), cornerRadius = radius)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(albumName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text("${albumTracks.size} tracks", fontSize = 11.sp, color = palette.textSecondary)
                        }
                        Icon(Icons.Default.PlayArrow, null, tint = accent)
                    }
                }
            }
            "songs" -> {
                items(sortedAllSongs, key = { "song_${it.id}" }, contentType = { "track_row" }) { track ->
                    StudioTrackRow(
                        track = track,
                        theme = theme,
                        isCurrent = currentTrack?.id == track.id,
                        isPlaying = currentTrack?.id == track.id && isPlaying,
                        isFavorite = track.id in favoriteIds,
                        isDownloaded = downloads.containsKey(track.id),
                        downloadProgress = downloadProgressMap[track.id],
                        onClick = { onPlayTrack(track, sortedAllSongs) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onToggleDownload = { onToggleDownload(track) }
                    )
                }
            }
            else -> { // "all" or "playlists"
                items(playlists, key = { it.id }) { pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(radius.dp))
                            .background(palette.surface)
                            .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                            .clickable { onOpenPlaylist(pl) }
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(pl.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                            Text("Playlist • ${pl.tracks.size} tracks", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                        }
                        Icon(Icons.Default.ChevronRight, null, tint = palette.textSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetailScreen(
    playlist: AppPlaylist,
    theme: ResolvedTheme,
    currentTrack: Track?,
    isPlaying: Boolean,
    favoriteIds: Set<String>,
    downloads: Map<String, DownloadedTrackEntry>,
    downloadProgressMap: Map<String, Float>,
    onBack: () -> Unit,
    onPlayAll: (Boolean) -> Unit,
    onSaveAll: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onToggleDownload: (Track) -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val accentContrast = theme.accentContrast
    val radius = theme.cornerRadiusDp

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SmallIconBox(Icons.AutoMirrored.Filled.ArrowBack, palette.textPrimary, palette, radius, onBack)
                    Column {
                        Text(playlist.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                        Text(playlist.description, fontSize = 12.sp, color = palette.textSecondary)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { onPlayAll(false) },
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(radius.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Play All", color = accentContrast, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    OutlinedButton(onClick = { onPlayAll(true) }, shape = RoundedCornerShape(radius.dp), modifier = Modifier.weight(1f)) {
                        Text("Shuffle", color = palette.textPrimary, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onSaveAll, shape = RoundedCornerShape(radius.dp), modifier = Modifier.weight(1f)) {
                        Text("Save All", color = accent, fontSize = 12.sp)
                    }
                }
            }
        }
        items(playlist.tracks, key = { it.id }, contentType = { "track_row" }) { track ->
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

@Composable
private fun StatusBannerBar(
    message: String,
    theme: ResolvedTheme,
    onDismiss: () -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val radius = theme.cornerRadiusDp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(radius.dp))
            .background(palette.elevated)
            .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(radius.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Info, null, tint = accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(message, fontSize = 12.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
        IconButton(onClick = onDismiss, modifier = Modifier.size(22.dp)) {
            Icon(Icons.Default.Close, null, tint = palette.textSecondary, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun DesktopSidebar(
    theme: ResolvedTheme,
    selectedTab: MainNavTab,
    playlists: List<AppPlaylist>,
    activePlaylistId: String?,
    favoritesCount: Int,
    downloadsCount: Int,
    sessionSecondsFlow: StateFlow<Int>,
    collaborativeSession: Boolean,
    sleepTimerActive: Boolean,
    onSelectTab: (MainNavTab) -> Unit,
    onOpenPlaylist: (AppPlaylist) -> Unit,
    onOpenCreatePlaylist: () -> Unit,
    onOpenSession: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenSleepTimer: () -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val accentContrast = theme.accentContrast
    val radius = theme.cornerRadiusDp

    Column(
        modifier = Modifier
            .width(236.dp)
            .fillMaxHeight()
            .background(palette.surface)
            .border(1.dp, palette.border.copy(alpha = 0.6f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Brand Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(if (theme.pillButtons) 17.dp else 9.dp))
                    .background(accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.GraphicEq, null, tint = accentContrast, modifier = Modifier.size(20.dp))
            }
            Column {
                Text("MyMusic", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text(theme.brandTag, fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = accent, letterSpacing = 1.sp)
            }
        }

        // Primary Navigation
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MainNavTab.entries.forEach { tab ->
                val selected = activePlaylistId == null && selectedTab == tab
                val shape = RoundedCornerShape(if (theme.pillButtons) 20.dp else radius.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(if (selected) accent.copy(alpha = 0.16f) else Color.Transparent)
                        .border(
                            width = 1.dp,
                            color = if (selected) accent.copy(alpha = 0.45f) else Color.Transparent,
                            shape = shape
                        )
                        .clickable { onSelectTab(tab) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) accent else palette.textSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        tab.label,
                        fontSize = 13.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) palette.textPrimary else palette.textSecondary
                    )
                }
            }
        }

        HorizontalDivider(color = palette.border.copy(alpha = 0.6f))

        // Quick Stats
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(radius.dp))
                    .background(palette.appBg)
                    .border(1.dp, palette.border.copy(alpha = 0.5f), RoundedCornerShape(radius.dp))
                    .padding(8.dp)
            ) {
                Text("LIKED", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                Text("$favoritesCount", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = accent)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(radius.dp))
                    .background(palette.appBg)
                    .border(1.dp, palette.border.copy(alpha = 0.5f), RoundedCornerShape(radius.dp))
                    .padding(8.dp)
            ) {
                Text("OFFLINE", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                Text("$downloadsCount", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            }
        }

        // Playlists Header
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("PLAYLISTS", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary, letterSpacing = 1.sp)
            IconButton(onClick = onOpenCreatePlaylist, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Add, contentDescription = "New Playlist", tint = accent, modifier = Modifier.size(16.dp))
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(playlists, key = { "side_${it.id}" }) { pl ->
                val active = activePlaylistId == pl.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(radius.dp))
                        .background(if (active) palette.elevated else Color.Transparent)
                        .clickable { onOpenPlaylist(pl) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = null,
                        tint = if (active) accent else palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            pl.name,
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) accent else palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text("${pl.tracks.size} tracks", fontSize = 10.sp, color = palette.textSecondary)
                    }
                }
            }
        }

        HorizontalDivider(color = palette.border.copy(alpha = 0.6f))

        // Session & Quick Controls Footer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(radius.dp))
                    .background(palette.appBg)
                    .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                    .clickable(onClick = onOpenSession)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF10B981)))
                SessionClockText(
                    sessionSecondsFlow = sessionSecondsFlow,
                    collaborativeSession = collaborativeSession,
                    textColor = palette.textPrimary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallIconBox(Icons.Default.Palette, accent, palette, radius, onOpenTheme)
                SmallIconBox(Icons.Default.AccessTime, if (sleepTimerActive) accent else palette.textSecondary, palette, radius, onOpenSleepTimer)
            }
        }
    }
}

@Composable
private fun DesktopPlayerBar(
    track: Track,
    theme: ResolvedTheme,
    playbackStateFlow: StateFlow<PlaybackState>,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    isShuffle: Boolean,
    repeatMode: String,
    onOpenNowPlaying: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenQueue: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleDownload: () -> Unit
) {
    val playbackState by playbackStateFlow.collectAsState()
    val palette = theme.palette
    val accent = theme.accent
    val radius = theme.cornerRadiusDp
    val durationMs = playbackState.durationMs.takeIf { it > 0L } ?: (track.durationSeconds * 1000L).coerceAtLeast(1000L)
    val liveProgress = (playbackState.currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    var isSeeking by remember(track.id) { mutableStateOf(false) }
    var seekFraction by remember(track.id) { mutableStateOf(liveProgress) }
    val displayProgress = if (isSeeking) seekFraction else liveProgress
    var lastNonZeroVolume by remember { mutableStateOf(1f) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface)
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(palette.border))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(86.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: Track Info + Like/Download
            Row(
                modifier = Modifier.weight(0.30f).clickable(onClick = onOpenNowPlaying),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TrackArtwork(
                    artworkUrl = track.artworkUrl,
                    accent = accent,
                    elevated = palette.elevated,
                    modifier = Modifier.size(54.dp),
                    cornerRadius = radius,
                    iconSize = 22
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (playbackState.isPlaying) {
                            PlayingEqualizerBars(color = accent, isPlaying = true)
                        }
                        Text(
                            track.title,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        track.artist,
                        fontSize = 11.5.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(32.dp)) {
                    Icon(
                        if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (isFavorite) accent else palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (downloadProgress != null) {
                    CircularProgressIndicator(progress = { downloadProgress }, modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = accent)
                } else {
                    IconButton(onClick = onToggleDownload, modifier = Modifier.size(32.dp)) {
                        Icon(
                            if (isDownloaded) Icons.Default.CheckCircle else Icons.Default.Download,
                            contentDescription = "Download",
                            tint = if (isDownloaded) accent else palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Center: Playback Controls + Live Seek Bar
            Column(
                modifier = Modifier.weight(0.42f).padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconButton(onClick = onToggleShuffle, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Shuffle, null, tint = if (isShuffle) accent else palette.textSecondary, modifier = Modifier.size(17.dp))
                    }
                    IconButton(onClick = onPrev, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.SkipPrevious, null, tint = palette.textPrimary, modifier = Modifier.size(24.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(accent)
                            .clickable(onClick = onPlayPause),
                        contentAlignment = Alignment.Center
                    ) {
                        if (playbackState.isLoading) {
                            CircularProgressIndicator(color = theme.accentContrast, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = theme.accentContrast,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.SkipNext, null, tint = palette.textPrimary, modifier = Modifier.size(24.dp))
                    }
                    IconButton(onClick = onToggleRepeat, modifier = Modifier.size(30.dp)) {
                        Icon(
                            if (repeatMode == "one") Icons.Default.RepeatOne else Icons.Default.Repeat,
                            null,
                            tint = if (repeatMode != "off") accent else palette.textSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        formatDurationSeconds(((displayProgress * durationMs) / 1000f).toInt()),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textSecondary
                    )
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
                        ),
                        modifier = Modifier.weight(1f).height(22.dp)
                    )
                    Text(
                        formatDurationSeconds((durationMs / 1000L).toInt()),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textSecondary
                    )
                }
            }

            // Right: Lyrics, Queue, Volume, Expand
            Row(
                modifier = Modifier.weight(0.28f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onOpenLyrics, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Translate, contentDescription = "Lyrics", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onOpenQueue, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        if (playbackState.volume > 0.01f) {
                            lastNonZeroVolume = playbackState.volume
                            onVolumeChange(0f)
                        } else {
                            onVolumeChange(lastNonZeroVolume.coerceAtLeast(0.5f))
                        }
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        if (playbackState.volume <= 0.01f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Volume",
                        tint = if (playbackState.volume <= 0.01f) palette.textSecondary else accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Slider(
                    value = playbackState.volume,
                    onValueChange = { vol ->
                        if (vol > 0.01f) lastNonZeroVolume = vol
                        onVolumeChange(vol)
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = palette.border
                    ),
                    modifier = Modifier.width(86.dp).height(24.dp)
                )
                IconButton(onClick = onOpenNowPlaying, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.OpenInFull, contentDescription = "Expand", tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun StudioMiniPlayer(
    track: Track,
    theme: ResolvedTheme,
    playbackStateFlow: StateFlow<PlaybackState>,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    onClick: () -> Unit,
    onToggleDownload: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit
) {
    val playbackState by playbackStateFlow.collectAsState()
    val palette = theme.palette
    val accent = theme.accent
    val radius = theme.cornerRadiusDp
    val durationMs = playbackState.durationMs.takeIf { it > 0L } ?: (track.durationSeconds * 1000L).coerceAtLeast(1000L)
    val progress = (playbackState.currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    val miniShape = remember(radius) { RoundedCornerShape((radius + 6).dp) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(miniShape)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        accent.copy(alpha = if (palette.isLight) 0.14f else 0.22f),
                        palette.elevated
                    )
                )
            )
            .border(1.dp, if (playbackState.isPlaying) accent.copy(alpha = 0.45f) else palette.border.copy(alpha = 0.6f), miniShape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackArtwork(track.artworkUrl, accent, palette.surface, Modifier.size(46.dp), cornerRadius = radius.coerceAtLeast(8), iconSize = 20)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (playbackState.isPlaying) {
                        PlayingEqualizerBars(color = accent, isPlaying = true)
                    }
                    Text(track.title, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    if (playbackState.isLoading) "Loading audio..." else track.artist,
                    fontSize = 11.5.sp,
                    color = if (playbackState.isLoading) accent else palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(34.dp)) {
                Icon(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if (isFavorite) accent else palette.textSecondary, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(2.dp))
            if (playbackState.isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(34.dp).padding(6.dp), strokeWidth = 2.dp, color = accent)
            } else {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accent)
                        .clickable(onClick = onPlayPause),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = theme.accentContrast, modifier = Modifier.size(20.dp))
                }
            }
            IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.SkipNext, null, tint = palette.textPrimary, modifier = Modifier.size(22.dp))
            }
        }
        // Smooth progress indicator along the bottom of the mini-player
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(palette.border.copy(alpha = 0.35f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(accent)
            )
        }
    }
}

@Composable
private fun NowPlayingScreen(
    track: Track,
    queue: List<Track>,
    theme: ResolvedTheme,
    playbackStateFlow: StateFlow<PlaybackState>,
    isFavorite: Boolean,
    isDownloaded: Boolean,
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
    onOpenSession: () -> Unit,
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
    onMoveQueueItem: (Int, Int) -> Unit,
    audioQualityLabel: String = "LOSSLESS"
) {
    val playbackState by playbackStateFlow.collectAsState()
    val palette = theme.palette
    val accent = theme.accent
    val radius = theme.cornerRadiusDp
    val durationMs = playbackState.durationMs.takeIf { it > 0L } ?: (track.durationSeconds * 1000L).coerceAtLeast(1000L)
    val liveProgress = (playbackState.currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    var isSeeking by remember(track.id) { mutableStateOf(false) }
    var seekFraction by remember(track.id) { mutableStateOf(liveProgress) }
    val displayProgress = if (isSeeking) seekFraction else liveProgress

    val sourceLabel = if (isDownloaded) "OFFLINE • $audioQualityLabel" else audioQualityLabel
    val artworkScale by animateFloatAsState(
        targetValue = if (playbackState.isPlaying) 1f else 0.92f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = if (palette.isLight) 0.24f else 0.34f),
                        palette.surface,
                        palette.appBg
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(palette.textSecondary.copy(alpha = 0.35f))
                        .clickable(onClick = onClose)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SmallIconBox(Icons.Default.KeyboardArrowDown, palette.textPrimary, palette, radius, onClose)
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            when {
                                playbackState.isLoading -> "BUFFERING"
                                playbackState.isPlaying -> "NOW PLAYING"
                                playbackState.error != null -> "PLAYBACK ERROR"
                                else -> "PAUSED"
                            },
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = if (playbackState.error != null) Color(0xFFEF4444) else palette.textSecondary,
                            letterSpacing = 1.4.sp
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(accent.copy(alpha = 0.16f))
                                .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text(
                                sourceLabel,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                                letterSpacing = 0.8.sp
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallIconBox(Icons.Default.Radio, Color(0xFF10B981), palette, radius, onOpenSession)
                        SmallIconBox(Icons.AutoMirrored.Filled.PlaylistAdd, palette.textSecondary, palette, radius, onOpenAddToPlaylist)
                    }
                }
            }

            playbackState.error?.let { err ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(radius.dp))
                        .background(Color(0xFFEF4444).copy(alpha = 0.14f))
                        .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f), RoundedCornerShape(radius.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(err, fontSize = 11.5.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Retry",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.clickable(onClick = onRetry)
                    )
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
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
                            .clip(RoundedCornerShape(radius.dp))
                            .background(palette.surface.copy(alpha = 0.9f))
                            .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        item {
                            Text("Up Next (${queue.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.textPrimary, modifier = Modifier.padding(4.dp))
                        }
                        itemsIndexed(queue) { idx, qTrack ->
                            val isCurrent = qTrack.id == track.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(radius.dp))
                                    .background(if (isCurrent) palette.elevated else palette.appBg)
                                    .border(1.dp, if (isCurrent) accent else palette.border, RoundedCornerShape(radius.dp))
                                    .clickable { onSelectQueueTrack(qTrack) }
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(qTrack.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (isCurrent) accent else palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(qTrack.artist, fontSize = 10.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                            .size(304.dp)
                            .scale(artworkScale),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape((radius + 14).dp))
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(
                                            accent.copy(alpha = 0.28f),
                                            Color.Transparent
                                        )
                                    )
                                )
                        )
                        Box(
                            modifier = Modifier
                                .size(286.dp)
                                .clip(RoundedCornerShape((radius + 10).dp))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape((radius + 10).dp))
                        ) {
                            TrackArtwork(
                                artworkUrl = track.artworkUrl,
                                accent = accent,
                                elevated = palette.elevated,
                                modifier = Modifier.fillMaxSize(),
                                cornerRadius = radius + 10,
                                iconSize = 72
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(track.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, fontSize = 14.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (downloadProgress != null) {
                            Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(progress = { downloadProgress }, modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = accent)
                            }
                        } else {
                            SmallIconBox(if (isDownloaded) Icons.Default.CheckCircle else Icons.Default.Download, if (isDownloaded) accent else palette.textSecondary, palette, radius, onToggleDownload)
                        }
                        SmallIconBox(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (isFavorite) accent else palette.textSecondary, palette, radius, onToggleFavorite)
                    }
                }

                // Seek Slider (drag-safe)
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
                        Text(formatDurationSeconds(((displayProgress * durationMs) / 1000f).toInt()), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                        Text(formatDurationSeconds((durationMs / 1000L).toInt()), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleShuffle) {
                        Icon(Icons.Default.Shuffle, null, tint = if (isShuffle) accent else palette.textSecondary)
                    }
                    IconButton(onClick = onPrev) {
                        Icon(Icons.Default.SkipPrevious, null, tint = palette.textPrimary, modifier = Modifier.size(34.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .clip(CircleShape)
                            .background(accent)
                            .clickable(onClick = onPlayPause),
                        contentAlignment = Alignment.Center
                    ) {
                        if (playbackState.isLoading) {
                            CircularProgressIndicator(color = theme.accentContrast, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        } else {
                            Icon(if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = theme.accentContrast, modifier = Modifier.size(34.dp))
                        }
                    }
                    IconButton(onClick = onNext) {
                        Icon(Icons.Default.SkipNext, null, tint = palette.textPrimary, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = onToggleRepeat) {
                        Icon(if (repeatMode == "one") Icons.Default.RepeatOne else Icons.Default.Repeat, null, tint = if (repeatMode != "off") accent else palette.textSecondary)
                    }
                }

                // Volume Control Strip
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
                    Text(
                        "${(playbackState.volume * 100).toInt()}%",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = palette.textSecondary
                    )
                }

                // Segmented SubView Switcher: Artwork | Lyrics | Queue
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .background(palette.surface.copy(alpha = 0.9f))
                        .border(1.dp, palette.border.copy(alpha = 0.5f), RoundedCornerShape(50))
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
                                label,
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

@Composable
private fun StatBox(
    label: String,
    value: String,
    palette: SurfacePalette,
    accent: Color,
    radius: Int,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(radius.dp))
            .background(palette.appBg)
            .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
        Text(value, fontSize = 13.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = accent)
    }
}
