package app.myspoti.host.android

import android.util.Log
import app.myspoti.spotify.bridge.LogMask

/** Sanitized diagnostics retained independently of the system Logcat buffer. */
object AppLog {
    private val recent = ArrayDeque<String>()
    private val stamp = java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US)
    private val date = java.util.Date()

    fun d(message: String) {
        val shown = LogMask.shown(message, MAX_MESSAGE_LENGTH)
        synchronized(recent) {
            date.time = System.currentTimeMillis()
            recent.addLast("${stamp.format(date)} D Myspoti : $shown")
            while (recent.size > 1_000) recent.removeFirst()
        }
        Log.d("Myspoti", shown)
    }

    fun snapshot(): List<String> = synchronized(recent) { recent.toList() }

    private const val MAX_MESSAGE_LENGTH = 2_000
}
