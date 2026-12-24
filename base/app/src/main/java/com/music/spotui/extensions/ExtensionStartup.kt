package com.music.spotui.extensions

import app.myspoti.extensions.Action
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Coalescing, lock-free single-flight refresh coordinator for `Extensions.refreshProvided()`.
 *
 * - Inside [batch] / [suspendBatch], incoming [request] calls record a dirty flag without
 *   recomputing, then flush once when the outermost batch exits (or at explicit [flushPhase]
 *   checkpoints).
 * - Outside a batch, concurrent callers never pile up on a blocking monitor: the first caller
 *   executes [recompute] while concurrent callers mark [pending] and return immediately; the
 *   active runner loops until no pending invalidations remain, guaranteeing serialized publication
 *   with zero lost updates.
 */
internal class ProvidedRefreshBatcher(
    private val recompute: () -> Unit,
) {
    private val batchDepth = AtomicInteger(0)
    private val batchDirty = AtomicBoolean(false)
    private val running = AtomicBoolean(false)
    private val pending = AtomicBoolean(false)

    /** Requests a refresh; deferred while a batch is open, single-flight coalesced otherwise. */
    fun request() {
        if (batchDepth.get() > 0) {
            batchDirty.set(true)
            return
        }
        runSingleFlight()
    }

    /** Flushes deferred invalidations at a startup phase boundary even inside an active batch. */
    fun flushPhase(force: Boolean = false) {
        val wasDirty = batchDirty.getAndSet(false)
        if (wasDirty || force) runSingleFlight()
    }

    /** Runs [block] while deferring all [request] calls into a single flush on outermost exit. */
    inline fun <T> batch(block: () -> T): T {
        beginBatch()
        return try {
            block()
        } finally {
            endBatch()
        }
    }

    /** Suspending equivalent of [batch] for phased cold-start and probe waves. */
    suspend inline fun <T> suspendBatch(block: suspend () -> T): T {
        beginBatch()
        return try {
            block()
        } finally {
            endBatch()
        }
    }

    @PublishedApi
    internal fun beginBatch() {
        batchDepth.incrementAndGet()
    }

    @PublishedApi
    internal fun endBatch() {
        if (batchDepth.decrementAndGet() == 0 && batchDirty.getAndSet(false)) {
            runSingleFlight()
        }
    }

    private fun runSingleFlight() {
        pending.set(true)
        while (true) {
            if (!running.compareAndSet(false, true)) return
            try {
                while (pending.getAndSet(false)) {
                    recompute()
                }
            } finally {
                running.set(false)
            }
            if (!pending.get()) return
        }
    }
}

/**
 * Phased, bounded-parallel cold-start scheduler for installed extensions.
 *
 * Starts extensions in three priority waves so playback and built-in lyrics are ready before
 * remaining add-ons, capping concurrency so cold start never saturates CPU cores or starves
 * the first UI frame.
 */
internal object ExtensionStartup {
    data class Phases(
        val audio: List<InstalledExtension>,
        val builtins: List<InstalledExtension>,
        val addOns: List<InstalledExtension>,
    )

    fun defaultConcurrency(cores: Int = Runtime.getRuntime().availableProcessors()): Int =
        cores.coerceIn(2, 4)

    /** Partitions enabled extensions into startup priority phases, preserving deterministic order. */
    fun partitionPhases(
        extensions: List<InstalledExtension>,
        isBuiltin: (String) -> Boolean = BuiltinExtensions::contains,
    ): Phases {
        val enabled = extensions.filter { it.enabled }.sortedBy { e ->
            when {
                Action.AUDIO_SOURCE.key in e.granted -> 0
                Action.DOWNLOAD_SOURCE.key in e.granted -> 1
                Action.LYRICS_PROVIDE.key in e.granted -> 2
                else -> 3
            }
        }
        val (audio, rest) = enabled.partition { Action.AUDIO_SOURCE.key in it.granted }
        val (builtins, addOns) = rest.partition { isBuiltin(it.id) }
        return Phases(audio = audio, builtins = builtins, addOns = addOns)
    }

    /** Executes [action] over [items] with at most [maxConcurrency] tasks running at once. */
    suspend fun <T> runBounded(
        items: List<T>,
        maxConcurrency: Int = defaultConcurrency(),
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        action: suspend (T) -> Unit,
    ) {
        if (items.isEmpty()) return
        val permits = maxConcurrency.coerceAtLeast(1)
        if (permits == 1 || items.size == 1) {
            for (item in items) action(item)
            return
        }
        val semaphore = Semaphore(permits)
        coroutineScope {
            items.map { item ->
                async(dispatcher) {
                    semaphore.withPermit { action(item) }
                }
            }.awaitAll()
        }
    }

    /**
     * Runs the full cold-start waves inside [batcher] so `refreshProvided()` fires once per
     * completed phase instead of once per extension.
     */
    suspend fun startAll(
        extensions: List<InstalledExtension>,
        batcher: ProvidedRefreshBatcher,
        maxConcurrency: Int = defaultConcurrency(),
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        isBuiltin: (String) -> Boolean = BuiltinExtensions::contains,
        startOne: suspend (InstalledExtension) -> Unit,
        onAudioReady: () -> Unit,
        onBuiltinsReady: () -> Unit,
        onAllReady: () -> Unit,
    ) {
        val phases = partitionPhases(extensions, isBuiltin)
        batcher.suspendBatch {
            runBounded(phases.audio, maxConcurrency, dispatcher, startOne)
            onAudioReady()
            batcher.flushPhase(force = phases.audio.isNotEmpty())

            runBounded(phases.builtins, maxConcurrency, dispatcher, startOne)
            onBuiltinsReady()
            batcher.flushPhase(force = phases.builtins.isNotEmpty())

            runBounded(phases.addOns, maxConcurrency, dispatcher, startOne)
            onAllReady()
            batcher.flushPhase(force = true)
        }
    }
}
