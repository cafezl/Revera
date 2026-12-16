package app.myspoti.spotify

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/** One rootlist snapshot, scoped to the account/page and invalidated by local writes. */
internal class PlaylistLibraryCache<T>(
    private val clock: () -> Long = System::nanoTime,
    private val ttlNanos: Long = 300_000_000_000L,
) {
    private data class Snapshot<T>(val page: Int, val revision: Long, val at: Long, val value: T)
    private val revision = AtomicLong()
    private val lock = Mutex()
    @Volatile private var snapshot: Snapshot<T>? = null

    fun invalidate() {
        revision.incrementAndGet()
        snapshot = null
    }

    suspend fun <R> mutate(write: suspend () -> R): R {
        // Even a cancelled or failed response can follow a successful server-side write.
        invalidate()
        try { return write() } finally { invalidate() }
    }

    suspend fun read(page: () -> Int, ready: () -> Boolean, force: Boolean = false, load: suspend () -> T): T {
        // A waiter for an old account must never silently become a read for a new account.
        val requestedPage = page()
        val requestedRevision = revision.get()
        return lock.withLock {
            fun valid() = requestedPage == page() && requestedRevision == revision.get() && ready()
            check(valid()) { "playlist library session changed or is not ready" }
            val previous = snapshot?.takeIf { it.page == requestedPage && it.revision == requestedRevision }
            if (!force && previous != null && clock() - previous.at in 0L until ttlNanos) return@withLock previous.value
            val value = try { load() } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    // Do not serve old permissions to a different session or after a local edit.
                    // A forced refresh reports its failure rather than pretending it succeeded.
                    if (!force && valid() && previous != null && clock() - previous.at in 0L until ttlNanos * 2) return@withLock previous.value
                    throw e
                }
            check(valid()) { "playlist library changed while loading" }
            snapshot = Snapshot(requestedPage, requestedRevision, clock(), value)
            value
        }
    }
}
