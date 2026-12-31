package com.mymusic.shared.platform

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

object AndroidAppContext {
    lateinit var appContext: Context
    var filePickerLauncher: (((String?) -> Unit) -> Unit)? = null
}

actual object PlatformServices {
    private fun dataDir(): File {
        val dir = File(AndroidAppContext.appContext.filesDir, "mymusic_data")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun downloadsDir(): File {
        val dir = File(AndroidAppContext.appContext.filesDir, "mymusic_downloads")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    actual fun readText(key: String): String? {
        val file = File(dataDir(), "$key.json")
        return if (file.exists()) file.readText() else null
    }

    actual fun writeText(key: String, content: String) {
        File(dataDir(), "$key.json").writeText(content)
    }

    actual suspend fun downloadFile(
        url: String,
        fileName: String,
        onProgress: (Float) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val outFile = File(downloadsDir(), fileName)
        val tempFile = File(downloadsDir(), "$fileName.part")
        var conn: HttpURLConnection? = null
        try {
            var currentUrl = url
            var redirects = 0
            while (true) {
                conn = (URI(currentUrl).toURL().openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "MyMusic/1.0")
                }
                val code = conn.responseCode
                if (code in 300..399 && redirects < 10) {
                    val loc = conn.getHeaderField("Location") ?: break
                    currentUrl = URI(currentUrl).resolve(loc).toString()
                    redirects++
                    conn.disconnect()
                    conn = null
                } else {
                    break
                }
            }
            val activeConn = conn ?: return@withContext Result.failure(IllegalStateException("Failed to open connection"))
            if (activeConn.responseCode !in 200..299) {
                return@withContext Result.failure(IllegalStateException("HTTP ${activeConn.responseCode}"))
            }

            val totalBytes = activeConn.contentLengthLong.takeIf { it > 0 } ?: -1L
            activeConn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(8192)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0) {
                            onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        } else {
                            onProgress(0.5f)
                        }
                    }
                }
            }
            if (outFile.exists()) outFile.delete()
            if (!tempFile.renameTo(outFile)) {
                tempFile.copyTo(outFile, overwrite = true)
                tempFile.delete()
            }
            onProgress(1f)
            Result.success(outFile.absolutePath)
        } catch (e: Exception) {
            if (tempFile.exists()) tempFile.delete()
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    actual fun localFileExists(path: String): Boolean {
        val f = File(path)
        return f.exists() && f.length() > 0L
    }

    actual fun deleteLocalFile(path: String) {
        val f = File(path)
        if (f.exists()) f.delete()
    }

    actual fun getInstalledVersion(): String {
        return try {
            val ctx = AndroidAppContext.appContext
            val pInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            pInfo.versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    actual fun isDesktop(): Boolean = false

    actual fun sha256Hex(path: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        File(path).inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val r = input.read(buf)
                if (r == -1) break
                digest.update(buf, 0, r)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    actual fun installUpdatePackage(path: String): Boolean {
        return try {
            val ctx = AndroidAppContext.appContext
            val file = File(path)
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    actual fun pickTextFile(onResult: (String?) -> Unit) {
        val launcher = AndroidAppContext.filePickerLauncher
        if (launcher != null) launcher(onResult) else onResult(null)
    }
}
