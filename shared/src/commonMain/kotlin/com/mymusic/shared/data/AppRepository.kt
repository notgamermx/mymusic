package com.mymusic.shared.data

import androidx.compose.runtime.Immutable
import com.mymusic.shared.platform.PlatformServices
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class AppThemeStyle(val id: String, val label: String, val description: String) {
    DEFAULT("default", "Default (AURA Studio)", "Studio Slate & Amber Gold precision interface"),
    YOUTUBE_MUSIC("ytm", "YouTube Music", "Pure dark #030303 with crisp crimson & pill navigation"),
    SPOTIFY("spotify", "Spotify", "Charcoal #121212 with vibrant green #1DB954 accents"),
    AMAZON_MUSIC("amazon", "Amazon Music", "Deep navy #0A111A with electric cyan #00A8E1 highlights")
}

@Immutable
@Serializable
data class AppPreferences(
    val themeStyleId: String = AppThemeStyle.DEFAULT.id,
    val surfaceId: String = "slate",
    val accentId: String = "amber",
    val cornerRadiusDp: Int = 10,
    val compactRows: Boolean = false,
    val autoUpdatesEnabled: Boolean = true,
    val audioQuality: String = "Lossless",
    val crossfadeSec: Float = 6f,
    val gapless: Boolean = true,
    val normalizeVolume: Boolean = true,
    val dataSaver: Boolean = false,
    val allowExplicit: Boolean = true,
    val lyricsTargetLangCode: String = ""
)

@Immutable
@Serializable
data class AppPlaylist(
    val id: String,
    val name: String,
    val description: String,
    val tracks: List<Track> = emptyList()
)

@Immutable
@Serializable
data class DownloadedTrackEntry(
    val track: Track,
    val localPath: String
)

class AppRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun loadPreferences(): AppPreferences =
        decodeOrDefault("preferences", AppPreferences())

    fun savePreferences(prefs: AppPreferences) {
        PlatformServices.writeText("preferences", json.encodeToString(prefs))
    }

    fun loadLikedSongs(): List<Track> =
        decodeOrDefault("liked_songs", emptyList())

    fun saveLikedSongs(tracks: List<Track>) {
        PlatformServices.writeText("liked_songs", json.encodeToString(tracks))
    }

    fun loadPlaylists(): List<AppPlaylist> =
        decodeOrDefault(
            "playlists",
            listOf(
                AppPlaylist("p1", "Studio Late Night", "Warm analog synths & architectural beats."),
                AppPlaylist("p2", "Deep Focus", "Minimalist textures for sustained concentration.")
            )
        )

    fun savePlaylists(playlists: List<AppPlaylist>) {
        PlatformServices.writeText("playlists", json.encodeToString(playlists))
    }

    fun loadListeningHistory(): List<Track> =
        decodeOrDefault("listening_history", emptyList())

    fun saveListeningHistory(tracks: List<Track>) {
        PlatformServices.writeText("listening_history", json.encodeToString(tracks.take(50)))
    }

    fun loadSearchHistory(): List<String> =
        decodeOrDefault("search_history", listOf("Lo-Fi", "Electronic", "Acoustic", "Focus"))

    fun saveSearchHistory(terms: List<String>) {
        PlatformServices.writeText("search_history", json.encodeToString(terms.take(10)))
    }

    fun loadDownloads(): Map<String, DownloadedTrackEntry> {
        val raw: Map<String, DownloadedTrackEntry> = decodeOrDefault("downloads", emptyMap())
        return raw.filterValues { PlatformServices.localFileExists(it.localPath) }
    }

    fun saveDownloads(downloads: Map<String, DownloadedTrackEntry>) {
        PlatformServices.writeText("downloads", json.encodeToString(downloads))
    }

    private inline fun <reified T> decodeOrDefault(key: String, default: T): T {
        val raw = PlatformServices.readText(key) ?: return default
        return try {
            json.decodeFromString<T>(raw)
        } catch (_: Exception) {
            default
        }
    }
}
