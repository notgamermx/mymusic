package com.mymusic.shared.player

import javazoom.jl.player.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

actual class AudioPlayer {
    private val _state = MutableStateFlow(PlaybackState())
    actual val state: StateFlow<PlaybackState> = _state.asStateFlow()

    @Volatile
    private var jlayerPlayer: Player? = null
    private var playThread: Thread? = null

    actual fun play(url: String) {
        stop()
        _state.value = PlaybackState(isLoading = true)
        playThread = thread(isDaemon = true) {
            try {
                val inputStream = if (url.startsWith("http", ignoreCase = true)) {
                    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        connectTimeout = 10_000
                        readTimeout = 15_000
                    }
                    BufferedInputStream(connection.inputStream)
                } else {
                    BufferedInputStream(FileInputStream(File(url)))
                }
                inputStream.use { input ->
                    val player = Player(input)
                    jlayerPlayer = player
                    _state.value = PlaybackState(isPlaying = true)
                    player.play()
                    _state.value = PlaybackState(isPlaying = false)
                }
            } catch (e: Exception) {
                if (!Thread.currentThread().isInterrupted) {
                    _state.value = PlaybackState(error = e.message ?: "Playback failed")
                }
            }
        }
    }

    actual fun pause() {
        stop()
    }

    actual fun resume() {
        // Basic JLayer stream does not support mid-stream resume
    }

    actual fun seekTo(positionMs: Long) {
        // Basic JLayer stream does not support seeking
    }

    actual fun stop() {
        try {
            jlayerPlayer?.close()
        } catch (_: Exception) {
        }
        jlayerPlayer = null
        playThread?.interrupt()
        playThread = null
        _state.value = PlaybackState()
    }

    actual fun release() {
        stop()
    }
}
