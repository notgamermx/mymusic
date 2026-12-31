package com.mymusic.shared.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InstanceRacerTest {

    @Test
    fun racesInParallelAndPinsFastestInstance() = runBlocking {
        val racer = InstanceRacer(
            instances = listOf("https://slow.example", "https://fast.example", "https://dead.example"),
            hedgeDelayMillis = 500L
        )

        val firstResult = racer.execute { instance ->
            when (instance) {
                "https://dead.example" -> error("unreachable")
                "https://slow.example" -> {
                    delay(400)
                    "slow"
                }
                else -> {
                    delay(20)
                    "fast"
                }
            }
        }
        assertEquals("fast", firstResult)

        // Second call should hit the pinned fast instance directly without needing slow/dead
        val called = mutableListOf<String>()
        val secondResult = racer.execute { instance ->
            called += instance
            "fast-2"
        }
        assertEquals("fast-2", secondResult)
        assertEquals(listOf("https://fast.example"), called)
    }

    @Test
    fun failedInstanceEntersCooldownAndRecoversAfterExpiry() = runBlocking {
        var now = 1_000L
        val racer = InstanceRacer(
            instances = listOf("https://flaky.example", "https://healthy.example"),
            cooldownMillis = 60_000L,
            hedgeDelayMillis = 0L,
            clock = { now }
        )

        val first = racer.execute { instance ->
            if (instance == "https://flaky.example") error("503")
            "ok"
        }
        assertEquals("ok", first)

        // While flaky is in cooldown, only healthy is tried
        val duringCooldown = mutableListOf<String>()
        racer.execute { instance ->
            duringCooldown += instance
            "ok2"
        }
        assertEquals(listOf("https://healthy.example"), duringCooldown)

        // After cooldown expires and healthy fails, flaky is eligible again
        now += 61_000L
        val recovered = racer.execute { instance ->
            if (instance == "https://healthy.example") error("502")
            "recovered-from-flaky"
        }
        assertEquals("recovered-from-flaky", recovered)
    }

    @Test
    fun preferredFailureImmediatelyTriggersFallbackWithoutWaitingForHedgeDelay() = runBlocking {
        val racer = InstanceRacer(
            instances = listOf("https://primary.example", "https://backup.example"),
            hedgeDelayMillis = 5_000L
        )

        // Pin primary first
        assertEquals("p1", racer.execute { instance ->
            if (instance == "https://primary.example") "p1" else {
                delay(200)
                "b1"
            }
        })

        // Now primary fails immediately; backup should run immediately without waiting 5s
        val start = System.currentTimeMillis()
        val res = racer.execute { instance ->
            if (instance == "https://primary.example") error("down")
            "backup-win"
        }
        val elapsed = System.currentTimeMillis() - start
        assertEquals("backup-win", res)
        assertTrue(elapsed < 2_000L, "Expected fast fallback, took ${elapsed}ms")
    }
}
