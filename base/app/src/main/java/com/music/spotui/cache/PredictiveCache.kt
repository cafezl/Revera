package com.music.spotui.cache

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 4-tier speculative prefetch coordinator for instant playback starts:
 *
 * | Tier      | Trigger                                | Default payload |
 * |-----------|----------------------------------------|-----------------|
 * | [NEXT]    | immediate next song in queue           | whole track     |
 * | [VISIBLE] | rows visible on screen / in Search     | intro bytes     |
 * | [QUEUE]   | following queue tracks (default 4)     | intro bytes     |
 * | [CONTEXT] | open playlist/album/artist page        | intro bytes     |
 *
 * Automatically pauses while a user-tapped track is starting so background work
 * never competes with the active stream's TLS handshake or first buffer.
 */
class PredictiveCache(
    private val signals: ListeningSignals,
    private val thermalGuard: ThermalGuard,
    private val budget: BackgroundBudget,
    private val mirror: CacheMirror? = null,
    private val isMetered: () -> Boolean,
    private val isCached: (cacheKey: String, requiredBytes: Long) -> Boolean = { key, req ->
        mirror?.hasIntro(key, req) ?: false
    },
    private val fetcher: suspend (PrefetchRequest) -> Long,
    private val maxConcurrency: Int = 2,
    private val introBytes: Long = DEFAULT_INTRO_BYTES,
    private val queueIntroLimit: Int = DEFAULT_QUEUE_INTRO_LIMIT,
    parentScope: CoroutineScope? = null,
) {
    enum class Tier(val weight: Double, val fullTrackByDefault: Boolean) {
        NEXT(weight = 400.0, fullTrackByDefault = true),
        VISIBLE(weight = 200.0, fullTrackByDefault = false),
        QUEUE(weight = 100.0, fullTrackByDefault = false),
        CONTEXT(weight = 25.0, fullTrackByDefault = false),
    }

    data class PrefetchRequest(
        val trackId: String,
        val cacheKey: String,
        val tier: Tier,
        val targetBytes: Long = if (tier.fullTrackByDefault) FULL_TRACK_BYTES else DEFAULT_INTRO_BYTES,
        val estimatedBytes: Long = targetBytes,
    )

    private val scope = parentScope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = ConcurrentHashMap<String, Job>()
    private val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
    private val queueEvents = Channel<PrefetchRequest>(capacity = Channel.UNLIMITED)
    private val interactiveStartActive = AtomicBoolean(false)

    init {
        scope.launch {
            for (req in queueEvents) {
                if (inFlight.containsKey(req.cacheKey)) continue
                val minRequired = if (req.tier.fullTrackByDefault) req.targetBytes else req.targetBytes.coerceAtMost(introBytes)
                if (isCached(req.cacheKey, minRequired)) continue
                if (!thermalGuard.allowsPrefetch()) continue

                val metered = isMetered()
                if (!budget.canSpend(req.estimatedBytes, metered)) continue

                val allowed = thermalGuard.recommendedConcurrency(maxConcurrency)
                if (allowed <= 0) continue

                val job = scope.launch {
                    while (interactiveStartActive.get()) {
                        delay(INTERACTIVE_PAUSE_POLL_MS)
                    }
                    semaphore.withPermit {
                        try {
                            val fetchedBytes = fetcher(req)
                            if (fetchedBytes > 0L) {
                                budget.record(fetchedBytes, metered)
                            }
                        } finally {
                            inFlight.remove(req.cacheKey)
                        }
                    }
                }
                inFlight[req.cacheKey] = job
            }
        }
    }

    /**
     * Call with `true` when the user taps a track and it begins buffering;
     * call with `false` once playback starts (or fails).
     */
    fun setInteractiveStartActive(active: Boolean) {
        interactiveStartActive.set(active)
    }

    fun offerNext(trackId: String, cacheKey: String, fullTrackBytes: Long = FULL_TRACK_BYTES) {
        enqueue(
            listOf(
                PrefetchRequest(
                    trackId = trackId,
                    cacheKey = cacheKey,
                    tier = Tier.NEXT,
                    targetBytes = fullTrackBytes,
                )
            )
        )
    }

    fun offerQueue(items: List<Pair<String, String>>) {
        if (items.isEmpty()) return
        val reqs = ArrayList<PrefetchRequest>()
        reqs.add(
            PrefetchRequest(
                trackId = items[0].first,
                cacheKey = items[0].second,
                tier = Tier.NEXT,
                targetBytes = FULL_TRACK_BYTES,
            )
        )
        items.drop(1).take(queueIntroLimit).forEach { (id, key) ->
            reqs.add(
                PrefetchRequest(
                    trackId = id,
                    cacheKey = key,
                    tier = Tier.QUEUE,
                    targetBytes = introBytes,
                )
            )
        }
        enqueue(reqs)
    }

    fun offerVisible(items: List<Pair<String, String>>) {
        enqueue(
            items.map { (id, key) ->
                PrefetchRequest(
                    trackId = id,
                    cacheKey = key,
                    tier = Tier.VISIBLE,
                    targetBytes = introBytes,
                )
            }
        )
    }

    fun offerContext(items: List<Pair<String, String>>) {
        enqueue(
            items.map { (id, key) ->
                PrefetchRequest(
                    trackId = id,
                    cacheKey = key,
                    tier = Tier.CONTEXT,
                    targetBytes = introBytes,
                )
            }
        )
    }

    fun enqueue(requests: List<PrefetchRequest>) {
        if (requests.isEmpty()) return
        val ranked = requests
            .distinctBy { it.cacheKey }
            .map { req ->
                val sig = signals.score(req.trackId)
                val finiteSig = if (sig.isFinite()) sig else 1_000.0
                req to (req.tier.weight + finiteSig)
            }
            .sortedByDescending { it.second }
        for ((req, _) in ranked) {
            queueEvents.trySend(req)
        }
    }

    fun cancel(cacheKey: String) {
        inFlight.remove(cacheKey)?.cancel()
    }

    fun cancelAll() {
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
    }

    companion object {
        const val DEFAULT_INTRO_BYTES = 512L * 1024L
        const val FULL_TRACK_BYTES = 8L * 1024L * 1024L
        const val DEFAULT_QUEUE_INTRO_LIMIT = 4
        private const val INTERACTIVE_PAUSE_POLL_MS = 120L
    }
}
