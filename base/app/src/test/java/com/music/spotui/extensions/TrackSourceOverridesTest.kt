package com.music.spotui.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackSourceOverridesTest {
    @Test
    fun noOverrideUsesSessionLeadAndSavedOrder() {
        val saved = listOf("ext.a", BuiltinAudioSources.YTM, ACCOUNT_SOURCE, "ext.b")
        val order = TrackSourceOrder.effectiveAudioOrder(
            saved = saved,
            sessionLead = "ext.b",
            trackOverride = null,
            enabled = { true },
        )
        assertEquals(listOf("ext.b", "ext.a", BuiltinAudioSources.YTM, ACCOUNT_SOURCE), order)
    }

    @Test
    fun validTrackOverrideIsStrictlyIsolatedFromOtherExtensions() {
        val saved = listOf("ext.a", BuiltinAudioSources.YTM, ACCOUNT_SOURCE, "ext.b")
        val order = TrackSourceOrder.effectiveAudioOrder(
            saved = saved,
            sessionLead = "ext.b",
            trackOverride = "ext.a",
            enabled = { true },
        )
        assertEquals(listOf("ext.a", ACCOUNT_SOURCE), order)
    }

    @Test
    fun validTrackOverrideWithoutAccountContainsOnlyPinnedSource() {
        val saved = listOf("ext.a", "ext.b")
        val order = TrackSourceOrder.effectiveAudioOrder(
            saved = saved,
            sessionLead = "ext.b",
            trackOverride = "ext.a",
            enabled = { true },
        )
        assertEquals(listOf("ext.a"), order)
    }

    @Test
    fun accountOverrideMovesSpotifyFirstAndEmptiesBeforeAccount() {
        val saved = listOf("ext.a", BuiltinAudioSources.YTM, ACCOUNT_SOURCE)
        val order = TrackSourceOrder.effectiveAudioOrder(
            saved = saved,
            sessionLead = "ext.a",
            trackOverride = ACCOUNT_SOURCE,
            enabled = { true },
        )
        assertEquals(ACCOUNT_SOURCE, order.first())
        assertTrue(BuiltinAudioSources.beforeAccount(order).isEmpty())
    }

    @Test
    fun disabledOrMissingTrackOverrideFallsBackGracefully() {
        val saved = listOf("ext.a", "ext.b", ACCOUNT_SOURCE)
        val disabled = TrackSourceOrder.effectiveAudioOrder(
            saved = saved,
            sessionLead = "ext.b",
            trackOverride = "ext.a",
            enabled = { it != "ext.a" },
        )
        assertEquals(listOf("ext.b", "ext.a", ACCOUNT_SOURCE), disabled)

        val missing = TrackSourceOrder.effectiveAudioOrder(
            saved = saved,
            sessionLead = null,
            trackOverride = "ext.removed",
            enabled = { true },
        )
        assertEquals(saved, missing)
    }

    @Test
    fun downloadOrderIsolatesEnabledOverrideAndFallsBackWhenDisabled() {
        val saved = listOf("dl.first", "dl.second", "dl.third")
        assertEquals(
            listOf("dl.third"),
            TrackSourceOrder.effectiveDownloadOrder(saved, "dl.third") { true },
        )
        assertEquals(
            saved,
            TrackSourceOrder.effectiveDownloadOrder(saved, "dl.third") { it != "dl.third" },
        )
        assertEquals(
            saved,
            TrackSourceOrder.effectiveDownloadOrder(saved, "dl.missing") { true },
        )
    }
}
