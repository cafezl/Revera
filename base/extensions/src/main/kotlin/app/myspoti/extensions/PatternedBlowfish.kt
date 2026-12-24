package app.myspoti.extensions

import java.io.InputStream
import java.io.OutputStream
import java.io.InterruptedIOException
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import javax.crypto.spec.IvParameterSpec

/** Bounded, provider-neutral download transform. Keys are supplied by the extension. */
data class FileTransform(
    val keyHex: String,
    val ivHex: String,
    val segmentBytes: Int = 2048,
    val every: Int = 3,
    val offset: Int = 0,
) {
    fun checked(): FileTransform {
        require(keyHex.length in 8..112 && keyHex.length % 2 == 0 && HEX_KEY.matches(keyHex)) { "transform: invalid Blowfish key" }
        require(HEX_IV.matches(ivHex)) { "transform: invalid CBC IV" }
        require(segmentBytes in 8..65536 && segmentBytes % 8 == 0) { "transform: invalid segment size" }
        require(every in 1..1024 && offset in 0 until every) { "transform: invalid pattern" }
        return this
    }

    companion object {
        private val HEX_KEY = Regex("[0-9a-fA-F]+")
        private val HEX_IV = Regex("[0-9a-fA-F]{16}")
    }
}

object PatternedBlowfish {
    private fun hexToBytes(hex: String): ByteArray = ByteArray(hex.length / 2) { i ->
        ((hex[i * 2].digitToInt(16) shl 4) or hex[i * 2 + 1].digitToInt(16)).toByte()
    }

    /** Lazy, seekable decoding: upstream starts at an absolute segment-aligned byte offset. */
    fun open(input: InputStream, spec: FileTransform, position: Long = 0): InputStream {
        spec.checked()
        require(position >= 0 && position % spec.segmentBytes == 0L) { "transform: unaligned range" }
        val key = SecretKeySpec(hexToBytes(spec.keyHex), "Blowfish")
        val iv = IvParameterSpec(hexToBytes(spec.ivHex))
        val cipher = Cipher.getInstance("Blowfish/CBC/NoPadding")
        return object : InputStream() {
            var index = position / spec.segmentBytes
            val rawBuf = ByteArray(spec.segmentBytes)
            val decBuf = ByteArray(spec.segmentBytes)
            var active = rawBuf
            var blockLen = 0
            var at = 0
            var ended = false
            fun fill(): Boolean {
                if (at < blockLen) return true
                if (ended) return false
                var n = 0
                while (n < rawBuf.size) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException("transform cancelled")
                    val got = input.read(rawBuf, n, rawBuf.size - n)
                    if (got < 0) { ended = true; break }
                    if (got == 0) {
                        val one = input.read()
                        if (one < 0) { ended = true; break }
                        rawBuf[n++] = one.toByte()
                    } else n += got
                }
                if (n == rawBuf.size && index % spec.every == spec.offset.toLong()) {
                    cipher.init(Cipher.DECRYPT_MODE, key, iv)
                    blockLen = cipher.doFinal(rawBuf, 0, n, decBuf, 0)
                    active = decBuf
                } else {
                    blockLen = n
                    active = rawBuf
                }
                at = 0; index++
                return blockLen > 0
            }
            override fun read(): Int = if (fill()) active[at++].toInt() and 255 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                require(off >= 0 && len >= 0 && off <= b.size - len)
                if (len == 0) return 0
                if (!fill()) return -1
                val n = minOf(len, blockLen - at)
                active.copyInto(b, off, at, at + n); at += n
                return n
            }
            override fun close() { rawBuf.fill(0); decBuf.fill(0); blockLen = 0; ended = true; input.close() }
        }
    }

    /** Full-file processing uses the same decoder as progressive playback. Streams remain caller-owned. */
    fun transform(input: InputStream, output: OutputStream, spec: FileTransform) {
        open(input, spec).copyTo(output, bufferSize = 16 * 1024)
    }
}
