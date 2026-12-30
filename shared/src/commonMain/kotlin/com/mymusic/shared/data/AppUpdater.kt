package com.mymusic.shared.data

import com.mymusic.shared.platform.PlatformServices
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class UpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val isUpdateAvailable: Boolean,
    val releaseNotes: String,
    val downloadUrl: String?,
    val expectedSha256: String? = null
)

@Serializable
internal data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val draft: Boolean = false,
    val body: String = "",
    val assets: List<GitHubAssetDto> = emptyList()
)

@Serializable
internal data class GitHubAssetDto(
    val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = ""
)

class AppUpdater {
    private val latestReleaseApiUrl = "https://api.github.com/repos/notgamermx/mymusic/releases/latest"
    private val allReleasesApiUrl = "https://api.github.com/repos/notgamermx/mymusic/releases?per_page=5"

    private val client = HttpClient {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; isLenient = true })
        }
    }

    private suspend fun fetchLatestRelease(): GitHubReleaseDto? {
        val latestRes = client.get(latestReleaseApiUrl) {
            header("Accept", "application/vnd.github+json")
        }
        if (latestRes.status.isSuccess()) {
            return latestRes.body()
        }

        val listRes = client.get(allReleasesApiUrl) {
            header("Accept", "application/vnd.github+json")
        }
        if (!listRes.status.isSuccess()) return null
        val releases: List<GitHubReleaseDto> = listRes.body()
        return releases.firstOrNull { !it.draft }
    }

    suspend fun checkForUpdates(): Result<UpdateInfo> {
        val current = PlatformServices.getInstalledVersion()
        return try {
            val release = fetchLatestRelease()
                ?: return Result.success(
                    UpdateInfo(
                        currentVersion = current,
                        latestVersion = current,
                        isUpdateAvailable = false,
                        releaseNotes = "No published releases found yet.",
                        downloadUrl = null
                    )
                )

            val latest = release.tagName.removePrefix("v").removePrefix("V").trim().ifBlank { current }
            val asset = if (PlatformServices.isDesktop()) {
                release.assets.firstOrNull { it.name.endsWith(".exe", ignoreCase = true) }
                    ?: release.assets.firstOrNull { it.name.endsWith(".msi", ignoreCase = true) }
            } else {
                release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
            }
            val available = compareSemver(latest, current) > 0
            Result.success(
                UpdateInfo(
                    currentVersion = current,
                    latestVersion = latest,
                    isUpdateAvailable = available,
                    releaseNotes = release.body.ifBlank { "Performance and stability improvements." },
                    downloadUrl = asset?.browserDownloadUrl
                )
            )
        } catch (e: Exception) {
            Result.success(
                UpdateInfo(
                    currentVersion = current,
                    latestVersion = current,
                    isUpdateAvailable = false,
                    releaseNotes = "Unable to check for updates: ${e.message ?: "network or release API error"}",
                    downloadUrl = null
                )
            )
        }
    }

    suspend fun downloadAndVerifyUpdate(
        info: UpdateInfo,
        onProgress: (Float) -> Unit
    ): Result<String> {
        val url = info.downloadUrl ?: return Result.failure(IllegalStateException("No update package URL available"))
        val ext = when {
            url.endsWith(".exe", ignoreCase = true) -> "exe"
            url.endsWith(".msi", ignoreCase = true) -> "msi"
            else -> "apk"
        }
        val dlResult = PlatformServices.downloadFile(url, "mymusic-update-${info.latestVersion}.$ext", onProgress)
        val path = dlResult.getOrElse { return Result.failure(it) }

        if (!PlatformServices.localFileExists(path)) {
            return Result.failure(IllegalStateException("Downloaded update file is missing or empty"))
        }

        val expectedHash = info.expectedSha256
        if (!expectedHash.isNullOrBlank()) {
            val actualHash = PlatformServices.sha256Hex(path)
            if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                PlatformServices.deleteLocalFile(path)
                return Result.failure(IllegalStateException("Integrity check failed (SHA-256 mismatch)"))
            }
        }
        return Result.success(path)
    }

    fun installUpdate(path: String): Boolean = PlatformServices.installUpdatePackage(path)

    internal fun compareSemver(a: String, b: String): Int {
        val pa = a.split(".").map { it.toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
