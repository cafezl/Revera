package app.myspoti.spotify

import app.myspoti.spotify.bridge.AdSchedule
import app.myspoti.spotify.bridge.Bridge
import app.myspoti.spotify.bridge.BridgeHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Direct WebView playback behaviour under transient and repeated 5xx Widevine audio licence errors. */
class SpotifyPlayerLicenceTest {
    private class FakeHost : BridgeHost {
        override val messages = MutableSharedFlow<String>(extraBufferCapacity = 64)
        val calls = CopyOnWriteArrayList<Pair<String, String>>()
        @Volatile var mediaTime = 0.0
        @Volatile var mediaActive = true
        @Volatile var mediaPaused = false
        override suspend fun evaluate(script: String) {
            val m = Regex("""Myspoti\.call\((\d+), "([^"]+)", (.*)\)\.catch""", RegexOption.DOT_MATCHES_ALL).find(script) ?: return
            calls += m.groupValues[2] to m.groupValues[3]
            val value = if (m.groupValues[2] == "media.state") {
                """{"paused":$mediaPaused,"muted":false,"level":1,"own":1,"time":$mediaTime,"active":$mediaActive,"readyState":2,"networkState":1,"keyWaits":1}"""
            } else "null"
            messages.emit("""{"type":"result","id":${m.groupValues[1]},"ok":true,"value":$value}""")
        }
        suspend fun post(json: String) = messages.emit(json)
    }

    private val time = VirtualTime()
    private lateinit var scope: CoroutineScope
    private lateinit var host: FakeHost
    private lateinit var bridge: Bridge
    private lateinit var player: SpotifyPlayer

    @BeforeEach fun up() {
        AdSchedule.clear()
        scope = time.scope
        host = FakeHost()
        bridge = Bridge(host, scope, time::now)
        player = SpotifyPlayer(bridge, scope)
    }

    @AfterEach fun down() {
        AdSchedule.clear()
        scope.cancel()
    }

    private fun track(name: String) =
        """{"kind":"track","uri":"spotify:track:$name","uid":"u$name","name":"$name","durationMs":200000}"""

    private fun state(item: String, paused: Boolean = false) =
        """{"type":"state","state":{"track":$item,"contextUri":"spotify:playlist:C","next":${track("N")},"isPaused":$paused,"isBuffering":false,
            |"positionMs":0,"timestamp":${time.now()},"restrictions":{}}}""".trimMargin()

    private fun licenceNet(status: Int, path: String = "/widevine-license/v1/audio/license") =
        """{"type":"net","url":"https://gew4-spclient.spotify.com$path","status":$status,"bytes":0,"ms":40}"""

    private fun called(method: String) = host.calls.count { it.first == method }

    private suspend fun waitFor(what: String, ms: Long = 10_000, cond: () -> Boolean) = time.waitFor(what, ms, cond)

    @Test fun `single transient 5xx leaves playback unheld and a 200 resets the counter`() = time.test {
        var skipEvents = 0
        var refusedEvents = 0
        val j1 = scope.launch { player.skipChained.collect { skipEvents++ } }
        val j2 = scope.launch { player.licencesRefused.collect { refusedEvents++ } }

        host.post("""{"type":"ready"}""")
        waitFor("ready") { bridge.ready.value }
        host.post(state(track("A")))
        waitFor("track A") { player.state.value?.item?.uri == "spotify:track:A" }

        host.post(licenceNet(500))
        delay(2_000)
        assertFalse(player.licencesHeld, "single 500 must not hold playback")
        assertEquals(0, called("player.pause"))

        host.post(licenceNet(503))
        delay(2_000)
        assertFalse(player.licencesHeld, "two transient errors still allow recovery")

        // A successful audio licence resets the 5xx counter.
        host.post(licenceNet(200))
        delay(1_000)
        host.post(licenceNet(500))
        delay(1_000)
        host.post(licenceNet(503))
        delay(1_000)
        assertFalse(player.licencesHeld, "errors after a 200 reset must start counting from zero")
        assertEquals(0, skipEvents)
        assertEquals(0, refusedEvents)
        j1.cancel(); j2.cancel()
    }

