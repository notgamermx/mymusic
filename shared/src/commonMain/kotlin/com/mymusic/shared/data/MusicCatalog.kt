package com.mymusic.shared.data

/**
 * Facade over [MusicBackend] providers (YouTube Music, Spotify link matcher, Audius)
 * so the Compose UI never talks directly to provider-specific HTTP APIs.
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
            youtubeBackend.search(query, limit)
        }
        return SearchResultsGroup(
            originals = emptyList(),
            alternates = emptyList(),
            youtubeMusic = tracks
        )
    }

    suspend fun getTrendingTracks(limit: Int = 30): List<Track> =
        audiusBackend.getTrending(limit)

    suspend fun resolveStreamUrl(
        track: Track,
        forceRefresh: Boolean = false,
        quality: AudioQualityTier = AudioQualityTier.LOSSLESS
    ): String {
        val backend = backendsByProvider[track.provider] ?: audiusBackend
        return backend.resolveStreamUrl(track, forceRefresh, quality)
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
