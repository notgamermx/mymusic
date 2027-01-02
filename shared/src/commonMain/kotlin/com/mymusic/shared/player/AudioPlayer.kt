package com.mymusic.shared.player

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.StateFlow

@Immutable
data class PlaybackMetadata(
    val trackId: String = "",
    val title: String = "",
    val artist: String = "",
    val artworkUrl: String? = null
)

@Immutable
data class PlaybackState(
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val isCompleted: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 1f,
    val error: String? = null,
    val isLosslessStream: Boolean = false,
    val audioFormatLabel: String? = null
)

/**
 * Returns true ONLY when the stream's actual MIME type, codec string, or file path
 * corresponds to a genuine lossless audio format (FLAC, ALAC, WAV, AIFF, PCM, APE, WavPack).
 * Lossy codecs (MP3, AAC/M4A, Opus, Vorbis, WebM, OGG) always return false.
 */
fun isRealLosslessFormat(mimeType: String? = null, codec: String? = null, urlOrPath: String? = null): Boolean {
    val combined = listOfNotNull(mimeType, codec).joinToString(" ").lowercase()
    if (combined.isNotBlank()) {
        // Explicit lossy codecs are never lossless even if wrapped in unusual containers
        if (combined.contains("mp4a") ||
            combined.contains("aac") ||
            combined.contains("opus") ||
            combined.contains("vorbis") ||
            combined.contains("mp3") ||
            combined.contains("mpeg") ||
            combined.contains("webm")
        ) {
            return false
        }
        if (combined.contains("flac") ||
            combined.contains("alac") ||
            combined.contains("audio/wav") ||
            combined.contains("audio/x-wav") ||
            combined.contains("audio/wave") ||
            combined.contains("audio/raw") ||
            combined.contains("audio/pcm") ||
            combined.contains("audio/l16") ||
            combined.contains("audio/l24") ||
            combined.contains("audio/aiff") ||
            combined.contains("audio/x-aiff") ||
            combined.contains("pcm") ||
            combined.contains("wavpack") ||
            combined.contains("audio/ape")
        ) {
            return true
        }
    }

    val cleanPath = urlOrPath.orEmpty().substringBefore('?').substringBefore('#').lowercase()
    return cleanPath.endsWith(".flac") ||
        cleanPath.endsWith(".wav") ||
        cleanPath.endsWith(".wave") ||
        cleanPath.endsWith(".alac") ||
        cleanPath.endsWith(".aiff") ||
        cleanPath.endsWith(".aif") ||
        cleanPath.endsWith(".wv") ||
        cleanPath.endsWith(".ape")
}

expect class AudioPlayer() {
    val state: StateFlow<PlaybackState>
    fun play(url: String, metadata: PlaybackMetadata? = null)
    fun setTransportCallbacks(onNext: (() -> Unit)?, onPrevious: (() -> Unit)?)
    fun pause()
    fun resume()
    fun seekTo(positionMs: Long)
    fun setVolume(volume: Float)
    fun stop()
    fun release()
}