    @Test fun `repeated 5xx audio licence storm pauses playback, stops skip-chaining and clears on user play`() = time.test {
        var skipEvents = 0
        var refusedEvents = 0
        var reloads = 0
        player.reloadHost = { reloads++ }
        val j1 = scope.launch { player.skipChained.collect { skipEvents++ } }
        val j2 = scope.launch { player.licencesRefused.collect { refusedEvents++ } }

        host.post("""{"type":"ready"}""")
        waitFor("ready") { bridge.ready.value }
        host.post(state(track("A")))
        waitFor("track A") { player.state.value?.item?.uri == "spotify:track:A" }

        host.post(licenceNet(500))
        delay(4_000)
        host.post(state(track("B")))
        host.post(licenceNet(503))
        delay(4_000)
        host.post(state(track("C")))
        host.post(licenceNet(500))

        waitFor("storm hold and pause") { player.licencesHeld && called("player.pause") == 1 }
        assertEquals(1, skipEvents, "5xx storm notifies via skipChained rather than blaming Widevine/account")
        assertEquals(0, refusedEvents)

        // If the page moved onto D before the first pause took effect, onState pauses D once without double-notifying.
        host.post(state(track("D")))
        waitFor("runaway track D paused") { called("player.pause") == 2 }
        host.post(state(track("D"), paused = true))
        delay(20_000)
        assertEquals(1, skipEvents)
        assertEquals(0, reloads, "held player must not reload")

        // Explicit user play lifts the hold so the user can retry once Spotify recovers.
        player.play("spotify:playlist:C", trackUri = "spotify:track:A")
        assertFalse(player.licencesHeld)
        j1.cancel(); j2.cancel()
    }

    @Test fun `repeated 5xx during silent stall recovery stops after one reload instead of looping`() = time.test {
        var reloads = 0
        player.reloadHost = {
            reloads++
            scope.launch {
                delay(400)
                bridge.pageGone()
                delay(400)
                host.post("""{"type":"ready"}""")
                delay(400)
                host.post(state(track("A")))
            }
        }
        host.post("""{"type":"ready"}""")
        waitFor("ready") { bridge.ready.value }
        host.post(state(track("A")))
        waitFor("track A") { player.state.value?.item?.uri == "spotify:track:A" }

        // Initial 500 on track A, followed by 500 after the first silent-stall seek, then 1 reload.
        host.post(licenceNet(500))
        waitFor("first stall seek", ms = 15_000) { called("player.seek") == 1 }
        host.post(licenceNet(503))
        waitFor("single reload attempt", ms = 15_000) { reloads == 1 }
        waitFor("reloaded page ready", ms = 5_000) { bridge.ready.value }

        // Third 5xx after reload trips the storm guard and prevents a second reload.
        host.post(licenceNet(500))
        waitFor("held after 3rd 5xx") { player.licencesHeld }
        delay(35_000)
        assertEquals(1, reloads, "must not enter an infinite page-reload loop under 5xx storm")
    }

    @Test fun `5xx licence errors while mirroring or on the Widevine certificate do not hold direct playback`() = time.test {
        var skipEvents = 0
        val j = scope.launch { player.skipChained.collect { skipEvents++ } }
        host.post("""{"type":"ready"}""")
        waitFor("ready") { bridge.ready.value }
        host.post(state(track("A")))
        waitFor("track A") { player.state.value?.item?.uri == "spotify:track:A" }

        // Certificate 503s are ignored by the audio licence storm counter.
        repeat(4) {
            host.post(licenceNet(503, path = "/widevine-license/v1/application/certificate"))
            delay(500)
        }
        assertFalse(player.licencesHeld)

        // While mirroring, SpotifyListenSync owns the page; SpotifyPlayer must not emit skipChained or pause.
        player.setMirroring(true)
        repeat(4) {
            host.post(licenceNet(500))
            delay(500)
        }
        assertFalse(player.licencesHeld)
        assertEquals(0, called("player.pause"))
        assertEquals(0, skipEvents)
        j.cancel()
    }
}
