package com.mymusic.shared.data

import com.mymusic.shared.player.isRealLosslessFormat
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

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
    val codec: String = "",
    val bitrate: Int = 0,
    val videoOnly: Boolean = false
)

@Serializable
internal data class InvidiousVideoResponse(
    val adaptiveFormats: List<InvidiousFormat> = emptyList()
)

@Serializable
internal data class InvidiousFormat(
    val url: String = "",
    val type: String = "",
    val bitrate: Long = 0L,
    val itag: String = ""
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
 * - Failed mirrors enter a cooldown window so repeated searches/streams stay fast.
 * - External playback failures can also demote a mirror via [reportFailure].
 */
internal class InstanceRacer(
    private val instances: List<String>,
    private val cooldownMillis: Long = 120_000L,
    private val hedgeDelayMillis: Long = 450L,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private var preferredInstance: String? = null
    private val failedUntilMillis = mutableMapOf<String, Long>()

    fun healthyInstances(): List<String> {
        val now = clock()
        val healthy = instances.filter { (failedUntilMillis[it] ?: 0L) <= now }
        val pool = healthy.ifEmpty { instances }
        val preferred = preferredInstance?.takeIf { it in pool }
        return if (preferred != null) {
            listOf(preferred) + pool.filterNot { it == preferred }
        } else {
            pool
        }
    }

    fun reportFailure(instance: String) {
        val normalized = instances.firstOrNull { instance.startsWith(it, ignoreCase = true) } ?: instance
        markFailure(normalized)
    }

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
 * YouTube-compatible catalogue and stream resolver backed by concurrent Piped,
 * Invidious (with local=true proxy fallback to avoid IP-bound 403s), and direct
 * YouTube InnerTube player fallback. Returns ranked multi-candidate streams so
 * playback can fail over instantaneously if any single stream URL returns 403/5xx.
 */
class PipedApi {
    private val pipedRacer = InstanceRacer(
        instances = listOf(
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de",
            "https://api.piped.private.coffee",
            "https://pipedapi.leptons.xyz",
            "https://pipedapi.darkness.services",
            "https://pipedapi.drgns.space"
        )
    )
    private val invidiousRacer = InstanceRacer(
        instances = listOf(
            "https://inv.nadeko.net",
            "https://invidious.nerdvpn.de",
            "https://inv.perditum.com",
            "https://invidious.tiekoetter.com",
            "https://yewtu.be"
        )
    )
    private val streamUrlCache = StreamUrlCache(ttlMillis = 90_000L)
    private val candidateCache = mutableMapOf<String, Pair<Long, List<ResolvedAudioStream>>>()
    private val failedUrlExpiry = mutableMapOf<String, Long>()
    private val cachedSearches = LinkedHashMap<Pair<String, Int>, List<Track>>()
    private var cachedTrending: List<Track>? = null
    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val client = HttpClient {
        expectSuccess = true
        install(HttpTimeout) {
            connectTimeoutMillis = 6_000L
            requestTimeoutMillis = 10_000L
            socketTimeoutMillis = 8_000L
        }
        install(ContentNegotiation) {
            json(jsonParser)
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

    private suspend fun <T> raceSources(
        blocks: List<suspend () -> T>,
        isValid: (T) -> Boolean = { true }
    ): T = coroutineScope {
        val results = Channel<Result<T>>(capacity = blocks.size)
        val jobs = blocks.map { block ->
            launch {
                val res = try {
                    val value = block()
                    if (isValid(value)) Result.success(value)
                    else Result.failure(IllegalStateException("Empty provider result"))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Result.failure(e)
                }
                results.trySend(res)
            }
        }

        var lastError: Throwable? = null
        try {
            repeat(blocks.size) {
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

        val result: List<Track> = try {
            raceSources<List<Track>>(
                blocks = listOf(
                    {
                        pipedRacer.execute { baseUrl ->
                            val response: PipedSearchResponse = client.get("$baseUrl/search") {
                                parameter("q", cleanQuery)
                                parameter("filter", "music_songs")
                            }.body()
                            response.items.mapNotNull { it.toTrackOrNull() }.take(limit)
                        }
                    },
                    {
                        invidiousRacer.execute { baseUrl ->
                            val response: List<InvidiousSearchItem> = client.get("$baseUrl/api/v1/search") {
                                parameter("q", cleanQuery)
                                parameter("type", "video")
                            }.body()
                            response.mapNotNull { it.toTrackOrNull() }.take(limit)
                        }
                    }
                ),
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

    suspend fun resolveAudioStreamUrl(
        trackId: String,
        forceRefresh: Boolean = false,
        quality: AudioQualityTier = AudioQualityTier.LOSSLESS
    ): String {
        val candidates = resolveAudioStreamCandidates(trackId, forceRefresh, quality)
        return candidates.firstOrNull()?.url
            ?: throw IllegalStateException("No audio stream is currently available")
    }

    /**
     * Resolves an ordered fallback list of playable audio streams for [trackId].
     * Combines Piped, Invidious (prioritizing proxied local=true streams to avoid IP-bound 403s),
     * and YouTube InnerTube direct Android/iOS player extraction.
     */
    suspend fun resolveAudioStreamCandidates(
        trackId: String,
        forceRefresh: Boolean = false,
        quality: AudioQualityTier = AudioQualityTier.LOSSLESS,
        excludedUrls: Set<String> = emptySet()
    ): List<ResolvedAudioStream> {
        val videoId = trackId.removePrefix("yt_")
        require(videoId.isNotBlank()) { "A YouTube video ID is required" }
        val cacheKey = "${videoId}_${quality.name}"
        val now = System.currentTimeMillis()
        failedUrlExpiry.entries.removeAll { it.value <= now }
        val blocked = excludedUrls + failedUrlExpiry.keys

        if (!forceRefresh) {
            val cached = candidateCache[cacheKey]
            if (cached != null && cached.first > now) {
                val remaining = cached.second.filterNot { it.url in blocked }
                if (remaining.isNotEmpty()) return remaining
            }
            streamUrlCache.get(cacheKey)?.takeIf { it !in blocked }?.let { cachedUrl ->
                return listOf(
                    ResolvedAudioStream(
                        url = cachedUrl,
                        isLossless = isRealLosslessFormat(urlOrPath = cachedUrl)
                    )
                )
            }
        }

        val resolved: List<ResolvedAudioStream> = try {
            raceSources<List<ResolvedAudioStream>>(
                blocks = listOf(
                    {
                        resolveFromInnerTube(videoId, quality, blocked)
                    },
                    {
                        pipedRacer.execute { baseUrl ->
                            val response: PipedStreamsResponse =
                                client.get("$baseUrl/streams/$videoId").body()
                            val rawCandidates = response.audioStreams
                                .filter { !it.videoOnly && it.url.isNotBlank() && it.mimeType.contains("audio", ignoreCase = true) }
                                .map {
                                    AudioStreamCandidate(
                                        url = it.url,
                                        mimeType = listOf(it.mimeType, it.codec).filter { s -> s.isNotBlank() }.joinToString("; "),
                                        bitrate = it.bitrate.toLong(),
                                        mirrorHost = baseUrl
                                    )
                                }
                            rankAudioCandidates(rawCandidates, quality, blocked)
                                .ifEmpty { error("No usable Piped audio stream found") }
                        }
                    },
                    {
                        invidiousRacer.execute { baseUrl ->
                            val response: InvidiousVideoResponse =
                                client.get("$baseUrl/api/v1/videos/$videoId").body()
                            val rawCandidates = buildList {
                                response.adaptiveFormats
                                    .filter { it.type.contains("audio", ignoreCase = true) }
                                    .forEach { fmt ->
                                        val itagNum = fmt.itag.trim()
                                        if (itagNum.isNotBlank()) {
                                            // Proxied URL avoids IP-locked googlevideo.com 403 errors
                                            add(
                                                AudioStreamCandidate(
                                                    url = "$baseUrl/latest_version?id=$videoId&itag=$itagNum&local=true",
                                                    mimeType = fmt.type,
                                                    bitrate = fmt.bitrate,
                                                    mirrorHost = baseUrl,
                                                    isProxied = true
                                                )
                                            )
                                        }
                                        if (fmt.url.isNotBlank()) {
                                            add(
                                                AudioStreamCandidate(
                                                    url = fmt.url,
                                                    mimeType = fmt.type,
                                                    bitrate = fmt.bitrate,
                                                    mirrorHost = baseUrl,
                                                    isProxied = false
                                                )
                                            )
                                        }
                                    }
                            }
                            rankAudioCandidates(rawCandidates, quality, blocked)
                                .ifEmpty { error("No usable Invidious audio stream found") }
                        }
                    }
                ),
                isValid = { it.isNotEmpty() }
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Exception) {
            throw IllegalStateException("No audio stream is currently available", error)
        }

        candidateCache[cacheKey] = (System.currentTimeMillis() + CANDIDATE_TTL_MS) to resolved
        resolved.firstOrNull()?.url?.let { streamUrlCache.put(cacheKey, it) }
        return resolved
    }

    /**
     * Extracts direct client-IP-bound audio streams via YouTube InnerTube mobile client API.
     * Because the request originates from the user's own device IP, returned googlevideo URLs
     * don't suffer from third-party proxy IP-lock 403 errors.
     */
    private suspend fun resolveFromInnerTube(
        videoId: String,
        quality: AudioQualityTier,
        blocked: Set<String>
    ): List<ResolvedAudioStream> {
        val clients = listOf(
            Triple("ANDROID_VR", "1.60.19", "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"),
            Triple("IOS", "19.45.4", "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)")
        )
        var lastErr: Throwable? = null
        for ((clientName, clientVersion, userAgent) in clients) {
            try {
                val payload = buildJsonObject {
                    put("videoId", videoId)
                    put("contentCheckOk", true)
                    put("racyCheckOk", true)
                    putJsonObject("context") {
                        putJsonObject("client") {
                            put("clientName", clientName)
                            put("clientVersion", clientVersion)
                            put("hl", "en")
                            put("gl", "US")
                        }
                    }
                }
                val root: JsonObject = client.post("https://youtubei.googleapis.com/youtubei/v1/player") {
                    parameter("prettyPrint", "false")
                    header("User-Agent", userAgent)
                    contentType(ContentType.Application.Json)
                    setBody(payload)
                }.body()

                val streamingData = root["streamingData"]?.jsonObject ?: continue
                val adaptive = streamingData["adaptiveFormats"]?.jsonArray ?: continue
                val rawCandidates = adaptive.mapNotNull { elem ->
                    val obj = elem.jsonObject
                    val url = obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val mime = obj["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (!mime.contains("audio", ignoreCase = true)) return@mapNotNull null
                    val bitrate = obj["bitrate"]?.jsonPrimitive?.longOrNull ?: 0L
                    AudioStreamCandidate(
                        url = url,
                        mimeType = mime,
                        bitrate = bitrate,
                        mirrorHost = "innertube:$clientName",
                        isProxied = true
                    )
                }
                val ranked = rankAudioCandidates(rawCandidates, quality, blocked)
                if (ranked.isNotEmpty()) return ranked
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw (lastErr as? Exception) ?: IllegalStateException("InnerTube returned no playable audio streams")
    }

    fun reportStreamFailure(trackId: String, failedUrl: String, mirrorHost: String? = null) {
        if (failedUrl.isNotBlank()) {
            failedUrlExpiry[failedUrl] = System.currentTimeMillis() + FAILED_URL_TTL_MS
        }
        invalidateStreamUrl(trackId)
        if (!mirrorHost.isNullOrBlank()) {
            pipedRacer.reportFailure(mirrorHost)
            invidiousRacer.reportFailure(mirrorHost)
        }
    }

    fun invalidateStreamUrl(videoId: String) {
        val clean = videoId.removePrefix("yt_")
        streamUrlCache.invalidate(clean)
        AudioQualityTier.entries.forEach { tier ->
            val key = "${clean}_${tier.name}"
            streamUrlCache.invalidate(key)
            candidateCache.remove(key)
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
        const val CANDIDATE_TTL_MS = 90_000L
        const val FAILED_URL_TTL_MS = 180_000L
        val VIDEO_ID_REGEX = Regex("(?:v=|youtu\\.be/)([A-Za-z0-9_-]{11})")
        val RAW_VIDEO_ID_REGEX = Regex("[A-Za-z0-9_-]{11}")
    }
}

internal data class AudioStreamCandidate(
    val url: String,
    val mimeType: String,
    val bitrate: Long,
    val mirrorHost: String? = null,
    val isProxied: Boolean = true
)

internal fun rankAudioCandidates(
    candidates: List<AudioStreamCandidate>,
    quality: AudioQualityTier,
    excludedUrls: Set<String> = emptySet()
): List<ResolvedAudioStream> {
    val usable = candidates
        .filter { it.url.isNotBlank() && it.url !in excludedUrls }
        .distinctBy { it.url }
    if (usable.isEmpty()) return emptyList()

    fun isLossless(mime: String, url: String): Boolean =
        isRealLosslessFormat(mimeType = mime, urlOrPath = url)

    // For playback reliability, prioritize M4A/AAC & Opus cleanly while respecting lossless preference
    fun codecRank(mime: String, url: String): Int {
        val lower = mime.lowercase()
        return when {
            isLossless(lower, url) -> 4
            lower.contains("opus") || lower.contains("webm") -> 3
            lower.contains("mp4") || lower.contains("aac") || lower.contains("m4a") -> 2
            else -> 1
        }
    }

    val ordered = when (quality) {
        AudioQualityTier.LOW -> {
            usable.sortedWith(
                compareByDescending<AudioStreamCandidate> { it.isProxied }
                    .thenBy { if (it.bitrate > 0L) it.bitrate else Long.MAX_VALUE }
            )
        }
        AudioQualityTier.NORMAL -> {
            usable.sortedWith(
                compareByDescending<AudioStreamCandidate> { it.isProxied }
                    .thenBy { kotlin.math.abs(it.bitrate - 128_000L) }
            )
        }
        AudioQualityTier.HIGH -> {
            usable.sortedWith(
                compareByDescending<AudioStreamCandidate> { it.isProxied }
                    .thenByDescending { it.bitrate }
                    .thenByDescending { codecRank(it.mimeType, it.url) }
            )
        }
        AudioQualityTier.LOSSLESS -> {
            usable.sortedWith(
                compareByDescending<AudioStreamCandidate> { isLossless(it.mimeType, it.url) }
                    .thenByDescending { it.isProxied }
                    .thenByDescending { it.bitrate }
                    .thenByDescending { codecRank(it.mimeType, it.url) }
            )
        }
    }

    return ordered.map { candidate ->
        val lossless = isLossless(candidate.mimeType, candidate.url)
        val label = when {
            candidate.mimeType.contains("flac", ignoreCase = true) -> "FLAC"
            candidate.mimeType.contains("alac", ignoreCase = true) -> "ALAC"
            candidate.mimeType.contains("wav", ignoreCase = true) -> "WAV"
            candidate.mimeType.contains("opus", ignoreCase = true) -> "OPUS"
            candidate.mimeType.contains("mp4", ignoreCase = true) || candidate.mimeType.contains("aac", ignoreCase = true) -> "AAC"
            candidate.mimeType.contains("mpeg", ignoreCase = true) -> "MP3"
            else -> ""
        }
        ResolvedAudioStream(
            url = candidate.url,
            mimeType = candidate.mimeType,
            bitrate = candidate.bitrate,
            isLossless = lossless,
            codecLabel = label,
            mirrorHost = candidate.mirrorHost
        )
    }
}

internal fun selectBestAudioUrl(
    candidates: List<AudioStreamCandidate>,
    quality: AudioQualityTier
): String? = rankAudioCandidates(candidates, quality).firstOrNull()?.url
