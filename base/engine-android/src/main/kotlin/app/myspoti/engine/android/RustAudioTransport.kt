package app.myspoti.engine.android

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal object RustAudioTransport {
    val available: Boolean = runCatching {
        System.loadLibrary("orpheon_audio")
        true
    }.getOrDefault(false)

    private external fun fetchNative(url: String, headers: String, start: Long, end: Long): ByteArray

    suspend fun fetch(url: String, headers: Map<String, String>, range: LongRange): ByteArray {
        val headersJson = if (headers.isEmpty()) "{}" else JSONObject(headers).toString()
        return fetch(url, headersJson, range)
    }

    suspend fun fetch(url: String, headersJson: String, range: LongRange): ByteArray =
        withContext(Dispatchers.IO) {
            fetchNative(url, headersJson, range.first, range.last)
        }
}
