package app.myspoti.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PlaybackPositionTest {
    @Test fun invalidResumeUsesSameTrackPosition() { assertEquals(157097L, safeLoadPosition(541555L, 213712L, 157097L)) }
    @Test fun invalidResumeWithoutPreviousStartsAtZero() { assertEquals(0L, safeLoadPosition(541555L, 213712L, null)) }
    @Test fun negativeAndExactEndAreRejected() {
        assertEquals(0L, safeLoadPosition(-1L, 213712L, null))
        assertEquals(0L, safeLoadPosition(213712L, 213712L, null))
    }
    @Test fun validAndUnknownDurationPositionsSurvive() {
        assertEquals(157097L, safeLoadPosition(157097L, 213712L, null))
        assertEquals(123L, safeLoadPosition(123L, 0L, null))
    }
}
