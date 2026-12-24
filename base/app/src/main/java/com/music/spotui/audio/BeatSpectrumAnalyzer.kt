package com.music.spotui.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Snapshot produced by [BeatSpectrumAnalyzer] and [BeatVisualizerAudioProcessor].
 */
data class BeatSpectrumFrame(
    val bars: FloatArray,
    val peaks: FloatArray,
    val bassEnergy: Float,
    val beatPulse: Float,
    val timestampMs: Long,
) {
    companion object {
        fun empty(barCount: Int = 32): BeatSpectrumFrame = BeatSpectrumFrame(
            bars = FloatArray(barCount),
            peaks = FloatArray(barCount),
            bassEnergy = 0f,
            beatPulse = 0f,
            timestampMs = 0L,
        )
    }
}

/**
 * Clean-room radix-2 Cooley-Tukey FFT spectrum & bass-flux beat detector.
 * Zero Android dependencies so it can be unit-tested directly on JVM.
 */
class BeatSpectrumAnalyzer(
    val fftSize: Int = 1024,
    barCount: Int = 32,
) {
    init {
        require(fftSize >= 64 && (fftSize and (fftSize - 1)) == 0) {
            "fftSize must be a power of 2 >= 64"
        }
    }

    private val hann = FloatArray(fftSize) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / (fftSize - 1))).toFloat()
    }
    private val bitRev = IntArray(fftSize).also { table ->
        var j = 0
        for (i in 1 until fftSize) {
            var bit = fftSize shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            table[i] = j
        }
    }
    private val twiddleRe = FloatArray(fftSize / 2) { k ->
        cos(-2.0 * PI * k / fftSize).toFloat()
    }
    private val twiddleIm = FloatArray(fftSize / 2) { k ->
        sin(-2.0 * PI * k / fftSize).toFloat()
    }
    private val real = FloatArray(fftSize)
    private val imag = FloatArray(fftSize)
    private val magnitudes = FloatArray(fftSize / 2)
    private val barsDsp = BarsDsp(barCount = barCount)
    private val barCount = barCount

    private var prevBass = 0f
    private var pulse = 0f
    private var lastFrameMs = 0L

    fun analyze(
        monoSamples: FloatArray,
        sampleRateHz: Int,
        timestampMs: Long = System.currentTimeMillis(),
    ): BeatSpectrumFrame {
        val count = minOf(monoSamples.size, fftSize)
        for (i in 0 until count) {
            real[i] = monoSamples[i] * hann[i]
        }
        if (count < fftSize) {
            real.fill(0f, count, fftSize)
        }
        imag.fill(0f)

        fftInPlace(real, imag)

        val scale = 2f / fftSize
        for (i in magnitudes.indices) {
            val r = real[i]
            val im = imag[i]
            magnitudes[i] = sqrt(r * r + im * im) * scale
        }

        val dtMs = if (lastFrameMs == 0L) 16f else (timestampMs - lastFrameMs).toFloat().coerceIn(1f, 200f)
        lastFrameMs = timestampMs

        val bars = FloatArray(barCount)
        val peaks = FloatArray(barCount)
        barsDsp.processInto(
            magnitudes = magnitudes,
            sampleRateHz = sampleRateHz,
            fftSize = fftSize,
            dtMs = dtMs,
            outBars = bars,
            outPeaks = peaks,
        )

        // Spectral-flux bass punch estimator (40–160 Hz).
        val binHz = sampleRateHz.toFloat() / fftSize
        val lo = (40f / binHz).toInt().coerceIn(1, magnitudes.lastIndex)
        val hi = (160f / binHz).toInt().coerceIn(lo, magnitudes.lastIndex)
        var bass = 0f
        for (b in lo..hi) bass += magnitudes[b]
        bass /= (hi - lo + 1)

        val flux = max(0f, bass - prevBass)
        prevBass = bass
        pulse = max(pulse * 0.86f, (flux * 4.5f).coerceIn(0f, 1f))

        return BeatSpectrumFrame(
            bars = bars,
            peaks = peaks,
            bassEnergy = bass.coerceIn(0f, 1f),
            beatPulse = pulse,
            timestampMs = timestampMs,
        )
    }

    fun reset() {
        prevBass = 0f
        pulse = 0f
        lastFrameMs = 0L
        barsDsp.reset()
    }

    private fun fftInPlace(re: FloatArray, im: FloatArray) {
        val n = re.size
        val rev = bitRev
        for (i in 1 until n) {
            val j = rev[i]
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }

        val twRe = twiddleRe
        val twIm = twiddleIm
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val step = n / len

            var start = 0
            while (start < n) {
                var twIdx = 0
                for (k in 0 until half) {
                    val uIdx = start + k
                    val vIdx = uIdx + half
                    val wRe = twRe[twIdx]
                    val wIm = twIm[twIdx]
                    val vRe = re[vIdx] * wRe - im[vIdx] * wIm
                    val vIm = re[vIdx] * wIm + im[vIdx] * wRe
                    re[vIdx] = re[uIdx] - vRe
                    im[vIdx] = im[uIdx] - vIm
                    re[uIdx] = re[uIdx] + vRe
                    im[uIdx] = im[uIdx] + vIm
                    twIdx += step
                }
                start += len
            }
            len = len shl 1
        }
    }
}
