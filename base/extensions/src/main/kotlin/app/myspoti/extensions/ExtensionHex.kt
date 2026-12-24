package app.myspoti.extensions

private val HEX_CHARS = "0123456789abcdef".toCharArray()

/** Lowercase hex of [bytes], for the `util` digests. */
internal fun hex(bytes: ByteArray): String {
    val out = CharArray(bytes.size * 2)
    for (i in bytes.indices) {
        val v = bytes[i].toInt() and 0xff
        out[i * 2] = HEX_CHARS[v ushr 4]
        out[i * 2 + 1] = HEX_CHARS[v and 0x0f]
    }
    return String(out)
}
