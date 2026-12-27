package com.mymusic.shared.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Android playback backed by Media3. A single player instance is reused and
 * recovered after transient network failures instead of leaving the app with
 * an unrecoverable MediaPlayer error state.
 */
actual class AudioPlayer {
    private val _state = MutableStateFlow(PlaybackState())
    actual val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var exoPlayer: ExoPlayer? = null
    private var positionJob: Job? = null
    private var retryJob: Job? = null
    private var currentUrl: String? = null
    private var retryCount = 0

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val active = exoPlayer ?: return
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _state.value = _state.value.copy(isLoading = true, isPlaying = false, error = null)
                }
                Player.STATE_READY -> {
                    retryCount = 0
                    _state.value = _state.value.copy(
                        isLoading = false,
                        isPlaying = active.isPlaying,
                        currentPositionMs = active.currentPosition.coerceAtLeast(0L),
                        durationMs = active.duration.takeIf { it >= 0L } ?: 0L,
                        error = null
                    )
                    startPositionTicker()
                }
                Player.STATE_ENDED -> {
                    positionJob?.cancel()
                    _state.value = _state.value.copy(
                        isLoading = false,
                        isPlaying = false,
                        currentPositionMs = _state.value.durationMs
                    )
                }
                Player.STATE_IDLE -> {
                    if (currentUrl == null) _state.value = PlaybackState()
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val active = exoPlayer ?: return
            _state.value = _state.value.copy(
                isPlaying = isPlaying,
                isLoading = active.playbackState == Player.STATE_BUFFERING,
                currentPositionMs = active.currentPosition.coerceAtLeast(0L),
                durationMs = active.duration.takeIf { it >= 0L } ?: _state.value.durationMs
            )
        }

        override fun onPlayerError(error: PlaybackException) {
            retryPlayback(error)
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val context = AppContextHolder.applicationContext
            ?: throw IllegalStateException("Android application context is unavailable")
        return ExoPlayer.Builder(context)
            .build()
            .also { player ->
                player.setAudioAttributes(AudioAttributes.DEFAULT, true)
                player.addListener(listener)
                exoPlayer = player
            }
    }

    actual fun play(url: String) {
        if (url.isBlank()) {
            _state.value = PlaybackState(error = "No playable stream URL was provided")
            return
        }
        retryJob?.cancel()
        positionJob?.cancel()
        retryCount = 0
        currentUrl = url
        _state.value = PlaybackState(isLoading = true)

        try {
            val player = ensurePlayer()
            player.stop()
            player.clearMediaItems()
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
            player.playWhenReady = true
        } catch (error: Exception) {
            _state.value = PlaybackState(error = error.message ?: "Failed to start playback")
        }
    }

    private fun retryPlayback(error: PlaybackException) {
        val active = exoPlayer ?: return
        val url = currentUrl ?: run {
            _state.value = PlaybackState(error = error.message ?: "Playback failed")
            return
        }

        if (retryCount >= MAX_RETRIES) {
            positionJob?.cancel()
            _state.value = _state.value.copy(
                isPlaying = false,
                isLoading = false,
                error = error.message ?: "Playback failed after retries"
            )
            return
        }

        retryCount += 1
        val attempt = retryCount
        val resumePosition = active.currentPosition.coerceAtLeast(0L)
        _state.value = _state.value.copy(isPlaying = false, isLoading = true, error = null)
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(RETRY_DELAY_MS * attempt)
            if (exoPlayer !== active || currentUrl != url) return@launch
            try {
                active.setMediaItem(MediaItem.fromUri(url), resumePosition)
                active.prepare()
                active.playWhenReady = true
            } catch (retryError: Exception) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    error = retryError.message ?: "Playback retry failed"
                )
            }
        }
    }

    private fun startPositionTicker() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (true) {
                delay(500)
                val active = exoPlayer ?: break
                if (active.playbackState == Player.STATE_READY) {
                    _state.value = _state.value.copy(
                        currentPositionMs = active.currentPosition.coerceAtLeast(0L),
                        durationMs = active.duration.takeIf { it >= 0L } ?: 0L,
                        isPlaying = active.isPlaying
                    )
                }
            }
        }
    }

    actual fun pause() {
        exoPlayer?.pause()
        _state.value = _state.value.copy(isPlaying = false)
    }

    actual fun resume() {
        val active = exoPlayer
        if (active == null) {
            currentUrl?.let(::play)
            return
        }
        if (active.playbackState == Player.STATE_ENDED) active.seekTo(0L)
        if (active.playbackState == Player.STATE_IDLE && currentUrl != null) {
            currentUrl?.let(::play)
            return
        }
        active.play()
    }

    actual fun seekTo(positionMs: Long) {
        val active = exoPlayer ?: return
        active.seekTo(positionMs.coerceAtLeast(0L))
        _state.value = _state.value.copy(currentPositionMs = positionMs.coerceAtLeast(0L))
    }

    actual fun stop() {
        retryJob?.cancel()
        retryJob = null
        positionJob?.cancel()
        positionJob = null
        retryCount = 0
        currentUrl = null
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        _state.value = PlaybackState()
    }

    actual fun release() {
        stop()
        exoPlayer?.removeListener(listener)
        exoPlayer?.release()
        exoPlayer = null
        scope.coroutineContext[Job]?.cancel()
    }

    private companion object {
        const val MAX_RETRIES = 2
        const val RETRY_DELAY_MS = 1_000L
    }
}

/**
 * Keeps the application context available without retaining an Activity.
 * The Android app initializes this from its Application/Activity entry point.
 */
internal object AppContextHolder {
    @Volatile
    var applicationContext: Context? = null
}
