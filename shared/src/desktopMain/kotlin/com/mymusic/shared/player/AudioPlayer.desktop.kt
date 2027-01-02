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
 * Desktop audio player supporting:
 * - MP3 streams & files via JLayer Bitstream/Decoder
 * - Real lossless WAV/AIFF/PCM via javax.sound.sampled.AudioSystem
 * - M4A/AAC/Opus/WebM/FLAC streams via ffmpeg PCM pipe when ffmpeg is installed on PATH
 * - Accurate real-lossless detection (never falsely reports MP3/AAC/Opus as lossless)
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
    private var activeProcess: Process? = null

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
        // Desktop player controls transport directly from the UI.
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
            volume = currentVolume,
            isLosslessStream = false,
            audioFormatLabel = null
        )

        playThread = thread(isDaemon = true, name = "MyMusic-DesktopAudio-$gen") {
            var connection: HttpURLConnection? = null
            var inputStream: InputStream? = null

            try {
                val opened = openStream(url)
                connection = opened.connection
                val contentType = opened.contentType
                val realLossless = isRealLosslessFormat(mimeType = contentType, urlOrPath = url)

                if (gen != generation.get()) return@thread

                val isNonMp3Container = contentType.contains("audio/mp4") ||
                    contentType.contains("video/mp4") ||
                    contentType.contains("audio/webm") ||
                    contentType.contains("audio/ogg") ||
                    contentType.contains("audio/aac") ||
                    contentType.contains("audio/flac") ||
                    url.substringBefore('?').endsWith(".m4a", ignoreCase = true) ||
                    url.substringBefore('?').endsWith(".webm", ignoreCase = true) ||
                    url.substringBefore('?').endsWith(".opus", ignoreCase = true) ||
                    url.substringBefore('?').endsWith(".flac", ignoreCase = true)

                val isWavOrAiff = contentType.contains("audio/wav") ||
                    contentType.contains("audio/x-wav") ||
                    contentType.contains("audio/wave") ||
                    contentType.contains("audio/aiff") ||
                    url.substringBefore('?').endsWith(".wav", ignoreCase = true) ||
                    url.substringBefore('?').endsWith(".aiff", ignoreCase = true)

                if (isWavOrAiff) {
                    inputStream = BufferedInputStream(opened.inputStream, 64 * 1024)
                    playPcmAudioSystem(
                        gen = gen,
                        inputStream = inputStream,
                        startPositionMs = startPositionMs,
                        previousDurationMs = previousDurationMs,
                        isLossless = true,
                        formatLabel = if (contentType.contains("aiff")) "AIFF" else "WAV"
                    )
                } else if (isNonMp3Container) {
                    // Close initial probe connection; hand off to ffmpeg PCM decoder if available
                    try { opened.inputStream.close() } catch (_: Exception) {}
                    try { connection?.disconnect() } catch (_: Exception) {}
                    connection = null
                    playViaFfmpeg(
                        gen = gen,
                        url = opened.resolvedUrl,
                        startPositionMs = startPositionMs,
                        previousDurationMs = previousDurationMs,
                        isLossless = realLossless,
                        formatLabel = when {
                            contentType.contains("flac") || url.contains(".flac", true) -> "FLAC"
                            contentType.contains("opus") || contentType.contains("webm") -> "OPUS"
                            else -> "AAC"
                        }
                    )
                } else {
                    inputStream = BufferedInputStream(opened.inputStream, 32 * 1024)
                    playMp3WithJLayer(
                        gen = gen,
                        inputStream = inputStream,
                        contentLength = opened.contentLength,
                        startPositionMs = startPositionMs,
                        previousDurationMs = previousDurationMs
                    )
                }
            } catch (e: Exception) {
                if (gen == generation.get() && !Thread.currentThread().isInterrupted) {
                    _state.value = PlaybackState(
                        volume = currentVolume,
                        error = e.message ?: "Audio playback failed"
                    )
                }
            } finally {
                try { inputStream?.close() } catch (_: Exception) {}
                try { connection?.disconnect() } catch (_: Exception) {}
                try { activeProcess?.destroyForcibly() } catch (_: Exception) {}
                activeProcess = null
            }
        }
    }

    private fun playMp3WithJLayer(
        gen: Long,
        inputStream: InputStream,
        contentLength: Long,
        startPositionMs: Long,
        previousDurationMs: Long
    ) {
        var bitstream: Bitstream? = null
        var line: SourceDataLine? = null
        try {
            bitstream = Bitstream(inputStream)
            val decoder = Decoder()

            var decodedFrames = 0
            var positionMsDouble = 0.0
            var estimatedDurationMs = previousDurationMs
            var lastStateUpdateNanos = 0L
            var pcmBuffer = ByteArray(4608)

            while (gen == generation.get() && !Thread.currentThread().isInterrupted) {
                if (!waitWhilePaused(gen)) return

                val header = bitstream.readFrame() ?: break
                val frameMs = header.ms_per_frame().toDouble().takeIf { it > 0.0 } ?: 26.122
                if (estimatedDurationMs == 0L && contentLength > 0L && header.bitrate() > 0) {
                    estimatedDurationMs = (contentLength * 8L * 1000L) / header.bitrate().toLong()
                }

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
                    line = openOutputLine(sampleRate, channels)
                    activeLine = line
                    if (gen == generation.get()) {
                        _state.value = _state.value.copy(
                            isLoading = false,
                            isPlaying = !isPaused,
                            isCompleted = false,
                            currentPositionMs = positionMsDouble.toLong(),
                            durationMs = estimatedDurationMs,
                            volume = currentVolume,
                            error = null,
                            isLosslessStream = false,
                            audioFormatLabel = "MP3"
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
                        error = null,
                        isLosslessStream = false,
                        audioFormatLabel = "MP3"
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
        } finally {
            try { bitstream?.close() } catch (_: Exception) {}
            closeLine(line)
        }
    }

    private fun playPcmAudioSystem(
        gen: Long,
        inputStream: InputStream,
        startPositionMs: Long,
        previousDurationMs: Long,
        isLossless: Boolean,
        formatLabel: String
    ) {
        var line: SourceDataLine? = null
        try {
            val sourceAudioStream = AudioSystem.getAudioInputStream(inputStream)
            val baseFormat = sourceAudioStream.format
            val targetFormat = AudioFormat(
                AudioFormat.Encoding.PCM_SIGNED,
                baseFormat.sampleRate.takeIf { it > 0f } ?: 44100f,
                16,
                baseFormat.channels.coerceIn(1, 2),
                baseFormat.channels.coerceIn(1, 2) * 2,
                baseFormat.sampleRate.takeIf { it > 0f } ?: 44100f,
                false
            )
            val decodedStream = AudioSystem.getAudioInputStream(targetFormat, sourceAudioStream)
            val bytesPerSecond = (targetFormat.sampleRate * targetFormat.frameSize).toLong().coerceAtLeast(1L)
            val estimatedDurationMs = if (sourceAudioStream.frameLength > 0 && baseFormat.frameRate > 0f) {
                ((sourceAudioStream.frameLength / baseFormat.frameRate) * 1000f).toLong()
            } else previousDurationMs

            if (startPositionMs > 0L) {
                val bytesToSkip = (startPositionMs * bytesPerSecond) / 1000L
                decodedStream.skip(bytesToSkip)
            }

            line = openOutputLine(targetFormat.sampleRate, targetFormat.channels)
            activeLine = line

            val buffer = ByteArray(8192)
            var bytesWritten = (startPositionMs * bytesPerSecond) / 1000L
            var lastUpdate = 0L

            if (gen == generation.get()) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    isPlaying = !isPaused,
                    isCompleted = false,
                    currentPositionMs = startPositionMs,
                    durationMs = estimatedDurationMs,
                    volume = currentVolume,
                    error = null,
                    isLosslessStream = isLossless,
                    audioFormatLabel = formatLabel
                )
            }

            while (gen == generation.get() && !Thread.currentThread().isInterrupted) {
                if (!waitWhilePaused(gen)) return
                val read = decodedStream.read(buffer)
                if (read == -1) break
                line.write(buffer, 0, read)
                bytesWritten += read
                val now = System.nanoTime()
                if (now - lastUpdate >= 200_000_000L && gen == generation.get()) {
                    lastUpdate = now
                    val posMs = (bytesWritten * 1000L) / bytesPerSecond
                    _state.value = _state.value.copy(
                        isLoading = false,
                        isPlaying = !isPaused,
                        currentPositionMs = posMs,
                        durationMs = maxOf(estimatedDurationMs, posMs),
                        volume = currentVolume,
                        isLosslessStream = isLossless,
                        audioFormatLabel = formatLabel
                    )
                }
            }

            if (gen == generation.get()) {
                line.drain()
                val finalPos = (bytesWritten * 1000L) / bytesPerSecond
                _state.value = _state.value.copy(
                    isLoading = false,
                    isPlaying = false,
                    isCompleted = true,
                    currentPositionMs = finalPos,
                    durationMs = maxOf(estimatedDurationMs, finalPos)
                )
            }
        } finally {
            closeLine(line)
        }
    }

    private fun playViaFfmpeg(
        gen: Long,
        url: String,
        startPositionMs: Long,
        previousDurationMs: Long,
        isLossless: Boolean,
        formatLabel: String
    ) {
        var line: SourceDataLine? = null
        val cmd = buildList {
            add("ffmpeg")
            add("-hide_banner")
            add("-loglevel"); add("error")
            if (startPositionMs > 0L) {
                add("-ss"); add("%.3f".format(startPositionMs / 1000.0))
            }
            add("-i"); add(url)
            add("-f"); add("s16le")
            add("-acodec"); add("pcm_s16le")
            add("-ar"); add("44100")
            add("-ac"); add("2")
            add("pipe:1")
        }

        val process = try {
            ProcessBuilder(cmd)
                .redirectErrorStream(false)
                .start()
        } catch (_: Exception) {
            throw IllegalStateException("Install ffmpeg on desktop to play $formatLabel streams, or play Audius MP3 tracks")
        }
        activeProcess = process

        try {
            val pcmInput = BufferedInputStream(process.inputStream, 32 * 1024)
            val bytesPerSecond = 44100L * 4L
            val buffer = ByteArray(8192)
            var bytesReadTotal = 0L
            var lastUpdate = 0L

            while (gen == generation.get() && !Thread.currentThread().isInterrupted) {
                if (!waitWhilePaused(gen)) return
                val read = pcmInput.read(buffer)
                if (read == -1) break
                if (read == 0) continue

                if (line == null) {
                    line = openOutputLine(44100f, 2)
                    activeLine = line
                    if (gen == generation.get()) {
                        _state.value = _state.value.copy(
                            isLoading = false,
                            isPlaying = !isPaused,
                            isCompleted = false,
                            currentPositionMs = startPositionMs,
                            durationMs = previousDurationMs,
                            volume = currentVolume,
                            error = null,
                            isLosslessStream = isLossless,
                            audioFormatLabel = formatLabel
                        )
                    }
                }

                line.write(buffer, 0, read)
                bytesReadTotal += read

                val now = System.nanoTime()
                if (now - lastUpdate >= 200_000_000L && gen == generation.get()) {
                    lastUpdate = now
                    val posMs = startPositionMs + (bytesReadTotal * 1000L) / bytesPerSecond
                    _state.value = _state.value.copy(
                        isLoading = false,
                        isPlaying = !isPaused,
                        currentPositionMs = posMs,
                        durationMs = maxOf(previousDurationMs, posMs),
                        volume = currentVolume,
                        isLosslessStream = isLossless,
                        audioFormatLabel = formatLabel
                    )
                }
            }

            if (gen == generation.get()) {
                if (bytesReadTotal == 0L) {
                    throw IllegalStateException("Stream returned no playable audio data")
                }
                line?.drain()
                val finalPos = startPositionMs + (bytesReadTotal * 1000L) / bytesPerSecond
                _state.value = _state.value.copy(
                    isLoading = false,
                    isPlaying = false,
                    isCompleted = true,
                    currentPositionMs = finalPos,
                    durationMs = maxOf(previousDurationMs, finalPos)
                )
            }
        } finally {
            try { process.destroyForcibly() } catch (_: Exception) {}
            if (activeProcess === process) activeProcess = null
            closeLine(line)
        }
    }

    private fun openOutputLine(sampleRate: Float, channels: Int): SourceDataLine {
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
        return (AudioSystem.getLine(info) as SourceDataLine).apply {
            open(format)
            applyGain(this, currentVolume)
            start()
        }
    }

    private fun closeLine(line: SourceDataLine?) {
        try {
            line?.let {
                it.stop()
                it.flush()
                it.close()
            }
        } catch (_: Exception) {}
        if (activeLine === line) activeLine = null
    }

    private fun waitWhilePaused(gen: Long): Boolean {
        synchronized(pauseLock) {
            while (isPaused && gen == generation.get()) {
                try {
                    pauseLock.wait()
                } catch (_: InterruptedException) {
                    return false
                }
            }
        }
        return gen == generation.get()
    }

    private data class OpenedStream(
        val inputStream: InputStream,
        val contentLength: Long,
        val contentType: String,
        val resolvedUrl: String,
        val connection: HttpURLConnection? = null
    )

    private fun openStream(url: String): OpenedStream {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            val file = File(url)
            if (!file.exists() || file.length() <= 0L) {
                throw IllegalStateException("Local audio file not found")
            }
            return OpenedStream(FileInputStream(file), file.length(), "", file.absolutePath)
        }

        var current = url
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            val conn = (URI(current).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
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
            return OpenedStream(
                inputStream = conn.inputStream,
                contentLength = conn.contentLengthLong,
                contentType = contentType,
                resolvedUrl = current,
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
        try { activeLine?.stop() } catch (_: Exception) {}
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
            try { activeLine?.start() } catch (_: Exception) {}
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
            try { applyGain(it, clamped) } catch (_: Exception) {}
        }
        _state.value = _state.value.copy(volume = clamped)
    }

    private fun stopActiveThreadAndLine() {
        synchronized(pauseLock) {
            isPaused = false
            pauseLock.notifyAll()
        }
        try { activeProcess?.destroyForcibly() } catch (_: Exception) {}
        activeProcess = null
        closeLine(activeLine)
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
