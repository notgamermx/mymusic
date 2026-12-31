package com.mymusic.shared.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class PipedSearchResponse(
    val items: List<PipedStreamItem> = emptyList()
)

@Serializable
internal data class PipedStreamItem(
    val url: String = "",
    val title: String = "Unknown Title",
    val uploaderName: String = "Unknown Artist",
    val thumbnail: String? = null,
    val duration: Int = 0
)

@Serializable
internal data class PipedStreamsResponse(
    val audioStreams: List<PipedAudioStream> = emptyList()
)

@Serializable
internal data class PipedAudioStream(
    val url: String = "",
    val mimeType: String = "",
    val bitrate: Int = 0
)

@Serializable
internal data class InvidiousVideoResponse(
    val adaptiveFormats: List<InvidiousFormat> = emptyList()
)

@Serializable
internal data class InvidiousFormat(
    val url: String = "",
    val type: String = "",
    val bitrate: Long = 0L
)

/**
 * YouTube-compatible catalogue and stream resolver backed by public Piped /
 * Invidious instances. These instances are community-operated and may be
 * unavailable; callers should treat this provider as optional.
 */
class PipedApi {
    private val instances = listOf(
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee",
        "https://pipedapi.leptons.xyz",
        "https://pipedapi.kavin.rocks"
    )
    private val invidiousInstances = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://yt.artemislena.eu"
    )
    private val streamUrlCache = StreamUrlCache(ttlMillis = 90_000L)
    private val cachedSearches = mutableMapOf<Pair<String, Int>, List<Track>>()
    private var cachedTrending: List<Track>? = null
    private val client = HttpClient {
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

    suspend fun getTrendingMusic(): List<Track> {
        cachedTrending?.takeIf { it.isNotEmpty() }?.let { return it }
        return searchMusic("top hits music").also {
            if (it.isNotEmpty()) cachedTrending = it
        }
    }

    suspend fun searchMusic(query: String, limit: Int = 25): List<Track> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()
        val key = cleanQuery.lowercase() to limit
        cachedSearches[key]?.let { return it }

        val result = withFallback { baseUrl ->
            val response: PipedSearchResponse = client.get("$baseUrl/search") {
                parameter("q", cleanQuery)
                parameter("filter", "music_songs")
            }.body()
            response.items.mapNotNull { it.toTrackOrNull() }.take(limit)
        }

        if (result.isNotEmpty()) cachedSearches[key] = result
        return result
    }

    /**
     * Resolve immediately before playback. The short TTL deliberately avoids
     * retaining signed URLs across app restarts or long listening sessions.
     */
    suspend fun resolveAudioStreamUrl(trackId: String, forceRefresh: Boolean = false): String {
        val videoId = trackId.removePrefix("yt_")
        require(videoId.isNotBlank()) { "A YouTube video ID is required" }
        if (!forceRefresh) streamUrlCache.get(videoId)?.let { return it }

        var lastError: Exception? = null
        var resolved: String? = null

        try {
            resolved = withFallback { baseUrl ->
                val response: PipedStreamsResponse =
                    client.get("$baseUrl/streams/$videoId").body()
                response.audioStreams
                    .filter { it.url.isNotBlank() && it.mimeType.contains("audio", ignoreCase = true) }
                    .maxWithOrNull(
                        compareBy<PipedAudioStream> { it.mimeType.contains("audio/mp4", ignoreCase = true) }
                            .thenBy { it.bitrate }
                    )
                    ?.url
                    ?: error("No audio stream found")
            }
        } catch (error: Exception) {
            lastError = error
        }

        if (resolved == null) {
            for (instance in invidiousInstances) {
                try {
                    val response: InvidiousVideoResponse =
                        client.get("$instance/api/v1/videos/$videoId").body()
                    resolved = response.adaptiveFormats
                        .filter { it.url.isNotBlank() && it.type.contains("audio", ignoreCase = true) }
                        .maxByOrNull { it.bitrate }
                        ?.url
                    if (resolved != null) break
                } catch (error: Exception) {
                    lastError = error
                }
            }
        }

        val streamUrl = resolved ?: throw lastError
            ?: IllegalStateException("No YouTube audio stream is currently available")
        streamUrlCache.put(videoId, streamUrl)
        return streamUrl
    }

    fun invalidateStreamUrl(videoId: String) {
        streamUrlCache.invalidate(videoId.removePrefix("yt_"))
    }

    private suspend fun <T> withFallback(block: suspend (String) -> T): T {
        var lastError: Exception? = null
        for (instance in instances) {
            try {
                return block(instance)
            } catch (error: Exception) {
                lastError = error
            }
        }
        throw lastError ?: IllegalStateException("All Piped instances failed")
    }

    private fun PipedStreamItem.toTrackOrNull(): Track? {
        val videoId = Regex("(?:v=|youtu\\.be/)([A-Za-z0-9_-]{11})")
            .find(url)?.groupValues?.getOrNull(1)
            ?: url.substringAfterLast("/").takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
            ?: return null

        return Track(
            id = "yt_$videoId",
            title = title,
            artist = uploaderName,
            durationSeconds = duration,
            genre = "YouTube Music",
            artworkUrl = thumbnail,
            streamUrl = "",
            provider = "youtube"
        )
    }
}
