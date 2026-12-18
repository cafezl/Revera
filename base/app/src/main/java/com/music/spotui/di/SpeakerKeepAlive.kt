package com.music.spotui.di

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread

/**
 * The "bop" between two songs on the phone's speaker: the Web Player closes its audio
 * stream at the end of a song and opens a new one for the next, and the phone powers
 * its amplifier down and up again in between. A silent stream of our own, kept open
 * while the music plays here (and a little after it stops), keeps the output awake
 * across the change. It asks for no audio focus and plays nothing audible.
 */
object SpeakerKeepAlive {
    private const val RATE = 48_000
    /** Pauses and song changes shorter than this keep the stream (and the output) open. */
    private const val LINGER_MS = 15_000L
    /** A stream that failed is opened again after this long at the soonest. */
    private const val RETRY_MS = 10_000L

    private val worker: Handler by lazy {
        val thread = HandlerThread("speaker-keepalive").apply { isDaemon = true; start() }
        Handler(thread.looper)
    }
    private var track: AudioTrack? = null
    private val release = Runnable { stop() }
    /** When the last stream failed (see [start]); 0: none. */
    private var failedAt = 0L

    /** [playingHere]: music plays on this phone (not on a Connect device). */
    fun set(playingHere: Boolean) = worker.post {
        if (playingHere) {
            worker.removeCallbacks(release)
            start()
        } else if (track != null) {
            worker.removeCallbacks(release)
            worker.postDelayed(release, LINGER_MS)
        }
    }

    private fun start() {
        if (track != null) return
        // A stream that just failed is not rebuilt on every state the page reports.
        if (failedAt != 0L && android.os.SystemClock.elapsedRealtime() - failedAt < RETRY_MS) return
        // Static looping buffer of silence: zero feeder thread wakeups and all AudioFlinger IPC stays off the main thread.
        val minBytes = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(2)
        val size = maxOf(minBytes, RATE / 2).let { if (it % 2 != 0) it + 1 else it }
        val frames = size / 2
        val t = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build())
                .setAudioFormat(AudioFormat.Builder()
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build())
                .setBufferSizeInBytes(size)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_POWER_SAVING)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        }.getOrNull() ?: run {
            failedAt = android.os.SystemClock.elapsedRealtime()
            return
        }
        val started = runCatching {
            val zeros = ByteArray(size)
            val written = t.write(zeros, 0, zeros.size)
            if (written < size) return@runCatching false
            if (t.setLoopPoints(0, frames, -1) != AudioTrack.SUCCESS) return@runCatching false
            t.play()
            true
        }.getOrDefault(false)
        if (!started) {
            runCatching { t.release() }
            failedAt = android.os.SystemClock.elapsedRealtime()
            return
        }
        track = t
    }

    private fun stop() {
        val t = track ?: return
        track = null
        runCatching { t.pause(); t.flush(); t.stop() }
        runCatching { t.release() }
    }
}
