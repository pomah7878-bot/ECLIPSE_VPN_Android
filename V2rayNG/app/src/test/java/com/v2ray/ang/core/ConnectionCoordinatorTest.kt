package com.v2ray.ang.core

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConnectionCoordinatorTest {

    private val now = 2_000_000_000L

    @Test
    fun `auto mode connects to the fastest fresh server`() = runBlocking {
        var probes = 0
        val coordinator = ConnectionCoordinator(
            probe = object : ConnectionProbe {
                override suspend fun probe(guid: String): Long {
                    probes++
                    return 1L
                }
            },
            launcher = object : ConnectionLauncher {
                override suspend fun launch(guid: String): Boolean = true
            },
        )
        val outcome = coordinator.connect(
            candidates = listOf(
                candidate("slow", delay = 80, testedAt = now - 1_000),
                candidate("fast", delay = 30, testedAt = now - 1_000),
            ),
            selectedGuid = "slow",
            preferFastest = true,
            rotationStart = 0,
            now = now,
        )

        assertEquals("fast", outcome.connectedGuid)
        assertEquals(listOf("fast"), outcome.attempts.map { it.guid })
        assertEquals(0, probes)
    }

    @Test
    fun `stale delay is re-probed instead of being trusted`() = runBlocking {
        val coordinator = ConnectionCoordinator(
            probe = object : ConnectionProbe {
                override suspend fun probe(guid: String): Long = 50L
            },
            launcher = object : ConnectionLauncher {
                override suspend fun launch(guid: String): Boolean = true
            },
        )
        val outcome = coordinator.connect(
            candidates = listOf(
                candidate("stale", delay = 10, testedAt = now - ServerSelector.TEST_TTL_MS - 1),
            ),
            selectedGuid = "stale",
            preferFastest = true,
            rotationStart = 0,
            now = now,
        )

        assertEquals("stale", outcome.connectedGuid)
        assertEquals(listOf(ProbeObservation("stale", 50L)), outcome.probeObservations)
        assertEquals(50L, outcome.attempts.single().probeDelayMillis)
    }

    @Test
    fun `fresh failed candidate is skipped in auto mode`() = runBlocking {
        val launched = mutableListOf<String>()
        val coordinator = ConnectionCoordinator(
            probe = object : ConnectionProbe {
                override suspend fun probe(guid: String): Long = error("fresh results must not be probed")
            },
            launcher = object : ConnectionLauncher {
                override suspend fun launch(guid: String): Boolean {
                    launched += guid
                    return true
                }
            },
        )
        val outcome = coordinator.connect(
            candidates = listOf(
                candidate("dead", delay = -1, testedAt = now - 1_000),
                candidate("alive", delay = 30, testedAt = now - 1_000),
            ),
            selectedGuid = "dead",
            preferFastest = true,
            rotationStart = 0,
            now = now,
        )

        assertEquals("alive", outcome.connectedGuid)
        assertEquals(listOf("alive"), launched)
        assertTrue(outcome.probeObservations.isEmpty())
    }

    @Test
    fun `probe success alone does not produce Connected without a live check`() = runBlocking {
        val coordinator = ConnectionCoordinator(
            probe = object : ConnectionProbe {
                override suspend fun probe(guid: String): Long = 40L
            },
            launcher = object : ConnectionLauncher {
                override suspend fun launch(guid: String): Boolean = false
            },
        )
        val outcome = coordinator.connect(
            candidates = listOf(candidate("candidate")),
            selectedGuid = null,
            preferFastest = true,
            rotationStart = 0,
            now = now,
        )

        assertNull(outcome.connectedGuid)
        assertEquals(1, outcome.probeObservations.size)
        assertEquals(1, outcome.attempts.size)
        assertFalse(outcome.attempts.single().success)
    }

    @Test
    fun `manual selection is tried first even when its last result failed`() = runBlocking {
        val launched = mutableListOf<String>()
        val probed = mutableListOf<String>()
        val coordinator = ConnectionCoordinator(
            probe = object : ConnectionProbe {
                override suspend fun probe(guid: String): Long {
                    probed += guid
                    return 40L
                }
            },
            launcher = object : ConnectionLauncher {
                override suspend fun launch(guid: String): Boolean {
                    launched += guid
                    return guid != "selected"
                }
            },
        )
        val outcome = coordinator.connect(
            candidates = listOf(
                candidate("selected", delay = -1, testedAt = now - 1_000),
                candidate("fallback"),
            ),
            selectedGuid = "selected",
            preferFastest = false,
            rotationStart = 0,
            now = now,
        )

        assertEquals("fallback", outcome.connectedGuid)
        assertEquals(listOf("selected", "fallback"), launched)
        assertEquals(listOf("fallback"), probed)
    }

    @Test
    fun `failed window advances the rotation cursor and next connection reaches tail`() = runBlocking {
        val candidates = (0 until 10).map { index ->
            if (index == 9) candidate("s$index")
            else candidate("s$index", delay = -1, testedAt = now - 1_000)
        }
        val coordinator = ConnectionCoordinator(
            probe = object : ConnectionProbe {
                override suspend fun probe(guid: String): Long =
                    if (guid == "s9") 44L else -1L
            },
            launcher = object : ConnectionLauncher {
                override suspend fun launch(guid: String): Boolean = true
            },
        )
        val outcome = coordinator.connect(
            candidates = candidates,
            selectedGuid = null,
            preferFastest = true,
            rotationStart = 6,
            now = now,
        )

        assertEquals("s9", outcome.connectedGuid)
        assertEquals(listOf("s9"), outcome.attempts.map { it.guid })
    }

    @Test
    fun `all live checks failing ends with no connected server`() = runBlocking {
        val coordinator = ConnectionCoordinator(
            probe = object : ConnectionProbe {
                override suspend fun probe(guid: String): Long = 40L
            },
            launcher = object : ConnectionLauncher {
                override suspend fun launch(guid: String): Boolean = false
            },
        )
        val outcome = coordinator.connect(
            candidates = listOf(candidate("a"), candidate("b")),
            selectedGuid = null,
            preferFastest = true,
            rotationStart = 0,
            now = now,
        )

        assertNull(outcome.connectedGuid)
        assertEquals(listOf("a", "b"), outcome.attempts.map { it.guid })
    }

    @Test
    fun `failed window advances the cursor so a later attempt reaches the tail`() = runBlocking {
        val candidates = (0 until 10).map { candidate("s$it") }
        val coordinator = ConnectionCoordinator(
            probe = object : ConnectionProbe {
                override suspend fun probe(guid: String): Long = -1L
            },
            launcher = object : ConnectionLauncher {
                override suspend fun launch(guid: String): Boolean = true
            },
        )
        val first = coordinator.connect(
            candidates = candidates,
            selectedGuid = null,
            preferFastest = true,
            rotationStart = 0,
            now = now,
        )
        assertNull(first.connectedGuid)
        assertEquals(6, first.nextCursor)

        val second = coordinator.connect(
            candidates = candidates,
            selectedGuid = null,
            preferFastest = true,
            rotationStart = first.nextCursor,
            now = now,
        )
        assertNull(second.connectedGuid)
        assertEquals(
            listOf("s6", "s7", "s8", "s9", "s0", "s1"),
            second.probeObservations.map { it.guid },
        )
    }

    private fun candidate(guid: String, delay: Long = 0, testedAt: Long = 0) =
        ServerCandidate(guid = guid, delayMillis = delay, testedAtMillis = testedAt)
}
