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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class AudioQualityTier(val label: String, val displayLabel: String) {
    LOW("LOW", "Low"),
    NORMAL("NORMAL", "Normal"),
    HIGH("HIGH", "High"),
    LOSSLESS("LOSSLESS", "Lossless FLAC");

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

@Immutable
data class ResolvedAudioStream(
    val url: String,
    val mimeType: String = "",
    val bitrate: Long = 0L,
    val isLossless: Boolean = false,
    val codecLabel: String = "",
    val mirrorHost: String? = null
)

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

    suspend fun resolveStreamCandidates(
        track: Track,
        forceRefresh: Boolean = false,
        quality: AudioQualityTier = AudioQualityTier.LOSSLESS,
        excludedUrls: Set<String> = emptySet()
    ): List<ResolvedAudioStream> {
        val url = resolveStreamUrl(track, forceRefresh, quality)
        if (url.isBlank() || url in excludedUrls) return emptyList()
        return listOf(
            ResolvedAudioStream(
                url = url,
                isLossless = isRealLosslessFormat(urlOrPath = url)
            )
        )
    }

    fun reportStreamFailure(trackId: String, failedUrl: String, mirrorHost: String? = null) {
        invalidateStreamUrl(trackId)
    }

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
 * YouTube Music backend powered by concurrent InnerTube + Piped + Invidious mirror racing
 * with short-TTL stream caching and multi-candidate failover.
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

    override suspend fun resolveStreamCandidates(
        track: Track,
        forceRefresh: Boolean,
        quality: AudioQualityTier,
        excludedUrls: Set<String>
    ): List<ResolvedAudioStream> =
        api.resolveAudioStreamCandidates(track.id, forceRefresh, quality, excludedUrls)

    override fun reportStreamFailure(trackId: String, failedUrl: String, mirrorHost: String?) {
        api.reportStreamFailure(trackId, failedUrl, mirrorHost)
    }

    override fun invalidateStreamUrl(trackId: String) {
        api.invalidateStreamUrl(trackId)
    }

    override fun close() {
        api.close()
    }
}

/**
 * Audius backend for indie catalog discovery and multi-node failover streaming.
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
    ): String = resolveStreamCandidates(track, forceRefresh, quality).firstOrNull()?.url ?: track.streamUrl

    override suspend fun resolveStreamCandidates(
        track: Track,
        forceRefresh: Boolean,
        quality: AudioQualityTier,
        excludedUrls: Set<String>
    ): List<ResolvedAudioStream> = api.resolveStreamCandidates(track, excludedUrls)

    override fun reportStreamFailure(trackId: String, failedUrl: String, mirrorHost: String?) {
        api.reportStreamFailure(failedUrl, mirrorHost)
    }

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
 * or seamlessly via [fallbackPlaybackBackend] (YouTube Music).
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
            connectTimeoutMillis = 5_000L
            requestTimeoutMillis = 8_000L
            socketTimeoutMillis = 6_000L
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

    override suspend fun resolveStreamCandidates(
        track: Track,
        forceRefresh: Boolean,
        quality: AudioQualityTier,
        excludedUrls: Set<String>
    ): List<ResolvedAudioStream> {
        val spotifyId = track.id.removePrefix("sp_")
        if (nativeEngine?.isAvailable == true) {
            nativeEngine.resolveNativeStreamUrl(spotifyId)
                ?.takeIf { it.isNotBlank() && it !in excludedUrls }
                ?.let { url ->
                    return listOf(ResolvedAudioStream(url = url, isLossless = isRealLosslessFormat(urlOrPath = url)))
                }
        }
        val query = listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ")
        val fallbackTrack = fallbackPlaybackBackend.search(query, limit = 3).firstOrNull()
            ?: throw IllegalStateException("Could not find a playable stream for \"${track.title}\"")
        return fallbackPlaybackBackend.resolveStreamCandidates(fallbackTrack, forceRefresh, quality, excludedUrls)
    }

    override fun close() {
        client.close()
    }

    companion object {
        private val URL_REGEX = Regex("https?://open\\.spotify\\.com/(?:intl-[a-z-]+/)?track/([A-Za-z0-9]+)")
        private val URI_REGEX = Regex("spotify:track:([A-Za-z0-9]+)")
    }
}
