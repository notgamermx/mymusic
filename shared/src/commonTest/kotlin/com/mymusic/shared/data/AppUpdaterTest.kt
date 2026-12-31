package com.mymusic.shared.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppUpdaterTest {
    @Test
    fun comparesSemverVersionsCorrectly() {
        val updater = AppUpdater()
        try {
            assertTrue(updater.compareSemver("1.2.1", "1.2.0") > 0)
            assertTrue(updater.compareSemver("1.2.0", "1.2.1") < 0)
            assertEquals(0, updater.compareSemver("1.2.0", "1.2"))
            assertTrue(updater.compareSemver("2.0.0", "1.9.9") > 0)
            assertTrue(updater.compareSemver("1.2.1-rc1", "1.2.0") > 0)
            assertEquals(0, updater.compareSemver("1.2.1+build.4", "1.2.1"))
        } finally {
            updater.close()
        }
    }
}
