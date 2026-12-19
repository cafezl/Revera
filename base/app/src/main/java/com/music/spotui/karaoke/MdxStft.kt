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

    data class Spectrogram(
        val frames: Int,
        val bins: Int,
        val real: FloatArray, // [frame * bins + bin]
        val imag: FloatArray, // [frame * bins + bin]
    )

    fun stft(samples: FloatArray): Spectrogram {
        if (samples.isEmpty()) return Spectrogram(0, freqBins, FloatArray(0), FloatArray(0))
        val pad = fftSize / 2
        val padded = FloatArray(samples.size + pad * 2)
        samples.copyInto(padded, destinationOffset = pad)

        val numFrames = ((padded.size - fftSize) / hopSize) + 1
        val outRe = FloatArray(numFrames * freqBins)
        val outIm = FloatArray(numFrames * freqBins)
        val re = FloatArray(fftSize)
        val im = FloatArray(fftSize)

        for (f in 0 until numFrames) {
            val start = f * hopSize
            for (i in 0 until fftSize) {
                re[i] = padded[start + i] * window[i]
                im[i] = 0f
            }
            fft(re, im, inverse = false)
            val base = f * freqBins
            for (b in 0 until freqBins) {
                outRe[base + b] = re[b]
                outIm[base + b] = im[b]
            }
        }
        return Spectrogram(numFrames, freqBins, outRe, outIm)
    }

    fun istft(spec: Spectrogram, expectedLength: Int): FloatArray {
        if (spec.frames == 0 || expectedLength <= 0) return FloatArray(0)
        val pad = fftSize / 2
        val paddedLen = (spec.frames - 1) * hopSize + fftSize
        val out = FloatArray(paddedLen)
        val norm = FloatArray(paddedLen)
        val re = FloatArray(fftSize)
        val im = FloatArray(fftSize)

        for (f in 0 until spec.frames) {
            val base = f * spec.bins
            for (b in 0 until freqBins) {
                re[b] = spec.real[base + b]
                im[b] = spec.imag[base + b]
            }
            // Hermitian symmetry for real-valued time-domain signal.
            for (b in 1 until fftSize / 2) {
                re[fftSize - b] = re[b]
                im[fftSize - b] = -im[b]
            }
            fft(re, im, inverse = true)
            val start = f * hopSize
            for (i in 0 until fftSize) {
                val w = window[i]
                out[start + i] += re[i] * w
                norm[start + i] += w * w
            }
        }

        val result = FloatArray(expectedLength)
        for (i in 0 until expectedLength) {
            val idx = i + pad
            if (idx < paddedLen) {
                val d = norm[idx]
                result[i] = if (d > 1e-6f) out[idx] / d else out[idx]
            }
        }
        return result
    }

    private fun fft(re: FloatArray, im: FloatArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }

        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val angle = sign * 2.0 * PI / len
            val wStepRe = cos(angle).toFloat()
            val wStepIm = sin(angle).toFloat()
            var start = 0
            while (start < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until half) {
                    val u = start + k
                    val v = u + half
                    val vRe = re[v] * wRe - im[v] * wIm
                    val vIm = re[v] * wIm + im[v] * wRe
                    re[v] = re[u] - vRe
                    im[v] = im[u] - vIm
                    re[u] += vRe
                    im[u] += vIm
                    val nextRe = wRe * wStepRe - wIm * wStepIm
                    wIm = wRe * wStepIm + wIm * wStepRe
                    wRe = nextRe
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
