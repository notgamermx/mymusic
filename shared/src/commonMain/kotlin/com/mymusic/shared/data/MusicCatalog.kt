package com.mymusic.shared.data

/**
 * Facade over [MusicBackend] providers (YouTube Music, Spotify link matcher, Audius)
 * with resilient multi-candidate stream resolution and cross-provider failover.
 */
class MusicCatalog(
    val audius: AudiusApi = AudiusApi(),
    val youtubeMusic: PipedApi = PipedApi(),
    val youtubeBackend: YouTubeBackend = YouTubeBackend(youtubeMusic),
    val audiusBackend: AudiusBackend = AudiusBackend(audius),
    val spotifyBackend: SpotifyBackend = SpotifyBackend(fallbackPlaybackBackend = youtubeBackend)
) {
    private val backendsByProvider: Map<String, MusicBackend> = mapOf(
        youtubeBackend.id to youtubeBackend,
        audiusBackend.id to audiusBackend,
        spotifyBackend.id to spotifyBackend
    )

    suspend fun searchTracks(query: String, limit: Int = 35): SearchResultsGroup {
        val tracks = if (spotifyBackend.isSpotifyLink(query)) {
            spotifyBackend.search(query, limit)
        } else {
            runCatching { youtubeBackend.search(query, limit) }
                .getOrElse { emptyList() }
                .ifEmpty { runCatching { audiusBackend.search(query, limit) }.getOrDefault(emptyList()) }
        }
        return SearchResultsGroup(
            originals = emptyList(),
            alternates = emptyList(),
            youtubeMusic = tracks
        )
    }

    suspend fun getTrendingTracks(limit: Int = 30): List<Track> =
        runCatching { audiusBackend.getTrending(limit) }
            .getOrElse { emptyList() }
            .ifEmpty { runCatching { youtubeBackend.getTrending(limit) }.getOrDefault(emptyList()) }

    suspend fun resolveStreamUrl(
        track: Track,
        forceRefresh: Boolean = false,
        quality: AudioQualityTier = AudioQualityTier.LOSSLESS
    ): String {
        val backend = backendsByProvider[track.provider] ?: audiusBackend
        return backend.resolveStreamUrl(track, forceRefresh, quality)
    }

    suspend fun resolveStreamCandidates(
        track: Track,
        forceRefresh: Boolean = false,
        quality: AudioQualityTier = AudioQualityTier.LOSSLESS,
        excludedUrls: Set<String> = emptySet()
    ): List<ResolvedAudioStream> {
        val backend = backendsByProvider[track.provider] ?: audiusBackend
        val primary = runCatching {
            backend.resolveStreamCandidates(track, forceRefresh, quality, excludedUrls)
        }.getOrDefault(emptyList())

        if (primary.isNotEmpty()) return primary
        return resolveCrossProviderFallback(track, quality, excludedUrls)
    }

    /**
     * When every mirror of a track's primary provider fails to deliver a playable stream,
     * searches the alternate provider (YouTube <-> Audius) by title + artist and resolves it.
     */
    suspend fun resolveCrossProviderFallback(
        track: Track,
        quality: AudioQualityTier = AudioQualityTier.LOSSLESS,
        excludedUrls: Set<String> = emptySet()
    ): List<ResolvedAudioStream> {
        val fallbackBackend = if (track.provider == audiusBackend.id) youtubeBackend else audiusBackend
        val query = listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (query.isBlank()) return emptyList()
        val match = runCatching { fallbackBackend.search(query, limit = 3).firstOrNull() }.getOrNull()
            ?: return emptyList()
        return runCatching {
            fallbackBackend.resolveStreamCandidates(match, forceRefresh = true, quality = quality, excludedUrls = excludedUrls)
        }.getOrDefault(emptyList())
    }

    fun reportStreamFailure(track: Track, stream: ResolvedAudioStream) {
        backendsByProvider[track.provider]?.reportStreamFailure(track.id, stream.url, stream.mirrorHost)
        // Also inform alternate backend in case a cross-provider fallback URL failed
        audiusBackend.reportStreamFailure(track.id, stream.url, stream.mirrorHost)
        youtubeBackend.reportStreamFailure(track.id, stream.url, stream.mirrorHost)
    }

    fun invalidateStreamUrl(track: Track) {
        backendsByProvider[track.provider]?.invalidateStreamUrl(track.id)
    }

    fun close() {
        youtubeBackend.close()
        audiusBackend.close()
        spotifyBackend.close()
    }
}
