package app.myspoti.spotify.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A delayed run of [block] on [scope] that a new [schedule] replaces (as a posted, then removed, callback). */
internal class Later(private val scope: CoroutineScope, private val block: () -> Unit) {
    private var job: Job? = null
    val pending: Boolean get() = job?.isActive == true

    fun schedule(delayMs: Long) {
        job?.cancel()
        job = scope.launch { delay(delayMs); job = null; block() }
    }

    fun cancel() { job?.cancel(); job = null }

    /** Runs it now instead of later. */
    fun runNow() { cancel(); block() }
}
