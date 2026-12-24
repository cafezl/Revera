package com.music.spotui.karaoke

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Clean-room Short-Time Fourier Transform (STFT / iSTFT) with Hann windowing
 * and overlap-add synthesis. Can feed an MDX-Net ONNX vocal separator or run
 * lightweight spectral masking directly on CPU.
 */
class MdxStft(
    val fftSize: Int = 2048,
    val hopSize: Int = 512,
) {
    init {
        require(fftSize >= 256 && (fftSize and (fftSize - 1)) == 0) {
            "fftSize must be a power of 2 >= 256"
        }
        require(hopSize in 1..fftSize) { "hopSize must be in 1..fftSize" }
    }

    val freqBins: Int = fftSize / 2 + 1

    private val window = FloatArray(fftSize) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / fftSize)).toFloat()
    }
    private val windowSq = FloatArray(fftSize) { i ->
        val w = window[i]
        w * w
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
    private val twiddleRe = FloatArray(fftSize / 2) { k -> cos(-2.0 * PI * k / fftSize).toFloat() }
    private val fwdTwiddleIm = FloatArray(fftSize / 2) { k -> sin(-2.0 * PI * k / fftSize).toFloat() }
    private val invTwiddleIm = FloatArray(fftSize / 2) { k -> -fwdTwiddleIm[k] }

    data class Spectrogram(
        val frames: Int,
        val bins: Int,
        val real: FloatArray, // [frame * bins + bin]
        val imag: FloatArray, // [frame * bins + bin]
    )

    fun stft(samples: FloatArray): Spectrogram {
        if (samples.isEmpty()) return Spectrogram(0, freqBins, FloatArray(0), FloatArray(0))
        val pad = fftSize / 2
        val paddedSize = samples.size + pad * 2
        val numFrames = ((paddedSize - fftSize) / hopSize) + 1
        val outRe = FloatArray(numFrames * freqBins)
        val outIm = FloatArray(numFrames * freqBins)
        val re = FloatArray(fftSize)
        val im = FloatArray(fftSize)
        val win = window

        for (f in 0 until numFrames) {
            val srcStart = f * hopSize - pad
            if (srcStart >= 0 && srcStart + fftSize <= samples.size) {
                for (i in 0 until fftSize) {
                    re[i] = samples[srcStart + i] * win[i]
                }
            } else {
                val validStart = maxOf(0, -srcStart).coerceAtMost(fftSize)
                val validEnd = minOf(fftSize, samples.size - srcStart).coerceAtLeast(validStart)
                if (validStart > 0) re.fill(0f, 0, validStart)
                for (i in validStart until validEnd) {
                    re[i] = samples[srcStart + i] * win[i]
                }
                if (validEnd < fftSize) re.fill(0f, validEnd, fftSize)
            }
            im.fill(0f)
            fft(re, im, inverse = false)
            val base = f * freqBins
            re.copyInto(outRe, destinationOffset = base, startIndex = 0, endIndex = freqBins)
            im.copyInto(outIm, destinationOffset = base, startIndex = 0, endIndex = freqBins)
        }
        return Spectrogram(numFrames, freqBins, outRe, outIm)
    }

    fun istft(spec: Spectrogram, expectedLength: Int): FloatArray {
        if (spec.frames == 0 || expectedLength <= 0) return FloatArray(0)
        val pad = fftSize / 2
        val result = FloatArray(expectedLength)
        val norm = FloatArray(expectedLength)
        val re = FloatArray(fftSize)
        val im = FloatArray(fftSize)
        val win = window
        val winSq = windowSq
        val halfFft = fftSize / 2

        for (f in 0 until spec.frames) {
            val base = f * spec.bins
            spec.real.copyInto(re, destinationOffset = 0, startIndex = base, endIndex = base + freqBins)
            spec.imag.copyInto(im, destinationOffset = 0, startIndex = base, endIndex = base + freqBins)
            // Mirror positive frequencies to enforce a real-valued time-domain signal.
            for (b in 1 until halfFft) {
                re[fftSize - b] = re[b]
                im[fftSize - b] = -im[b]
            }
            fft(re, im, inverse = true)
            val dstStart = f * hopSize - pad
            val iStart = maxOf(0, -dstStart)
            val iEnd = minOf(fftSize, expectedLength - dstStart)
            for (i in iStart until iEnd) {
                val dst = dstStart + i
                result[dst] += re[i] * win[i]
                norm[dst] += winSq[i]
            }
        }

        for (i in 0 until expectedLength) {
            val d = norm[i]
            if (d > 1e-6f) result[i] /= d
        }
        return result
    }

    private fun fft(re: FloatArray, im: FloatArray, inverse: Boolean) {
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
        val twIm = if (inverse) invTwiddleIm else fwdTwiddleIm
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
        if (inverse) {
            val invN = 1f / n
            for (i in 0 until n) {
                re[i] *= invN
                im[i] *= invN
            }
        }
    }
}
