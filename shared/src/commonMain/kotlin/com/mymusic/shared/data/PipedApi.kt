package com.mymusic.shared.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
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
    val bitrate: String = "0"
)

class PipedApi {
    private val instances = listOf(
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee",
        "https://pipedapi.leptons.xyz",
        "https://pipedapi.kavin.rocks"
    )
    private val audiusFallback = AudiusApi()
    private var cachedTrending: List<Track>? = null
    private val cachedSearches = mutableMapOf<String, List<Track>>()
    private val cachedStreamUrls = mutableMapOf<String, String>()

    private val client = HttpClient {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
    }

    suspend fun getTrendingMusic(): List<Track> {
        cachedTrending?.let { if (it.isNotEmpty()) return it }
        val result = searchMusic("top hits music")
        if (result.isNotEmpty()) cachedTrending = result
        return result
    }

    suspend fun searchMusic(query: String): List<Track> {
        val key = query.trim().lowercase()
        if (key.isBlank()) return emptyList()
        cachedSearches[key]?.let { return it }
        val result = try {
            withFallback { baseUrl ->
                val response: PipedSearchResponse = client.get("$baseUrl/search") {
                    parameter("q", query)
                    parameter("filter", "music_songs")
                }.body()
                response.items.mapNotNull { it.toTrackOrNull() }
            }
        } catch (_: Exception) {
            audiusFallback.searchTracks(query, 25)
        }
        if (result.isNotEmpty()) cachedSearches[key] = result
        return result
    }

    suspend fun resolveAudioStreamUrl(videoId: String): String {
        cachedStreamUrls[videoId]?.let { return it }
        val resolved = try {
            withFallback { baseUrl ->
                val response: PipedStreamsResponse = client.get("$baseUrl/streams/$videoId").body()
                val best = response.audioStreams
                    .filter { it.url.isNotBlank() && it.mimeType.contains("mp4", ignoreCase = true) }
                    .maxByOrNull { it.bitrate }
                    ?: response.audioStreams.firstOrNull { it.url.isNotBlank() }
                best?.url ?: error("No audio stream found")
            }
        } catch (_: Exception) {
            val invidiousInstances = listOf(
                "https://inv.nadeko.net",
                "https://invidious.nerdvpn.de",
                "https://yt.artemislena.eu"
            )
            var lastErr: Exception? = null
            for (inv in invidiousInstances) {
                try {
                    val res: InvidiousVideoResponse = client.get("$inv/api/v1/videos/$videoId").body()
                    val best = res.adaptiveFormats
                        .filter { it.url.isNotBlank() && it.type.contains("audio/mp4", ignoreCase = true) }
                        .maxByOrNull { it.bitrate.toIntOrNull() ?: 0 }
                        ?: res.adaptiveFormats.firstOrNull { it.url.isNotBlank() && it.type.contains("audio", ignoreCase = true) }
                    if (best != null) return best.url
                } catch (e: Exception) {
                    lastErr = e
                }
            }
            throw lastErr ?: IllegalStateException("No audio stream available")
        }
        cachedStreamUrls[videoId] = resolved
        return resolved
    }

    private suspend fun <T> withFallback(block: suspend (String) -> T): T {
        var lastError: Exception? = null
        for (instance in instances) {
            try {
                return block(instance)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("All Piped instances failed")
    }

    private fun PipedStreamItem.toTrackOrNull(): Track? {
        val videoId = url.substringAfter("v=", "").substringBefore("&")
        if (videoId.isBlank()) return null
        return Track(
            id = videoId,
            title = title,
            artist = uploaderName,
            durationSeconds = duration,
            genre = "YouTube Music",
            artworkUrl = thumbnail,
            streamUrl = "" // Resolved on-demand via resolveAudioStreamUrl(id)
        )
    }
}
