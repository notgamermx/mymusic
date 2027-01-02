package com.mymusic.shared.data

import com.mymusic.shared.player.isRealLosslessFormat
import com.mymusic.shared.ui.resolveAppTheme
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicBackendTest {
    private class FakeBackend(
        override val id: String = "youtube",
        override val displayName: String = "Fake YouTube",
        private val searchResults: List<Track> = emptyList(),
        private val resolvedUrl: String = "https://stream.example/audio.m4a"
    ) : MusicBackend {
        override suspend fun search(query: String, limit: Int): List<Track> = searchResults.take(limit)
        override suspend fun resolveStreamUrl(
            track: Track,
            forceRefresh: Boolean,
            quality: AudioQualityTier
        ): String = resolvedUrl
    }

    @Test
    fun selectsLosslessAndQualityTiersCorrectly() {
        val streams = listOf(
            AudioStreamCandidate("https://cdn/low.m4a", "audio/mp4", 64_000L),
            AudioStreamCandidate("https://cdn/mid.m4a", "audio/mp4", 128_000L),
            AudioStreamCandidate("https://cdn/high.webm", "audio/webm; codecs=\"opus\"", 160_000L),
            AudioStreamCandidate("https://cdn/master.flac", "audio/flac", 950_000L)
        )
        assertEquals("https://cdn/master.flac", selectBestAudioUrl(streams, AudioQualityTier.LOSSLESS))
        assertEquals("https://cdn/low.m4a", selectBestAudioUrl(streams, AudioQualityTier.LOW))
        assertEquals("https://cdn/mid.m4a", selectBestAudioUrl(streams, AudioQualityTier.NORMAL))
        assertEquals("https://cdn/master.flac", selectBestAudioUrl(streams, AudioQualityTier.HIGH))

        val lossyOnly = streams.filterNot { it.mimeType.contains("flac") }
        assertEquals("https://cdn/high.webm", selectBestAudioUrl(lossyOnly, AudioQualityTier.LOSSLESS))
    }

    @Test
    fun detectsOnlyRealLosslessFormats() {
        assertTrue(isRealLosslessFormat(mimeType = "audio/flac"))
        assertTrue(isRealLosslessFormat(mimeType = "audio/wav"))
        assertTrue(isRealLosslessFormat(mimeType = "audio/alac"))
        assertTrue(isRealLosslessFormat(mimeType = "audio/raw", codec = "pcm"))
        assertTrue(isRealLosslessFormat(urlOrPath = "/storage/song.flac"))
        assertTrue(isRealLosslessFormat(urlOrPath = "https://cdn.example/master.wav?token=123"))

        assertFalse(isRealLosslessFormat(mimeType = "audio/mpeg"))
        assertFalse(isRealLosslessFormat(mimeType = "audio/mp4; codecs=\"mp4a.40.2\""))
        assertFalse(isRealLosslessFormat(mimeType = "audio/webm; codecs=\"opus\""))
        assertFalse(isRealLosslessFormat(mimeType = "audio/ogg; codecs=\"vorbis\""))
        assertFalse(isRealLosslessFormat(urlOrPath = "https://cdn.example/track.m4a"))
        assertFalse(isRealLosslessFormat(urlOrPath = "https://cdn.example/track.mp3"))
    }

    @Test
    fun ranksCandidatesExcludingFailedUrlsAndPrioritizesProxiedStreams() {
        val streams = listOf(
            AudioStreamCandidate("https://direct/high.m4a", "audio/mp4; codecs=\"mp4a.40.2\"", 256_000L, isProxied = false),
            AudioStreamCandidate("https://proxy/mid.m4a", "audio/mp4; codecs=\"mp4a.40.2\"", 128_000L, isProxied = true),
            AudioStreamCandidate("https://proxy/high.webm", "audio/webm; codecs=\"opus\"", 160_000L, isProxied = true)
        )
        val ranked = rankAudioCandidates(streams, AudioQualityTier.LOSSLESS)
        assertEquals(listOf("https://proxy/high.webm", "https://proxy/mid.m4a", "https://direct/high.m4a"), ranked.map { it.url })
        assertTrue(ranked.none { it.isLossless })

        val afterFailure = rankAudioCandidates(streams, AudioQualityTier.LOSSLESS, excludedUrls = setOf("https://proxy/high.webm"))
        assertEquals("https://proxy/mid.m4a", afterFailure.first().url)
    }

    @Test
    fun resolvesOledBlackAndGlassyThemes() {
        val oled = resolveAppTheme(AppThemeStyle.OLED_BLACK.id, "true_black")
        assertEquals(AppThemeStyle.OLED_BLACK, oled.style)
        assertFalse(oled.isGlassy)

        val glassy = resolveAppTheme(AppThemeStyle.GLASSY.id, "frosted_glass")
        assertEquals(AppThemeStyle.GLASSY, glassy.style)
        assertTrue(glassy.isGlassy)
    }

    @Test
    fun extractsSpotifyTrackIdsFromUrlsAndUris() {
        val backend = SpotifyBackend(fallbackPlaybackBackend = FakeBackend())
        try {
            assertEquals(
                "4cOdK2wGLETKBW3PvgPWqT",
                backend.extractSpotifyTrackId("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT?si=abc123")
            )
            assertEquals(
                "4cOdK2wGLETKBW3PvgPWqT",
                backend.extractSpotifyTrackId("https://open.spotify.com/intl-es/track/4cOdK2wGLETKBW3PvgPWqT")
            )
            assertEquals(
                "4cOdK2wGLETKBW3PvgPWqT",
                backend.extractSpotifyTrackId("spotify:track:4cOdK2wGLETKBW3PvgPWqT")
            )
            assertTrue(backend.isSpotifyLink("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT"))
            assertFalse(backend.isSpotifyLink("daft punk around the world"))
            assertNull(backend.extractSpotifyTrackId("daft punk around the world"))
        } finally {
            backend.close()
        }
    }

    @Test
    fun resolvesViaNativeEngineWhenAvailableOrFallsBackToYouTube() = runBlocking {
        val fallbackTrack = Track(
            id = "yt_dQw4w9WgXcQ",
            title = "Never Gonna Give You Up",
            artist = "Rick Astley",
            durationSeconds = 213,
            genre = "Pop",
            artworkUrl = null,
            streamUrl = "",
            provider = "youtube"
        )
        val spotifyTrack = Track(
            id = "sp_4cOdK2wGLETKBW3PvgPWqT",
            title = "Never Gonna Give You Up",
            artist = "Rick Astley",
            durationSeconds = 213,
            genre = "Spotify",
            artworkUrl = null,
            streamUrl = "",
            provider = "spotify"
        )

        val fallbackOnly = SpotifyBackend(
            fallbackPlaybackBackend = FakeBackend(
                searchResults = listOf(fallbackTrack),
                resolvedUrl = "https://youtube.fallback/stream.m4a"
            )
        )
        try {
            assertEquals("https://youtube.fallback/stream.m4a", fallbackOnly.resolveStreamUrl(spotifyTrack))
        } finally {
            fallbackOnly.close()
        }

        val withNativeEngine = SpotifyBackend(
            fallbackPlaybackBackend = FakeBackend(searchResults = listOf(fallbackTrack)),
            nativeEngine = object : SpotifyAudioEngine {
                override val isAvailable: Boolean = true
                override suspend fun resolveNativeStreamUrl(spotifyTrackId: String): String =
                    "librespot://$spotifyTrackId"
            }
        )
        try {
            assertEquals("librespot://4cOdK2wGLETKBW3PvgPWqT", withNativeEngine.resolveStreamUrl(spotifyTrack))
        } finally {
            withNativeEngine.close()
        }
    }
}
