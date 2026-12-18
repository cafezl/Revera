package app.myspoti.spotify

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PlaylistLibraryCacheTest {
    @Test fun `reads coalesce and force refresh bypasses cache`() = runTest {
        val cache = PlaylistLibraryCache<List<Int>>()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val first = async { cache.read({ 1 }, { true }) { calls++; started.complete(Unit); release.await(); listOf(1) } }
        started.await()
        val second = async { cache.read({ 1 }, { true }) { calls++; listOf(2) } }
        release.complete(Unit)
        assertEquals(listOf(1), first.await())
        assertEquals(listOf(1), second.await())
        assertEquals(1, calls)
        assertEquals(listOf(3), cache.read({ 1 }, { true }, force = true) { listOf(3) })
    }
    @Test fun `writes and page changes invalidate cached results`() = runTest {
        val cache = PlaylistLibraryCache<Int>()
        var page = 1
        assertEquals(1, cache.read({ page }, { true }) { 1 })
        cache.mutate { Unit }
        assertEquals(2, cache.read({ page }, { true }) { 2 })
        page++
        assertEquals(3, cache.read({ page }, { true }) { 3 })
    }
    @Test fun `expired entries are bounded and never used after invalidation`() = runTest {
        var now = 0L
        val cache = PlaylistLibraryCache<Int>({ now }, 100)
        assertEquals(1, cache.read({ 1 }, { true }) { 1 })
        now = 101
        assertEquals(1, cache.read({ 1 }, { true }) { error("offline") })
        now = 201
        assertTrue(runCatching { cache.read({ 1 }, { true }) { error("offline") } }.isFailure)
        cache.invalidate()
        assertTrue(runCatching { cache.read({ 1 }, { true }) { error("offline") } }.isFailure)
    }
    @Test fun `a response from an invalidated session is rejected`() = runTest {
        val cache = PlaylistLibraryCache<Int>()
        assertTrue(runCatching { cache.read({ 1 }, { true }) { cache.invalidate(); 1 } }.isFailure)
        assertEquals(2, cache.read({ 1 }, { true }) { 2 })
    }
}
