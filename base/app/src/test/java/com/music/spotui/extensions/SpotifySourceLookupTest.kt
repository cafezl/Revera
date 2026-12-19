package com.music.spotui.extensions

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpotifySourceLookupTest {
    @Test fun coldStartupDoesNotSendPrematureSearchesAndKeepsTheLookupBudget() = runTest {
        val ready = MutableStateFlow(false)
        var started = 0
        var searched = false
        val result = async {
            spotifySourceLookup(ready, { started++ }, {
                searched = true
                delay(8_000)
                "Runaway"
            }, startupMs = 45_000, lookupMs = 10_000)
        }
        testScheduler.advanceTimeBy(30_000)
        assertEquals(1, started)
        assertFalse(searched)
        ready.value = true
        assertEquals("Runaway", result.await())
        assertEquals(38_000L, testScheduler.currentTime)
    }

    @Test fun startupTimeoutDoesNotPoisonTheCatalogueWithFailedSearches() = runTest {
        val result = spotifySourceLookup(MutableStateFlow(false), {}, {
            error("an unready bridge must not be queried")
        }, startupMs = 3_000)
        assertNull(result)
        assertEquals(3_000L, testScheduler.currentTime)
    }

    @Test fun readySessionSearchesImmediatelyAndRetainsNoMatch() = runTest {
        var searched = false
        assertNull(spotifySourceLookup<String>(MutableStateFlow(true), {}, { searched = true; null }))
        assertTrue(searched)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test fun newerPickCancelsStartupWithoutSendingTheOldSearch() = runTest {
        val ready = MutableStateFlow(false)
        var searched = false
        val result = async { spotifySourceLookup(ready, {}, { searched = true; "old" }) }
        runCurrent()
        result.cancel()
        ready.value = true
        runCurrent()
        assertTrue(result.isCancelled)
        assertFalse(searched)
    }

    @Test fun lookupTimeoutCancelsItsNetworkWork() = runTest {
        var cancelled = false
        val result = spotifySourceLookup(MutableStateFlow(true), {}, {
            try { delay(10_000); "late" } finally { cancelled = true }
        }, lookupMs = 2_000)
        assertNull(result)
        assertTrue(cancelled)
        assertEquals(2_000L, testScheduler.currentTime)
    }
}
