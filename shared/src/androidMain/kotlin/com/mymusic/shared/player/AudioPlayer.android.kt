package com.mymusic.shared.player

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import okhttp3.Protocol
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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
import java.util.concurrent.TimeUnit

/**
 * Android playback backed by Media3 ExoPlayer with cross-protocol redirect support,
 * proper music audio attributes / audio focus, and automatic transient-error recovery.
 */
actual class AudioPlayer {
    private val _state = MutableStateFlow(PlaybackState())
    actual val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var exoPlayer: ExoPlayer? = null
    private var positionJob: Job? = null
    private var retryJob: Job? = null
    private var currentUrl: String? = null
    private var currentVolume: Float = 1f
    private var retryCount = 0

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val active = exoPlayer ?: return
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _state.value = _state.value.copy(
                        isLoading = true,
                        isPlaying = false,
                        isCompleted = false,
                        error = null
                    )
                }
                Player.STATE_READY -> {
                    retryCount = 0
                    _state.value = _state.value.copy(
                        isLoading = false,
                        isPlaying = active.isPlaying,
                        isCompleted = false,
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
                        isCompleted = true,
                        currentPositionMs = _state.value.durationMs
                    )
                }
                Player.STATE_IDLE -> {
                    if (currentUrl == null) _state.value = PlaybackState(volume = currentVolume)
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

    @OptIn(UnstableApi::class)
    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val context = AndroidAppContext.appContext.applicationContext
        val httpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .retryOnConnectionFailure(true)
            .build()
        val httpFactory = OkHttpDataSource.Factory(httpClient)
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .also { player ->
                player.setAudioAttributes(audioAttributes, true)
                player.volume = currentVolume
                player.addListener(listener)
                exoPlayer = player
            }
    }

    actual fun play(url: String) {
        if (url.isBlank()) {
            _state.value = PlaybackState(volume = currentVolume, error = "No playable stream URL was provided")
            return
        }
        retryJob?.cancel()
        positionJob?.cancel()
        retryCount = 0
        currentUrl = url
        _state.value = PlaybackState(isLoading = true, volume = currentVolume)

        try {
            val player = ensurePlayer()
            player.stop()
            player.clearMediaItems()
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
            player.playWhenReady = true
        } catch (error: Exception) {
            _state.value = PlaybackState(
                volume = currentVolume,
                error = error.message ?: "Failed to start playback"
            )
        }
    }

    private fun retryPlayback(error: PlaybackException) {
        val active = exoPlayer ?: return
        val url = currentUrl ?: run {
            _state.value = PlaybackState(volume = currentVolume, error = error.message ?: "Playback failed")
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
                if (resumePosition > 0L) {
                    active.setMediaItem(MediaItem.fromUri(url), resumePosition)
                } else {
                    active.setMediaItem(MediaItem.fromUri(url))
                }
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
        if (active.playbackState == Player.STATE_IDLE) {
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

    actual fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        currentVolume = clamped
        exoPlayer?.volume = clamped
        _state.value = _state.value.copy(volume = clamped)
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
        _state.value = PlaybackState(volume = currentVolume)
    }

    actual fun release() {
        stop()
        exoPlayer?.removeListener(listener)
        exoPlayer?.release()
        exoPlayer = null
        scope.cancel()
    }

    private companion object {
        const val MAX_RETRIES = 2
        const val RETRY_DELAY_MS = 1_000L
    }
}
