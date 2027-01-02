package com.mymusic.shared.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class PipedSearchResponse(
    val items: List<PipedStreamItem> = emptyList()
)

@Serializable
internal data class PipedStreamItem(
    val url: String = "",
    val title: String = "Unknown Title",
    val uploaderName: String = "Unknown Artist",
    val thumbnail: String? = null,
    val duration: Int = 0
)

@Serializable
internal data class PipedStreamsResponse(
    val audioStreams: List<PipedAudioStream> = emptyList()
)

@Serializable
internal data class PipedAudioStream(
    val url: String = "",
    val mimeType: String = "",
    val bitrate: Int = 0
)

@Serializable
internal data class InvidiousVideoResponse(
    val adaptiveFormats: List<InvidiousFormat> = emptyList()
)

@Serializable
internal data class InvidiousFormat(
    val url: String = "",
    val type: String = "",
    val bitrate: Long = 0L
)

@Serializable
internal data class InvidiousSearchItem(
    val videoId: String = "",
    val title: String = "Unknown Title",
    val author: String = "Unknown Artist",
    val lengthSeconds: Int = 0,
    val videoThumbnails: List<InvidiousThumbnail> = emptyList()
)

@Serializable
internal data class InvidiousThumbnail(
    val url: String = "",
    val width: Int = 0
)

/**
 * Races multiple mirror base URLs with hedged concurrency and health tracking:
 * - If a known healthy preferred instance exists, it gets a short head start
 *   before racing the remaining mirrors in parallel.
 * - If no preferred instance is known yet, all healthy mirrors race immediately.
 * - As soon as one mirror succeeds, slower in-flight requests are cancelled and
 *   the winner is pinned as the new preferred instance.
 * - Failed mirrors enter a cooldown window so repeated searches stay fast.
 */
