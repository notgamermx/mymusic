package com.mymusic.shared.data

import androidx.compose.runtime.Immutable
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

@Immutable
data class SearchResultsGroup(
    val originals: List<Track>,
    val alternates: List<Track>,
    val youtubeMusic: List<Track> = emptyList()
)

class AudiusApi {
    private val baseUrl = "https://discoveryprovider.audius.co/v1"
    private val appName = "MyMusic"

    private val client = HttpClient {
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000L
            requestTimeoutMillis = 15_000L
            socketTimeoutMillis = 15_000L
        }
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
    }

    fun close() {
        client.close()
    }

    private var cachedTrending: List<Track>? = null
    private val searchCache = mutableMapOf<String, SearchResultsGroup>()

    suspend fun getTrendingTracks(limit: Int = 30): List<Track> {
        cachedTrending?.let { if (it.isNotEmpty()) return it }
        val response: AudiusTracksResponse = client.get("$baseUrl/tracks/trending") {
            parameter("app_name", appName)
            parameter("limit", limit)
        }.body()
        val tracks = response.data.map { it.toTrack() }
        if (tracks.isNotEmpty()) cachedTrending = tracks
        return tracks
    }

    suspend fun searchTracks(query: String, limit: Int = 30): List<Track> {
        val grouped = searchTracksRanked(query, limit)
        return grouped.originals + grouped.alternates
    }

    suspend fun searchTracksRanked(query: String, limit: Int = 35): SearchResultsGroup {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return SearchResultsGroup(emptyList(), emptyList())
        val cacheKey = cleanQuery.lowercase()
        searchCache[cacheKey]?.let { return it }

        val response: AudiusTracksResponse = client.get("$baseUrl/tracks/search") {
            parameter("query", cleanQuery)
            parameter("app_name", appName)
            parameter("limit", limit)
        }.body()

        val all = response.data.map { it.toTrack() }
        val (alternates, originals) = all.partition { isAlternateVersion(it.title) }

        val sortedOriginals = originals.sortedByDescending { relevanceScore(it, cleanQuery, isOriginal = true) }
        val sortedAlternates = alternates.sortedByDescending { relevanceScore(it, cleanQuery, isOriginal = false) }

        val grouped = SearchResultsGroup(sortedOriginals, sortedAlternates)
        if (all.isNotEmpty()) searchCache[cacheKey] = grouped
        return grouped
    }

    private fun isAlternateVersion(title: String): Boolean {
        val lower = title.lowercase()
        val markers = listOf(
            "remix", "rmx", "cover", "live", "bootleg", "flip",
            "edit)", " edit", "mashup", "nightcore", "slowed", "sped up", "rework", "vip mix", "acoustic version"
        )
        return markers.any { lower.contains(it) }
    }

    private fun relevanceScore(track: Track, query: String, isOriginal: Boolean): Int {
        val q = query.lowercase()
        val title = track.title.lowercase()
        val artist = track.artist.lowercase()
        var score = if (isOriginal) 100 else 0
        if (title == q) score += 80
        else if (title.startsWith(q)) score += 50
        else if (title.contains(q)) score += 30
        if (artist.contains(q)) score += 25
        if (title.contains("official")) score += 15
        if (track.artworkUrl != null) score += 5
        return score
    }

    private fun AudiusTrackDto.toTrack(): Track = Track(
        id = id,
        title = title,
        artist = user?.name ?: "Unknown Artist",
        durationSeconds = duration,
        genre = genre.orEmpty(),
        artworkUrl = artwork?.medium ?: artwork?.small,
        streamUrl = "$baseUrl/tracks/$id/stream?app_name=$appName"
    )
}
