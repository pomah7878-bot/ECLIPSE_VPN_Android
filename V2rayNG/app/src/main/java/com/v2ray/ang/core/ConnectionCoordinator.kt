package com.v2ray.ang.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Real HTTPS probe of a single profile (the implementation starts an isolated Xray probe). */
interface ConnectionProbe {
    suspend fun probe(guid: String): Long
}

/** Starts Xray with [guid] and returns true only after a live HTTPS check through that core passed. */
interface ConnectionLauncher {
    suspend fun launch(guid: String): Boolean
}

data class ProbeObservation(val guid: String, val delayMillis: Long)

data class LaunchAttempt(
    val guid: String,
    val probeDelayMillis: Long?,
    val success: Boolean,
)

data class ConnectionOutcome(
    val connectedGuid: String?,
    val attempts: List<LaunchAttempt>,
    val probeObservations: List<ProbeObservation>,
    /** Cursor for the next connection; advances only after the whole window failed. */
    val nextCursor: Int,
)

/**
 * Pure orchestration of auto-selection + fallback:
 *
 * 1. Build the preference order (fresh winners first, selection first or as tie-breaker).
 * 2. Take a window of at most [maxAttempts] nodes; a persisted cursor rotates the window.
 * 3. In auto mode every stale/unknown node is probed with the real HTTPS probe. Only
 *    nodes with a positive result are launched, fastest first. A fresh failure is skipped.
 * 4. Each launched node must pass [ConnectionLauncher.launch] (live core check) before it
 *    can be reported as connected. A probe success alone is never enough.
 */
class ConnectionCoordinator(
    private val probe: ConnectionProbe,
    private val launcher: ConnectionLauncher,
    private val maxAttempts: Int = ServerSelector.MAX_ATTEMPTS,
    private val ttlMs: Long = ServerSelector.TEST_TTL_MS,
) {

    suspend fun connect(
        candidates: List<ServerCandidate>,
        selectedGuid: String?,
        preferFastest: Boolean,
        rotationStart: Int,
        now: Long,
    ): ConnectionOutcome {
        val ordered = ServerSelector.order(candidates, selectedGuid, preferFastest, now, ttlMs)
        val window = ServerSelector.window(
            ordered = ordered,
            selectedGuid = selectedGuid,
            preferFastest = preferFastest,
            rotationStart = rotationStart,
            now = now,
            maxAttempts = maxAttempts,
            ttlMs = ttlMs,
        )
        val observations = mutableListOf<ProbeObservation>()
        val planned = mutableListOf<Pair<ServerCandidate, Long?>>()

        suspend fun probeCandidate(candidate: ServerCandidate): Long {
            currentCoroutineContext().ensureActive()
            val delay = try {
                probe.probe(candidate.guid)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                -1L
            }
            observations += ProbeObservation(candidate.guid, delay)
            return delay
        }

        if (preferFastest) {
            // Auto mode: probe the whole window first, then launch working nodes fastest-first.
            val working = mutableListOf<Pair<ServerCandidate, Long>>()
            window.forEach { candidate ->
                when {
                    ServerSelector.isFreshSuccess(candidate, now, ttlMs) ->
                        working += candidate to candidate.delayMillis

                    ServerSelector.isFreshFailure(candidate, now, ttlMs) -> Unit // skip known dead node

                    else -> {
                        val delay = probeCandidate(candidate)
                        if (delay > 0L) working += candidate to delay
                    }
                }
            }
            planned += working.sortedWith(compareBy({ it.second }, { it.first.guid }))
        } else {
            // Manual mode: the chosen server is attempted first, then fallbacks are probed.
            val selected = window.firstOrNull { it.guid == selectedGuid }
                ?: ordered.firstOrNull { it.guid == selectedGuid }
            if (selected != null) {
                planned += selected to selected.takeIf {
                    ServerSelector.isFreshSuccess(it, now, ttlMs)
                }?.delayMillis
            }
            window.forEach { candidate ->
                if (candidate.guid == selectedGuid) return@forEach
                when {
                    ServerSelector.isFreshSuccess(candidate, now, ttlMs) ->
                        planned += candidate to candidate.delayMillis

                    ServerSelector.isFreshFailure(candidate, now, ttlMs) -> Unit

                    else -> {
                        val delay = probeCandidate(candidate)
                        if (delay > 0L) planned += candidate to delay
                    }
                }
            }
        }

        val attempts = mutableListOf<LaunchAttempt>()
        for ((candidate, probeDelay) in planned) {
            currentCoroutineContext().ensureActive()
            val success = try {
                launcher.launch(candidate.guid)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                false
            }
            attempts += LaunchAttempt(candidate.guid, probeDelay, success)
            if (success) {
                return ConnectionOutcome(
                    connectedGuid = candidate.guid,
                    attempts = attempts,
                    probeObservations = observations,
                    nextCursor = 0,
                )
            }
        }

        val nextCursor = if (ordered.isEmpty()) {
            0
        } else {
            Math.floorMod(rotationStart + window.size, ordered.size)
        }
        return ConnectionOutcome(
            connectedGuid = null,
            attempts = attempts,
            probeObservations = observations,
            nextCursor = nextCursor,
        )
    }
}
