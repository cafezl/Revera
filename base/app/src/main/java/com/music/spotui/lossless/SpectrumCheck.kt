package com.music.spotui.lossless

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin

/**
 * Clean-room spectral cutoff detector for distinguishing genuine Lossless / Hi-Res audio
 * from lossy transcodes (MP3/AAC brickwall at 16–19 kHz) or upsampled 44.1/48 kHz files.
 */
object SpectrumCheck {
    data class Result(
        val estimatedCutoffHz: Int,
        val midBandDb: Float,
        val highBandDb: Float,
        val ultrasonicBandDb: Float,
    )

    private class FftPlan(val n: Int) {
        val hann = FloatArray(n) { i ->
            (0.5 - 0.5 * cos(2.0 * PI * i / (n - 1))).toFloat()
        }
        val bitRev = IntArray(n).also { table ->
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                table[i] = j
            }
        }
        val twiddleRe = FloatArray(n / 2) { k -> cos(-2.0 * PI * k / n).toFloat() }
        val twiddleIm = FloatArray(n / 2) { k -> sin(-2.0 * PI * k / n).toFloat() }
    }

    private val EMPTY_RESULT = Result(0, -120f, -120f, -120f)
    private val defaultPlan4096: FftPlan by lazy(LazyThreadSafetyMode.PUBLICATION) { FftPlan(4096) }
    private val extraPlans = ConcurrentHashMap<Int, FftPlan>()

    private fun planFor(n: Int): FftPlan {
        if (n == 4096) return defaultPlan4096
        extraPlans[n]?.let { return it }
        val created = FftPlan(n)
        return extraPlans.putIfAbsent(n, created) ?: created
    }

    fun analyzePcm(
        monoSamples: FloatArray,
        sampleRateHz: Int,
        fftSize: Int = 4096,
    ): Result {
        val n = fftSize
        require(n >= 512 && (n and (n - 1)) == 0) { "fftSize must be a power of 2 >= 512" }
        if (monoSamples.size < n) return EMPTY_RESULT

        val plan = planFor(n)
        val hann = plan.hann
        val bins = n / 2
        val avgPower = DoubleArray(bins)
        val re = FloatArray(n)
        val im = FloatArray(n)

        val hop = n / 2
        var frames = 0
        var offset = 0
        while (offset + n <= monoSamples.size) {
            for (i in 0 until n) {
                re[i] = monoSamples[offset + i] * hann[i]
            }
            im.fill(0f)
            fftInPlace(re, im, plan)
            for (b in 0 until bins) {
                val r = re[b].toDouble()
                val m = im[b].toDouble()
                avgPower[b] += r * r + m * m
            }
            frames++
            offset += hop
        }

        val invNorm = 1.0 / (frames.toDouble() * n.toDouble() * n.toDouble())
        for (b in 0 until bins) avgPower[b] *= invNorm

        val binHz = sampleRateHz.toDouble() / n.toDouble()
        val midDb = bandDb(avgPower, binHz, 2_000.0, 10_000.0)
        val highDb = bandDb(avgPower, binHz, 17_500.0, minOf(21_500.0, sampleRateHz * 0.48))
        val ultraDb = if (sampleRateHz >= 88_200) {
            bandDb(avgPower, binHz, 23_000.0, minOf(40_000.0, sampleRateHz * 0.46))
        } else {
            -120f
        }

        // Walk downward from Nyquist to locate where energy rises >= 42 dB above floor relative to mid-band.
        val thresholdPower = exp((midDb - 42f).toDouble() * (LN_10 / 10.0))
        var cutoffHz = 0
        val topBin = ((sampleRateHz * 0.48) / binHz).toInt().coerceAtMost(bins - 1)
        for (b in topBin downTo 1) {
            if (max(avgPower[b], 1e-12) >= thresholdPower) {
                cutoffHz = (b * binHz).toInt()
                break
            }
        }

        return Result(
            estimatedCutoffHz = cutoffHz,
            midBandDb = midDb,
            highBandDb = highDb,
            ultrasonicBandDb = ultraDb,
        )
    }

    private fun bandDb(power: DoubleArray, binHz: Double, loHz: Double, hiHz: Double): Float {
        if (hiHz <= loHz) return -120f
        val lo = (loHz / binHz).toInt().coerceIn(1, power.lastIndex)
        val hi = (hiHz / binHz).toInt().coerceIn(lo, power.lastIndex)
        var sum = 0.0
        for (b in lo..hi) sum += power[b]
        return powerToDb(sum / (hi - lo + 1))
    }

    private fun powerToDb(p: Double): Float =
        (10.0 * ln(max(p, 1e-12)) / LN_10).toFloat()

    private fun fftInPlace(re: FloatArray, im: FloatArray, plan: FftPlan) {
        val n = plan.n
        val rev = plan.bitRev
        for (i in 1 until n) {
            val j = rev[i]
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }

        val twRe = plan.twiddleRe
        val twIm = plan.twiddleIm
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val step = n / len
            var start = 0
            while (start < n) {
                var twIdx = 0
                for (k in 0 until half) {
                    val u = start + k
                    val v = u + half
                    val wRe = twRe[twIdx]
                    val wIm = twIm[twIdx]
                    val vRe = re[v] * wRe - im[v] * wIm
                    val vIm = re[v] * wIm + im[v] * wRe
                    re[v] = re[u] - vRe
                    im[v] = im[u] - vIm
                    re[u] += vRe
                    im[u] += vIm
                    twIdx += step
                }
                start += len
            }
            len = len shl 1
        }
    }

    private const val LN_10 = 2.302585092994046
}
