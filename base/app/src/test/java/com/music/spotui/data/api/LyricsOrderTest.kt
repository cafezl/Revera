package com.music.spotui.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression tests for PR #122 lyrics provider ordering across sources(), wordFirst(), and lineFallbacks(). */
class LyricsOrderTest {

    @Test fun sortByOrderPreservesDefaultWhenOrderIsEmptyAndPlacesUnlistedLast() {
        val defaults = listOf(
            LyricsApi.Source("spotify", "Spotify", words = true),
            LyricsApi.Source("amll", "AMLL TTML DB", words = true),
            LyricsApi.Source("lrclib", "LRCLIB", words = false),
            LyricsApi.Source("netease", "NetEase", words = true),
            LyricsApi.Source("ext:custom", "Custom"),
        )
        assertEquals(defaults.map { it.id }, LyricsOrder.sortByOrder(defaults, emptyList()) { it.id }.map { it.id })

        val customOrder = listOf("netease", "ext:custom", "lrclib")
        assertEquals(
            listOf("netease", "ext:custom", "lrclib", "spotify", "amll"),
            LyricsOrder.sortByOrder(defaults, customOrder) { it.id }.map { it.id },
        )
    }

    @Test fun pickPreferredHonorsConfiguredOrderForWordAndLineCandidates() {
        val wordCandidates = listOf(
            "spotify" to "sp-words",
            "amll" to "amll-words",
            "betterlyrics" to null,
            "lyricsplus" to "lp-words",
            "kugou" to "kg-words",
        )
        assertEquals("spotify" to "sp-words", LyricsOrder.pickPreferred(wordCandidates, emptyList()))
        assertEquals(
            "kugou" to "kg-words",
            LyricsOrder.pickPreferred(wordCandidates, listOf("betterlyrics", "kugou", "spotify")),
        )
        assertEquals(
            "lyricsplus" to "lp-words",
            LyricsOrder.pickPreferred(wordCandidates, listOf("lyricsplus", "amll", "spotify")),
        )
        assertNull(LyricsOrder.pickPreferred(listOf("spotify" to null, "lrclib" to null), listOf("lrclib", "spotify")))

        val lineCandidates = listOf("lrclib" to "lrc-lines", "netease" to "ne-lines")
        assertEquals("lrclib" to "lrc-lines", LyricsOrder.pickPreferred(lineCandidates, emptyList()))
        assertEquals("netease" to "ne-lines", LyricsOrder.pickPreferred(lineCandidates, listOf("netease", "lrclib")))
    }

    @Test fun earlyWordShortCircuitsRespectUserOrder() {
        // Default empty order: every source ranks Int.MAX_VALUE, so Spotify and AMLL keep default priority.
        assertTrue(LyricsOrder.spotifyWinsWordEarly(emptyList()))
        assertTrue(LyricsOrder.amllWinsWordEarly(emptyList(), spotifyHasUncappedWords = false))
        assertFalse(LyricsOrder.amllWinsWordEarly(emptyList(), spotifyHasUncappedWords = true))

        // Placing AMLL above Spotify prevents Spotify from short-circuiting ahead of AMLL.
        val amllFirst = listOf("amll", "spotify", "betterlyrics")
        assertFalse(LyricsOrder.spotifyWinsWordEarly(amllFirst))
        assertTrue(LyricsOrder.amllWinsWordEarly(amllFirst, spotifyHasUncappedWords = true))

        // Placing a tier-2 source above Spotify and AMLL disables both early short-circuits.
        val tier2First = listOf("betterlyrics", "spotify", "amll")
        assertFalse(LyricsOrder.spotifyWinsWordEarly(tier2First))
        assertFalse(LyricsOrder.amllWinsWordEarly(tier2First, spotifyHasUncappedWords = false))
    }

    @Test fun fallbackAndOptInRulesFollowExplicitUserOrder() {
        assertTrue(LyricsOrder.preferSpotifyOverLrclib(emptyList()))
        assertTrue(LyricsOrder.preferSpotifyOverLrclib(listOf("spotify", "lrclib")))
        assertFalse(LyricsOrder.preferSpotifyOverLrclib(listOf("lrclib", "spotify")))

        assertFalse(LyricsOrder.shouldQueryOptIn("netease", extraSources = false, order = emptyList()))
        assertTrue(LyricsOrder.shouldQueryOptIn("netease", extraSources = true, order = emptyList()))
        assertTrue(LyricsOrder.shouldQueryOptIn("netease", extraSources = false, order = listOf("netease", "lrclib")))
        assertFalse(LyricsOrder.shouldQueryOptIn("genius", extraSources = false, order = listOf("netease", "lrclib")))
    }

    @Test fun sourcesChangedBumpsSourcesTickForReorderInvalidation() {
        val before = LyricsApi.sourcesTick.value
        LyricsApi.sourcesChanged(keepFound = false)
        assertEquals(before + 1, LyricsApi.sourcesTick.value)
    }
}
