package com.mymusic.shared.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class ImportedTrackQuery(
    val title: String,
    val artist: String = "",
    val album: String = ""
)

data class ImportProgress(
    val current: Int,
    val total: Int,
    val currentTitle: String
)

data class ImportSummary(
    val totalParsed: Int,
    val matchedCount: Int,
    val duplicateCount: Int,
    val failedCount: Int,
    val matchedTracks: List<Track>,
    val failedItems: List<String>
)

class LikedSongsImporter(
    private val api: AudiusApi,
    private val primaryBackend: MusicBackend? = null
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseInput(rawText: String): Result<List<ImportedTrackQuery>> {
        val trimmed = rawText.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("Input is empty"))
        }

        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            return parseJson(trimmed)
        }
        return parseDelimitedLines(trimmed)
    }

    private fun parseJson(raw: String): Result<List<ImportedTrackQuery>> {
        return try {
            val element = json.parseToJsonElement(raw)
            val array: JsonArray = when (element) {
                is JsonArray -> element
                is JsonObject -> {
                    element["tracks"]?.jsonArray
                        ?: element["likedSongs"]?.jsonArray
                        ?: element["items"]?.jsonArray
                        ?: return Result.failure(IllegalArgumentException("JSON object must contain a 'tracks', 'likedSongs', or 'items' array"))
                }
                else -> return Result.failure(IllegalArgumentException("Unsupported JSON structure"))
            }

            val parsed = array.mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                val trackObj = (obj["track"] as? JsonObject) ?: obj
                val title = trackObj["title"]?.jsonPrimitive?.content
                    ?: trackObj["name"]?.jsonPrimitive?.content
                    ?: trackObj["trackName"]?.jsonPrimitive?.content
                    ?: return@mapNotNull null
                val artist = trackObj["artist"]?.jsonPrimitive?.content
                    ?: trackObj["artistName"]?.jsonPrimitive?.content
                    ?: (trackObj["artists"] as? JsonArray)?.firstOrNull()?.let {
                        (it as? JsonObject)?.get("name")?.jsonPrimitive?.content
                    }
                    ?: ""
                val album = trackObj["album"]?.let {
                    if (it is JsonObject) it["name"]?.jsonPrimitive?.content else it.jsonPrimitive.content
                } ?: ""
                ImportedTrackQuery(title.trim(), artist.trim(), album.trim())
            }
            if (parsed.isEmpty()) {
                Result.failure(IllegalArgumentException("No valid tracks found in JSON"))
            } else {
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("Malformed JSON: ${e.message}"))
        }
    }

    private fun parseDelimitedLines(raw: String): Result<List<ImportedTrackQuery>> {
        val list = raw.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .mapNotNull { line ->
                when {
                    line.contains(" - ") -> {
                        val parts = line.split(" - ", limit = 2)
                        ImportedTrackQuery(title = parts[1].trim(), artist = parts[0].trim())
                    }
                    line.contains(",") -> {
                        val parts = line.split(",")
                        if (parts[0].equals("title", ignoreCase = true)) null
                        else ImportedTrackQuery(
                            title = parts[0].trim(),
                            artist = parts.getOrNull(1)?.trim().orEmpty(),
                            album = parts.getOrNull(2)?.trim().orEmpty()
                        )
                    }
                    else -> ImportedTrackQuery(title = line)
                }
            }
        return if (list.isEmpty()) {
            Result.failure(IllegalArgumentException("No valid track lines found"))
        } else {
            Result.success(list)
        }
    }

    suspend fun importTracks(
        queries: List<ImportedTrackQuery>,
        existingLiked: List<Track>,
        onProgress: (ImportProgress) -> Unit
    ): ImportSummary {
        val existingIds = existingLiked.map { it.id }.toMutableSet()
        val existingKeys = existingLiked.map { "${it.title.lowercase()}|${it.artist.lowercase()}" }.toMutableSet()

        val matched = mutableListOf<Track>()
        val failed = mutableListOf<String>()
        var duplicates = 0

        queries.forEachIndexed { idx, q ->
            onProgress(ImportProgress(idx + 1, queries.size, q.title))
            val searchStr = listOf(q.title, q.artist).filter { it.isNotBlank() }.joinToString(" ")
            val found = try {
                primaryBackend?.search(searchStr, limit = 5)?.firstOrNull()
                    ?: api.searchTracksRanked(searchStr, limit = 8).let { it.originals + it.alternates }.firstOrNull()
            } catch (_: Exception) {
                try {
                    api.searchTracksRanked(searchStr, limit = 8).let { it.originals + it.alternates }.firstOrNull()
                } catch (_: Exception) {
                    null
                }
            }

            if (found == null) {
                failed.add("${q.title}${if (q.artist.isNotBlank()) " — ${q.artist}" else ""}")
            } else {
                val key = "${found.title.lowercase()}|${found.artist.lowercase()}"
                if (existingIds.contains(found.id) || existingKeys.contains(key)) {
                    duplicates++
                } else {
                    existingIds.add(found.id)
                    existingKeys.add(key)
                    matched.add(found)
                }
            }
        }

        return ImportSummary(
            totalParsed = queries.size,
            matchedCount = matched.size,
            duplicateCount = duplicates,
            failedCount = failed.size,
            matchedTracks = matched,
            failedItems = failed
        )
    }
}
