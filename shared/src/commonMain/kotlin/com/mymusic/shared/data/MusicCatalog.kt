package com.mymusic.shared.data

/**
 * Keeps YouTube Music as the in-app search provider. Spotify is opened through
 * its official search URL from the search screen instead of being treated as
 * an in-app playable or downloadable source.
 */
class MusicCatalog(
    private val audius: AudiusApi,
    private val youtubeMusic: PipedApi
) {
    suspend fun searchTracks(query: String, limit: Int = 35): SearchResultsGroup {
        return SearchResultsGroup(
            originals = emptyList(),
            alternates = emptyList(),
            youtubeMusic = youtubeMusic.searchMusic(query, limit)
        )
    }
}
