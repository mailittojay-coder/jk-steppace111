package com.steppace.core

import kotlin.math.min

/**
 * A walk in progress. Time is tracked with the monotonic clock (SystemClock.elapsedRealtime)
 * so that wall-clock changes cannot corrupt the timer. [segmentStartElapsed] is null while paused.
 */
data class SessionState(
    val startedAtMs: Long,
    val accumulatedMs: Long = 0L,
    val segmentStartElapsed: Long? = null,
    val steps: Int = 0,
    val distanceM: Double = 0.0,
    val calories: Double = 0.0,
    val bestPaceSecPerKm: Double? = null,
    val splitsSec: List<Int> = emptyList(),
    val lastSplitMovingMs: Long = 0L,
    val splitUnitM: Double = 1000.0,
) {
    val isPaused: Boolean get() = segmentStartElapsed == null

    /** Moving time: banked time plus the currently running segment. */
    fun movingMs(nowElapsed: Long): Long =
        accumulatedMs + (segmentStartElapsed?.let { (nowElapsed - it).coerceAtLeast(0L) } ?: 0L)

    fun avgPaceSecPerKm(nowElapsed: Long): Double? {
        val seconds = movingMs(nowElapsed) / 1000.0
        if (distanceM < 20.0 || seconds < 5.0) return null
        return seconds / (distanceM / 1000.0)
    }

    fun avgCadenceSpm(nowElapsed: Long): Double? {
        val minutes = movingMs(nowElapsed) / 60_000.0
        if (minutes < 0.1 || steps < 10) return null
        return steps / minutes
    }

    /** Apply a burst of [n] steps. Ignored while paused. Records splits and the best pace. */
    fun applySteps(
        n: Int,
        distanceDeltaM: Double,
        kcal: Double,
        currentPaceSecPerKm: Double?,
        nowElapsed: Long,
    ): SessionState {
        if (isPaused) return this

        val newDistance = distanceM + distanceDeltaM
        val moving = movingMs(nowElapsed)

        val newSplits = splitsSec.toMutableList()
        var lastSplit = lastSplitMovingMs
        while (newDistance >= (newSplits.size + 1) * splitUnitM) {
            newSplits.add(((moving - lastSplit) / 1000L).toInt().coerceAtLeast(1))
            lastSplit = moving
        }

        val newSteps = steps + n
        val best = if (currentPaceSecPerKm != null && newSteps >= 15) {
            min(bestPaceSecPerKm ?: Double.MAX_VALUE, currentPaceSecPerKm)
        } else {
            bestPaceSecPerKm
        }

        return copy(
            steps = newSteps,
            distanceM = newDistance,
            calories = calories + kcal,
            bestPaceSecPerKm = best,
            splitsSec = newSplits,
            lastSplitMovingMs = lastSplit,
        )
    }
}

/** Compact text form so a walk survives the process being killed. */
object SessionCodec {
    private const val NONE = "-"

    fun encode(s: SessionState): String = listOf<Any>(
        s.startedAtMs,
        s.accumulatedMs,
        s.segmentStartElapsed ?: NONE,
        s.steps,
        s.distanceM,
        s.calories,
        s.bestPaceSecPerKm ?: NONE,
        s.splitsSec.joinToString(",").ifEmpty { NONE },
        s.lastSplitMovingMs,
        s.splitUnitM,
    ).joinToString("|")

    fun decode(text: String?): SessionState? {
        if (text.isNullOrBlank()) return null
        return try {
            val p = text.split("|")
            if (p.size != 10) return null
            SessionState(
                startedAtMs = p[0].toLong(),
                accumulatedMs = p[1].toLong(),
                segmentStartElapsed = if (p[2] == NONE) null else p[2].toLong(),
                steps = p[3].toInt(),
                distanceM = p[4].toDouble(),
                calories = p[5].toDouble(),
                bestPaceSecPerKm = if (p[6] == NONE) null else p[6].toDouble(),
                splitsSec = if (p[7] == NONE) emptyList() else p[7].split(",").map { it.toInt() },
                lastSplitMovingMs = p[8].toLong(),
                splitUnitM = p[9].toDouble(),
            )
        } catch (e: NumberFormatException) {
            null
        }
    }
}
