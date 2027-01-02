package com.mymusic.shared.data

import androidx.compose.runtime.Immutable
import com.mymusic.shared.platform.PlatformServices
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class AppThemeStyle(val id: String, val label: String, val description: String) {
    OLED_BLACK("oled_black", "OLED Black", "Pure #000000 black with crisp white controls"),
    GLASSY("glassy", "Glassy", "Frosted translucent glass surfaces with ambient glow"),
    DEFAULT("default", "Studio Slate", "Balanced dark studio surfaces with custom palette"),
    YOUTUBE_MUSIC("ytm", "YouTube Music", "Pure dark #030303 with crimson accents"),
    SPOTIFY("spotify", "Spotify", "Charcoal #121212 with emerald green accents"),
    AMAZON_MUSIC("amazon", "Amazon Music", "Deep navy #0A111A with electric cyan highlights")
}

@Immutable
@Serializable
data class AppPreferences(
    val themeStyleId: String = AppThemeStyle.OLED_BLACK.id,
    val surfaceId: String = "true_black",
    val accentId: String = "white",
    val cornerRadiusDp: Int = 12,
    val compactRows: Boolean = false,
    val autoUpdatesEnabled: Boolean = false,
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

@Immutable
@Serializable
data class RecentSearchEntry(
    val query: String,
    val subtitle: String = "",
    val artworkUrl: String? = null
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
                AppPlaylist("p2", "Deep Focus", "Minimalist textures for sustained concentration."),
                AppPlaylist("p3", "Chill Beats & Lo-Fi", "Relaxed lo-fi instrumentals and late-night grooves.")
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

    fun loadSearchHistory(): List<RecentSearchEntry> {
        val raw = PlatformServices.readText("search_history") ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<RecentSearchEntry>>(raw)
        }.getOrElse {
            // Backward compatibility with previously saved List<String>
            runCatching {
                json.decodeFromString<List<String>>(raw).map { RecentSearchEntry(query = it) }
            }.getOrDefault(emptyList())
        }
    }

    fun saveSearchHistory(entries: List<RecentSearchEntry>) {
        PlatformServices.writeText("search_history", json.encodeToString(entries.take(10)))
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
