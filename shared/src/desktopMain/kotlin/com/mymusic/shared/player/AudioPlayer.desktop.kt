package com.mymusic.shared.player

import javazoom.jl.decoder.Bitstream
import javazoom.jl.decoder.Decoder
import javazoom.jl.decoder.SampleBuffer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.atomic.AtomicLong
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.FloatControl
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread
import kotlin.math.log10

/**
 * Desktop MP3 audio player built on JLayer's Bitstream/Decoder + javax.sound.sampled.SourceDataLine.
 *
 * Key fixes over javazoom.jl.player.Player:
 * - Manually follows all HTTP 3xx redirects including 307 Temporary Redirect and 308 Permanent Redirect
 *   (Java's HttpURLConnection stops on 307, which previously caused Audius streams to play silence).
 * - Supports true pause/resume, live position tracking, seeking, volume control, and completion events.
 * - Reports explicit errors when a stream returns non-2xx HTTP status, unsupported format, or 0 frames.
 */
actual class AudioPlayer {
    private val _state = MutableStateFlow(PlaybackState())
    actual val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val generation = AtomicLong(0L)
    private val pauseLock = Object()

    @Volatile
    private var currentUrl: String? = null

    @Volatile
    private var isPaused: Boolean = false

    @Volatile
    private var currentVolume: Float = 1f

    @Volatile
    private var activeLine: SourceDataLine? = null

    @Volatile
    private var playThread: Thread? = null

    actual fun play(url: String, metadata: PlaybackMetadata?) {
        if (url.isBlank()) {
            _state.value = PlaybackState(volume = currentVolume, error = "No playable stream URL was provided")
            return
        }
        startPlayback(url = url, startPositionMs = 0L)
    }

    actual fun setTransportCallbacks(onNext: (() -> Unit)?, onPrevious: (() -> Unit)?) {
        // Desktop player currently controls transport directly from the UI.
    }

    private fun startPlayback(url: String, startPositionMs: Long) {
        val gen = generation.incrementAndGet()
        stopActiveThreadAndLine()

        currentUrl = url
        isPaused = false
        val previousDurationMs = _state.value.durationMs.takeIf { startPositionMs > 0L } ?: 0L
        _state.value = PlaybackState(
            isLoading = true,
            currentPositionMs = startPositionMs.coerceAtLeast(0L),
            durationMs = previousDurationMs,
            volume = currentVolume
        )

        playThread = thread(isDaemon = true, name = "MyMusic-DesktopAudio-$gen") {
            var connection: HttpURLConnection? = null
            var inputStream: InputStream? = null
            var bitstream: Bitstream? = null
            var line: SourceDataLine? = null

            try {
                val opened = openStream(url)
                connection = opened.connection
                inputStream = BufferedInputStream(opened.inputStream, 32 * 1024)
                val contentLength = opened.contentLength

                if (gen != generation.get()) return@thread

                bitstream = Bitstream(inputStream)
                val decoder = Decoder()

                var decodedFrames = 0
                var positionMsDouble = 0.0
                var estimatedDurationMs = previousDurationMs
                var lastStateUpdateNanos = 0L
                var pcmBuffer = ByteArray(4608)

                while (gen == generation.get() && !Thread.currentThread().isInterrupted) {
                    // Handle pause cleanly without losing stream position
                    synchronized(pauseLock) {
                        while (isPaused && gen == generation.get()) {
                            try {
                                pauseLock.wait()
                            } catch (_: InterruptedException) {
                                return@thread
                            }
                        }
                    }
                    if (gen != generation.get()) break

                    val header = bitstream.readFrame() ?: break

                    val frameMs = header.ms_per_frame().toDouble().takeIf { it > 0.0 } ?: 26.122
                    if (estimatedDurationMs == 0L && contentLength > 0L && header.bitrate() > 0) {
                        estimatedDurationMs = (contentLength * 8L * 1000L) / header.bitrate().toLong()
                    }

                    // Fast-skip frames without PCM decoding when seeking
                    if (startPositionMs > 0L && positionMsDouble + frameMs < startPositionMs.toDouble()) {
                        positionMsDouble += frameMs
                        bitstream.closeFrame()
                        continue
                    }

                    val output = decoder.decodeFrame(header, bitstream) as SampleBuffer
                    val sampleCount = output.bufferLength
                    val samples = output.buffer

                    if (line == null) {
                        val sampleRate = decoder.outputFrequency.toFloat().takeIf { it > 0f } ?: 44100f
                        val channels = decoder.outputChannels.coerceIn(1, 2)
                        val format = AudioFormat(
                            AudioFormat.Encoding.PCM_SIGNED,
                            sampleRate,
                            16,
                            channels,
                            channels * 2,
                            sampleRate,
                            false
                        )
                        val info = DataLine.Info(SourceDataLine::class.java, format)
                        line = (AudioSystem.getLine(info) as SourceDataLine).apply {
                            open(format)
                            applyGain(this, currentVolume)
                            start()
                        }
                        activeLine = line
                        if (gen == generation.get()) {
                            _state.value = _state.value.copy(
                                isLoading = false,
                                isPlaying = !isPaused,
                                isCompleted = false,
                                currentPositionMs = positionMsDouble.toLong(),
                                durationMs = estimatedDurationMs,
                                volume = currentVolume,
                                error = null
                            )
                        }
                    }

                    val byteCount = sampleCount * 2
                    if (pcmBuffer.size < byteCount) {
                        pcmBuffer = ByteArray(byteCount)
                    }
                    var j = 0
                    for (i in 0 until sampleCount) {
                        val s = samples[i].toInt()
                        pcmBuffer[j++] = (s and 0xFF).toByte()
                        pcmBuffer[j++] = ((s ushr 8) and 0xFF).toByte()
                    }

                    line.write(pcmBuffer, 0, byteCount)
                    decodedFrames++
                    positionMsDouble += frameMs
                    bitstream.closeFrame()

                    val now = System.nanoTime()
                    if (now - lastStateUpdateNanos >= 200_000_000L && gen == generation.get()) {
                        lastStateUpdateNanos = now
                        val posMs = positionMsDouble.toLong()
                        val durMs = maxOf(estimatedDurationMs, posMs)
                        _state.value = _state.value.copy(
                            isLoading = false,
                            isPlaying = !isPaused,
                            currentPositionMs = posMs,
                            durationMs = durMs,
                            volume = currentVolume,
                            error = null
                        )
                    }
                }

                if (gen == generation.get()) {
                    if (decodedFrames == 0) {
                        _state.value = PlaybackState(
                            volume = currentVolume,
                            error = "No playable MP3 audio frames found in stream"
                        )
                    } else {
                        line?.drain()
                        val finalPos = positionMsDouble.toLong()
                        _state.value = _state.value.copy(
                            isLoading = false,
                            isPlaying = false,
                            isCompleted = true,
                            currentPositionMs = finalPos,
                            durationMs = maxOf(estimatedDurationMs, finalPos)
                        )
                    }
                }
            } catch (e: Exception) {
                if (gen == generation.get() && !Thread.currentThread().isInterrupted) {
                    _state.value = PlaybackState(
                        volume = currentVolume,
                        error = e.message ?: "Audio playback failed"
                    )
                }
            } finally {
                try {
                    bitstream?.close()
                } catch (_: Exception) {
                }
                try {
                    inputStream?.close()
                } catch (_: Exception) {
                }
                try {
                    connection?.disconnect()
                } catch (_: Exception) {
                }
                try {
                    line?.let {
                        it.stop()
                        it.flush()
                        it.close()
                    }
                } catch (_: Exception) {
                }
                if (activeLine === line) activeLine = null
            }
        }
    }

    private data class OpenedStream(
        val inputStream: InputStream,
        val contentLength: Long,
        val connection: HttpURLConnection? = null
    )

    private fun openStream(url: String): OpenedStream {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            val file = File(url)
            if (!file.exists() || file.length() <= 0L) {
                throw IllegalStateException("Local audio file not found")
            }
            return OpenedStream(FileInputStream(file), file.length())
        }

        var current = url
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            val conn = (URI(current).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "MyMusic/1.0")
                setRequestProperty("Accept", "audio/*, */*;q=0.8")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect (HTTP $code) missing Location header")
                }
                current = URI(current).resolve(location).toString()
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IllegalStateException("Stream returned HTTP $code")
            }
            val contentType = conn.contentType.orEmpty().lowercase()
            if (contentType.contains("audio/mp4") ||
                contentType.contains("video/mp4") ||
                contentType.contains("audio/webm") ||
                contentType.contains("audio/ogg")
            ) {
                conn.disconnect()
                throw IllegalStateException(
                    "Desktop player supports MP3 streams (got $contentType). Play Audius tracks on desktop or use Android for YouTube streams."
                )
            }
            return OpenedStream(
                inputStream = conn.inputStream,
                contentLength = conn.contentLengthLong,
                connection = conn
            )
        }
        throw IllegalStateException("Too many redirects while opening audio stream")
    }

    private fun applyGain(line: SourceDataLine, volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        if (line.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
            val gain = line.getControl(FloatControl.Type.MASTER_GAIN) as FloatControl
            val db = if (clamped <= 0.001f) {
                gain.minimum
            } else {
                (20f * log10(clamped.toDouble()).toFloat()).coerceIn(gain.minimum, gain.maximum)
            }
            gain.value = db
        }
    }

    actual fun pause() {
        if (!_state.value.isPlaying) return
        isPaused = true
        try {
            activeLine?.stop()
        } catch (_: Exception) {
        }
        _state.value = _state.value.copy(isPlaying = false)
    }

    actual fun resume() {
        val url = currentUrl ?: return
        if (_state.value.isCompleted) {
            startPlayback(url, 0L)
            return
        }
        if (activeLine == null && !_state.value.isLoading) {
            startPlayback(url, _state.value.currentPositionMs)
            return
        }
        synchronized(pauseLock) {
            isPaused = false
            try {
                activeLine?.start()
            } catch (_: Exception) {
            }
            pauseLock.notifyAll()
        }
        _state.value = _state.value.copy(isPlaying = true)
    }

    actual fun seekTo(positionMs: Long) {
        val url = currentUrl ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        startPlayback(url = url, startPositionMs = clamped)
    }

    actual fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        currentVolume = clamped
        activeLine?.let {
            try {
                applyGain(it, clamped)
            } catch (_: Exception) {
            }
        }
        _state.value = _state.value.copy(volume = clamped)
    }

    private fun stopActiveThreadAndLine() {
        synchronized(pauseLock) {
            isPaused = false
            pauseLock.notifyAll()
        }
        try {
            activeLine?.let {
                it.stop()
                it.flush()
                it.close()
            }
        } catch (_: Exception) {
        }
        activeLine = null
        playThread?.interrupt()
        playThread = null
    }

    actual fun stop() {
        generation.incrementAndGet()
        currentUrl = null
        stopActiveThreadAndLine()
        _state.value = PlaybackState(volume = currentVolume)
    }

    actual fun release() {
        stop()
    }

    private companion object {
        const val MAX_REDIRECTS = 10
    }
}