internal class InstanceRacer(
    private val instances: List<String>,
    private val cooldownMillis: Long = 120_000L,
    private val hedgeDelayMillis: Long = 450L,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private var preferredInstance: String? = null
    private val failedUntilMillis = mutableMapOf<String, Long>()

    private fun orderedCandidates(): Pair<List<String>, Boolean> {
        val now = clock()
        val healthy = instances.filter { (failedUntilMillis[it] ?: 0L) <= now }
        val pool = healthy.ifEmpty { instances }
        val preferred = preferredInstance?.takeIf { it in pool }
        return if (preferred != null) {
            (listOf(preferred) + pool.filterNot { it == preferred }) to true
        } else {
            pool to false
        }
    }

    private fun markSuccess(instance: String) {
        preferredInstance = instance
        failedUntilMillis.remove(instance)
    }

    private fun markFailure(instance: String) {
        if (preferredInstance == instance) preferredInstance = null
        failedUntilMillis[instance] = clock() + cooldownMillis
    }

    suspend fun <T> execute(block: suspend (String) -> T): T {
        val (candidates, hasPreferred) = orderedCandidates()
        require(candidates.isNotEmpty()) { "No instances configured" }

        return coroutineScope {
            val results = Channel<Pair<String, Result<T>>>(capacity = candidates.size)
            val jobs = mutableListOf<kotlinx.coroutines.Job>()

            fun launchCandidate(instance: String) {
                jobs += launch {
                    val outcome = try {
                        Result.success(block(instance))
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                    results.trySend(instance to outcome)
                }
            }

            var hedgeLaunched = false
            var hedgeJob: kotlinx.coroutines.Job? = null

            if (hasPreferred && candidates.size > 1 && hedgeDelayMillis > 0L) {
                launchCandidate(candidates.first())
                hedgeJob = launch {
                    delay(hedgeDelayMillis)
                    if (!hedgeLaunched) {
                        hedgeLaunched = true
                        candidates.drop(1).forEach(::launchCandidate)
                    }
                }
                jobs += hedgeJob
            } else {
                hedgeLaunched = true
                candidates.forEach(::launchCandidate)
            }

            var remaining = candidates.size
            var lastError: Throwable? = null

            try {
                while (remaining > 0) {
                    val (instance, outcome) = results.receive()
                    remaining--
                    if (outcome.isSuccess) {
                        markSuccess(instance)
                        jobs.forEach { it.cancel() }
                        return@coroutineScope outcome.getOrThrow()
                    } else {
                        markFailure(instance)
                        lastError = outcome.exceptionOrNull()
                        // If the preferred instance failed quickly before hedgeDelay elapsed,
                        // immediately launch the remaining mirrors instead of waiting.
                        if (!hedgeLaunched && instance == candidates.first()) {
                            hedgeLaunched = true
                            hedgeJob?.cancel()
                            candidates.drop(1).forEach(::launchCandidate)
                        }
                    }
                }
            } finally {
                jobs.forEach { it.cancel() }
                results.close()
            }

            throw (lastError as? Exception) ?: IllegalStateException("All instances failed", lastError)
        }
    }
}

/**
 * YouTube-compatible catalogue and stream resolver backed by public Piped /
 * Invidious instances. Uses hedged parallel racing and instance health tracking
 * to keep searches and stream resolution responsive.
 */
class PipedApi {
    private val pipedRacer = InstanceRacer(
        instances = listOf(
            "https://pipedapi.adminforge.de",
            "https://api.piped.private.coffee",
            "https://pipedapi.leptons.xyz",
            "https://pipedapi.kavin.rocks"
        )
    )
    private val invidiousRacer = InstanceRacer(
        instances = listOf(
            "https://inv.nadeko.net",
            "https://invidious.nerdvpn.de",
            "https://yt.chocolatemoo53.com",
            "https://invidious.tiekoetter.com"
        )
    )
    private val streamUrlCache = StreamUrlCache(ttlMillis = 90_000L)
    private val cachedSearches = LinkedHashMap<Pair<String, Int>, List<Track>>()
    private var cachedTrending: List<Track>? = null
    private val client = HttpClient {
        // Convert non-2xx responses into HTTP exceptions before JSON deserialization so the racer can try another mirror.
        expectSuccess = true
        install(HttpTimeout) {
            connectTimeoutMillis = 3_500L
            requestTimeoutMillis = 5_500L
            socketTimeoutMillis = 4_500L
        }
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
    }

    fun close() {
        client.close()
    }

    suspend fun getTrendingMusic(): List<Track> {
        cachedTrending?.takeIf { it.isNotEmpty() }?.let { return it }
        return searchMusic("top hits music").also {
            if (it.isNotEmpty()) cachedTrending = it
        }
    }

    private suspend fun <T> racePipedAndInvidious(
        pipedBlock: suspend () -> T,
        invidiousBlock: suspend () -> T,
        isValid: (T) -> Boolean = { true }
    ): T = coroutineScope {
        val results = Channel<Result<T>>(capacity = 2)
        val jobs = listOf(
            launch {
                val res = try {
                    val value = pipedBlock()
                    if (isValid(value)) Result.success(value)
                    else Result.failure(IllegalStateException("Empty Piped result"))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Result.failure(e)
                }
                results.trySend(res)
            },
            launch {
                val res = try {
                    val value = invidiousBlock()
                    if (isValid(value)) Result.success(value)
                    else Result.failure(IllegalStateException("Empty Invidious result"))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Result.failure(e)
                }
                results.trySend(res)
            }
        )

        var lastError: Throwable? = null
        try {
            repeat(2) {
                val outcome = results.receive()
                if (outcome.isSuccess) {
                    jobs.forEach { it.cancel() }
                    return@coroutineScope outcome.getOrThrow()
                } else {
                    lastError = outcome.exceptionOrNull()
                }
            }
        } finally {
            jobs.forEach { it.cancel() }
            results.close()
        }
        throw (lastError as? Exception) ?: IllegalStateException("All music providers failed", lastError)
    }

    suspend fun searchMusic(query: String, limit: Int = 25): List<Track> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()
        val key = cleanQuery.lowercase() to limit
        cachedSearches[key]?.let { return it }

        val result = try {
            racePipedAndInvidious(
                pipedBlock = {
                    pipedRacer.execute { baseUrl ->
                        val response: PipedSearchResponse = client.get("$baseUrl/search") {
                            parameter("q", cleanQuery)
                            parameter("filter", "music_songs")
                        }.body()
                        response.items.mapNotNull { it.toTrackOrNull() }.take(limit)
                    }
                },
                invidiousBlock = {
                    invidiousRacer.execute { baseUrl ->
                        val response: List<InvidiousSearchItem> = client.get("$baseUrl/api/v1/search") {
                            parameter("q", cleanQuery)
                            parameter("type", "video")
                        }.body()
                        response.mapNotNull { it.toTrackOrNull() }.take(limit)
                    }
                },
                isValid = { it.isNotEmpty() }
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Exception) {
            throw IllegalStateException(
                "Music search is temporarily unavailable. Please try again.",
                error
            )
        }

        if (result.isNotEmpty()) {
            if (cachedSearches.size >= MAX_SEARCH_CACHE_ENTRIES) {
                val oldestKey = cachedSearches.keys.firstOrNull()
                if (oldestKey != null) cachedSearches.remove(oldestKey)
            }
            cachedSearches[key] = result
        }
        return result
    }

    /**
     * Resolve immediately before playback. The short TTL deliberately avoids
     * retaining signed URLs across app restarts or long listening sessions.
     */
    suspend fun resolveAudioStreamUrl(
        trackId: String,
        forceRefresh: Boolean = false,
        quality: AudioQualityTier = AudioQualityTier.LOSSLESS
    ): String {
        val videoId = trackId.removePrefix("yt_")
        require(videoId.isNotBlank()) { "A YouTube video ID is required" }
        val cacheKey = "${videoId}_${quality.name}"
        if (!forceRefresh) streamUrlCache.get(cacheKey)?.let { return it }

        val streamUrl = try {
            racePipedAndInvidious(
                pipedBlock = {
                    pipedRacer.execute { baseUrl ->
                        val response: PipedStreamsResponse =
                            client.get("$baseUrl/streams/$videoId").body()
                        selectBestAudioUrl(
                            candidates = response.audioStreams
                                .filter { it.url.isNotBlank() && it.mimeType.contains("audio", ignoreCase = true) }
                                .map { AudioStreamCandidate(it.url, it.mimeType, it.bitrate.toLong()) },
                            quality = quality
                        ) ?: error("No audio stream found")
                    }
                },
                invidiousBlock = {
                    invidiousRacer.execute { baseUrl ->
                        val response: InvidiousVideoResponse =
                            client.get("$baseUrl/api/v1/videos/$videoId").body()
                        selectBestAudioUrl(
                            candidates = response.adaptiveFormats
                                .filter { it.url.isNotBlank() && it.type.contains("audio", ignoreCase = true) }
                                .map { AudioStreamCandidate(it.url, it.type, it.bitrate) },
                            quality = quality
                        ) ?: error("No audio stream found")
                    }
                },
                isValid = { it.isNotBlank() }
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Exception) {
            throw IllegalStateException("No audio stream is currently available", error)
        }

        streamUrlCache.put(cacheKey, streamUrl)
        return streamUrl
    }

    fun invalidateStreamUrl(videoId: String) {
        val clean = videoId.removePrefix("yt_")
        streamUrlCache.invalidate(clean)
        AudioQualityTier.entries.forEach { tier ->
            streamUrlCache.invalidate("${clean}_${tier.name}")
        }
    }

    private fun PipedStreamItem.toTrackOrNull(): Track? {
        val videoId = VIDEO_ID_REGEX.find(url)?.groupValues?.getOrNull(1)
            ?: url.substringAfterLast("/").takeIf { RAW_VIDEO_ID_REGEX.matches(it) }
            ?: return null

        return Track(
            id = "yt_$videoId",
            title = title,
            artist = uploaderName,
            durationSeconds = duration,
            genre = "",
            artworkUrl = thumbnail,
            streamUrl = "",
            provider = "youtube"
        )
    }

    private fun InvidiousSearchItem.toTrackOrNull(): Track? {
        if (!RAW_VIDEO_ID_REGEX.matches(videoId)) return null
        val thumb = videoThumbnails
            .filter { it.url.isNotBlank() }
            .minByOrNull { kotlin.math.abs(it.width - 320) }
            ?.url
            ?: "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"
        return Track(
            id = "yt_$videoId",
            title = title,
            artist = author,
            durationSeconds = lengthSeconds,
            genre = "",
            artworkUrl = thumb,
            streamUrl = "",
            provider = "youtube"
        )
    }

    private companion object {
        const val MAX_SEARCH_CACHE_ENTRIES = 64
        val VIDEO_ID_REGEX = Regex("(?:v=|youtu\\.be/)([A-Za-z0-9_-]{11})")
        val RAW_VIDEO_ID_REGEX = Regex("[A-Za-z0-9_-]{11}")
    }
}

internal data class AudioStreamCandidate(
    val url: String,
    val mimeType: String,
    val bitrate: Long
)

internal fun selectBestAudioUrl(
    candidates: List<AudioStreamCandidate>,
    quality: AudioQualityTier
): String? {
    if (candidates.isEmpty()) return null

    fun isLossless(mime: String): Boolean {
        val lower = mime.lowercase()
        return lower.contains("flac") || lower.contains("alac") || lower.contains("wav") || lower.contains("pcm")
    }

    fun codecRank(mime: String): Int {
        val lower = mime.lowercase()
        return when {
            isLossless(lower) -> 4
            lower.contains("opus") || lower.contains("webm") -> 3
            lower.contains("mp4") || lower.contains("aac") || lower.contains("m4a") -> 2
            else -> 1
        }
    }

    return when (quality) {
        AudioQualityTier.LOW -> {
            candidates.minByOrNull { if (it.bitrate > 0L) it.bitrate else Long.MAX_VALUE }?.url
        }
        AudioQualityTier.NORMAL -> {
            candidates.minByOrNull { kotlin.math.abs(it.bitrate - 128_000L) }?.url
        }
        AudioQualityTier.HIGH -> {
            candidates.maxWithOrNull(
                compareBy<AudioStreamCandidate> { it.bitrate }
                    .thenBy { codecRank(it.mimeType) }
            )?.url
        }
        AudioQualityTier.LOSSLESS -> {
            candidates.maxWithOrNull(
                compareBy<AudioStreamCandidate> { isLossless(it.mimeType) }
                    .thenBy { it.bitrate }
                    .thenBy { codecRank(it.mimeType) }
            )?.url
        }
    }
}
