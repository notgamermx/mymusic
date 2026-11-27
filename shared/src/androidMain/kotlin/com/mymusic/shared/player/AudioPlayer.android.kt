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
        try {
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(url)
                setOnPreparedListener { mp ->
                    mp.start()
                    _state.value = PlaybackState(
                        isPlaying = true,
                        currentPositionMs = mp.currentPosition.toLong(),
                        durationMs = mp.duration.toLong().coerceAtLeast(0L)
                    )
                    startPositionTicker()
                }
                setOnCompletionListener {
                    positionJob?.cancel()
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        currentPositionMs = _state.value.durationMs
                    )
                }
                setOnErrorListener { _, what, extra ->
                    positionJob?.cancel()
                    _state.value = PlaybackState(error = "Playback error ($what, $extra)")
                    true
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            _state.value = PlaybackState(error = e.message ?: "Failed to start playback")
        }
    }

    private fun startPositionTicker() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (true) {
                delay(400)
                val mp = mediaPlayer ?: break
                try {
                    if (mp.isPlaying) {
                        _state.value = _state.value.copy(
                            currentPositionMs = mp.currentPosition.toLong(),
                            durationMs = mp.duration.toLong().coerceAtLeast(0L)
                        )
                    }
                } catch (_: Exception) {
                    break
                }
            }
        }
    }

    actual fun pause() {
        mediaPlayer?.takeIf { it.isPlaying }?.pause()
        positionJob?.cancel()
        _state.value = _state.value.copy(isPlaying = false)
    }

    actual fun resume() {
        mediaPlayer?.let {
            it.start()
            _state.value = _state.value.copy(isPlaying = true)
            startPositionTicker()
        }
    }

    actual fun seekTo(positionMs: Long) {
        mediaPlayer?.let {
            try {
                it.seekTo(positionMs.toInt())
                _state.value = _state.value.copy(currentPositionMs = positionMs)
            } catch (_: Exception) {
            }
        }
    }

    actual fun stop() {
        positionJob?.cancel()
        positionJob = null
        val mp = mediaPlayer
        mediaPlayer = null
        if (mp != null) {
            try {
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            } catch (_: Exception) {
            }
        }
        _state.value = PlaybackState()
    }

    actual fun release() {
        stop()
    }
}
