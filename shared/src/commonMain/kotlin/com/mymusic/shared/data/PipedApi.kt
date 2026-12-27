package com.mymusic.shared.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.Duration.Companion.minutes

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
    private val client = HttpClient {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
    }

    private data class CachedStream(val url: String, val cachedAt: TimeMark)

    private val cachedSearches = mutableMapOf<String, List<Track>>()
    private val cachedStreamUrls = mutableMapOf<String, CachedStream>()

    // Stream URLs can be signed and expire. Never retain them for the life of the app.
    private val streamCacheTtl = 3.minutes

    suspend fun searchMusic(query: String, limit: Int = 25): List<Track> {
        val key = query.trim().lowercase()
        if (key.isBlank()) return emptyList()
        cachedSearches[key]?.let { return it }

        val result = withFallback { baseUrl ->
            val response: PipedSearchResponse = client.get("$baseUrl/search") {
                parameter("q", query.trim())
                parameter("filter", "music_songs")
            }.body()
            response.items.mapNotNull { it.toTrackOrNull() }.take(limit)
        }

        if (result.isNotEmpty()) cachedSearches[key] = result
        return result
    }

    suspend fun resolveAudioStreamUrl(videoId: String, forceRefresh: Boolean = false): String {
        val id = videoId.removePrefix("yt_")
        require(id.isNotBlank()) { "YouTube video ID is missing" }

        if (!forceRefresh) {
            cachedStreamUrls[id]?.let { cached ->
                if (cached.cachedAt.elapsedNow() < streamCacheTtl) return cached.url
                cachedStreamUrls.remove(id)
            }
        } else {
            cachedStreamUrls.remove(id)
        }

        val resolved = try {
            withFallback { baseUrl ->
                val response: PipedStreamsResponse = client.get("$baseUrl/streams/$id").body()
                val best = response.audioStreams
                    .filter { it.url.isNotBlank() }
                    .sortedWith(
                        compareByDescending<PipedAudioStream> { it.mimeType.contains("audio/mp4", ignoreCase = true) }
                            .thenByDescending { it.bitrate }
                    )
                    .firstOrNull()
                best?.url ?: error("No audio stream found")
            }
        } catch (pipedError: Exception) {
            var lastError: Exception = pipedError
            var fallbackUrl: String? = null
            for (instance in invidiousInstances) {
                try {
                    val response: InvidiousVideoResponse =
                        client.get("$instance/api/v1/videos/$id").body()
                    val best = response.adaptiveFormats
                        .filter { it.url.isNotBlank() && it.type.contains("audio", ignoreCase = true) }
                        .maxByOrNull { it.bitrate }
                    if (best != null) {
                        fallbackUrl = best.url
                        break
                    }
                } catch (error: Exception) {
                    lastError = error
                }
            }
            fallbackUrl ?: throw lastError
        }

        cachedStreamUrls[id] = CachedStream(resolved, TimeSource.Monotonic.markNow())
        return resolved
    }

    fun invalidateStreamUrl(videoId: String) {
        cachedStreamUrls.remove(videoId.removePrefix("yt_"))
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
