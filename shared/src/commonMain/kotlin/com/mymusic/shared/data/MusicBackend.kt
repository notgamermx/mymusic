package com.mymusic.shared.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class AudioQualityTier(val label: String) {
    LOW("LOW"),
    NORMAL("NORMAL"),
    HIGH("HIGH"),
    LOSSLESS("LOSSLESS");

    companion object {
        fun fromPreferences(audioQuality: String, dataSaver: Boolean): AudioQualityTier {
            if (dataSaver) return LOW
            return when (audioQuality.trim().lowercase()) {
                "low" -> LOW
                "normal" -> NORMAL
                "high" -> HIGH
                else -> LOSSLESS
            }
        }
    }
}

/**
 * Common music provider contract separating the Compose UI and playback controller
 * from individual music backends (YouTube, Spotify, Audius, etc.).
 */
interface MusicBackend {
    val id: String
    val displayName: String

    suspend fun search(query: String, limit: Int = 30): List<Track>
    suspend fun getTrending(limit: Int = 30): List<Track> = emptyList()
    suspend fun resolveStreamUrl(
        track: Track,
        forceRefresh: Boolean = false,
        quality: AudioQualityTier = AudioQualityTier.LOSSLESS
    ): String
    fun invalidateStreamUrl(trackId: String) {}
    fun close() {}
}

/**
 * Optional native engine hook (e.g. a future Librespot / Rust / JNI bridge) for
 * direct Spotify streaming when native libraries and Spotify credentials are configured.
 */
interface SpotifyAudioEngine {
    val isAvailable: Boolean
    suspend fun resolveNativeStreamUrl(spotifyTrackId: String): String?
}

/**
 * YouTube Music backend powered by concurrent Piped + Invidious mirror racing
 * with short-TTL stream caching.
 */
class YouTubeBackend(
    private val api: PipedApi = PipedApi()
) : MusicBackend {
    override val id: String = "youtube"
    override val displayName: String = "YouTube Music"

    override suspend fun search(query: String, limit: Int): List<Track> =
        api.searchMusic(query, limit)

    override suspend fun getTrending(limit: Int): List<Track> =
        api.getTrendingMusic().take(limit)

    override suspend fun resolveStreamUrl(
        track: Track,
        forceRefresh: Boolean,
        quality: AudioQualityTier
    ): String = api.resolveAudioStreamUrl(track.id, forceRefresh, quality)

    override fun invalidateStreamUrl(trackId: String) {
        api.invalidateStreamUrl(trackId)
    }

    override fun close() {
        api.close()
    }
}

/**
 * Audius backend for indie catalog discovery and direct MP3 streaming.
 */
class AudiusBackend(
    private val api: AudiusApi = AudiusApi()
) : MusicBackend {
    override val id: String = "audius"
    override val displayName: String = "Audius"

    override suspend fun search(query: String, limit: Int): List<Track> =
        api.searchTracks(query, limit)

    override suspend fun getTrending(limit: Int): List<Track> =
        api.getTrendingTracks(limit)

    override suspend fun resolveStreamUrl(
        track: Track,
        forceRefresh: Boolean,
        quality: AudioQualityTier
    ): String = track.streamUrl

    override fun close() {
        api.close()
    }
}

@Serializable
internal data class SpotifyOEmbedResponse(
    val title: String = "",
    @SerialName("author_name") val authorName: String = "",
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null
)

/**
 * Spotify backend that resolves Spotify track URLs / URIs via Spotify's public oEmbed
 * metadata endpoint and plays audio through either an optional native [SpotifyAudioEngine]
 * (e.g. Librespot/JNI) or seamlessly via [fallbackPlaybackBackend] (YouTube Music).
 */
class SpotifyBackend(
    private val fallbackPlaybackBackend: MusicBackend,
    private val nativeEngine: SpotifyAudioEngine? = null
) : MusicBackend {
    override val id: String = "spotify"
    override val displayName: String = "Spotify"

    private val client = HttpClient {
        expectSuccess = true
        install(HttpTimeout) {
            connectTimeoutMillis = 4_000L
            requestTimeoutMillis = 6_000L
            socketTimeoutMillis = 5_000L
        }
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
    }

    fun extractSpotifyTrackId(input: String): String? {
        val trimmed = input.trim()
        URL_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        URI_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    fun isSpotifyLink(input: String): Boolean = extractSpotifyTrackId(input) != null

    override suspend fun search(query: String, limit: Int): List<Track> {
        val trackId = extractSpotifyTrackId(query) ?: return fallbackPlaybackBackend.search(query, limit)
        val canonicalUrl = "https://open.spotify.com/track/$trackId"
        val meta = runCatching {
            client.get("https://open.spotify.com/oembed") {
                parameter("url", canonicalUrl)
            }.body<SpotifyOEmbedResponse>()
        }.getOrNull() ?: return emptyList()

        val cleanTitle = meta.title.trim()
        val cleanArtist = meta.authorName.trim()
        if (cleanTitle.isBlank()) return emptyList()

        val lookupQuery = listOf(cleanTitle, cleanArtist).filter { it.isNotBlank() }.joinToString(" ")
        val matched = runCatching { fallbackPlaybackBackend.search(lookupQuery, limit = 5) }.getOrDefault(emptyList())
        val bestMatch = matched.firstOrNull()

        return if (bestMatch != null) {
            listOf(
                bestMatch.copy(
                    title = cleanTitle,
                    artist = cleanArtist.ifBlank { bestMatch.artist },
                    artworkUrl = meta.thumbnailUrl ?: bestMatch.artworkUrl,
                    genre = ""
                )
            ) + matched.drop(1)
        } else {
            listOf(
                Track(
                    id = "sp_$trackId",
                    title = cleanTitle,
                    artist = cleanArtist.ifBlank { "Unknown Artist" },
                    durationSeconds = 0,
                    genre = "",
                    artworkUrl = meta.thumbnailUrl,
                    streamUrl = "",
                    provider = "spotify"
                )
            )
        }
    }

    override suspend fun resolveStreamUrl(
        track: Track,
        forceRefresh: Boolean,
        quality: AudioQualityTier
    ): String {
        val spotifyId = track.id.removePrefix("sp_")
        if (nativeEngine?.isAvailable == true) {
            nativeEngine.resolveNativeStreamUrl(spotifyId)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val query = listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ")
        val fallbackTrack = fallbackPlaybackBackend.search(query, limit = 3).firstOrNull()
            ?: throw IllegalStateException("Could not find a playable stream for \"${track.title}\"")
        return fallbackPlaybackBackend.resolveStreamUrl(fallbackTrack, forceRefresh, quality)
    }

    override fun close() {
        client.close()
    }

    companion object {
        private val URL_REGEX = Regex("https?://open\\.spotify\\.com/(?:intl-[a-z-]+/)?track/([A-Za-z0-9]+)")
        private val URI_REGEX = Regex("spotify:track:([A-Za-z0-9]+)")
    }
}
