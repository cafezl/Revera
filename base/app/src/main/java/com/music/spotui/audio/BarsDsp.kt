package com.music.spotui.audio

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure-Kotlin DSP helper for spectrum bar visualizers.
 * Maps linear FFT magnitude bins into logarithmically spaced bars with
 * asymmetric attack/release smoothing and peak-hold decay.
 */
class BarsDsp(
    val barCount: Int = 32,
    private val minFreqHz: Float = 45f,
    private val maxFreqHz: Float = 14_000f,
    private val attackMs: Float = 28f,
    private val releaseMs: Float = 180f,
    private val peakHoldDecayPerSec: Float = 0.75f,
) {
    private val smoothed = FloatArray(barCount)
    private val peaks = FloatArray(barCount)

    fun process(
        magnitudes: FloatArray,
        sampleRateHz: Int,
        fftSize: Int,
        dtMs: Float,
        outBars: FloatArray = FloatArray(barCount),
        outPeaks: FloatArray = FloatArray(barCount),
    ): Pair<FloatArray, FloatArray> {
        val safeDt = dtMs.coerceIn(1f, 200f)
        val attackCoeff = 1f - exp(-safeDt / max(1f, attackMs))
        val releaseCoeff = 1f - exp(-safeDt / max(1f, releaseMs))
        val binHz = sampleRateHz.toFloat() / fftSize.toFloat()
        val maxBin = (magnitudes.size - 1).coerceAtLeast(1)

        val logRatio = maxFreqHz / max(1f, minFreqHz)
        for (i in 0 until barCount) {
            val f0 = minFreqHz * logRatio.toDouble().pow(i.toDouble() / barCount).toFloat()
            val f1 = minFreqHz * logRatio.toDouble().pow((i + 1).toDouble() / barCount).toFloat()
            val b0 = (f0 / binHz).roundToInt().coerceIn(1, maxBin)
            val b1 = max(b0, (f1 / binHz).roundToInt().coerceIn(1, maxBin))

            var energy = 0f
            for (b in b0..b1) {
                energy = max(energy, magnitudes[b])
            }
            // Convert linear magnitude to perceptual 0..1 bar height (-54 dB floor).
            val db = 20f * ln(max(energy, 1e-6f)) / LN_10
            val target = ((db + 54f) / 54f).coerceIn(0f, 1f)

            val prev = smoothed[i]
            val coeff = if (target > prev) attackCoeff else releaseCoeff
            val next = prev + (target - prev) * coeff
            smoothed[i] = next
            outBars[i] = next

            val decayedPeak = max(0f, peaks[i] - peakHoldDecayPerSec * (safeDt / 1000f))
            val peak = max(next, min(1f, decayedPeak))
            peaks[i] = peak
            outPeaks[i] = peak
        }
        return outBars to outPeaks
    }

    fun reset() {
        smoothed.fill(0f)
        peaks.fill(0f)
    }

    private companion object {
        const val LN_10 = 2.3025851f
    }
}
