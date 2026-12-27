package com.mymusic.shared.player

import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

actual class AudioPlayer {
    private val _state = MutableStateFlow(PlaybackState())
    actual val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var positionJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main)

    actual fun play(url: String) {
        stop()
        _state.value = PlaybackState(isLoading = true)

        val player = MediaPlayer()
        mediaPlayer = player

        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            player.setDataSource(url)
            player.setOnPreparedListener { preparedPlayer ->
                // Ignore callbacks from a player that has already been replaced.
                if (mediaPlayer !== preparedPlayer) {
                    safelyRelease(preparedPlayer)
                    return@setOnPreparedListener
                }

                try {
                    preparedPlayer.start()
                    _state.value = PlaybackState(
                        isPlaying = true,
                        currentPositionMs = preparedPlayer.currentPosition.toLong(),
                        durationMs = preparedPlayer.duration.toLong().coerceAtLeast(0L)
                    )
                    startPositionTicker()
                } catch (e: Exception) {
                    handlePlaybackFailure(preparedPlayer, e.message ?: "Failed to start playback")
                }
            }
            player.setOnCompletionListener { completedPlayer ->
                if (mediaPlayer === completedPlayer) {
                    positionJob?.cancel()
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        isLoading = false,
                        currentPositionMs = _state.value.durationMs
                    )
                }
            }
            player.setOnErrorListener { failedPlayer, what, extra ->
                handlePlaybackFailure(failedPlayer, "Playback error ($what, $extra)")
                true
            }
            player.prepareAsync()
        } catch (e: Exception) {
            handlePlaybackFailure(player, e.message ?: "Failed to prepare playback")
        }
    }

    private fun startPositionTicker() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (true) {
                delay(400)
                val player = mediaPlayer ?: break
                try {
                    if (player.isPlaying) {
                        _state.value = _state.value.copy(
                            currentPositionMs = player.currentPosition.toLong(),
                            durationMs = player.duration.toLong().coerceAtLeast(0L)
                        )
                    }
                } catch (e: Exception) {
                    handlePlaybackFailure(player, e.message ?: "Playback position update failed")
                    break
                }
            }
        }
    }

    private fun handlePlaybackFailure(player: MediaPlayer, message: String) {
        if (mediaPlayer !== player) {
            safelyRelease(player)
            return
        }

        positionJob?.cancel()
        positionJob = null
        mediaPlayer = null
        safelyRelease(player)

        // Reset the position so the UI retries the track from its source URL
        // instead of calling start() on a MediaPlayer in the Error state.
        _state.value = PlaybackState(error = message)
    }

    private fun safelyRelease(player: MediaPlayer) {
        try {
            player.release()
        } catch (_: Exception) {
            // The player may already have been released by the platform.
        }
    }

    actual fun pause() {
        val player = mediaPlayer ?: return
        try {
            if (player.isPlaying) player.pause()
            positionJob?.cancel()
            _state.value = _state.value.copy(isPlaying = false)
        } catch (e: Exception) {
            handlePlaybackFailure(player, e.message ?: "Failed to pause playback")
        }
    }

    actual fun resume() {
        val player = mediaPlayer ?: return
        try {
            player.start()
            _state.value = _state.value.copy(isPlaying = true, error = null)
            startPositionTicker()
        } catch (e: Exception) {
            handlePlaybackFailure(player, e.message ?: "Failed to resume playback")
        }
    }

    actual fun seekTo(positionMs: Long) {
        val player = mediaPlayer ?: return
        try {
            player.seekTo(positionMs.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            _state.value = _state.value.copy(currentPositionMs = positionMs.coerceAtLeast(0L))
        } catch (e: Exception) {
            handlePlaybackFailure(player, e.message ?: "Failed to seek")
        }
    }

    actual fun stop() {
        positionJob?.cancel()
        positionJob = null

        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) safelyRelease(player)

        _state.value = PlaybackState()
    }

    actual fun release() {
        stop()
    }
}
