package com.mymusic.shared.player

import android.content.ComponentName
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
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

/**
 * Android playback controller backed by Media3 MediaController + PlaybackService.
 * Keeps audio playing in the background and exposes track metadata and transport
 * controls to the Android notification shade, lock screen, and Bluetooth devices.
 */
actual class AudioPlayer {
    private val _state = MutableStateFlow(PlaybackState())
    actual val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var positionJob: Job? = null
    private var retryJob: Job? = null
    private var currentUrl: String? = null
    private var currentMetadata: PlaybackMetadata? = null
    private var pendingPlay: Pair<String, PlaybackMetadata?>? = null
    private var currentVolume: Float = 1f
    private var retryCount = 0

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val active = controller ?: return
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
            val active = controller ?: return
            _state.value = _state.value.copy(
                isPlaying = isPlaying,
                isLoading = active.playbackState == Player.STATE_BUFFERING,
                currentPositionMs = active.currentPosition.coerceAtLeast(0L),
                durationMs = active.duration.takeIf { it >= 0L } ?: _state.value.durationMs
            )
            if (isPlaying) startPositionTicker()
        }

        override fun onPlayerError(error: PlaybackException) {
            retryPlayback(error)
        }
    }

    init {
        ensureControllerConnected()
    }

    private fun ensureControllerConnected() {
        if (controller != null || controllerFuture != null) return
        val context = AndroidAppContext.appContext.applicationContext
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                val mediaController = future.get()
                controller = mediaController
                mediaController.addListener(listener)
                mediaController.volume = currentVolume

                val queued = pendingPlay
                if (queued != null) {
                    pendingPlay = null
                    startMediaItem(mediaController, queued.first, queued.second)
                } else {
                    syncStateFromController(mediaController)
                }
            } catch (e: Exception) {
                controllerFuture = null
                _state.value = _state.value.copy(
                    isLoading = false,
                    error = e.message ?: "Failed to connect to playback service"
                )
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun syncStateFromController(active: MediaController) {
        val stateCode = active.playbackState
        _state.value = _state.value.copy(
            isPlaying = active.isPlaying,
            isLoading = stateCode == Player.STATE_BUFFERING,
            isCompleted = stateCode == Player.STATE_ENDED,
            currentPositionMs = active.currentPosition.coerceAtLeast(0L),
            durationMs = active.duration.takeIf { it >= 0L } ?: 0L,
            volume = active.volume
        )
        if (stateCode == Player.STATE_READY) {
            startPositionTicker()
        }
    }

    private fun buildMediaItem(url: String, metadata: PlaybackMetadata?): MediaItem {
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(metadata?.title?.takeIf { it.isNotBlank() } ?: "MyMusic")
            .setArtist(metadata?.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist")
        metadata?.artworkUrl?.takeIf { it.isNotBlank() }?.let { art ->
            runCatching { metaBuilder.setArtworkUri(Uri.parse(art)) }
        }
        return MediaItem.Builder()
            .setMediaId(metadata?.trackId?.takeIf { it.isNotBlank() } ?: url)
            .setUri(url)
            .setMediaMetadata(metaBuilder.build())
            .build()
    }

    private fun startMediaItem(player: MediaController, url: String, metadata: PlaybackMetadata?) {
        try {
            player.stop()
            player.clearMediaItems()
            player.setMediaItem(buildMediaItem(url, metadata))
            player.prepare()
            player.playWhenReady = true
        } catch (error: Exception) {
            _state.value = PlaybackState(
                volume = currentVolume,
                error = error.message ?: "Failed to start playback"
            )
        }
    }

    actual fun play(url: String, metadata: PlaybackMetadata?) {
        if (url.isBlank()) {
            _state.value = PlaybackState(volume = currentVolume, error = "No playable stream URL was provided")
            return
        }
        retryJob?.cancel()
        positionJob?.cancel()
        retryCount = 0
        currentUrl = url
        currentMetadata = metadata
        _state.value = PlaybackState(isLoading = true, volume = currentVolume)

        val active = controller
        if (active != null) {
            pendingPlay = null
            startMediaItem(active, url, metadata)
        } else {
            pendingPlay = url to metadata
            ensureControllerConnected()
        }
    }

    actual fun setTransportCallbacks(onNext: (() -> Unit)?, onPrevious: (() -> Unit)?) {
        PlaybackServiceBridge.onSkipNext = onNext
        PlaybackServiceBridge.onSkipPrevious = onPrevious
    }

    private fun retryPlayback(error: PlaybackException) {
        val active = controller ?: return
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
        val metadata = currentMetadata
        _state.value = _state.value.copy(isPlaying = false, isLoading = true, error = null)
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(RETRY_DELAY_MS * attempt)
            if (controller !== active || currentUrl != url) return@launch
            try {
                val item = buildMediaItem(url, metadata)
                if (resumePosition > 0L) {
                    active.setMediaItem(item, resumePosition)
                } else {
                    active.setMediaItem(item)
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
                val active = controller ?: break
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
        controller?.pause()
        _state.value = _state.value.copy(isPlaying = false)
    }

    actual fun resume() {
        val active = controller
        if (active == null) {
            currentUrl?.let { play(it, currentMetadata) }
            return
        }
        if (active.playbackState == Player.STATE_ENDED) active.seekTo(0L)
        if (active.playbackState == Player.STATE_IDLE) {
            currentUrl?.let { play(it, currentMetadata) }
            return
        }
        active.play()
    }

    actual fun seekTo(positionMs: Long) {
        val active = controller ?: return
        active.seekTo(positionMs.coerceAtLeast(0L))
        _state.value = _state.value.copy(currentPositionMs = positionMs.coerceAtLeast(0L))
    }

    actual fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        currentVolume = clamped
        controller?.volume = clamped
        _state.value = _state.value.copy(volume = clamped)
    }

    actual fun stop() {
        pendingPlay = null
        retryJob?.cancel()
        retryJob = null
        positionJob?.cancel()
        positionJob = null
        retryCount = 0
        currentUrl = null
        currentMetadata = null
        controller?.stop()
        controller?.clearMediaItems()
        _state.value = PlaybackState(volume = currentVolume)
    }

    /**
     * Detaches this UI controller without stopping PlaybackService so music
     * keeps playing in the background when the Activity is closed or recreated.
     */
    actual fun release() {
        pendingPlay = null
        retryJob?.cancel()
        retryJob = null
        positionJob?.cancel()
        positionJob = null
        PlaybackServiceBridge.onSkipNext = null
        PlaybackServiceBridge.onSkipPrevious = null
        controller?.removeListener(listener)
        controller = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        scope.cancel()
    }

    private companion object {
        const val MAX_RETRIES = 2
        const val RETRY_DELAY_MS = 1_000L
    }
}
