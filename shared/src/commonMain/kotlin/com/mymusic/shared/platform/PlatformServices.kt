package com.mymusic.shared.platform

expect object PlatformServices {
    fun readText(key: String): String?
    fun writeText(key: String, content: String)
    suspend fun downloadFile(url: String, fileName: String, onProgress: (Float) -> Unit): Result<String>
    fun localFileExists(path: String): Boolean
    fun deleteLocalFile(path: String)
    fun getInstalledVersion(): String
    fun isDesktop(): Boolean
    fun sha256Hex(path: String): String
    fun installUpdatePackage(path: String): Boolean
    fun pickTextFile(onResult: (String?) -> Unit)
}
