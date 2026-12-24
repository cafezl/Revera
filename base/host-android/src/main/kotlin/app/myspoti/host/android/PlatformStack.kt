package app.myspoti.host.android

import android.content.Context
import android.net.http.HttpEngine
import android.net.http.HttpException
import android.net.http.UploadDataProvider
import android.net.http.UploadDataSink
import android.net.http.UrlRequest
import android.net.http.UrlResponseInfo
import androidx.annotation.RequiresApi
import okhttp3.Headers
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * The platform's own HTTP stack (android.net.http, Cronet in the system since Android 14): the
 * first way a refused relayed command is sent again (see RelayRoutes). Chromium's network stack,
 * like the WebView's, without a new dependency.
 *
 * The request carries the headers the OkHttp relay sends, built in the same place, less
 * Accept-Encoding: this stack writes its own, as Chrome does, and decodes what it asked for. It
 * adds no "X-Requested-With" (that header is the WebView's own) and no cookie: the real Web
 * Player sends none to spclient.
 */
/** A body from memory (the platform has no ready-made one). */
@RequiresApi(34)
private class BytesUpload(private val bytes: ByteArray) : UploadDataProvider() {
    private var at = 0
    override fun getLength(): Long = bytes.size.toLong()
    override fun read(sink: UploadDataSink, buffer: ByteBuffer) {
        val n = minOf(buffer.remaining(), bytes.size - at)
        buffer.put(bytes, at, n)
        at += n
        sink.onReadSucceeded(false)
    }
    override fun rewind(sink: UploadDataSink) {
        at = 0
        sink.onRewindSucceeded()
    }
}

@RequiresApi(34)
internal object PlatformStack {
    @Volatile private var engine: HttpEngine? = null
    private val executor by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "relay-platform").apply { isDaemon = true } } }
    private val scheduler by lazy { Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "relay-platform-timeout").apply { isDaemon = true } } }

    private const val DEFAULT_TIMEOUT_MS = 20_000L
    private const val DEFAULT_MAX_BYTES = 8 * 1024 * 1024

    private fun engine(context: Context): HttpEngine {
        val app = context.applicationContext
        return engine ?: synchronized(this) { engine ?: HttpEngine.Builder(app).setEnableBrotli(true).build().also { engine = it } }
    }

    fun fetch(
        context: Context,
        url: String,
        method: String,
        headers: Headers,
        sent: String?,
        followRedirects: Boolean = true,
        allowRedirect: ((String) -> Boolean)? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        maxBytes: Int = DEFAULT_MAX_BYTES,
        done: (code: Int, headers: List<Pair<String, String>>, text: String, protocol: String, error: String?) -> Unit,
    ) {
        val out = ByteArrayOutputStream()
        val scratch = ByteArray(32 * 1024)
        val finished = AtomicBoolean(false)
        val activeRequest = AtomicReference<UrlRequest?>(null)
        val timeout = scheduler.schedule({
            if (finished.compareAndSet(false, true)) {
                runCatching { activeRequest.get()?.cancel() }
                done(0, emptyList(), "", "", "timeout")
            }
        }, timeoutMs, TimeUnit.MILLISECONDS)

        fun finish(code: Int, responseHeaders: List<Pair<String, String>>, text: String, protocol: String, error: String?) {
            timeout.cancel(false)
            if (finished.compareAndSet(false, true)) done(code, responseHeaders, text, protocol, error)
        }

        val callback = object : UrlRequest.Callback {
            override fun onRedirectReceived(request: UrlRequest, info: UrlResponseInfo, newLocationUrl: String) {
                if (!followRedirects) {
                    finish(info.httpStatusCode, info.headers.asList.map { it.key to it.value }, "", info.negotiatedProtocol, null)
                    request.cancel()
                    return
                }
                if (allowRedirect != null && !allowRedirect(newLocationUrl)) {
                    finish(0, emptyList(), "", "", "redirect blocked")
                    request.cancel()
                    return
                }
                request.followRedirect()
            }

            override fun onResponseStarted(request: UrlRequest, info: UrlResponseInfo) = request.read(ByteBuffer.allocateDirect(32 * 1024))

            override fun onReadCompleted(request: UrlRequest, info: UrlResponseInfo, buffer: ByteBuffer) {
                buffer.flip()
                val n = buffer.remaining()
                if (out.size() + n > maxBytes) {
                    finish(0, emptyList(), "", "", "response too large")
                    request.cancel()
                    return
                }
                buffer.get(scratch, 0, n)
                out.write(scratch, 0, n)
                buffer.clear()
                request.read(buffer)
            }

            override fun onSucceeded(request: UrlRequest, info: UrlResponseInfo) =
                finish(info.httpStatusCode, info.headers.asList.map { it.key to it.value }, out.toString(Charsets.UTF_8.name()), info.negotiatedProtocol, null)

            override fun onFailed(request: UrlRequest, info: UrlResponseInfo?, error: HttpException) =
                finish(0, emptyList(), "", "", error.message ?: "failed")

            override fun onCanceled(request: UrlRequest, info: UrlResponseInfo?) = finish(0, emptyList(), "", "", "canceled")
        }
        runCatching {
            val builder = engine(context.applicationContext).newUrlRequestBuilder(url, executor, callback).setHttpMethod(method)
            headers.forEach { (name, value) -> if (!name.equals("Accept-Encoding", true)) builder.addHeader(name, value) }
            if (method != "GET" && method != "HEAD") {
                // This stack refuses a body without a type: the one a browser's fetch gives a string body.
                if (headers["Content-Type"] == null) builder.addHeader("Content-Type", "text/plain;charset=UTF-8")
                builder.setUploadDataProvider(BytesUpload((sent ?: "").toByteArray()), executor)
            }
            val req = builder.build()
            activeRequest.set(req)
            if (!finished.get()) req.start()
        }.onFailure { finish(0, emptyList(), "", "", it.message ?: "not sent") }
    }
}
