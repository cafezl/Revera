package com.music.spotui.cache

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * Media3 [DataSource] that resolves the real stream URI lazily inside [open].
 *
 * Useful for queued/prefetched tracks backed by short-lived signed URLs:
 * the player holds a logical URI (e.g. `revera-track://<id>`), and the resolver
 * fetches a fresh stream URL only when bytes are actually requested.
 */
@OptIn(UnstableApi::class)
class DeferredStreamDataSource(
    private val upstreamFactory: DataSource.Factory,
    private val scheme: String = "revera-track",
    private val uriResolver: (DataSpec) -> DataSpec,
) : DataSource {

    private val listeners = mutableListOf<TransferListener>()
    private var delegate: DataSource? = null
    private var activeUri: Uri? = null

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        delegate?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val resolvedSpec = if (dataSpec.uri.scheme == scheme) {
            try {
                uriResolver(dataSpec)
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                throw IOException("Failed to resolve deferred stream URI: ${dataSpec.uri}", e)
            }
        } else {
            dataSpec
        }

        val ds = upstreamFactory.createDataSource()
        listeners.forEach { ds.addTransferListener(it) }
        delegate = ds
        activeUri = resolvedSpec.uri
        return ds.open(resolvedSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val ds = delegate ?: throw IOException("DeferredStreamDataSource is not open")
        return ds.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = delegate?.uri ?: activeUri

    override fun getResponseHeaders(): Map<String, List<String>> =
        delegate?.responseHeaders ?: emptyMap()

    override fun close() {
        val ds = delegate
        delegate = null
        activeUri = null
        ds?.close()
    }

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val scheme: String = "revera-track",
        private val uriResolver: (DataSpec) -> DataSpec,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            DeferredStreamDataSource(upstreamFactory, scheme, uriResolver)
    }

    companion object {
        fun logicalUri(trackId: String, scheme: String = "revera-track"): Uri =
            Uri.Builder().scheme(scheme).authority("track").appendPath(trackId).build()

        fun extractTrackId(uri: Uri): String? =
            uri.lastPathSegment?.takeIf { it.isNotBlank() }

        fun lengthUnset(): Long = C.LENGTH_UNSET.toLong()
    }
}
