package app.myspoti.host.android

import app.myspoti.spotify.LicenceRefusals.HttpOutcome
import org.junit.Assert.assertEquals
import org.junit.Test

class WebPlayerHostLicenceTest {
    private val audioPath = "/widevine-license/v1/audio/license"
    private val certPath = "/widevine-license/v1/application/certificate"

    @Test fun widevineLicence5xxAnd4xxAreClassifiedForRefusalTracking() {
        assertEquals(HttpOutcome.RATE_LIMITED, WebPlayerHost.classifyLicenceHttpError(audioPath, 429))
        for (code in listOf(400, 401, 403, 404, 499)) {
            assertEquals("status $code", HttpOutcome.CLIENT_REFUSED, WebPlayerHost.classifyLicenceHttpError(audioPath, code))
        }
        for (code in listOf(500, 502, 503, 504, 599)) {
            assertEquals("status $code", HttpOutcome.SERVER_ERROR, WebPlayerHost.classifyLicenceHttpError(audioPath, code))
        }
        assertEquals(HttpOutcome.SERVER_ERROR, WebPlayerHost.classifyLicenceHttpError(certPath, 503))
        assertEquals(HttpOutcome.CLIENT_REFUSED, WebPlayerHost.classifyLicenceHttpError(certPath, 403))
        assertEquals(HttpOutcome.RATE_LIMITED, WebPlayerHost.classifyLicenceHttpError(certPath, 429))
    }

    @Test fun nonErrorStatusesAndUnrelatedPathsAreIgnored() {
        for (code in listOf(0, 200, 204, 302, 399, 600)) {
            assertEquals("status $code", HttpOutcome.NONE, WebPlayerHost.classifyLicenceHttpError(audioPath, code))
        }
        assertEquals(HttpOutcome.NONE, WebPlayerHost.classifyLicenceHttpError(null, 500))
        assertEquals(HttpOutcome.NONE, WebPlayerHost.classifyLicenceHttpError("", 503))
        assertEquals(HttpOutcome.NONE, WebPlayerHost.classifyLicenceHttpError("/connect-state/v1/player/command", 500))
        assertEquals(HttpOutcome.NONE, WebPlayerHost.classifyLicenceHttpError("/connect-state/v1/player/command", 429))
    }
}
