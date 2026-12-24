package app.myspoti.spotify.sync

import app.myspoti.api.sync.ListenSyncRules.Follow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MirrorLicenceGuardTest {
    @Test fun `single failure backs off current track without activating cross-track storm hold`() {
        val g = MirrorLicenceGuard()
        val first = g.recordFailure(now = 4_000L)
        assertEquals(MirrorLicenceGuard.BACKOFF_MS[0], first.delayMs)
        assertFalse(first.storm)
        assertEquals(1, first.failures)
        assertEquals(15_000L, g.holdRemainingMs(4_000L))
        assertEquals(0L, g.stormHoldRemainingMs(4_000L))
    }

    @Test fun `repeated failures escalate exponentially and keep the cap during an ongoing storm`() {
        val g = MirrorLicenceGuard()
        val f1 = g.recordFailure(4_000L)
        val f2 = g.recordFailure(23_000L)
        val f3 = g.recordFailure(57_000L)
        val f4 = g.recordFailure(121_000L)
        val f5 = g.recordFailure(245_000L)

        assertEquals(15_000L, f1.delayMs); assertFalse(f1.storm)
        assertEquals(30_000L, f2.delayMs); assertTrue(f2.storm)
        assertEquals(60_000L, f3.delayMs); assertTrue(f3.storm)
        assertEquals(120_000L, f4.delayMs); assertTrue(f4.storm)
        // Even though 124 s exceeds STORM_WINDOW_MS (90 s), the active storm stays capped until FORGET_MS.
        assertEquals(120_000L, f5.delayMs); assertTrue(f5.storm)
        assertEquals(100_000L, g.stormHoldRemainingMs(265_000L))
        assertEquals(0L, g.stormHoldRemainingMs(365_000L))
    }

    @Test fun `quiet period past forget window resets backoff ladder`() {
        val g = MirrorLicenceGuard()
        g.recordFailure(1_000L)
        assertTrue(g.recordFailure(20_000L).storm)
        val later = g.recordFailure(20_000L + MirrorLicenceGuard.FORGET_MS + 1L)
        assertEquals(15_000L, later.delayMs)
        assertFalse(later.storm)
        assertEquals(1, later.failures)
    }

    @Test fun `healthy playback only resets after surviving past the licence failure window`() {
        val g = MirrorLicenceGuard()
        g.recordFailure(4_000L)
        assertTrue(g.recordFailure(23_000L).storm)
        g.onPlaySent(53_000L)
        // A state arriving immediately after play (before Widevine settles) must not clear the storm.
        g.onHealthyPlayback(53_500L, stableMs = 15_000L)
        assertEquals(60_000L, g.recordFailure(57_000L).delayMs)

        g.onPlaySent(117_000L)
        g.onHealthyPlayback(132_000L, stableMs = 15_000L)
        val afterRecovery = g.recordFailure(140_000L)
        assertEquals(15_000L, afterRecovery.delayMs)
        assertFalse(afterRecovery.storm)
    }

    @Test fun `runaway pause guard pauses each track at most once until the next play`() {
        val g = MirrorLicenceGuard()
        assertTrue(g.shouldPauseRunaway("spotify:track:b"))
        assertFalse(g.shouldPauseRunaway("spotify:track:b"))
        assertTrue(g.shouldPauseRunaway("spotify:track:c"))
        g.onPlaySent(20_000L)
        assertTrue(g.shouldPauseRunaway("spotify:track:b"))
    }

    @Test fun `follow classification covers all local mutations and backoff triggers`() {
        val localMutations = listOf(
            Follow.Next,
            Follow.Previous,
            Follow.Play("spotify:track:x", 0L),
            Follow.Pause,
            Follow.Resume,
            Follow.Seek(5_000L),
        )
        for (f in localMutations) assertTrue(MirrorLicenceGuard.affectsLocal(f), f.toString())

        val pageOnly = listOf(Follow.Nothing, Follow.Retry, Follow.Resend, Follow.Back, Follow.Align(5_000L))
        for (f in pageOnly) assertFalse(MirrorLicenceGuard.affectsLocal(f), f.toString())

        val backoffTriggers = listOf(
            Follow.Next,
            Follow.Previous,
            Follow.Play("spotify:track:x", 0L),
            Follow.Pause,
            Follow.Retry,
            Follow.Resend,
            Follow.Back,
        )
        for (f in backoffTriggers) assertTrue(MirrorLicenceGuard.triggersBackoff(f), f.toString())
        for (f in listOf(Follow.Nothing, Follow.Resume, Follow.Seek(1_000L), Follow.Align(1_000L))) {
            assertFalse(MirrorLicenceGuard.triggersBackoff(f), f.toString())
        }
    }
}
