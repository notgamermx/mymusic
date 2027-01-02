package com.mymusic.shared.data

import androidx.compose.runtime.Immutable
import com.mymusic.shared.player.isRealLosslessFormat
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
    private val appName = "MyMusic"
    private val discoveryRacer = InstanceRacer(
        instances = listOf(
            "https://discoveryprovider.audius.co",
            "https://discoveryprovider2.audius.co",
            "https://discoveryprovider3.audius.co",
            "https://audius-discovery-1.cultur3stake.com",
            "https://dn1.monophonic.digital"
        ),
        cooldownMillis = 90_000L,
        hedgeDelayMillis = 600L
    )

    private val client = HttpClient {
        expectSuccess = true
        install(HttpTimeout) {
            connectTimeoutMillis = 8_000L
            requestTimeoutMillis = 12_000L
            socketTimeoutMillis = 10_000L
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
        val tracks = discoveryRacer.execute { host ->
            val response: AudiusTracksResponse = client.get("$host/v1/tracks/trending") {
                parameter("app_name", appName)
                parameter("limit", limit)
            }.body()
            val mapped = response.data.map { it.toTrack(host) }
            if (mapped.isEmpty()) error("Empty Audius trending response")
            mapped
        }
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

        val all = discoveryRacer.execute { host ->
            val response: AudiusTracksResponse = client.get("$host/v1/tracks/search") {
                parameter("query", cleanQuery)
                parameter("app_name", appName)
                parameter("limit", limit)
            }.body()
            response.data.map { it.toTrack(host) }
        }
        val (alternates, originals) = all.partition { isAlternateVersion(it.title) }

        val sortedOriginals = originals.sortedByDescending { relevanceScore(it, cleanQuery, isOriginal = true) }
        val sortedAlternates = alternates.sortedByDescending { relevanceScore(it, cleanQuery, isOriginal = false) }

        val grouped = SearchResultsGroup(sortedOriginals, sortedAlternates)
        if (all.isNotEmpty()) searchCache[cacheKey] = grouped
        return grouped
    }

    /**
     * Builds an ordered failover list of Audius stream URLs across healthy discovery hosts
     * so if one discovery/content node returns 404/500/timeout, playback switches immediately.
     */
    fun resolveStreamCandidates(
        track: Track,
        excludedUrls: Set<String> = emptySet()
    ): List<ResolvedAudioStream> {
        val rawId = track.id.trim()
        val urls = buildList {
            if (track.streamUrl.isNotBlank()) {
                val host = extractHost(track.streamUrl)
                add(track.streamUrl to host)
            }
            if (rawId.isNotBlank() && !rawId.startsWith("yt_") && !rawId.startsWith("sp_")) {
                discoveryRacer.healthyInstances().forEach { host ->
                    add("$host/v1/tracks/$rawId/stream?app_name=$appName" to host)
                }
            }
        }
            .distinctBy { it.first }
            .filterNot { it.first in excludedUrls }

        return urls.map { (url, host) ->
            ResolvedAudioStream(
                url = url,
                mimeType = "audio/mpeg",
                bitrate = 320_000L,
                isLossless = isRealLosslessFormat(mimeType = "audio/mpeg", urlOrPath = url),
                codecLabel = "MP3",
                mirrorHost = host
            )
        }
    }

    fun reportStreamFailure(failedUrl: String, mirrorHost: String? = null) {
        val host = mirrorHost ?: extractHost(failedUrl)
        if (!host.isNullOrBlank()) {
            discoveryRacer.reportFailure(host)
        }
    }

    private fun extractHost(url: String): String? {
        val idx = url.indexOf("/v1/")
        return if (idx > 0) url.substring(0, idx) else null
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

    private fun AudiusTrackDto.toTrack(host: String): Track = Track(
        id = id,
        title = title,
        artist = user?.name ?: "Unknown Artist",
        durationSeconds = duration,
        genre = genre.orEmpty(),
        artworkUrl = artwork?.medium ?: artwork?.small,
        streamUrl = "$host/v1/tracks/$id/stream?app_name=$appName"
    )
}
