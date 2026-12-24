package com.music.spotui.ui.immersive.shell.backdrop

import com.music.spotui.ui.immersive.shell.GlassPath
import com.music.spotui.ui.immersive.shell.LiquidGlassAvailability
import com.music.spotui.ui.immersive.shell.glassPathOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackdropSafeModeTest {

    @Test fun modeWireParsingDefaultsToAuto() {
        assertEquals(LiteGlassMode.AUTO, LiteGlassMode.fromWire(null))
        assertEquals(LiteGlassMode.AUTO, LiteGlassMode.fromWire(""))
        assertEquals(LiteGlassMode.AUTO, LiteGlassMode.fromWire("unknown"))
        assertEquals(LiteGlassMode.ON, LiteGlassMode.fromWire("ON"))
        assertEquals(LiteGlassMode.OFF, LiteGlassMode.fromWire(" off "))
    }

    @Test fun autoModeEnablesLiteGlassOnLowRamOrTrippedBreaker() {
        assertEquals(
            LiteGlassStatus(active = false, reason = LiteGlassReason.NONE),
            evaluateLiteGlass(LiteGlassMode.AUTO, isLowRamDevice = false, renderFailureTripped = false),
        )
        assertEquals(
            LiteGlassStatus(active = true, reason = LiteGlassReason.LOW_RAM),
            evaluateLiteGlass(LiteGlassMode.AUTO, isLowRamDevice = true, renderFailureTripped = false),
        )
        assertEquals(
            LiteGlassStatus(active = true, reason = LiteGlassReason.RENDER_FAILURE),
            evaluateLiteGlass(LiteGlassMode.AUTO, isLowRamDevice = true, renderFailureTripped = true),
        )
    }

    @Test fun manualOnAndOffOverrideLowRamWhileKeepingFailureSafety() {
        assertEquals(
            LiteGlassStatus(active = true, reason = LiteGlassReason.MANUAL),
            evaluateLiteGlass(LiteGlassMode.ON, isLowRamDevice = false, renderFailureTripped = false),
        )
        assertEquals(
            LiteGlassStatus(active = false, reason = LiteGlassReason.NONE),
            evaluateLiteGlass(LiteGlassMode.OFF, isLowRamDevice = true, renderFailureTripped = false),
        )
        assertEquals(
            LiteGlassStatus(active = true, reason = LiteGlassReason.RENDER_FAILURE),
            evaluateLiteGlass(LiteGlassMode.OFF, isLowRamDevice = true, renderFailureTripped = true),
        )
    }

    @Test fun circuitBreakerTripsAfterThresholdOrImmediateOomAndResets() {
        val breaker = RenderFailureCircuitBreaker(threshold = 3)
        assertFalse(breaker.isTripped)
        assertFalse(breaker.recordFailure())
        assertFalse(breaker.recordFailure())
        assertTrue(breaker.recordFailure())
        assertTrue(breaker.isTripped)
        assertEquals(3, breaker.failures)
        // Subsequent failures keep it tripped without reporting a new transition.
        assertFalse(breaker.recordFailure())

        breaker.reset()
        assertFalse(breaker.isTripped)
        assertEquals(0, breaker.failures)

        // Mali BAD ALLOC / OutOfMemoryError trips immediately on first occurrence.
        assertTrue(breaker.recordFailure(isOutOfMemory = true))
        assertTrue(breaker.isTripped)
    }

    @Test fun allocationFailureDetectsOomAndMaliBadAlloc() {
        assertTrue(isAllocationFailure(OutOfMemoryError("bitmap alloc failed")))
        assertTrue(isAllocationFailure(RuntimeException("wrapper", OutOfMemoryError("oom"))))
        assertTrue(isAllocationFailure(IllegalStateException("MALI DEBUG ===BAD ALLOC in shader layer")))
        assertFalse(isAllocationFailure(IllegalArgumentException("invalid uniform")))
    }

    @Test fun glassPathReturnsLiteWheneverLiteGlassIsActive() {
        assertEquals(
            GlassPath.LITE,
            glassPathOf(switchOn = true, availability = LiquidGlassAvailability.AVAILABLE, sdk = 35, liteGlass = true),
        )
        assertEquals(
            GlassPath.LENS,
            glassPathOf(switchOn = true, availability = LiquidGlassAvailability.AVAILABLE, sdk = 35, liteGlass = false),
        )
        assertEquals(
            GlassPath.LIVE_BLUR,
            glassPathOf(switchOn = true, availability = LiquidGlassAvailability.AVAILABLE, sdk = 31, liteGlass = false),
        )
        assertEquals(
            GlassPath.FROST,
            glassPathOf(switchOn = false, availability = LiquidGlassAvailability.AVAILABLE, sdk = 35, liteGlass = false),
        )
    }
}
