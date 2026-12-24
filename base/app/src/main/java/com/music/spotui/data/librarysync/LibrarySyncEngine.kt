/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.librarysync

import androidx.room.withTransaction
import app.myspoti.catalog.Match
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Persist before sending. A lost response is reconciled against the remote account before retry. */
class LibrarySyncEngine(
    private val db: SyncDatabase,
    private val provider: (String) -> SyncProvider,
    private val now: () -> Long = System::currentTimeMillis,
    private val wait: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val permitted: suspend (SyncJob) -> Boolean = { true },
    private val resolveConcurrency: Int = 1,
) {
    private val dao = db.sync()
    private val json = Json
    private var writes = 0
    private var lastSourceCheckAt = Long.MIN_VALUE
    private var lastTargetCheckAt = Long.MIN_VALUE
    private val checkedSnapshots = mutableSetOf<String>()
    private lateinit var source: SyncProvider
    private lateinit var target: SyncProvider

    /** Bounded execution; caller supplies exclusivity shared with import, pause, and foreground work. */
    suspend fun run(maxWrites: Int = 35, maxSteps: Int = 100) {
        var job = dao.job() ?: return
        if (job.paused || job.cooldownUntil > now() || !permitted(job)) return
        if (job.finished) {
            if (job.nextScanAt > now()) return
            refresh(db, now())
            job = dao.job()!!
        }
        source = provider(job.source)
        target = provider(job.target)
        writes = 0
        lastSourceCheckAt = Long.MIN_VALUE
        lastTargetCheckAt = Long.MIN_VALUE
        try {
            checkAccounts(job, requireSource = !job.snapshotDone, force = true)
            repeat(maxSteps) {
                currentCoroutineContext().ensureActive()
                job = dao.job() ?: return
                if (job.paused || job.cooldownUntil > now() || !permitted(job)) return
                if (writes >= maxWrites) return
                if (!job.snapshotDone) {
                    snapshot(job)
                    job = dao.job()!!
                    if (!job.fast) return@repeat
                }
                val window = dao.pendingTracks(RESOLVE_WINDOW)
                if (window.isNotEmpty()) resolve(window)
                applyLikes(maxWrites)
                applyPlaylists(maxWrites)
                val remaining = dao.hasRemainingOps() || dao.hasUnfinishedPlaylists()
                val unresolved = dao.hasUnresolvedMappings()
                job = dao.job()!!
                if (job.snapshotDone && !remaining && !unresolved) {
                    dao.save(job.copy(finished = true, nextScanAt = now() + DAY, message = "DONE"))
                    return
                }
                if (window.isEmpty() && job.snapshotDone) return
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Portable status never contains raw transport errors, response JSON, tokens or headers.
            job = dao.job() ?: return
            when (e) {
                is AccountChanged -> dao.save(job.copy(paused = true, message = "ACCOUNT_CHANGED"))
                is TargetChanged -> dao.save(job.copy(paused = true, message = "TARGET_CHANGED"))
                is BudgetReached -> dao.save(job.copy(cooldownUntil = e.until, message = "DAILY_LIMIT"))
                is app.myspoti.api.account.SignedOut -> dao.save(job.copy(paused = true, message = "SIGN_IN"))
                is app.myspoti.ytmusic.YtmHttpFailure -> dao.save(job.copy(
                    cooldownUntil = now() + maxOf(2 * 3_600_000L, e.retryAfterMs ?: 0), message = "RETRY"))
                else -> dao.save(job.copy(cooldownUntil = now() + 2 * 3_600_000L, message = "RETRY"))
            }
        }
    }

    private suspend fun checkAccounts(job: SyncJob, requireSource: Boolean = false, force: Boolean = false) {
        val t = now()
        if (requireSource && (force || lastSourceCheckAt == Long.MIN_VALUE || t - lastSourceCheckAt >= ACCOUNT_CHECK_TTL_MS)) {
            if (source.accountId() != job.sourceAccount) throw AccountChanged()
            lastSourceCheckAt = t
        }
        if (force || lastTargetCheckAt == Long.MIN_VALUE || t - lastTargetCheckAt >= ACCOUNT_CHECK_TTL_MS) {
            if (target.accountId() != job.targetAccount) throw AccountChanged()
            lastTargetCheckAt = t
        }
    }

    private suspend fun snapshot(job: SyncJob) {
        checkAccounts(job, requireSource = true)
        val playlist = if (!job.likes || job.likesDone) dao.firstIncompletePlaylist() else null
        if ((!job.likes || job.likesDone) && playlist == null) {
            dao.save(job.copy(snapshotDone = true, message = "RESOLVE")); return
        }
        val cursor = playlist?.cursor ?: job.likesCursor.takeIf { playlist == null }
        val snapshotKey = playlist?.sourceId ?: "likes"
        val previousHead = playlist?.head ?: job.likesHead.takeIf { playlist == null }
        if (cursor != null && checkedSnapshots.add(snapshotKey)) {
            val first = source.page(playlist?.sourceId, null)
            if (previousHead != null && fingerprint(first) != previousHead) {
                restartSnapshot(job, playlist); return
            }
            wait(READ_DELAY_MS)
        }
        val page = try { source.page(playlist?.sourceId, cursor) }
        catch (e: app.myspoti.ytmusic.YtmHttpFailure) {
            if (cursor != null && e.status == 400) { restartSnapshot(job, playlist); return }
            throw e
        }
        check(page.next == null || page.next != cursor) { "Repeated source page" }
        val head = if (cursor == null) fingerprint(page) else previousHead
        if (cursor != null && page.next == null && head != null) {
            wait(READ_DELAY_MS)
            if (fingerprint(source.page(playlist?.sourceId, null)) != head) { restartSnapshot(job, playlist); return }
        }
        // Rechecking also prevents a read from another account being merged into this snapshot.
        checkAccounts(job, requireSource = true)
        val songIds = page.songs.map { it.uri }.distinct()
        val old = songIds.chunked(500).flatMap { dao.tracksByIds(it) }.associateBy { it.sourceId }
        val existingMappings = songIds.chunked(500).flatMap { dao.existingMappingIds(it) }.toSet()
        val rows = page.songs.mapIndexed { index, t ->
            val previous = old[t.uri]
            SourceTrack(t.uri, t.name, Match.title(t.name), t.artists.firstOrNull()?.name.orEmpty(),
                t.album?.uri, t.album?.name, t.durationMs, if (source.id == "ytmusic" && !t.explicit) null else t.explicit,
                likedOrder = if (playlist == null) previous?.likedOrder ?: job.orderBase - (job.likesRead + index) else previous?.likedOrder)
        }
        val likeKeys = if (playlist == null) rows.map { "like:${it.sourceId}" }.distinct() else emptyList()
        val existingOps = if (likeKeys.isEmpty()) emptySet() else likeKeys.chunked(500).flatMap { dao.existingOperationKeys(it) }.toSet()
        db.withTransaction {
            dao.saveTracks(rows)
            dao.saveMappings(rows.mapNotNull { if (it.sourceId in existingMappings) null else TrackMapping(it.sourceId) })
            if (playlist == null) {
                dao.saveOperations(rows.map { SyncOperation("like:${it.sourceId}", "LIKE", it.sourceId, position = it.likedOrder!!) }
                    .filter { op -> op.key !in existingOps })
                dao.save(job.copy(likesCursor = page.next, likesRead = job.likesRead + page.songs.size,
                    likesDone = page.next == null, likesHead = head, message = "SNAPSHOT"))
            } else {
                val oldItems = dao.playlistItems(playlist.sourceId)
                val rowKeys = oldItems.map { it.sourceRowKey }.toMutableSet()
                var position = (oldItems.maxOfOrNull { it.position } ?: -1) + 1
                val counts = json.decodeFromString<Map<String, Int>>(playlist.scanCountsJson).toMutableMap()
                val items = rows.mapIndexedNotNull { index, t ->
                    val occurrence = (counts[t.sourceId] ?: 0) + 1
                    counts[t.sourceId] = occurrence
                    val rowKey = page.songs[index].uid?.takeIf { it.isNotBlank() }?.let { "uid:$it" } ?: "${t.sourceId}:$occurrence"
                    if (!rowKeys.add(rowKey)) null else SyncPlaylistItem(playlist.sourceId, position++, t.sourceId, rowKey)
                }
                dao.saveItems(items)
                dao.saveOperations(items.map { SyncOperation("item:${it.playlistId}:${it.position}", "APPEND", it.sourceTrackId, it.playlistId, it.position) })
                dao.savePlaylists(listOf(playlist.copy(cursor = page.next, read = playlist.read + rows.size, head = head,
                    scanCountsJson = json.encodeToString(counts), complete = page.next == null)))
                dao.save(job.copy(message = "SNAPSHOT"))
            }
        }
        wait(READ_DELAY_MS)
    }

    private fun fingerprint(page: SyncSlice): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(page.songs.joinToString("|") { "${it.uri}:${it.uid.orEmpty()}" }.toByteArray())
        .joinToString("") { "%02x".format(it) }

    private suspend fun restartSnapshot(job: SyncJob, playlist: SourcePlaylist?) = db.withTransaction {
        if (playlist == null) dao.save(job.copy(likesCursor = null, likesRead = 0, likesHead = null, orderBase = now()))
        else {
            dao.savePlaylists(listOf(playlist.copy(cursor = null, read = 0, head = null, scanCountsJson = "{}")))
        }
    }

    private suspend fun resolve(window: List<SourceTrack>) {
        dao.job()?.let { dao.save(it.copy(message = "RESOLVE")) }
        val groups = window.groupBy { it.albumId ?: "${it.artist}|${it.albumTitle.orEmpty()}" }.entries.toList()
        suspend fun resolveGroup(key: String, tracks: List<SourceTrack>) {
            val cached = dao.albumByKey(key)
            val candidates: List<SyncCandidate> = if (cached != null) json.decodeFromString(cached.candidatesJson) else {
                val first = tracks.first()
                val found = mutableListOf<SyncCandidate>()
                if (!first.albumTitle.isNullOrBlank()) {
                    wait(READ_DELAY_MS)
                    val releases = target.searchAlbums("${first.albumTitle} ${first.artist}")
                        .filter { Match.title(it.name) == Match.title(first.albumTitle) && Match.artistFit(first.artist, it.artists.map { a -> a.name }) >= 0.85 }
                        .sortedByDescending { Match.name(it.name) == Match.name(first.albumTitle) }.take(3)
                    for (release in releases) {
                        wait(READ_DELAY_MS)
                        found += target.albumTracks(release.uri)
                        if (tracks.all { LibrarySyncMatch.choose(it, found) != null }) break
                    }
                }
                dao.saveAlbums(listOf(AlbumCache(key, json.encodeToString(found))))
                found
            }
            val resolved = mutableListOf<TrackMapping>()
            for (track in tracks) {
                var hit = LibrarySyncMatch.choose(track, candidates)
                if (hit == null) {
                    for (title in listOf(track.title, Match.stripped(track.title)).distinct()) {
                        wait(READ_DELAY_MS)
                        hit = target.resolveFallbackSong(track, title)
                        if (hit != null) break
                    }
                }
                val quality = when {
                    hit == null -> "NONE"
                    !track.albumTitle.isNullOrBlank() && Match.name(hit.albumTitle.orEmpty()) == Match.name(track.albumTitle) -> "EXACT_ALBUM"
                    else -> "ALT_EDITION"
                }
                resolved += TrackMapping(track.sourceId, hit?.id, quality, if (hit == null) "NOT_FOUND" else "RESOLVED")
            }
            if (resolved.isNotEmpty()) dao.saveMappings(resolved)
        }
        val parallelism = resolveConcurrency.coerceAtLeast(1)
        if (parallelism == 1 || groups.size <= 1) {
            for ((key, tracks) in groups) resolveGroup(key, tracks)
        } else {
            val sem = Semaphore(parallelism)
            coroutineScope {
                groups.map { (key, tracks) ->
                    async { sem.withPermit { resolveGroup(key, tracks) } }
                }.awaitAll()
            }
        }
        dao.job()?.let { dao.save(it.copy(message = "APPLY")) }
    }

    private suspend fun reserveBatch(ops: List<SyncOperation>): List<SyncOperation> {
        currentCoroutineContext().ensureActive()
        val job = dao.job() ?: throw CancellationException()
        if (job.paused || !permitted(job)) throw CancellationException()
        checkAccounts(job)
        val key = "${job.target}|${job.targetAccount}"
        val budget = dao.budget(key)?.takeIf { now() < it.windowStart + DAY } ?: SyncBudget(key, now(), 0)
        if (budget.used >= DAILY_WRITES) throw BudgetReached(budget.windowStart + DAY)
        wait((budget.nextWriteAt - now()).coerceAtLeast(0))
        checkAccounts(dao.job()!!)
        if (!permitted(dao.job()!!)) throw CancellationException()
        val sending = ops.map { it.copy(status = "IN_FLIGHT", attempts = it.attempts + 1) }
        db.withTransaction {
            dao.saveBudget(budget.copy(used = budget.used + 1, nextWriteAt = now() + kotlin.random.Random.nextLong(WRITE_DELAY_MIN_MS, WRITE_DELAY_MAX_MS)))
            dao.saveOperations(sending)
        }
        writes++
        return sending
    }

    private suspend fun reserve(op: SyncOperation): SyncOperation = reserveBatch(listOf(op)).single()

    private suspend fun mappingsFor(ops: List<SyncOperation>): Map<String, TrackMapping> {
        val ids = ops.map { it.sourceTrackId }.filter { it.isNotEmpty() }.distinct()
        if (ids.isEmpty()) return emptyMap()
        return ids.chunked(500).flatMap { dao.mappingsByIds(it) }.associateBy { it.sourceTrackId }
    }

    private suspend fun applyLikes(limit: Int) {
        val job = dao.job()!!
        val ops = if (job.fast) dao.pendingLikeOperationsFast() else dao.pendingLikeOperations()
        if (ops.isEmpty()) return
        val maps = mappingsFor(ops)
        val skipped = mutableListOf<SyncOperation>()
        val ready = mutableListOf<Pair<SyncOperation, String>>()
        for (op in ops) {
            val mapping = maps[op.sourceTrackId] ?: continue
            if (mapping.status == "NOT_FOUND") { skipped += op.copy(status = "SKIPPED"); continue }
            if (mapping.targetTrackId == null) { if (!job.fast) break else continue }
            ready += op to mapping.targetTrackId
        }
        if (skipped.isNotEmpty()) dao.saveOperations(skipped)
        if (ready.isEmpty() || writes >= limit) return
        checkAccounts(dao.job()!!)
        val alreadyLiked = if (target.likeBatchSize > 1) {
            ready.map { it.second }.distinct().chunked(40).flatMap { target.likedBatch(it) }.toSet()
        } else emptySet()
        if (alreadyLiked.isNotEmpty()) {
            val applied = ready.filter { it.second in alreadyLiked }.map { it.first.copy(status = "APPLIED") }
            if (applied.isNotEmpty()) dao.saveOperations(applied)
        }
        val toLike = ready.filter { it.second !in alreadyLiked }
        if (job.fast && target.likeBatchSize > 1) {
            for (chunk in toLike.chunked(target.likeBatchSize)) {
                if (writes >= limit) return
                checkAccounts(dao.job()!!)
                val sending = reserveBatch(chunk.map { it.first })
                target.likeBatch(chunk.map { it.second }.distinct())
                dao.saveOperations(sending.map { it.copy(status = "APPLIED") })
            }
        } else {
            for ((op, targetTrackId) in toLike) {
                if (writes >= limit) return
                checkAccounts(dao.job()!!)
                if (target.likeBatchSize > 1 || !target.liked(targetTrackId)) {
                    reserve(op)
                    target.like(targetTrackId)
                }
                dao.saveOperations(listOf(op.copy(status = "APPLIED")))
            }
        }
    }

    private suspend fun applyPlaylists(limit: Int) {
        for (initial in dao.completePlaylists()) {
            var playlist = initial
            var ops = dao.playlistAppendOperations(playlist.sourceId)
            val renameOp = dao.operation("rename:${playlist.sourceId}")
            if (ops.all { it.status == "APPLIED" || it.status == "SKIPPED" } && playlist.targetId != null &&
                renameOp?.status == "APPLIED") continue
            if (writes >= limit) return
            val maps = mappingsFor(ops)
            if (playlist.targetId == null) {
                val key = "create:${playlist.sourceId}"
                val creation = dao.operation(key) ?: SyncOperation(key, "CREATE", playlistId = playlist.sourceId)
                checkAccounts(dao.job()!!)
                val matches = target.playlists().filter { it.name == playlist.creationTitle && target.editablePlaylist(it.uri) }
                if (matches.size > 1) throw TargetChanged()
                val id = matches.singleOrNull()?.uri ?: run {
                    // A timed-out create may still appear later. Never blindly create it again.
                    if (creation.attempts > 0) throw TargetChanged()
                    reserve(creation)
                    target.createPlaylist(playlist.creationTitle)
                }
                playlist = playlist.copy(targetId = id)
                db.withTransaction { dao.savePlaylists(listOf(playlist)); dao.saveOperations(listOf(creation.copy(status = "APPLIED"))) }
            }
            val targetId = playlist.targetId!!
            val notFoundOps = ops.filter { maps[it.sourceTrackId]?.status == "NOT_FOUND" && it.status != "SKIPPED" }
            if (notFoundOps.isNotEmpty()) dao.saveOperations(notFoundOps.map { it.copy(status = "SKIPPED") })
            val expected = ops.filter { maps[it.sourceTrackId]?.targetTrackId != null }
            val desired = expected.map { maps.getValue(it.sourceTrackId).targetTrackId!! }
            val firstUnapplied = expected.indexOfFirst { it.status != "APPLIED" }
            val minPendingResolvePos = ops.asSequence()
                .filter { maps[it.sourceTrackId]?.status == "PENDING_RESOLVE" }
                .minOfOrNull { it.position } ?: Long.MAX_VALUE
            val blockedByResolve = firstUnapplied >= 0 && minPendingResolvePos < expected[firstUnapplied].position
            val needsRename = expected.all { it.status == "APPLIED" } && renameOp?.status != "APPLIED"
            if (blockedByResolve && !needsRename) continue
            checkAccounts(dao.job()!!)
            val remote = target.allTracks(targetId).toMutableList()
            // The target may be a prefix after an interrupted batch, including repeated recordings.
            if (!isPrefix(remote, desired)) throw TargetChanged()
            val alreadyApplied = expected.withIndex().filter { (index, op) -> index < remote.size && op.status != "APPLIED" }.map { it.value.copy(status = "APPLIED") }
            if (alreadyApplied.isNotEmpty()) dao.saveOperations(alreadyApplied)
            expected.withIndex().forEach { (index, op) -> if (index >= remote.size && op.status == "APPLIED") throw TargetChanged() }
            var dirty = false
            try {
                var index = remote.size
                val maxBatch = target.appendBatchSize.coerceAtLeast(1)
                while (index < expected.size && writes < limit) {
                    val batch = mutableListOf<SyncOperation>()
                    val batchIds = mutableListOf<String>()
                    while (index + batch.size < expected.size && batch.size < maxBatch) {
                        val op = expected[index + batch.size]
                        // Never jump over an unresolved earlier playlist position, even in fast mode.
                        if (minPendingResolvePos < op.position) break
                        batch += op
                        batchIds += desired[index + batch.size - 1]
                    }
                    if (batch.isEmpty()) break
                    if (batch.size == 1 && maxBatch == 1) {
                        reserve(batch.single())
                        target.append(targetId, batchIds.single())
                    } else {
                        reserveBatch(batch)
                        target.appendBatch(targetId, batchIds)
                    }
                    dao.saveOperations(batch.map { it.copy(status = "SENT", attempts = it.attempts + 1) })
                    remote += batchIds
                    dirty = true
                    index += batch.size
                }
            } finally {
                // Confirm whole mini-batch once, not a full playlist walk after every append.
                if (dirty) {
                    val confirmed = target.allTracks(targetId)
                    if (!isPrefix(confirmed, desired)) throw TargetChanged()
                    dao.saveOperations(expected.take(confirmed.size).map { it.copy(status = "APPLIED") })
                    if (confirmed.size < remote.size) error("Playlist write not confirmed")
                }
            }
            ops = dao.playlistAppendOperations(playlist.sourceId)
            if (ops.all { it.status == "APPLIED" || it.status == "SKIPPED" } && writes < limit) {
                val key = "rename:${playlist.sourceId}"
                val op = dao.operation(key) ?: SyncOperation(key, "RENAME", playlistId = playlist.sourceId)
                if (op.status != "APPLIED") {
                    reserve(op); target.renamePlaylist(targetId, playlist.title)
                    check(target.playlists().any { it.uri == targetId && it.name == playlist.title })
                    dao.saveOperations(listOf(op.copy(status = "APPLIED")))
                }
            }
        }
    }

    private class AccountChanged : Exception()
    private class TargetChanged : Exception()
    private class BudgetReached(val until: Long) : Exception()
    companion object {
        const val DAY = 86_400_000L
        const val DAILY_WRITES = 200
        const val READ_DELAY_MS = 350L
        const val WRITE_DELAY_MIN_MS = 1_200L
        const val WRITE_DELAY_MAX_MS = 2_501L
        const val ACCOUNT_CHECK_TTL_MS = 60_000L
        const val RESOLVE_WINDOW = 80
        suspend fun refresh(db: SyncDatabase, now: Long) = db.withTransaction {
            val dao = db.sync()
            val job = dao.job() ?: return@withTransaction
            dao.save(job.copy(snapshotDone = false, likesDone = false, likesCursor = null, likesRead = 0,
                likesHead = null, orderBase = now, finished = false, message = "SNAPSHOT"))
            dao.savePlaylists(dao.playlists().map { it.copy(cursor = null, read = 0, complete = false, head = null, scanCountsJson = "{}") })
        }
        fun isPrefix(actual: List<String>, desired: List<String>): Boolean {
            if (actual.size > desired.size) return false
            for (i in actual.indices) {
                if (actual[i] != desired[i]) return false
            }
            return true
        }
    }
}
