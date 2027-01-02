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
    val error: String? = null
)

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
