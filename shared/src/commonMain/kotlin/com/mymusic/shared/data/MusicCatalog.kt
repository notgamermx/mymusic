package com.mymusic.shared.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Searches providers independently so one unavailable public endpoint does not
 * hide results from the other provider.
 */
class MusicCatalog(
    private val audius: AudiusApi,
    private val youtubeMusic: PipedApi
) {
    suspend fun searchTracks(query: String, limit: Int = 35): SearchResultsGroup = coroutineScope {
        val audiusSearch = async { runCatching { audius.searchTracksRanked(query, limit) } }
        val youtubeSearch = async { runCatching { youtubeMusic.searchMusic(query) } }

        val audiusResult = audiusSearch.await()
        val youtubeResult = youtubeSearch.await()
        if (audiusResult.isFailure && youtubeResult.isFailure) {
            throw audiusResult.exceptionOrNull()
                ?: youtubeResult.exceptionOrNull()
                ?: IllegalStateException("All music providers failed")
        }

        val audiusTracks = audiusResult.getOrNull() ?: SearchResultsGroup(emptyList(), emptyList())
        audiusTracks.copy(youtubeMusic = youtubeResult.getOrDefault(emptyList()))
    }
}
