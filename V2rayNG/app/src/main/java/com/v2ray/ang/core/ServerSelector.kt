package com.v2ray.ang.core

/**
 * Pure connection-order logic, kept free of Android dependencies so it can be unit tested.
 *
 * A result from the previous real test is trusted only while it is fresh:
 * - fresh success: delay > 0 and younger than [ServerSelector.TEST_TTL_MS];
 * - fresh failure: delay <= 0 and younger than the same TTL.
 * Everything else is stale/unknown and must be probed again.
 */
data class ServerCandidate(
    val guid: String,
    val delayMillis: Long = 0L,
    val testedAtMillis: Long = 0L,
)

object ServerSelector {
    const val MAX_ATTEMPTS = 6
    const val TEST_TTL_MS = 10 * 60 * 1000L

    fun isFreshSuccess(candidate: ServerCandidate, now: Long, ttlMs: Long = TEST_TTL_MS): Boolean =
        candidate.delayMillis > 0L && isFresh(candidate.testedAtMillis, now, ttlMs)

    fun isFreshFailure(candidate: ServerCandidate, now: Long, ttlMs: Long = TEST_TTL_MS): Boolean =
        candidate.delayMillis <= 0L && isFresh(candidate.testedAtMillis, now, ttlMs)

    private fun isFresh(testedAtMillis: Long, now: Long, ttlMs: Long): Boolean =
        testedAtMillis > 0L && now >= testedAtMillis && now - testedAtMillis <= ttlMs

    /**
     * Full preference order. Fresh working servers go first (fastest first). With
     * [preferFastest] the stored selection is only a tie-breaker; otherwise it is
     * always first so a manual choice is honoured before fallbacks.
     */
    fun order(
        candidates: List<ServerCandidate>,
        selectedGuid: String?,
        preferFastest: Boolean,
        now: Long,
        ttlMs: Long = TEST_TTL_MS,
    ): List<ServerCandidate> {
        val unique = candidates.distinctBy { it.guid }
        val freshWorking = unique
            .filter { isFreshSuccess(it, now, ttlMs) }
            .sortedWith(compareBy<ServerCandidate>({ it.delayMillis }, { it.guid }))
        val ordered = LinkedHashMap<String, ServerCandidate>()

        fun add(candidate: ServerCandidate) {
            ordered.putIfAbsent(candidate.guid, candidate)
        }

        if (preferFastest) {
            freshWorking.forEach(::add)
            unique.firstOrNull { it.guid == selectedGuid }?.let(::add)
            unique.forEach(::add)
        } else {
            unique.firstOrNull { it.guid == selectedGuid }?.let(::add)
            freshWorking.forEach(::add)
            unique.forEach(::add)
        }
        return ordered.values.toList()
    }

    /**
     * Attempt window of at most [maxAttempts]. When all nodes fail, the caller advances
     * a persisted cursor so subsequent connections reach the tail of a long subscription.
     * A manual selection stays first in its window; a fresh winner is never rotated away.
     */
    fun window(
        ordered: List<ServerCandidate>,
        selectedGuid: String?,
        preferFastest: Boolean,
        rotationStart: Int,
        now: Long,
        maxAttempts: Int = MAX_ATTEMPTS,
        ttlMs: Long = TEST_TTL_MS,
    ): List<ServerCandidate> {
        if (ordered.isEmpty() || maxAttempts <= 0) return emptyList()
        val limit = ordered.size.coerceAtMost(maxAttempts)
        val hasFreshWinner = ordered.any { isFreshSuccess(it, now, ttlMs) }
        val start = if (hasFreshWinner || ordered.size <= maxAttempts) {
            0
        } else {
            Math.floorMod(rotationStart, ordered.size)
        }
        val rotated = ordered.drop(start) + ordered.take(start)

        val manualFirst = !preferFastest && selectedGuid != null
        if (manualFirst) {
            val selected = rotated.firstOrNull { it.guid == selectedGuid }
                ?: ordered.firstOrNull { it.guid == selectedGuid }
            if (selected != null) {
                return (listOf(selected) + rotated.filter { it.guid != selectedGuid }).take(limit)
            }
        }
        return rotated.take(limit)
    }
}
