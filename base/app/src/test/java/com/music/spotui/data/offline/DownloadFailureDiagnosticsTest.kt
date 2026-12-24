package com.music.spotui.data.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFailureDiagnosticsTest {

    private val flacBridge = TriedDownloadSource("flac-bridge", "FLAC Bridge")
    private val tidalDl = TriedDownloadSource("tidal-dl", "Tidal DL")
    private val qobuzDl = TriedDownloadSource("qobuz-dl", "Qobuz DL")

    @Test
    fun mapsHttpTimeoutRateLimitQualityAndStorageErrors() {
        assertEquals(
            "FLAC Bridge · Server error (HTTP 503)",
            DownloadFailureDiagnostics.describeFailure(
                rawMessage = "none of the 2 files from FLAC Bridge could be fetched: stream HTTP 503",
                triedSources = listOf(flacBridge),
            ),
        )
        assertEquals(
            "FLAC Bridge · Rate limited (HTTP 429)",
            DownloadFailureDiagnostics.describeFailure(
                rawMessage = "stream HTTP 429",
                triedSources = listOf(flacBridge),
            ),
        )
        assertEquals(
            "FLAC Bridge · Timed out",
            DownloadFailureDiagnostics.describeFailure(
                rawMessage = "flac-bridge timeout after 60000 ms",
                triedSources = listOf(flacBridge),
                notAnsweringSources = listOf("FLAC Bridge"),
            ),
        )
        assertEquals(
            "FLAC Bridge · No Hi-Res FLAC available",
            DownloadFailureDiagnostics.describeFailure(
                rawMessage = "no source delivered the required HI_RES quality",
                triedSources = listOf(flacBridge),
                requiredQuality = "HI_RES",
            ),
        )
        assertEquals(
            "FLAC Bridge · No CD FLAC available",
            DownloadFailureDiagnostics.describeFailure(
                rawMessage = "no source delivered the required CD quality",
                triedSources = listOf(flacBridge),
                requiredQuality = "CD",
            ),
        )
        assertEquals(
            "Storage write failed",
            DownloadFailureDiagnostics.describeFailure(
                rawMessage = "ENOSPC (No space left on device)",
            ),
        )
        assertEquals(
            "FLAC Bridge · Source did not return FLAC",
            DownloadFailureDiagnostics.describeFailure(
                rawMessage = "the source did not send a FLAC file",
                triedSources = listOf(flacBridge),
                isUnavailable = true,
            ),
        )
    }

    @Test
    fun mapsUnavailableAcrossTriedSources() {
        assertEquals(
            "Not found on FLAC Bridge, Tidal DL",
            DownloadFailureDiagnostics.describeFailure(
                rawMessage = "no download source has this song",
                triedSources = listOf(flacBridge, tidalDl),
                isUnavailable = true,
            ),
        )
        assertEquals(
            "No matching recording found",
            DownloadFailureDiagnostics.describeFailure(
                rawMessage = "no download source has this song",
                triedSources = emptyList(),
                isUnavailable = true,
            ),
        )
    }

    @Test
    fun picksUntriedAlternateSourceFirstThenRotatesCircularly() {
        val enabled = listOf(flacBridge, tidalDl, qobuzDl)

        // Single source installed: no alternate exists.
        assertNull(
            DownloadFailureDiagnostics.pickAlternateSource(
                enabledSources = listOf(flacBridge),
                triedSources = listOf(flacBridge),
            ),
        )

        // First source tried -> picks second untried source.
        assertEquals(
            tidalDl,
            DownloadFailureDiagnostics.pickAlternateSource(
                enabledSources = enabled,
                triedSources = listOf(flacBridge),
            ),
        )

        // First two tried -> picks third untried source.
        assertEquals(
            qobuzDl,
            DownloadFailureDiagnostics.pickAlternateSource(
                enabledSources = enabled,
                triedSources = listOf(flacBridge, tidalDl),
            ),
        )

        // All sources tried in broadcast round -> rotates past the first tried / last pinned source.
        assertEquals(
            tidalDl,
            DownloadFailureDiagnostics.pickAlternateSource(
                enabledSources = enabled,
                triedSources = enabled,
                lastUsedSourceId = null,
            ),
        )
        assertEquals(
            qobuzDl,
            DownloadFailureDiagnostics.pickAlternateSource(
                enabledSources = enabled,
                triedSources = enabled,
                lastUsedSourceId = tidalDl.id,
            ),
        )
        assertEquals(
            flacBridge,
            DownloadFailureDiagnostics.pickAlternateSource(
                enabledSources = enabled,
                triedSources = enabled,
                lastUsedSourceId = qobuzDl.id,
            ),
        )
    }

    @Test
    fun resolvesPrimaryLogSourceAndRetryableTracks() {
        val enabled = listOf(flacBridge, tidalDl)
        assertEquals(
            tidalDl.id,
            DownloadFailureDiagnostics.primaryLogSourceId(
                triedSources = listOf(flacBridge, tidalDl),
                lastUsedSourceId = null,
                enabledSources = enabled,
            ),
        )
        assertEquals(
            flacBridge.id,
            DownloadFailureDiagnostics.primaryLogSourceId(
                triedSources = emptyList(),
                lastUsedSourceId = null,
                enabledSources = enabled,
            ),
        )
        assertNull(
            DownloadFailureDiagnostics.primaryLogSourceId(
                triedSources = emptyList(),
                lastUsedSourceId = null,
                enabledSources = emptyList(),
            ),
        )

        val statuses = mapOf<String, OfflineStatus>(
            "q1" to OfflineStatus.Queued,
            "d1" to OfflineStatus.Downloading(0.5f),
            "f1" to OfflineStatus.Failed("FLAC Bridge · Timed out", listOf(flacBridge)),
            "u1" to OfflineStatus.Unavailable("Not found on FLAC Bridge", listOf(flacBridge)),
            "ok" to OfflineStatus.Done,
        )
        val retryable = DownloadFailureDiagnostics.retryableTrackIds(statuses.keys) { statuses[it] }
        assertEquals(listOf("f1", "u1"), retryable)
        assertTrue(statuses["f1"] is OfflineStatus.Failed)
        assertTrue(statuses["u1"] is OfflineStatus.Unavailable)
    }
}
