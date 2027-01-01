package com.v2ray.ang.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ServerSelectorTest {

    private val now = 1_000_000_000L

    @Test
    fun `auto order puts fresh working candidates first and fastest on top`() {
        val candidates = listOf(
            candidate("stale", delay = 10, testedAt = now - ServerSelector.TEST_TTL_MS - 1),
            candidate("slow", delay = 80, testedAt = now - 1_000),
            candidate("fast", delay = 30, testedAt = now - 1_000),
        )

        val order = ServerSelector.order(candidates, "stale", preferFastest = true, now = now)

        assertEquals(listOf("fast", "slow", "stale"), order.map { it.guid })
    }

    @Test
    fun `manual mode keeps the chosen server first`() {
        val candidates = listOf(
            candidate("chosen", delay = 0),
            candidate("fast", delay = 30, testedAt = now - 1_000),
        )

        val order = ServerSelector.order(candidates, "chosen", preferFastest = false, now = now)

        assertEquals(listOf("chosen", "fast"), order.map { it.guid })
    }

    @Test
    fun `results older than the TTL are not trusted`() {
        val oldSuccess = candidate("old", delay = 20, testedAt = now - ServerSelector.TEST_TTL_MS - 1)
        val oldFailure = candidate("old-failure", delay = -1, testedAt = now - ServerSelector.TEST_TTL_MS - 1)

        assertFalse(ServerSelector.isFreshSuccess(oldSuccess, now))
        assertFalse(ServerSelector.isFreshFailure(oldFailure, now))
    }

    @Test
    fun `fresh results are trusted`() {
        val success = candidate("ok", delay = 20, testedAt = now - ServerSelector.TEST_TTL_MS)
        val failure = candidate("dead", delay = -1, testedAt = now - 1)

        assertTrue(ServerSelector.isFreshSuccess(success, now))
        assertTrue(ServerSelector.isFreshFailure(failure, now))
    }

    @Test
    fun `rotation reaches the tail of a long subscription`() {
        val candidates = (0 until 10).map { candidate("s$it", delay = -1, testedAt = now - 1) }
        val ordered = ServerSelector.order(candidates, null, preferFastest = true, now = now)

        val first = ServerSelector.window(ordered, null, preferFastest = true, rotationStart = 0, now = now)
        val tail = ServerSelector.window(ordered, null, preferFastest = true, rotationStart = 6, now = now)

        assertEquals(listOf("s0", "s1", "s2", "s3", "s4", "s5"), first.map { it.guid })
        assertEquals(listOf("s6", "s7", "s8", "s9", "s0", "s1"), tail.map { it.guid })
    }

    @Test
    fun `fresh winner is never rotated away`() {
        val candidates = (0 until 10).map { index ->
            if (index == 8) candidate("s$index", delay = 25, testedAt = now - 1)
            else candidate("s$index", delay = -1, testedAt = now - 1)
        }
        val ordered = ServerSelector.order(candidates, null, preferFastest = true, now = now)

        val window = ServerSelector.window(
            ordered,
            null,
            preferFastest = true,
            rotationStart = 6,
            now = now,
        )

        assertEquals("s8", window.first().guid)
    }

    @Test
    fun `manual window keeps selected first even with a rotation cursor`() {
        val candidates = (0 until 8).map { candidate("s$it") }
        val ordered = ServerSelector.order(candidates, "s0", preferFastest = false, now = now)

        val window = ServerSelector.window(
            ordered,
            "s0",
            preferFastest = false,
            rotationStart = 2,
            now = now,
            maxAttempts = 3,
        )

        assertEquals(listOf("s0", "s2", "s3"), window.map { it.guid })
    }

    private fun candidate(guid: String, delay: Long = 0, testedAt: Long = 0) =
        ServerCandidate(guid = guid, delayMillis = delay, testedAtMillis = testedAt)
}
