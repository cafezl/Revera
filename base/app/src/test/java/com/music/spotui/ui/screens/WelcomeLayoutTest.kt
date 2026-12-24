package com.music.spotui.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WelcomeLayoutTest {

    @Test fun portraitPhoneUsesStackedLayout() {
        val metrics = WelcomeLayout.screenMetrics(widthDp = 390f, heightDp = 844f, isTv = false)
        assertFalse(metrics.splitHorizontal)
        assertFalse(metrics.compact)
        assertFalse(metrics.tightLandscape)
        assertEquals(24, metrics.contentHorizontalPaddingDp)
    }

    @Test fun phoneLandscapeUsesTightSplitHorizontalLayout() {
        val metrics = WelcomeLayout.screenMetrics(widthDp = 640f, heightDp = 360f, isTv = false)
        assertTrue(metrics.splitHorizontal)
        assertTrue(metrics.compact)
        assertTrue(metrics.tightLandscape)
        assertEquals(20, metrics.contentHorizontalPaddingDp)
        assertEquals(12, metrics.contentVerticalPaddingDp)
    }

    @Test fun smallPhoneLandscapeStillSplitsWhenShortAndWide() {
        val metrics = WelcomeLayout.screenMetrics(widthDp = 500f, heightDp = 340f, isTv = false)
        assertTrue(metrics.splitHorizontal)
        assertTrue(metrics.tightLandscape)
    }

    @Test fun androidTvUsesSplitLayoutWithTvSafePadding() {
        val metrics = WelcomeLayout.screenMetrics(widthDp = 960f, heightDp = 540f, isTv = true)
        assertTrue(metrics.splitHorizontal)
        assertFalse(metrics.tightLandscape)
        assertEquals(48, metrics.contentHorizontalPaddingDp)
    }

    @Test fun coverWallReducesMemoryOnLowRamAndSkipsNetworkWhenOfflineOrDataSaver() {
        val normal = WelcomeLayout.coverWallSpec(
            isLowRamOrLite = false,
            reduceMotion = false,
            isOnline = true,
            dataSaverActive = false,
        )
        assertEquals(48, normal.totalTiles)
        assertEquals(192, normal.decodePx)
        assertTrue(normal.animate)
        assertTrue(normal.loadNetworkCovers)

        val lite = WelcomeLayout.coverWallSpec(
            isLowRamOrLite = true,
            reduceMotion = false,
            isOnline = true,
            dataSaverActive = false,
        )
        assertEquals(36, lite.totalTiles)
        assertEquals(128, lite.decodePx)
        assertFalse(lite.animate)
        assertTrue(lite.loadNetworkCovers)

        val offline = WelcomeLayout.coverWallSpec(
            isLowRamOrLite = false,
            reduceMotion = false,
            isOnline = false,
            dataSaverActive = false,
        )
        assertFalse(offline.loadNetworkCovers)

        val saver = WelcomeLayout.coverWallSpec(
            isLowRamOrLite = false,
            reduceMotion = false,
            isOnline = true,
            dataSaverActive = true,
        )
        assertFalse(saver.loadNetworkCovers)
    }

    @Test fun driftTranslationStaysWithinHalfCycleBoundsForSeamlessWrap() {
        val cyclePx = 600f
        val speedPx = 30f
        for (sec in listOf(0f, 1.5f, 10f, 19.99f, 20f, 57.3f)) {
            val up = WelcomeLayout.driftTranslationY(sec, speedPx, cyclePx, moveUp = true)
            val down = WelcomeLayout.driftTranslationY(sec, speedPx, cyclePx, moveUp = false)
            assertTrue("up=$up out of [-300, 300]", up in -300f..300f)
            assertTrue("down=$down out of [-300, 300]", down in -300f..300f)
        }
        assertEquals(0f, WelcomeLayout.driftTranslationY(5f, 30f, 0f, moveUp = true), 0.001f)
    }
}
