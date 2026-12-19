package com.music.spotui.lossless

/**
 * Clean-room ALAC magic-cookie (`alac` atom in MP4/M4A) header parser.
 * Scans for the `alac` specific-config box and extracts bit depth, channels, and sample rate.
 */
object AlacReader {
    private val ALAC_TAG = byteArrayOf('a'.code.toByte(), 'l'.code.toByte(), 'a'.code.toByte(), 'c'.code.toByte())

    fun parseHeader(bytes: ByteArray): StreamAudioHeader? {
        // Locate the inner `alac` config box (24-byte ALACSpecificConfig after 4-byte version/flags).
        var i = 4
        while (i + 32 <= bytes.size) {
            if (bytes[i] == ALAC_TAG[0] &&
                bytes[i + 1] == ALAC_TAG[1] &&
                bytes[i + 2] == ALAC_TAG[2] &&
                bytes[i + 3] == ALAC_TAG[3]
            ) {
                val cfg = i + 8 // skip 'alac' + 4-byte version/flags
                if (cfg + 24 <= bytes.size) {
                    val bitDepth = bytes[cfg + 5].toInt() and 0xFF
                    val channels = bytes[cfg + 9].toInt() and 0xFF
                    val sampleRate = readIntBe(bytes, cfg + 20)
                    if (bitDepth in setOf(16, 20, 24, 32) &&
                        channels in 1..8 &&
                        sampleRate in 8_000..384_000
                    ) {
                        return StreamAudioHeader(
                            codec = StreamAudioHeader.Codec.ALAC,
                            sampleRateHz = sampleRate,
                            bitsPerSample = bitDepth,
                            channels = channels,
                        )
                    }
                }
            }
            i++
        }
        return null
    }

    private fun readIntBe(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or
            ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or
            (b[o + 3].toInt() and 0xFF)
}
