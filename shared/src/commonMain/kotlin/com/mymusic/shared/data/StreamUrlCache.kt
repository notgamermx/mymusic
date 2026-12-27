package com.mymusic.shared.data

/**
 * Platform-neutral TTL cache based on the stream-expiry/invalidation approach
 * used by Mariana's GPL-3.0 playback cache. Only short-lived resolved URLs are
 * held here; the persistent library stores provider IDs, never signed URLs.
 */
internal class StreamUrlCache(
    private val ttlMillis: Long,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private data class Entry(val url: String, val expiresAtMillis: Long)
    private val entries = mutableMapOf<String, Entry>()

    init {
        require(ttlMillis > 0L) { "ttlMillis must be greater than zero" }
    }

    fun get(key: String): String? {
        val entry = entries[key] ?: return null
        if (entry.expiresAtMillis <= clock()) {
            entries.remove(key)
            return null
        }
        return entry.url
    }

    fun put(key: String, url: String) {
        if (key.isBlank() || url.isBlank()) return
        entries[key] = Entry(url, clock() + ttlMillis)
    }

    fun invalidate(key: String) {
        entries.remove(key)
    }

    fun clear() {
        entries.clear()
    }
}
