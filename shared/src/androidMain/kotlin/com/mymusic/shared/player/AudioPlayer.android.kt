package com.mymusic.shared.player

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.mymusic.shared.platform.AndroidAppContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

actual class AudioPlayer {
    private val _state = MutableStateFlow(PlaybackState())
    actual val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var positionJob: Job? = null

    private fun getPlayer(): ExoPlayer {
        player?.let { return it }
        val created = ExoPlayer.Builder(AndroidAppContext.appContext).build()
        created.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (player !== created) return
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        _state.value = _state.value.copy(isLoading = true, isPlaying = false)
                    }
                    Player.STATE_READY -> {
                        _state.value = _state.value.copy(
                            isLoading = false,
                            currentPositionMs = created.currentPosition.coerceAtLeast(0L),
                            durationMs = created.duration.takeIf { it > 0L } ?: 0L
                        )
                    }
                    Player.STATE_ENDED -> {
                        positionJob?.cancel()
                        _state.value = _state.value.copy(
                            isPlaying = false,
                            isLoading = false,
                            currentPositionMs = created.duration.coerceAtLeast(0L)
                        )
                    }
                    Player.STATE_IDLE -> {
                        if (_state.value.isLoading) {
                            _state.value = _state.value.copy(isLoading = false)
                        }
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (player !== created) return
                _state.value = _state.value.copy(
                    isPlaying = isPlaying,
                    isLoading = created.playbackState == Player.STATE_BUFFERING,
                    currentPositionMs = created.currentPosition.coerceAtLeast(0L),
                    durationMs = created.duration.takeIf { it > 0L } ?: _state.value.durationMs
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                if (player !== created) return
                positionJob?.cancel()
                _state.value = _state.value.copy(
                    isPlaying = false,
                    isLoading = false,
                    error = error.message ?: error.errorCodeName
                )
            }
        })
        player = created
        return created
    }

    actual fun play(url: String) {
        if (url.isBlank()) {
            _state.value = PlaybackState(error = "Playback URL is empty")
            return
        }
        val exoPlayer = getPlayer()
        stop()
        _state.value = PlaybackState(isLoading = true)
        try {
            exoPlayer.setMediaItem(MediaItem.fromUri(url))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            startPositionTicker()
        } catch (error: Exception) {
            _state.value = PlaybackState(error = error.message ?: "Failed to start playback")
        }
    }

    private fun startPositionTicker() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (true) {
                delay(400)
                val activePlayer = player ?: break
                if (activePlayer.playbackState == Player.STATE_READY) {
                    _state.value = _state.value.copy(
                        isPlaying = activePlayer.isPlaying,
                        currentPositionMs = activePlayer.currentPosition.coerceAtLeast(0L),
                        durationMs = activePlayer.duration.takeIf { it > 0L } ?: 0L
                    )
                }
            }
        }
    }

    actual fun pause() {
        player?.pause()
    }

    actual fun resume() {
        val activePlayer = player ?: return
        if (activePlayer.mediaItemCount > 0) activePlayer.play()
    }

    actual fun seekTo(positionMs: Long) {
        player?.seekTo(positionMs.coerceAtLeast(0L))
    }

    actual fun stop() {
        positionJob?.cancel()
        positionJob = null
        player?.run {
            stop()
            clearMediaItems()
        }
        _state.value = PlaybackState()
    }

    actual fun release() {
        stop()
        player?.release()
        player = null
        scope.cancel()
    }
}
