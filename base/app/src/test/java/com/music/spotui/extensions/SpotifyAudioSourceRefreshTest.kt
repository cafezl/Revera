package com.music.spotui.extensions

import android.app.Application
import app.myspoti.extensions.Action
import app.myspoti.extensions.ExtensionPackage
import app.myspoti.extensions.ExtensionRuntime
import app.myspoti.extensions.Hook
import app.myspoti.extensions.Host
import app.myspoti.extensions.HttpRequest
import app.myspoti.extensions.HttpResponse
import app.myspoti.extensions.Manifest
import app.myspoti.extensions.MemoryStorage
import app.myspoti.extensions.SpotifyCall
import app.myspoti.extensions.Storage
import com.music.spotui.data.preferences.SpotifyAudioSourcePref
import com.music.spotui.di.Graph
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Regression test for PR #122: toggling [SpotifyAudioSourcePref] must immediately recompute
 * `Extensions._provided` and clear cached audio misses so extensions ranked below Spotify
 * become active (or yield back to Spotify) without an app restart.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SpotifyAudioSourceRefreshTest {

    private val app get() = RuntimeEnvironment.getApplication()
    private val extId = "app.test.audio.source"
    private var runtime: ExtensionRuntime? = null
    private lateinit var tempDir: File

    private val testHost = object : Host {
        private val store = MemoryStorage()
        override fun storage(extensionId: String): Storage = store
        override fun setting(extensionId: String, key: String): String? = null
        override fun log(extensionId: String, message: String) = Unit
        override fun http(extensionId: String, request: HttpRequest): HttpResponse = HttpResponse(404, emptyMap(), "")
        override suspend fun spotify(extensionId: String, call: SpotifyCall): String = ""
    }

    private fun setField(target: Any, name: String, value: Any?) {
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(target, value)
    }

    private fun getField(target: Any, name: String): Any? =
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(target)

    @Suppress("UNCHECKED_CAST")
    private fun providedFlow(): MutableStateFlow<Extensions.Provided> =
        getField(Extensions, "_provided") as MutableStateFlow<Extensions.Provided>

    @Suppress("UNCHECKED_CAST")
    private fun registryFlow(): MutableStateFlow<Registry> =
        getField(Extensions, "_registry") as MutableStateFlow<Registry>

    @Suppress("UNCHECKED_CAST")
    private fun runtimesMap(): ConcurrentHashMap<String, ExtensionRuntime> =
        getField(Extensions, "runtimes") as ConcurrentHashMap<String, ExtensionRuntime>

    @Before fun setUp() {
        setField(Graph, "app", app)
        app.getSharedPreferences("settings_prefs", 0).edit().clear().commit()
        tempDir = File(app.cacheDir, "ext-spotify-toggle-test").apply {
            deleteRecursively()
            mkdirs()
        }
        setField(Extensions, "dir", tempDir)

        val script = "myspoti.provide('audio-source', function(t) { return null; });"
        val manifestJson = """
            {
              "id": "$extId",
              "name": "Test Audio",
              "version": "1.0.0",
              "versionCode": 1,
              "author": "Test",
              "description": "Test audio source",
              "actions": [
                { "name": "audio.source", "why": "Test audio playback" }
              ]
            }
        """.trimIndent()
        val manifest = Manifest.parse(manifestJson)
        val rt = ExtensionRuntime(
            manifest = manifest,
            script = script,
            host = testHost,
            grantedKeys = setOf(Action.AUDIO_SOURCE.key),
        )
        rt.start()
        assertTrue("Test runtime must register Hook.AUDIO_SOURCE", rt.provides(Hook.AUDIO_SOURCE))
        runtime = rt

        runtimesMap().apply {
            clear()
            put(extId, rt)
        }
        Extensions.packages.apply {
            clear()
            put(extId, ExtensionPackage(manifest, script, null, "0"))
        }

        // Place Spotify ahead of extId so extId is masked while SpotifyAudioSourcePref.on == true.
        registryFlow().value = Registry(
            extensions = listOf(
                InstalledExtension(
                    id = extId,
                    name = "Test Audio",
                    version = "1.0.0",
                    versionCode = 1,
                    author = "Test",
                    sha256 = "0",
                    granted = setOf(Action.AUDIO_SOURCE.key),
                    enabled = true,
                    installedAt = 1L,
                ),
            ),
            priority = mapOf(Action.AUDIO_SOURCE.key to listOf(ACCOUNT_SOURCE, extId)),
        )
        SpotifyAudioSourcePref.set(app, true)
        Extensions.streamingPolicyChanged()
    }

    @After fun tearDown() {
        runtime?.close()
        runtime = null
        runtimesMap().clear()
        Extensions.packages.clear()
        registryFlow().value = Registry()
        tempDir.deleteRecursively()
    }

    @Test fun togglingSpotifyAudioSourcePrefRefreshesProvidedAndClearsMisses() {
        assertTrue(SpotifyAudioSourcePref.on)
        assertEquals(emptyList<String>(), providedFlow().value.audio)
        assertEquals(listOf(ACCOUNT_SOURCE, extId), Extensions.savedSourceLine(Action.AUDIO_SOURCE))

        val misses = getField(Extensions, "misses") as AudioMisses
        misses.record("track-1", ahead = false)
        assertTrue(misses.skips("track-1", ahead = false))

        // Disabling Spotify audio source removes ACCOUNT_SOURCE ahead of extId and must refresh _provided.
        SpotifyAudioSourcePref.set(app, false)
        assertFalse(SpotifyAudioSourcePref.on)
        assertEquals(listOf(extId), Extensions.savedSourceLine(Action.AUDIO_SOURCE))
        assertEquals(listOf(extId), providedFlow().value.audio)
        assertFalse(misses.skips("track-1", ahead = false))

        // Re-enabling Spotify audio source restores ACCOUNT_SOURCE ahead of extId and refreshes _provided again.
        SpotifyAudioSourcePref.set(app, true)
        assertTrue(SpotifyAudioSourcePref.on)
        assertEquals(listOf(ACCOUNT_SOURCE, extId), Extensions.savedSourceLine(Action.AUDIO_SOURCE))
        assertEquals(emptyList<String>(), providedFlow().value.audio)
    }
}
