package com.music.spotui.ui.immersive.shell.backdrop

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.myspoti.host.android.AppLog
import kotlinx.coroutines.CancellationException

/**
 * User preference for Lite Glass (reduced GPU effects) in the Immersive shell:
 * - [AUTO]: full glass/blur on normal devices; automatically falls back on low-RAM hardware or
 *   after repeated shader / offscreen-layer allocation failures.
 * - [ON]: always draw lightweight translucent surfaces without multi-pass RuntimeShader/RenderEffect.
 * - [OFF]: ignore low-RAM auto-detection and attempt full effects (a fresh failure storm can still
 *   trip the runtime circuit breaker to stop crash loops).
 */
enum class LiteGlassMode(val wire: String) {
    AUTO("auto"),
    ON("on"),
    OFF("off");

    companion object {
        fun fromWire(raw: String?): LiteGlassMode = when (raw?.trim()?.lowercase()) {
            ON.wire -> ON
            OFF.wire -> OFF
            else -> AUTO
        }
    }
}

/** Why Lite Glass is currently active (or [NONE] when full effects are permitted). */
enum class LiteGlassReason {
    NONE,
    MANUAL,
    LOW_RAM,
    RENDER_FAILURE,
}

/** Effective Lite Glass decision and the reason that caused it. */
data class LiteGlassStatus(
    val active: Boolean,
    val reason: LiteGlassReason,
)

/**
 * Pure circuit breaker for repeated GPU shader / offscreen graphics-layer failures.
 * An [OutOfMemoryError] (e.g. Mali `BAD ALLOC`) trips immediately; other errors trip once
 * [threshold] failures accumulate so transient single-frame glitches do not disable glass forever.
 */
internal class RenderFailureCircuitBreaker(
    val threshold: Int = DEFAULT_FAILURE_THRESHOLD,
) {
    private var count = 0

    val failures: Int
        @Synchronized get() = count

    val isTripped: Boolean
        @Synchronized get() = count >= threshold

    /** Records one failure; returns true only on the transition from untripped to tripped. */
    @Synchronized
    fun recordFailure(isOutOfMemory: Boolean = false): Boolean {
        val wasTripped = count >= threshold
        count = if (isOutOfMemory) {
            maxOf(count + 1, threshold)
        } else {
            count + 1
        }
        return !wasTripped && count >= threshold
    }

    @Synchronized
    fun reset() {
        count = 0
    }

    companion object {
        const val DEFAULT_FAILURE_THRESHOLD = 3
    }
}

/** Resolves whether Lite Glass should run given user mode, low-RAM status, and runtime failure state. */
internal fun evaluateLiteGlass(
    mode: LiteGlassMode,
    isLowRamDevice: Boolean,
    renderFailureTripped: Boolean,
): LiteGlassStatus = when (mode) {
    LiteGlassMode.ON -> LiteGlassStatus(active = true, reason = LiteGlassReason.MANUAL)
    LiteGlassMode.AUTO -> when {
        renderFailureTripped -> LiteGlassStatus(active = true, reason = LiteGlassReason.RENDER_FAILURE)
        isLowRamDevice -> LiteGlassStatus(active = true, reason = LiteGlassReason.LOW_RAM)
        else -> LiteGlassStatus(active = false, reason = LiteGlassReason.NONE)
    }
    LiteGlassMode.OFF -> when {
        renderFailureTripped -> LiteGlassStatus(active = true, reason = LiteGlassReason.RENDER_FAILURE)
        else -> LiteGlassStatus(active = false, reason = LiteGlassReason.NONE)
    }
}

/** Detects whether [error] looks like a GPU / native memory allocation failure. */
internal fun isAllocationFailure(error: Throwable): Boolean {
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < 6) {
        if (current is OutOfMemoryError) return true
        val msg = current.message
        if (msg != null && (msg.contains("BAD ALLOC", ignoreCase = true) || msg.contains("out of memory", ignoreCase = true))) {
            return true
        }
        current = current.cause
        depth++
    }
    return false
}

/**
 * Runtime guard shared by the vendored backdrop pipeline (`DrawBackdropModifier`, `LayerBackdrop`,
 * `HighlightModifier`) and the Immersive shell. Observing [tripped] lets Compose immediately tear
 * down offscreen backdrop layers and shaders when a Mali/driver allocation failure happens.
 */
object BackdropSafeMode {
    private val breaker = RenderFailureCircuitBreaker()

    @Volatile
    private var cachedLowRam: Boolean? = null

    /** Compose-observable circuit breaker state. */
    var tripped by mutableStateOf(false)
        private set

    val failureCount: Int get() = breaker.failures

    fun isLowRamDevice(context: Context): Boolean {
        cachedLowRam?.let { return it }
        val lowRam = runCatching {
            context.applicationContext.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        }.getOrDefault(false)
        cachedLowRam = lowRam
        return lowRam
    }

    /** Records a shader/backdrop draw failure and trips Lite Glass once the threshold is reached. */
    fun recordRenderFailure(stage: String, error: Throwable) {
        if (error is CancellationException) return
        val allocFailure = isAllocationFailure(error)
        val newlyTripped = breaker.recordFailure(isOutOfMemory = allocFailure)
        val count = breaker.failures
        if (breaker.isTripped && !tripped) {
            tripped = true
        }
        if (newlyTripped) {
            AppLog.d(
                "glass: tripping Lite Glass safe mode after $count failure(s) at $stage (${error.javaClass.simpleName}: ${error.message})",
            )
        } else if (count <= RenderFailureCircuitBreaker.DEFAULT_FAILURE_THRESHOLD) {
            AppLog.d(
                "glass: backdrop failure #$count at $stage (${error.javaClass.simpleName}: ${error.message})",
            )
        }
    }

    /** Resets the runtime failure circuit breaker (for example when the user explicitly opts back in). */
    fun resetFailures() {
        breaker.reset()
        tripped = false
    }
}
