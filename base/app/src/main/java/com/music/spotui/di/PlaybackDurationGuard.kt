package com.music.spotui.di

import kotlin.math.abs

/**
 * Validates that a resolved audio stream matches the catalog track's expected duration.
 * Catches 30-second previews, wrong live versions, or mismatched extension results.
 */
object PlaybackDurationGuard {
    enum class Verdict {
        OK,
        LIKELY_PREVIEW,
        TOO_SHORT,
        TOO_LONG,
        UNKNOWN,
    }

    data class Result(
        val verdict: Verdict,
        val deltaMs: Long,
        val shouldSkipSource: Boolean,
    )

    fun check(
        catalogDurationMs: Long,
        streamDurationMs: Long,
        toleranceRatio: Double = 0.15,
        minToleranceMs: Long = 8_000L,
    ): Result {
        if (catalogDurationMs <= 0L || streamDurationMs <= 0L) {
            return Result(Verdict.UNKNOWN, 0L, shouldSkipSource = false)
        }
        val delta = streamDurationMs - catalogDurationMs
        val allowed = maxOf(minToleranceMs, (catalogDurationMs * toleranceRatio).toLong())

        // Classic 28–32s preview returned for a full-length song (>60s).
        if (catalogDurationMs >= 60_000L && streamDurationMs in 25_000L..35_000L) {
            return Result(Verdict.LIKELY_PREVIEW, delta, shouldSkipSource = true)
        }
        if (abs(delta) <= allowed) {
            return Result(Verdict.OK, delta, shouldSkipSource = false)
        }
        return if (delta < 0L) {
            Result(Verdict.TOO_SHORT, delta, shouldSkipSource = true)
        } else {
            Result(Verdict.TOO_LONG, delta, shouldSkipSource = abs(delta) > allowed * 2)
        }
    }
}
