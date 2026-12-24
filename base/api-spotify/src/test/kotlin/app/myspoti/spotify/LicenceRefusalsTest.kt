package app.myspoti.spotify

import app.myspoti.spotify.LicenceRefusals.HttpOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LicenceRefusalsTest {
    @Test fun `three refusals within ten seconds`() {
        val r = LicenceRefusals()
        assertFalse(r.record(0)); assertFalse(r.record(4_000))
        assertTrue(r.record(9_000))
    }

    @Test fun `refusals too far apart are songs, not the account`() {
        val r = LicenceRefusals()
        assertFalse(r.record(0)); assertFalse(r.record(6_000))
        assertFalse(r.record(12_000))
    }

    @Test fun `counted again from zero once it fired`() {
        val r = LicenceRefusals()
        repeat(3) { r.record(it * 1_000L) }
        assertFalse(r.record(3_500)); assertFalse(r.record(4_000))
        assertTrue(r.record(4_500))
    }

    @Test fun `reset clears earlier failures so a recovered session starts fresh`() {
        val r = LicenceRefusals(limit = 3, windowMs = 45_000)
        assertFalse(r.record(0))
        assertFalse(r.record(5_000))
        r.reset()
        assertFalse(r.record(6_000))
        assertFalse(r.record(10_000))
        assertTrue(r.record(15_000))
    }

    @Test fun `the song's licence, not the certificate`() {
        assertTrue(LicenceRefusals.isAudio("https://gew4-spclient.spotify.com/widevine-license/v1/audio/license"))
        assertFalse(LicenceRefusals.isAudio("https://gew4-spclient.spotify.com/widevine-license/v1/application/certificate"))
    }

    @Test fun `HTTP status classification covers 4xx, 429 rate limit, and 5xx server errors`() {
        assertEquals(HttpOutcome.RATE_LIMITED, LicenceRefusals.classifyHttpStatus(429))
        for (code in listOf(400, 401, 403, 404, 499)) {
            assertEquals(HttpOutcome.CLIENT_REFUSED, LicenceRefusals.classifyHttpStatus(code), "status $code")
            assertTrue(LicenceRefusals.isLicenceFailureStatus(code), "status $code")
            assertFalse(LicenceRefusals.isServerErrorStatus(code), "status $code")
        }
        for (code in listOf(500, 502, 503, 504, 599)) {
            assertEquals(HttpOutcome.SERVER_ERROR, LicenceRefusals.classifyHttpStatus(code), "status $code")
            assertTrue(LicenceRefusals.isLicenceFailureStatus(code), "status $code")
            assertTrue(LicenceRefusals.isServerErrorStatus(code), "status $code")
        }
        assertFalse(LicenceRefusals.isLicenceFailureStatus(429))
        assertFalse(LicenceRefusals.isServerErrorStatus(429))
        for (code in listOf(0, 200, 204, 302, 399, 600)) {
            assertEquals(HttpOutcome.NONE, LicenceRefusals.classifyHttpStatus(code), "status $code")
            assertFalse(LicenceRefusals.isLicenceFailureStatus(code), "status $code")
            assertFalse(LicenceRefusals.isServerErrorStatus(code), "status $code")
        }
    }
}
