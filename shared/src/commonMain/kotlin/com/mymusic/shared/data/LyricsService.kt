package com.mymusic.shared.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translatedText: String? = null
)

data class LyricsResult(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val source: String = "LRCLIB"
)

@Serializable
internal data class LrcLibResponse(
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null
)

enum class TranslationLanguage(val code: String, val label: String) {
    NONE("", "Off (Original)"),
    SPANISH("es", "Spanish"),
    FRENCH("fr", "French"),
    GERMAN("de", "German"),
    HINDI("hi", "Hindi"),
    JAPANESE("ja", "Japanese"),
    KOREAN("ko", "Korean"),
    ARABIC("ar", "Arabic"),
    PORTUGUESE("pt", "Portuguese")
}

class LyricsService {
    private val client = HttpClient {
        install(HttpTimeout) {
            connectTimeoutMillis = 8_000L
            requestTimeoutMillis = 12_000L
            socketTimeoutMillis = 10_000L
        }
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; isLenient = true })
        }
    }

    fun close() {
        client.close()
    }

    private val lyricsCache = mutableMapOf<String, LyricsResult>()
    private val translationCache = mutableMapOf<String, List<String>>()

    suspend fun getLyrics(track: Track): LyricsResult {
        lyricsCache[track.id]?.let { return it }

        val cleanTitle = track.title
            .replace(Regex("\\(.*?\\)|\\[.*?]"), "")
            .trim()
            .ifBlank { track.title }

        val result = try {
            val res: LrcLibResponse = client.get("https://lrclib.net/api/get") {
                parameter("track_name", cleanTitle)
                parameter("artist_name", track.artist)
            }.body()
            parseLrcResponse(res)
        } catch (_: Exception) {
            try {
                val list: List<LrcLibResponse> = client.get("https://lrclib.net/api/search") {
                    parameter("q", "$cleanTitle ${track.artist}")
                }.body()
                list.firstOrNull()?.let { parseLrcResponse(it) }
                    ?: LyricsResult(emptyList(), isSynced = false)
            } catch (_: Exception) {
                LyricsResult(emptyList(), isSynced = false)
            }
        }

        if (result.lines.isNotEmpty()) {
            lyricsCache[track.id] = result
        }
        return result
    }

    suspend fun translateLines(
        trackId: String,
        lines: List<LyricLine>,
        targetLang: TranslationLanguage
    ): List<LyricLine> {
        if (targetLang == TranslationLanguage.NONE || lines.isEmpty()) {
            return lines.map { it.copy(translatedText = null) }
        }
        val cacheKey = "${trackId}_${targetLang.code}"
        translationCache[cacheKey]?.let { cached ->
            return lines.mapIndexed { idx, line ->
                line.copy(translatedText = cached.getOrNull(idx))
            }
        }

        val joined = lines.joinToString("\n") { it.text.ifBlank { "♪" } }
        val translatedJoined = try {
            val raw: String = client.get("https://translate.googleapis.com/translate_a/single") {
                parameter("client", "gtx")
                parameter("sl", "auto")
                parameter("tl", targetLang.code)
                parameter("dt", "t")
                parameter("q", joined)
            }.body()
            val arr = Json.parseToJsonElement(raw).jsonArray
            val sentences = arr[0].jsonArray
            buildString {
                for (item in sentences) {
                    if (item is JsonArray && item.isNotEmpty()) {
                        append(item[0].jsonPrimitive.content)
                    }
                }
            }
        } catch (_: Exception) {
            return lines
        }

        val split = translatedJoined.split("\n")
        translationCache[cacheKey] = split
        return lines.mapIndexed { idx, line ->
            line.copy(translatedText = split.getOrNull(idx)?.trim())
        }
    }

    private fun parseLrcResponse(res: LrcLibResponse): LyricsResult {
        val synced = res.syncedLyrics
        if (!synced.isNullOrBlank()) {
            val regex = Regex("""\[(\d{2}):(\d{2})\.(\d{2,3})]\s*(.*)""")
            val parsed = synced.lines().mapNotNull { line ->
                val m = regex.find(line.trim()) ?: return@mapNotNull null
                val min = m.groupValues[1].toLongOrNull() ?: 0L
                val sec = m.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = m.groupValues[3]
                val ms = if (fracStr.length == 2) (fracStr.toLongOrNull() ?: 0L) * 10 else (fracStr.toLongOrNull() ?: 0L)
                val text = m.groupValues[4].trim()
                LyricLine(timeMs = min * 60_000L + sec * 1000L + ms, text = text.ifBlank { "♪" })
            }
            if (parsed.isNotEmpty()) return LyricsResult(parsed, isSynced = true)
        }

        val plain = res.plainLyrics
        if (!plain.isNullOrBlank()) {
            val lines = plain.lines().filter { it.isNotBlank() }.map { LyricLine(0L, it.trim()) }
            return LyricsResult(lines, isSynced = false)
        }
        return LyricsResult(emptyList(), isSynced = false)
    }
}
