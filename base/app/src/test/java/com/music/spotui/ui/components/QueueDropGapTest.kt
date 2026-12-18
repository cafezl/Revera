package com.music.spotui.ui.components

import org.junit.Assert.*
import org.junit.Test

class QueueDropGapTest {
    @Test fun `gap calculation matches removing held row before inserting`() {
        for (count in 1..20) for (source in 0..count + 2) for (slot in -1..count + 1) {
            val others = (1..count).filter { it != source }
            val clamped = slot.coerceIn(0, others.size)
            val expected = when { others.isEmpty() -> null; clamped == others.size -> others.last() + 1; else -> others[clamped] }
            assertEquals(expected, queueDropGap(1, count, source, slot))
        }
    }
}
