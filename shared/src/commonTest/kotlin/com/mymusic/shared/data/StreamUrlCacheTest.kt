package com.mymusic.shared.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StreamUrlCacheTest {
    @Test
    fun expiresResolvedUrlsAfterTtl() {
        var now = 1_000L
        val cache = StreamUrlCache(ttlMillis = 500L, clock = { now })
        cache.put("video-1", "https://stream.example/temporary")

        assertEquals("https://stream.example/temporary", cache.get("video-1"))
        now += 501L
        assertNull(cache.get("video-1"))
    }

    @Test
    fun invalidationForcesAResolutionOnNextPlayback() {
        val cache = StreamUrlCache(ttlMillis = 60_000L)
        cache.put("video-1", "https://stream.example/old")
        cache.invalidate("video-1")

        assertNull(cache.get("video-1"))
    }
}
