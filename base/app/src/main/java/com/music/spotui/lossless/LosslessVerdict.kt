package com.music.spotui.lossless

/**
 * Final classification produced by [LosslessCheck] for a playing or cached lossless stream.
 */
enum class LosslessVerdict(val label: String) {
    CHECKING("Checking"),
    HI_RES_VERIFIED("Hi-Res verified"),
    LOSSLESS_VERIFIED("Lossless verified"),
    SIXTEEN_BIT_AUDIO("16-bit audio"),
    UPSAMPLED("Upsampled"),
    LOSSY_SOURCE("Lossy source"),
    NOT_CONFIRMED("Not confirmed"),
}

data class StreamAudioHeader(
    val codec: Codec,
    val sampleRateHz: Int,
    val bitsPerSample: Int,
    val channels: Int,
    val totalSamples: Long = 0L,
) {
    enum class Codec { FLAC, ALAC, PCM, UNKNOWN }

    val isHiResHeader: Boolean
        get() = sampleRateHz > 48_000 || bitsPerSample > 16
}

data class LosslessAnalysis(
    val verdict: LosslessVerdict,
    val header: StreamAudioHeader?,
    val estimatedCutoffHz: Int,
    val highBandRatioDb: Float,
    val confidence: Float,
)
