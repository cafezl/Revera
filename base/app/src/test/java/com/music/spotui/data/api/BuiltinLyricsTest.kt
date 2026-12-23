package com.music.spotui.data.api

import app.myspoti.extensions.*
import com.music.spotui.extensions.LyricsMerge
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Base64
import java.util.zip.DeflaterOutputStream
import java.io.ByteArrayOutputStream

/** Real bundled packages and sandbox, with fixture HTTP rather than live third-party servers. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
class BuiltinLyricsTest {
    private val sources = listOf("spotify", "amll", "betterlyrics", "lyricsplus", "lrcred", "kugou", "lrclib", "netease", "genius")
    private val assets = File("src/main/assets/builtin-extensions")
    private val track = """{"id":"abc123","uri":"spotify:track:abc123","title":"Song","artist":"Artist","artists":["Artist"],"album":"Album","durationMs":180000,"mode":"default"}"""
    private val xml = """<tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div><p begin="1.000" end="3.000" ttm:agent="v1"><span begin="1.000" end="2.000">Hello</span><span ttm:role="x-bg"><span begin="2.000" end="3.000">(ooh)</span></span></p></div></body></tt>"""

    private fun krc(): String {
        val text = "[1000,1000]<0,500,0>Hello\n[2000,1000]<0,500,0>World\n[3000,1000]<0,500,0>Again"
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out).use { it.write(text.toByteArray()) }
        val key = intArrayOf(64,71,97,119,94,50,116,71,81,54,49,45,206,210,110,105)
        val bytes = out.toByteArray().mapIndexed { i, b -> (b.toInt() xor key[i % key.size]).toByte() }.toByteArray()
        return Base64.getEncoder().encodeToString("krc1".toByteArray() + bytes)
    }

    private inner class FixtureHost : Host {
        val requests = mutableListOf<String>()
        var failureStatus: Int? = null
        val store = MemoryStorage()
        override fun storage(extensionId: String): Storage = store
        override fun setting(extensionId: String, key: String): String? = null
        override fun log(extensionId: String, message: String) {}
        override val supportsLyricsCodecs: Boolean = true
        override fun lyricsCodec(operation: String, input: String): String = LyricsCodec.call(operation, input) { org.kxml2.io.KXmlParser() }
        override suspend fun spotify(extensionId: String, call: SpotifyCall): String {
            assertEquals("extras", call.area); assertEquals("lyrics", call.method)
            return """{"synced":true,"provider":"Spotify","language":"en","background":-1,"text":-2,"highlight":-3,"lines":[{"startMs":1000,"text":"Hello","words":[{"startMs":1000,"text":"Hello"}]}]}"""
        }
        override fun http(extensionId: String, request: HttpRequest): HttpResponse {
            requests += request.url
            failureStatus?.let { return HttpResponse(it, emptyMap(), "unavailable") }
            val url = request.url
            val body = when {
                url.contains("raw.githubusercontent.com") -> xml
                url.contains("lyrics-api.boidu.dev") -> JSONObject().put("ttml", xml).toString()
                url.contains("lyricsplus.") -> """{"metadata":{"title":"Song","artist":"Artist","totalDuration":"3:00","source":"apple"},"lyrics":[{"time":1000,"syllabus":[{"time":1000,"duration":500,"text":"Hello"},{"time":1500,"duration":500,"text":"(ooh)","isBackground":true}]}]}"""
                url.contains("lrc.red/search") -> """{"hits":[{"title":"Song","artist":"Artist","duration":180,"isrc":"US123"}]}"""
                url.contains("lrc.red/s/") -> xml
                url.contains("lrclib.net/api/get") -> """{"trackName":"Song","artistName":"Artist","duration":180,"syncedLyrics":"[00:01.00]Hello"}"""
                url.contains("music.163.com/api/search") -> """{"result":{"songs":[{"id":1,"name":"Song","duration":180000,"artists":[{"name":"Artist"}]}]}}"""
                url.contains("music.163.com/api/song") -> """{"yrc":{"lyric":"[1000,1000](1000,1000,0)Hello"},"tlyric":{"lyric":"[00:01.00]你好"},"romalrc":{"lyric":"[00:01.00]hello"}}"""
                url.contains("lyrics.kugou.com/search") -> """{"candidates":[{"id":"1","accesskey":"test","song":"Song","singer":"Artist","duration":180000}]}"""
                url.contains("lyrics.kugou.com/download") -> JSONObject().put("content", krc()).toString()
                url.contains("genius.com/api/search") -> """{"response":{"sections":[{"hits":[{"result":{"title":"Song","artist_names":"Artist","primary_artist":{"name":"Artist"},"url":"https://genius.com/artist-song-lyrics"}}]}]}}"""
                url.contains("genius.com/artist-song") -> """<div data-lyrics-container="true">Hello<br/>World</div>"""
                else -> error("Unexpected request: $url")
            }
            return HttpResponse(200, emptyMap(), body)
        }
    }

    @Test fun allBundledPackagesAreSignedAndMatchTheirPublishedSources() {
        val key = File(assets, "publisher.key").readText().trim()
        sources.forEach { source ->
            val pkg = ExtensionPackage.read(File(assets, "$source.zip").readBytes())
            PublisherSignature.verify(pkg, key)
            assertEquals("app.revera.builtin.lyrics.$source", pkg.manifest.id)
            val folder = File("../builtin-extensions/lyrics/$source")
            assertEquals(File(folder, "main.js").readText(), pkg.script)
            assertEquals(Manifest.parse(File(folder, "manifest.json").readText()), pkg.manifest)
            assertTrue(pkg.manifest.problems().toString(), pkg.manifest.problems().isEmpty())
        }
    }

    @Test fun everyProviderRunsInTheSandboxAndReturnsUsableLyrics() {
        sources.forEach { source ->
            val pkg = ExtensionPackage.read(File(assets, "$source.zip").readBytes())
            val host = FixtureHost()
            ExtensionRuntime(pkg.manifest, pkg.script, host, pkg.manifest.asks().map { it.key }.toSet()).use { rt ->
                rt.start()
                val raw = rt.call(Hook.LYRICS, track, 5000)
                assertNotNull("$source returned no lyrics", raw)
                val parsed = LyricsResult.parse(raw!!, source)!!
                val result = LyricsMerge.toLyrics(parsed, trustedColors = source == "spotify")
                assertEquals(source, "Hello", result.lines.first().text)
                if (source in listOf("amll", "betterlyrics", "lrcred", "lyricsplus")) {
                    assertEquals("$source dropped backing vocals", "ooh", result.lines.first().background)
                    assertNotNull("$source dropped backing timings", result.lines.first().backgroundWords)
                }
                if (source == "genius") assertEquals(listOf("Hello", "World"), result.lines.map { it.text })
                if (source == "spotify") assertNotNull(result.colors)
                if (source == "netease") assertEquals("你好", result.lines.first().translation)
            }
        }
    }

    @Test fun serviceFailuresAreTemporaryOutcomesRatherThanScriptCrashes() {
        val pkg = ExtensionPackage.read(File(assets, "lrclib.zip").readBytes())
        for (status in listOf(429, 503)) {
            val host = FixtureHost().apply { failureStatus = status }
            ExtensionRuntime(pkg.manifest, pkg.script, host, pkg.manifest.asks().map { it.key }.toSet()).use { rt ->
                rt.start()
                val outcome = Outcome.parse(Hook.LYRICS, rt.call(Hook.LYRICS, track, 5000)!!)!!
                assertFalse(outcome.counts)
                assertEquals(if (status == 429) "rate-limited" else "server-down", outcome.key)
            }
        }
    }

    @Test fun networkPermissionCannotBeBypassedByABuiltIn() {
        val pkg = ExtensionPackage.read(File(assets, "lrclib.zip").readBytes())
        val host = FixtureHost()
        ExtensionRuntime(pkg.manifest, pkg.script, host, setOf("lyrics.provide")).use { rt ->
            rt.start()
            assertThrows(ExtensionException::class.java) { rt.call(Hook.LYRICS, track, 5000) }
        }
        assertTrue(host.requests.isEmpty())
    }

    @Test fun thirdPartyColorsDoNotGainSpotifysResolverPriority() {
        val parsed = LyricsResult.parse("""{"colors":[-1,-2,-3],"lines":[{"time":1000,"text":"Hello"}]}""", "Third party")!!
        assertNull(LyricsMerge.toLyrics(parsed).colors)
    }
}
