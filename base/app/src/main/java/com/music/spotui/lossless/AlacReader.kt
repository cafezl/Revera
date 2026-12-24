package com.music.spotui.lossless

/**
 * Clean-room ALAC magic-cookie (`alac` atom in MP4/M4A) header parser.
 * Scans for the `alac` specific-config box and extracts bit depth, channels, and sample rate.
 */
object AlacReader {
    private const val TAG_A: Byte = 0x61
    private const val TAG_L: Byte = 0x6C
    private const val TAG_C: Byte = 0x63

    fun parseHeader(bytes: ByteArray): StreamAudioHeader? {
        val limit = bytes.size - 32
        var i = 4
        while (i <= limit) {
            if (bytes[i] == TAG_A &&
                bytes[i + 1] == TAG_L &&
                bytes[i + 2] == TAG_A &&
                bytes[i + 3] == TAG_C
            ) {
                // Skip 'alac' tag and 4-byte version/flags to reach 24-byte ALACSpecificConfig.
                val cfg = i + 8
                val bitDepth = bytes[cfg + 5].toInt() and 0xFF
                val channels = bytes[cfg + 9].toInt() and 0xFF
                val sampleRate = readIntBe(bytes, cfg + 20)
                if ((bitDepth == 16 || bitDepth == 20 || bitDepth == 24 || bitDepth == 32) &&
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
