package com.mymusic.shared.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mymusic.shared.data.*
import com.mymusic.shared.platform.PlatformServices
import com.mymusic.shared.player.AudioPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val repository = remember { AppRepository() }
    val lyricsService = remember { LyricsService() }
    val importer = remember { LikedSongsImporter(api) }
    val updater = remember { AppUpdater() }
    val player = remember { AudioPlayer() }
    val playbackState by player.state.collectAsState()

    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) {
        onDispose { player.release() }
    }

    // Persisted State
    var prefs by remember { mutableStateOf(repository.loadPreferences()) }
    var favorites by remember { mutableStateOf(repository.loadLikedSongs()) }
    var playlists by remember { mutableStateOf(repository.loadPlaylists()) }
    var listeningHistory by remember { mutableStateOf(repository.loadListeningHistory()) }
    var recentSearches by remember { mutableStateOf(repository.loadSearchHistory()) }
    var downloads by remember { mutableStateOf(repository.loadDownloads()) }

    fun updatePrefs(transform: (AppPreferences) -> AppPreferences) {
        prefs = transform(prefs)
        repository.savePreferences(prefs)
    }

    val theme = resolveAppTheme(
        themeStyleId = prefs.themeStyleId,
        surfaceId = prefs.surfaceId,
        accentId = prefs.accentId,
        cornerRadiusDp = prefs.cornerRadiusDp,
        compactRows = prefs.compactRows
    )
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
    var activePlaylistDetail by remember { mutableStateOf<AppPlaylist?>(null) }

    // Session & Sleep Timer
    var sessionSeconds by remember { mutableStateOf(0) }
    var collaborativeSession by remember { mutableStateOf(false) }
    var sessionHistory by remember { mutableStateOf<List<SessionLogEntry>>(emptyList()) }
    var sleepTimerMinutes by remember { mutableStateOf(0) }
    var sleepRemainingSec by remember { mutableStateOf(0) }

    // App Update State
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateDownloadProgress by remember { mutableStateOf<Float?>(null) }
    var downloadedUpdatePath by remember { mutableStateOf<String?>(null) }
    var updateStatusMessage by remember { mutableStateOf<String?>(null) }

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(playbackState.error, currentTrack?.id) {
        val failedTrack = currentTrack
        if (playbackState.error != null &&
            failedTrack?.provider == "youtube" &&
            autoRefreshedTrackId != failedTrack.id
        ) {
            autoRefreshedTrackId = failedTrack.id
            val requestId = playbackRequestId
            val videoId = failedTrack.id.removePrefix("yt_")
            youtubeApi.invalidateStreamUrl(videoId)
            runCatching { youtubeApi.resolveAudioStreamUrl(videoId, forceRefresh = true) }
                .onSuccess { freshUrl ->
                    if (requestId == playbackRequestId) player.play(freshUrl)
                }
                .onFailure { refreshError ->
                    if (requestId == playbackRequestId) {
                        errorMessage = "Playback failed after refreshing the stream: ${refreshError.message}"
                        statusBanner = errorMessage
                    }
                }
        } else if (playbackState.error != null) {
            statusBanner = "Playback error: ${playbackState.error}"
        }
    }

    // Session & sleep timer ticker
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            sessionSeconds++
            if (sleepRemainingSec > 0) {
                sleepRemainingSec--
                if (sleepRemainingSec == 0) {
                    sleepTimerMinutes = 0
                    if (playbackState.isPlaying) player.pause()
                }
            }
        }
    }

    // Initial catalog load + automatic update check
    LaunchedEffect(Unit) {
        isLoading = true
        errorMessage = null
        try {
            trendingTracks = api.getTrendingTracks(30)
            queue = trendingTracks
        } catch (e: Exception) {
            errorMessage = "Could not load tracks: ${e.message}"
        } finally {
            isLoading = false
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

    // Fetch & translate lyrics whenever currentTrack or targetLanguage changes
    LaunchedEffect(currentTrack?.id, targetLanguage) {
        val track = currentTrack ?: return@LaunchedEffect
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
        repository.saveListeningHistory(updatedHistory)

        val localEntry = downloads[track.id]
        if (localEntry != null && PlatformServices.localFileExists(localEntry.localPath)) {
            player.play(localEntry.localPath)
        } else if (track.provider == "youtube") {
            player.stop()
            scope.launch {
                val videoId = track.id.removePrefix("yt_")
                youtubeApi.invalidateStreamUrl(videoId)
                runCatching { youtubeApi.resolveAudioStreamUrl(videoId) }
                    .onSuccess { url ->
                        if (requestId == playbackRequestId) player.play(url)
                    }
                    .onFailure { error ->
                        if (requestId == playbackRequestId) {
                            errorMessage = "Could not resolve this YouTube stream: ${error.message}"
                            statusBanner = errorMessage
                        }
                    }
            }
        } else if (track.streamUrl.isNotBlank()) {
            player.play(track.streamUrl)
        } else {
            errorMessage = "This track does not have a playable stream URL"
            statusBanner = errorMessage
        }
    }

    fun playNext() {
        val list = queue.ifEmpty { trendingTracks }
        if (list.isEmpty()) return
        val next = if (isShuffle) list.random() else {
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

    fun toggleFavorite(track: Track) {
        favorites = if (favorites.any { it.id == track.id }) {
            favorites.filterNot { it.id == track.id }
        } else {
            listOf(track) + favorites
        }
        repository.saveLikedSongs(favorites)
    }

    fun toggleDownload(track: Track) {
        if (downloadProgressMap.containsKey(track.id)) return
        val existing = downloads[track.id]
        if (existing != null) {
            PlatformServices.deleteLocalFile(existing.localPath)
            downloads = downloads - track.id
            repository.saveDownloads(downloads)
            statusBanner = "Removed offline copy of \"${track.title}\""
            return
        }

        scope.launch {
            downloadProgressMap = downloadProgressMap + (track.id to 0.05f)
            val result: Result<String> = try {
                val videoId = track.id.removePrefix("yt_")
                if (track.provider == "youtube") youtubeApi.invalidateStreamUrl(videoId)
                var downloadUrl = if (track.provider == "youtube") {
                    youtubeApi.resolveAudioStreamUrl(videoId, forceRefresh = true)
                } else {
                    track.streamUrl
                }
                require(downloadUrl.isNotBlank()) { "No download URL is available" }
                var attempt = PlatformServices.downloadFile(
                    url = downloadUrl,
                    fileName = "${track.id}.mp3"
                ) { progress ->
                    downloadProgressMap = downloadProgressMap + (track.id to progress)
                }
                if (attempt.isFailure && track.provider == "youtube") {
                    youtubeApi.invalidateStreamUrl(videoId)
                    downloadUrl = youtubeApi.resolveAudioStreamUrl(videoId, forceRefresh = true)
                    attempt = PlatformServices.downloadFile(
                        url = downloadUrl,
                        fileName = "${track.id}.mp3"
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
                downloads = downloads + (track.id to DownloadedTrackEntry(track, path))
                repository.saveDownloads(downloads)
                statusBanner = "Downloaded \"${track.title}\" for offline playback"
            }.onFailure { err ->
                statusBanner = "Download failed for \"${track.title}\": ${err.message}"
            }
        }
    }

    val colorScheme = if (palette.isLight) {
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

    MaterialTheme(colorScheme = colorScheme) {
        Box(modifier = Modifier.fillMaxSize().background(palette.appBg)) {
            Scaffold(
                containerColor = palette.appBg,
                bottomBar = {
                    Column {
                        statusBanner?.let { msg ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(radius.dp))
                                    .background(palette.elevated)
                                    .border(1.dp, accent, RoundedCornerShape(radius.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(msg, fontSize = 12.sp, color = palette.textPrimary, modifier = Modifier.weight(1f))
                                IconButton(onClick = { statusBanner = null }, modifier = Modifier.size(22.dp)) {
                                    Icon(Icons.Default.Close, null, tint = palette.textSecondary, modifier = Modifier.size(14.dp))
                                }
                            }
                        }

                        currentTrack?.let { track ->
                            StudioMiniPlayer(
                                track = track,
                                theme = theme,
                                isPlaying = playbackState.isPlaying,
                                isLoading = playbackState.isLoading,
                                isFavorite = favorites.any { it.id == track.id },
                                isDownloaded = downloads.containsKey(track.id),
                                downloadProgress = downloadProgressMap[track.id],
                                onClick = { showNowPlaying = true },
                                onToggleDownload = { toggleDownload(track) },
                                onToggleFavorite = { toggleFavorite(track) },
                                onPlayPause = {
                                    if (playbackState.isPlaying) player.pause()
                                    else if (playbackState.error != null || playbackState.currentPositionMs <= 0L) playTrack(track, queue)
                                    else player.resume()
                                }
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
                                        activePlaylistDetail = null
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
                Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                    if (activePlaylistDetail != null) {
                        val pl = activePlaylistDetail!!
                        PlaylistDetailScreen(
                            playlist = pl,
                            theme = theme,
                            currentTrack = currentTrack,
                            favorites = favorites,
                            downloads = downloads,
                            downloadProgressMap = downloadProgressMap,
                            onBack = { activePlaylistDetail = null },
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
                                downloads = downloads,
                                downloadProgressMap = downloadProgressMap,
                                selectedMood = selectedMood,
                                onSelectMood = { selectedMood = it },
                                sessionSeconds = sessionSeconds,
                                collaborativeSession = collaborativeSession,
                                sleepTimerActive = sleepRemainingSec > 0,
                                theme = theme,
                                currentTrack = currentTrack,
                                isLoading = isLoading,
                                errorMessage = errorMessage,
                                onOpenSession = { showSessionSheet = true },
                                onOpenTheme = { showThemeSheet = true },
                                onOpenSleepTimer = { showSleepTimerSheet = true },
                                onOpenPlaylist = { activePlaylistDetail = it },
                                onPlayTrack = { t, list -> playTrack(t, list) },
                                onToggleFavorite = ::toggleFavorite,
                                onToggleDownload = ::toggleDownload
                            )
                            MainNavTab.Search -> ImprovedSearchScreen(
                                query = searchQuery,
                                recentSearches = recentSearches,
                                onClearRecent = {
                                    recentSearches = emptyList()
                                    repository.saveSearchHistory(emptyList())
                                },
                                onQueryChange = { searchQuery = it },
                                onResetToPreSearch = {
                                    searchResults = null
                                },
                                onSearch = { q ->
                                    val clean = q.trim()
                                    if (clean.isNotBlank()) {
                                        val updated = (listOf(clean) + recentSearches.filterNot { it.equals(clean, ignoreCase = true) }).take(8)
                                        recentSearches = updated
                                        repository.saveSearchHistory(updated)
                                        scope.launch {
                                            isLoading = true
                                            errorMessage = null
                                            try {
                                                val audiusResult = runCatching { api.searchTracksRanked(clean, 35) }
                                                val youtubeResult = runCatching { youtubeApi.searchMusic(clean, 25) }
                                                if (audiusResult.isFailure && youtubeResult.isFailure) {
                                                    throw IllegalStateException(
                                                        "Audius and YouTube sources are unavailable",
                                                        audiusResult.exceptionOrNull()
                                                    )
                                                }
                                                val audiusTracks = audiusResult.getOrElse { SearchResultsGroup(emptyList(), emptyList()) }
                                                val youtubeTracks = youtubeResult.getOrElse { emptyList() }
                                                searchResults = SearchResultsGroup(
                                                    originals = audiusTracks.originals + youtubeTracks,
                                                    alternates = audiusTracks.alternates
                                                )
                                                if (youtubeResult.isFailure) {
                                                    statusBanner = "YouTube search is temporarily unavailable; showing Audius results."
                                                }
                                            } catch (e: Exception) {
                                                errorMessage = "Search failed: ${e.message}"
                                            } finally {
                                                isLoading = false
                                            }
                                        }
                                    }
                                },
                                results = searchResults,
                                theme = theme,
                                currentTrack = currentTrack,
                                favorites = favorites,
                                downloads = downloads,
                                downloadProgressMap = downloadProgressMap,
                                isLoading = isLoading,
                                onPlayTrack = { t, list -> playTrack(t, list) },
                                onToggleFavorite = ::toggleFavorite,
                                onToggleDownload = ::toggleDownload
                            )
                            MainNavTab.Library -> CentralLibraryScreen(
                                trendingTracks = trendingTracks,
                                playlists = playlists,
                                favorites = favorites,
                                downloads = downloads,
                                downloadProgressMap = downloadProgressMap,
                                filter = libraryFilter,
                                sortBy = librarySort,
                                onSelectFilter = { libraryFilter = it },
                                onSelectSort = { librarySort = it },
                                theme = theme,
                                currentTrack = currentTrack,
                                onOpenCreatePlaylist = { showCreatePlaylistModal = true },
                                onOpenPlaylist = { activePlaylistDetail = it },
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
                                                info.releaseNotes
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
                                    repository.saveDownloads(emptyMap())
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

            // Full-Screen Now Playing Sheet (with Artwork, Lyrics Viewer & Queue)
            AnimatedVisibility(
                visible = showNowPlaying && currentTrack != null,
                enter = slideInVertically(initialOffsetY = { it }),
                exit = slideOutVertically(targetOffsetY = { it })
            ) {
                currentTrack?.let { track ->
                    NowPlayingScreen(
                        track = track,
                        queue = queue,
                        theme = theme,
                        playbackState = playbackState,
                        isFavorite = favorites.any { it.id == track.id },
                        isDownloaded = downloads.containsKey(track.id),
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
                        onPlayPause = {
                            if (playbackState.isPlaying) player.pause()
                            else if (playbackState.currentPositionMs > 0L) player.resume()
                            else playTrack(track, queue)
                        },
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
                        favorites = newlyMatched + favorites
                        repository.saveLikedSongs(favorites)
                    },
                    onDismiss = { showImporterModal = false }
                )
            }

            if (showSessionSheet) {
                ModalBottomOverlay(palette = palette, radius = radius, title = "Listening Session", onDismiss = { showSessionSheet = false }) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            StatBox("DURATION", formatClock(sessionSeconds), palette, accent, radius, Modifier.weight(1f))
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
                                        sleepRemainingSec = mins * 60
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
                                val created = AppPlaylist("p${playlists.size + 1}", title, newDesc.trim().ifBlank { "Custom playlist" }, trendingTracks.take(4))
                                playlists = listOf(created) + playlists
                                repository.savePlaylists(playlists)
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
                                            playlists = playlists.map {
                                                if (it.id == pl.id) it.copy(tracks = it.tracks + targetTrack) else it
                                            }
                                            repository.savePlaylists(playlists)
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
private fun PersonalizedHomeScreen(
    trendingTracks: List<Track>,
    listeningHistory: List<Track>,
    playlists: List<AppPlaylist>,
    favorites: List<Track>,
    downloads: Map<String, DownloadedTrackEntry>,
    downloadProgressMap: Map<String, Float>,
    selectedMood: String,
    onSelectMood: (String) -> Unit,
    sessionSeconds: Int,
    collaborativeSession: Boolean,
    sleepTimerActive: Boolean,
    theme: ResolvedTheme,
    currentTrack: Track?,
    isLoading: Boolean,
    errorMessage: String?,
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
    val moods = listOf("All", "Electronic", "Hip-Hop", "Pop", "Lo-Fi", "Rock", "Ambient")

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
                        Text(
                            if (collaborativeSession) "Live · 3" else formatClock(sessionSeconds),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textPrimary
                        )
                    }
                    SmallIconBox(Icons.Default.Palette, accent, palette, radius, onOpenTheme)
                    SmallIconBox(Icons.Default.AccessTime, if (sleepTimerActive) accent else palette.textSecondary, palette, radius, onOpenSleepTimer)
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(moods) { mood ->
                    val active = mood == selectedMood
                    val chipShape = RoundedCornerShape(if (theme.pillButtons) 20.dp else radius.dp)
                    Box(
                        modifier = Modifier
                            .clip(chipShape)
                            .background(if (active) accent else palette.surface)
                            .border(1.dp, if (active) accent else palette.border, chipShape)
                            .clickable { onSelectMood(mood) }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(mood, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (active) accentContrast else palette.textSecondary)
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
            item {
                Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accent)
                }
            }
        } else {
            items(filtered, key = { it.id }) { track ->
                StudioTrackRow(
                    track = track,
                    theme = theme,
                    isCurrent = currentTrack?.id == track.id,
                    isFavorite = favorites.any { it.id == track.id },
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(tracks, key = { "${title}_${it.id}" }) { track ->
                Column(
                    modifier = Modifier.width(124.dp).clickable { onPlayTrack(track) },
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TrackArtwork(
                        artworkUrl = track.artworkUrl,
                        accent = theme.accent,
                        elevated = palette.elevated,
                        modifier = Modifier.size(124.dp),
                        cornerRadius = theme.cornerRadiusDp,
                        iconSize = 32
                    )
                    Text(track.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, fontSize = 10.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    results: SearchResultsGroup?,
    theme: ResolvedTheme,
    currentTrack: Track?,
    favorites: List<Track>,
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

    // When user clicks the search bar again after searching, restore pre-search screen
    LaunchedEffect(isFocused) {
        if (isFocused && results != null) {
            onResetToPreSearch()
        }
    }

    val categories = listOf(
        "Lo-Fi & Beats" to Color(0xFF451A03),
        "Instrumental" to Color(0xFF1E293B),
        "Acoustic" to Color(0xFF14332A),
        "Deep Focus" to Color(0xFF1E3A5F),
        "Electronic" to Color(0xFF7C2D12),
        "Ambient" to Color(0xFF29211D)
    )

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("Search", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            interactionSource = interactionSource,
            placeholder = { Text("Search original songs, artists, or moods...", color = palette.textSecondary, fontSize = 13.sp) },
            singleLine = true,
            shape = RoundedCornerShape(if (theme.pillButtons) 24.dp else radius.dp),
            trailingIcon = {
                Row {
                    if (query.isNotBlank()) {
                        IconButton(onClick = {
                            onQueryChange("")
                            onResetToPreSearch()
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear", tint = palette.textSecondary)
                        }
                    }
                    IconButton(onClick = {
                        focusManager.clearFocus()
                        onSearch(query)
                    }) {
                        Icon(Icons.Default.Search, contentDescription = "Search", tint = accent)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accent)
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
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(categories) { (name, bg) ->
                    Box(
                        modifier = Modifier
                            .height(78.dp)
                            .clip(RoundedCornerShape(radius.dp))
                            .background(bg)
                            .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                            .clickable {
                                focusManager.clearFocus()
                                onQueryChange(name)
                                onSearch(name)
                            }
                            .padding(12.dp)
                    ) {
                        Text(name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color.White)
                    }
                }
            }
        } else {
            Spacer(Modifier.height(12.dp))
            val combined = results.originals + results.alternates
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (results.originals.isNotEmpty()) {
                    item {
                        Text("Original & Official Results", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = accent)
                    }
                    items(results.originals, key = { "orig_${it.id}" }) { track ->
                        StudioTrackRow(
                            track = track,
                            theme = theme,
                            isCurrent = currentTrack?.id == track.id,
                            isFavorite = favorites.any { it.id == track.id },
                            isDownloaded = downloads.containsKey(track.id),
                            downloadProgress = downloadProgressMap[track.id],
                            onClick = { onPlayTrack(track, combined) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onToggleDownload = { onToggleDownload(track) }
                        )
                    }
                }
                if (results.alternates.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(6.dp))
                        Text("Remixes, Covers & Live Versions", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textSecondary)
                    }
                    items(results.alternates, key = { "alt_${it.id}" }) { track ->
                        StudioTrackRow(
                            track = track,
                            theme = theme,
                            isCurrent = currentTrack?.id == track.id,
                            isFavorite = favorites.any { it.id == track.id },
                            isDownloaded = downloads.containsKey(track.id),
                            downloadProgress = downloadProgressMap[track.id],
                            onClick = { onPlayTrack(track, combined) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onToggleDownload = { onToggleDownload(track) }
                        )
                    }
                }
                if (combined.isEmpty()) {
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
    downloads: Map<String, DownloadedTrackEntry>,
    downloadProgressMap: Map<String, Float>,
    filter: String,
    sortBy: String,
    onSelectFilter: (String) -> Unit,
    onSelectSort: (String) -> Unit,
    theme: ResolvedTheme,
    currentTrack: Track?,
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

    val filters = listOf(
        "all" to "All",
        "liked" to "Liked Songs",
        "playlists" to "Playlists",
        "artists" to "Artists",
        "albums" to "Albums",
        "songs" to "Songs",
        "downloaded" to "Downloaded"
    )
    val sorts = listOf("recent" to "Recent", "title" to "Title", "artist" to "Artist", "duration" to "Duration")

    fun sortTracks(list: List<Track>): List<Track> = when (sortBy) {
        "title" -> list.sortedBy { it.title.lowercase() }
        "artist" -> list.sortedBy { it.artist.lowercase() }
        "duration" -> list.sortedByDescending { it.durationSeconds }
        else -> list
    }

    val allSavedSongs = remember(favorites, downloads, trendingTracks) {
        (favorites + downloads.values.map { it.track } + trendingTracks).distinctBy { it.id }
    }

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
                val sorted = sortTracks(favorites)
                items(sorted, key = { "liked_${it.id}" }) { track ->
                    StudioTrackRow(
                        track = track,
                        theme = theme,
                        isCurrent = currentTrack?.id == track.id,
                        isFavorite = true,
                        isDownloaded = downloads.containsKey(track.id),
                        downloadProgress = downloadProgressMap[track.id],
                        onClick = { onPlayTrack(track, sorted) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onToggleDownload = { onToggleDownload(track) }
                    )
                }
            }
            "downloaded" -> {
                val dlTracks = sortTracks(downloads.values.map { it.track })
                if (dlTracks.isEmpty()) {
                    item {
                        Text("No downloaded tracks yet. Tap the download icon on any song.", fontSize = 12.sp, color = palette.textSecondary)
                    }
                } else {
                    items(dlTracks, key = { "dl_${it.id}" }) { track ->
                        StudioTrackRow(
                            track = track,
                            theme = theme,
                            isCurrent = currentTrack?.id == track.id,
                            isFavorite = favorites.any { it.id == track.id },
                            isDownloaded = true,
                            downloadProgress = null,
                            onClick = { onPlayTrack(track, dlTracks) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onToggleDownload = { onToggleDownload(track) }
                        )
                    }
                }
            }
            "artists" -> {
                val artists = allSavedSongs.groupBy { it.artist }.entries.toList()
                items(artists, key = { "art_${it.key}" }) { (artistName, artistTracks) ->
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
                val albums = allSavedSongs.groupBy { it.genre.ifBlank { "Single" } }.entries.toList()
                items(albums, key = { "alb_${it.key}" }) { (albumName, albumTracks) ->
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
                val sorted = sortTracks(allSavedSongs)
                items(sorted, key = { "song_${it.id}" }) { track ->
                    StudioTrackRow(
                        track = track,
                        theme = theme,
                        isCurrent = currentTrack?.id == track.id,
                        isFavorite = favorites.any { it.id == track.id },
                        isDownloaded = downloads.containsKey(track.id),
                        downloadProgress = downloadProgressMap[track.id],
                        onClick = { onPlayTrack(track, sorted) },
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
    favorites: List<Track>,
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
        items(playlist.tracks, key = { it.id }) { track ->
            StudioTrackRow(
                track = track,
                theme = theme,
                isCurrent = currentTrack?.id == track.id,
                isFavorite = favorites.any { it.id == track.id },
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
private fun StudioMiniPlayer(
    track: Track,
    theme: ResolvedTheme,
    isPlaying: Boolean,
    isLoading: Boolean,
    isFavorite: Boolean,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    onClick: () -> Unit,
    onToggleDownload: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayPause: () -> Unit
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
            .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackArtwork(track.artworkUrl, accent, palette.surface, Modifier.size(40.dp), cornerRadius = (radius - 2).coerceAtLeast(4), iconSize = 18)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(track.title, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, fontSize = 11.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (downloadProgress != null) {
            CircularProgressIndicator(progress = { downloadProgress }, modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = accent)
        } else {
            IconButton(onClick = onToggleDownload, modifier = Modifier.size(32.dp)) {
                Icon(if (isDownloaded) Icons.Default.CheckCircle else Icons.Default.Download, null, tint = if (isDownloaded) accent else palette.textSecondary, modifier = Modifier.size(16.dp))
            }
        }
        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(32.dp)) {
            Icon(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if (isFavorite) accent else palette.textSecondary, modifier = Modifier.size(16.dp))
        }
        if (isLoading) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp).padding(4.dp), strokeWidth = 2.dp, color = accent)
        } else {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(if (theme.pillButtons) 17.dp else (radius - 2).coerceAtLeast(4).dp))
                    .background(accent)
                    .clickable(onClick = onPlayPause),
                contentAlignment = Alignment.Center
            ) {
                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = theme.accentContrast, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun NowPlayingScreen(
    track: Track,
    queue: List<Track>,
    theme: ResolvedTheme,
    playbackState: com.mymusic.shared.player.PlaybackState,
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
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onSelectQueueTrack: (Track) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit
) {
    val palette = theme.palette
    val accent = theme.accent
    val radius = theme.cornerRadiusDp
    val durationMs = playbackState.durationMs.takeIf { it > 0L } ?: (track.durationSeconds * 1000L).coerceAtLeast(1000L)
    val progress = (playbackState.currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.appBg)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallIconBox(Icons.Default.KeyboardArrowDown, palette.textPrimary, palette, radius, onClose)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("NOW PLAYING", fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                Text(if (isDownloaded) "Offline File" else "Audius Stream", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallIconBox(Icons.Default.Radio, Color(0xFF10B981), palette, radius, onOpenSession)
                SmallIconBox(Icons.AutoMirrored.Filled.PlaylistAdd, palette.textSecondary, palette, radius, onOpenAddToPlaylist)
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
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
                        .background(palette.surface)
                        .border(1.dp, palette.border, RoundedCornerShape(radius.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        Text("Queue (${queue.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.textPrimary, modifier = Modifier.padding(4.dp))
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
                else -> TrackArtwork(track.artworkUrl, accent, palette.elevated, Modifier.size(260.dp), cornerRadius = radius + 4, iconSize = 64)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, fontSize = 13.sp, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (downloadProgress != null) {
                        CircularProgressIndicator(progress = { downloadProgress }, modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = accent)
                    } else {
                        SmallIconBox(if (isDownloaded) Icons.Default.CheckCircle else Icons.Default.Download, if (isDownloaded) accent else palette.textSecondary, palette, radius, onToggleDownload)
                    }
                    SmallIconBox(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (isFavorite) accent else palette.textSecondary, palette, radius, onToggleFavorite)
                }
            }

            // Seek Slider
            Column {
                Slider(
                    value = progress,
                    onValueChange = { frac -> onSeekTo((frac * durationMs).toLong()) }
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatDurationSeconds((playbackState.currentPositionMs / 1000L).toInt()), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                    Text(formatDurationSeconds((durationMs / 1000L).toInt()), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = palette.textSecondary)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(Icons.Default.Shuffle, null, tint = if (isShuffle) accent else palette.textSecondary)
                }
                IconButton(onClick = onPrev) {
                    Icon(Icons.Default.SkipPrevious, null, tint = palette.textPrimary, modifier = Modifier.size(32.dp))
                }
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(if (theme.pillButtons) 29.dp else radius.dp))
                        .background(accent)
                        .clickable(onClick = onPlayPause),
                    contentAlignment = Alignment.Center
                ) {
                    if (playbackState.isLoading) {
                        CircularProgressIndicator(color = theme.accentContrast, modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                    } else {
                        Icon(if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = theme.accentContrast, modifier = Modifier.size(30.dp))
                    }
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Default.SkipNext, null, tint = palette.textPrimary, modifier = Modifier.size(32.dp))
                }
                IconButton(onClick = onToggleRepeat) {
                    Icon(if (repeatMode == "one") Icons.Default.RepeatOne else Icons.Default.Repeat, null, tint = if (repeatMode != "off") accent else palette.textSecondary)
                }
            }

            // SubView Switcher: Artwork | Lyrics | Queue
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("artwork" to "Artwork", "lyrics" to "Lyrics", "queue" to "Queue (${queue.size})").forEach { (id, label) ->
                    val active = subView == id
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(radius.dp))
                            .background(if (active) accent.copy(alpha = 0.16f) else palette.surface)
                            .border(1.dp, if (active) accent else palette.border, RoundedCornerShape(radius.dp))
                            .clickable { onSelectSubView(id) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (active) accent else palette.textSecondary)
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
