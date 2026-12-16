package app.myspoti.spotify

import app.myspoti.api.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ClockPublicationTest {
    private val state = PlayerState(item = NowPlaying(kind = ItemKind.TRACK, uri = "spotify:track:a", uid = "1", name = "A", artists = emptyList(), album = null, imageUrl = null, durationMs = 200_000), contextUri = null, isPaused = false, isBuffering = false, positionMs = 1000, timestampMs = 1000, speed = 1.0, shuffle = false, repeat = Repeat.OFF, restrictions = PlayerRestrictions())
    @Test fun `identical clock anchors coalesce briefly but resync each second`() {
        val advanced = state.copy(positionMs = 1200, timestampMs = 1200)
        assertTrue(EngineStates.redundantClockAnchor(state, advanced, 1200))
        assertFalse(EngineStates.redundantClockAnchor(state, advanced, 2000))
        assertEquals(state.positionAt(1500), advanced.positionAt(1500))
    }
    @Test fun `discontinuities and control changes always publish`() {
        val advanced = state.copy(positionMs = 1200, timestampMs = 1200)
        listOf(advanced.copy(positionMs = 1201), advanced.copy(isPaused = true), advanced.copy(isBuffering = true), advanced.copy(shuffle = true), advanced.copy(speed = 1.25), advanced.copy(item = advanced.item!!.copy(uid = "2"))).forEach {
            assertFalse(EngineStates.redundantClockAnchor(state, it, 1200))
        }
    }
}
