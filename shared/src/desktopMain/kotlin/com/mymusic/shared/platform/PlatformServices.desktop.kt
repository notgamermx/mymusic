package com.mymusic.shared.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.swing.JFileChooser

actual object PlatformServices {
    private fun dataDir(): File {
        val dir = File(System.getProperty("user.home"), ".mymusic/data")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun downloadsDir(): File {
        val dir = File(System.getProperty("user.home"), ".mymusic/downloads")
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
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            if (conn.responseCode !in 200..299) {
                return@withContext Result.failure(IllegalStateException("HTTP ${conn.responseCode}"))
            }
            val totalBytes = conn.contentLengthLong.takeIf { it > 0 } ?: -1L
            val outFile = File(downloadsDir(), fileName)
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buffer = ByteArray(8192)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0) {
                            onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            onProgress(1f)
            Result.success(outFile.absolutePath)
        } catch (e: Exception) {
            Result.failure(e)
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

    actual fun getInstalledVersion(): String = "1.0.0"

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

    actual fun installUpdatePackage(path: String): Boolean = false

    actual fun pickTextFile(onResult: (String?) -> Unit) {
        val chooser = JFileChooser()
        val result = chooser.showOpenDialog(null)
        if (result == JFileChooser.APPROVE_OPTION) {
            onResult(chooser.selectedFile.readText())
        } else {
            onResult(null)
        }
    }
}
