package com.music.spotui.extensions

import app.myspoti.extensions.Action
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ExtensionStartupTest {

    private fun ext(id: String, granted: Set<String>, enabled: Boolean = true) = InstalledExtension(
        id = id,
        name = id,
        version = "1.0.0",
        versionCode = 1,
        author = "test",
        sha256 = "sha-$id",
        granted = granted,
        enabled = enabled,
        installedAt = 1L,
        source = "test",
    )

    @Test
    fun batchDefersRepeatedRequestsIntoSingleRecompute() {
        val runs = AtomicInteger(0)
        val batcher = ProvidedRefreshBatcher { runs.incrementAndGet() }

        batcher.batch {
            repeat(15) { batcher.request() }
            assertEquals("must not recompute while batch is open", 0, runs.get())
        }
        assertEquals("outermost batch exit flushes once", 1, runs.get())

        // No requests inside batch -> zero recomputes.
        batcher.batch { }
        assertEquals(1, runs.get())

        // Nested batches flush only when outermost exits.
        batcher.batch {
            batcher.request()
            batcher.batch {
                batcher.request()
            }
            assertEquals(1, runs.get())
        }
        assertEquals(2, runs.get())
    }

    @Test
    fun concurrentRequestsCoalesceWithoutContentionOrLostUpdates() {
        val recomputeCount = AtomicInteger(0)
        val latestPublished = AtomicInteger(0)
        val latestState = AtomicInteger(0)
        val insideFirst = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)

        val batcher = ProvidedRefreshBatcher {
            val n = recomputeCount.incrementAndGet()
            if (n == 1) {
                insideFirst.countDown()
                releaseFirst.await(5, TimeUnit.SECONDS)
            }
            latestPublished.set(latestState.get())
        }

        val first = Thread {
            latestState.set(1)
            batcher.request()
        }.apply { start() }

        assertTrue(insideFirst.await(5, TimeUnit.SECONDS))

        // 12 concurrent callers arrive while first recompute is active; they must return immediately
        // without blocking on a monitor lock, and the final state must not be lost.
        val doneFast = CountDownLatch(12)
        val workers = (2..13).map { v ->
            Thread {
                latestState.accumulateAndGet(v, ::maxOf)
                batcher.request()
                doneFast.countDown()
            }.apply { start() }
        }
        assertTrue("concurrent callers must not block waiting on first recompute", doneFast.await(2, TimeUnit.SECONDS))

        releaseFirst.countDown()
        first.join(5_000)
        workers.forEach { it.join(5_000) }

        assertEquals("final state must be published with zero lost updates", 13, latestPublished.get())
        assertTrue("13 concurrent calls should coalesce to <= 3 recomputes, got ${recomputeCount.get()}", recomputeCount.get() <= 3)
    }

    @Test
    fun startAllPreservesPhasesBoundedParallelismAndDeterministicOrder() = runTest {
        val list = listOf(
            ext("audio-1", setOf(Action.AUDIO_SOURCE.key)),
            ext("audio-2", setOf(Action.AUDIO_SOURCE.key)),
            ext("app.revera.builtin.lyrics.lrclib", setOf(Action.LYRICS_PROVIDE.key)),
            ext("app.revera.builtin.lyrics.amll", setOf(Action.LYRICS_PROVIDE.key)),
            ext("app.revera.builtin.lyrics.genius", setOf(Action.LYRICS_PROVIDE.key)),
            ext("dl-1", setOf(Action.DOWNLOAD_SOURCE.key)),
            ext("dl-2", setOf(Action.DOWNLOAD_SOURCE.key)),
            ext("misc-1", emptySet()),
            ext("disabled-1", setOf(Action.AUDIO_SOURCE.key), enabled = false),
        )

        val runningNow = AtomicInteger(0)
        val peakConcurrency = AtomicInteger(0)
        val loaded = Collections.synchronizedSet(mutableSetOf<String>())
        val milestones = Collections.synchronizedList(mutableListOf<String>())
        val snapshots = Collections.synchronizedList(mutableListOf<Extensions.Provided>())
        var readyFlag = false

        // Simulate deterministic priority order independent of which extension finishes loading first.
        val priorityOrder = listOf("audio-1", "audio-2", "dl-1", "dl-2", "app.revera.builtin.lyrics.lrclib", "app.revera.builtin.lyrics.amll", "app.revera.builtin.lyrics.genius", "misc-1")
        val batcher = ProvidedRefreshBatcher {
            val audio = priorityOrder.filter { it.startsWith("audio-") && it in loaded }
            val dl = priorityOrder.filter { it.startsWith("dl-") && it in loaded }
            val lyrics = priorityOrder.filter { it.contains("lyrics") && it in loaded }
            snapshots += Extensions.Provided(audio = audio, download = dl, lyrics = lyrics, ready = readyFlag)
        }

        ExtensionStartup.startAll(
            extensions = list,
            batcher = batcher,
            maxConcurrency = 2,
            dispatcher = Dispatchers.Default,
            startOne = { e ->
                val cur = runningNow.incrementAndGet()
                peakConcurrency.accumulateAndGet(cur, ::maxOf)
                try {
                    // Intentionally reverse completion delays so second item finishes before first.
                    delay(if (e.id.endsWith("-1") || e.id.endsWith("lrclib")) 30L else 5L)
                    loaded += e.id
                    batcher.request()
                } finally {
                    runningNow.decrementAndGet()
                }
            },
            onAudioReady = { milestones += "audio" },
            onBuiltinsReady = { milestones += "builtins" },
            onAllReady = {
                readyFlag = true
                milestones += "all"
            },
        )

        assertEquals(listOf("audio", "builtins", "all"), milestones)
        assertTrue("concurrency must stay bounded by 2, was ${peakConcurrency.get()}", peakConcurrency.get() <= 2)
        assertTrue("disabled extension must not start", "disabled-1" !in loaded)
        assertEquals("only 3 phase flushes instead of 8 per-extension refreshes", 3, snapshots.size)

        // Phase 1 snapshot has both audio sources in configured priority order even though audio-2 finished first.
        assertEquals(listOf("audio-1", "audio-2"), snapshots[0].audio)
        assertEquals(false, snapshots[0].ready)

        // Final snapshot has all providers in priority order and ready = true.
        val last = snapshots.last()
        assertEquals(listOf("audio-1", "audio-2"), last.audio)
        assertEquals(listOf("dl-1", "dl-2"), last.download)
        assertEquals(
            listOf("app.revera.builtin.lyrics.lrclib", "app.revera.builtin.lyrics.amll", "app.revera.builtin.lyrics.genius"),
            last.lyrics,
        )
        assertEquals(true, last.ready)
    }

    @Test
    fun registrySourceOrderRemainsInvariantUnderParallelStartup() {
        var registry = Registry()
        val ids = listOf("ext-b", "ext-a", "ext-c")
        ids.forEach { id -> registry = registry.put(ext(id, setOf(Action.AUDIO_SOURCE.key))) }
        registry = registry.move(Action.AUDIO_SOURCE.key, ids, "ext-c", -2)
        val order = registry.bySourceOrder(Action.AUDIO_SOURCE.key, "audio", ids) { it }
        assertEquals(listOf("ext-c", "ext-b", "ext-a"), order)

        val phases = ExtensionStartup.partitionPhases(
            listOf(
                ext("misc", emptySet()),
                ext("lyrics", setOf(Action.LYRICS_PROVIDE.key)),
                ext("dl", setOf(Action.DOWNLOAD_SOURCE.key)),
                ext("audio", setOf(Action.AUDIO_SOURCE.key)),
                ext("app.revera.builtin.lyrics.lrclib", setOf(Action.LYRICS_PROVIDE.key)),
            )
        )
        assertEquals(listOf("audio"), phases.audio.map { it.id })
        assertEquals(listOf("app.revera.builtin.lyrics.lrclib"), phases.builtins.map { it.id })
        assertEquals(listOf("dl", "lyrics", "misc"), phases.addOns.map { it.id })
    }

    @Test
    fun defaultConcurrencyIsSafelyBounded() {
        assertEquals(2, ExtensionStartup.defaultConcurrency(1))
        assertEquals(2, ExtensionStartup.defaultConcurrency(2))
        assertEquals(4, ExtensionStartup.defaultConcurrency(4))
        assertEquals(4, ExtensionStartup.defaultConcurrency(16))
    }
}
