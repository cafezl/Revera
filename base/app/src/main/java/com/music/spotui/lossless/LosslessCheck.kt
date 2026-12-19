package com.music.spotui.lossless

/**
 * Combines container header inspection ([FlacReader] / [AlacReader]) with
 * spectral cutoff analysis ([SpectrumCheck]) to classify a stream.
 */
object LosslessCheck {
    fun evaluate(
        header: StreamAudioHeader?,
        monoSamples: FloatArray,
    ): LosslessAnalysis {
        if (header == null || monoSamples.size < 8192) {
            return LosslessAnalysis(
                verdict = LosslessVerdict.NOT_CONFIRMED,
                header = header,
                estimatedCutoffHz = 0,
                highBandRatioDb = -120f,
                confidence = 0f,
            )
        }

        val spec = SpectrumCheck.analyzePcm(monoSamples, header.sampleRateHz)
        val highDeltaDb = spec.highBandDb - spec.midBandDb

        // Quiet/silence sample cannot be classified reliably.
        if (spec.midBandDb < -65f) {
            return LosslessAnalysis(
                verdict = LosslessVerdict.NOT_CONFIRMED,
                header = header,
                estimatedCutoffHz = spec.estimatedCutoffHz,
                highBandRatioDb = highDeltaDb,
                confidence = 0.1f,
            )
        }

        val verdict = when {
            // Sharp brickwall below 17.2 kHz strongly indicates an MP3/AAC lossy transcode.
            spec.estimatedCutoffHz in 1..17_200 -> LosslessVerdict.LOSSY_SOURCE
            // Claims Hi-Res sample rate (>48 kHz) but carries no meaningful content above 22.5 kHz.
            header.sampleRateHz > 48_000 && spec.estimatedCutoffHz < 22_500 -> LosslessVerdict.UPSAMPLED
            // Verified ultrasonic extension above 23 kHz on Hi-Res container.
            header.sampleRateHz > 48_000 && spec.estimatedCutoffHz >= 23_000 -> LosslessVerdict.HI_RES_VERIFIED
            // Verified full CD/48k bandwidth above 19.5 kHz.
            spec.estimatedCutoffHz >= 19_500 -> {
                if (header.bitsPerSample <= 16) LosslessVerdict.LOSSLESS_VERIFIED
                else LosslessVerdict.HI_RES_VERIFIED
            }
            header.bitsPerSample <= 16 -> LosslessVerdict.SIXTEEN_BIT_AUDIO
            else -> LosslessVerdict.NOT_CONFIRMED
        }

        val confidence = when (verdict) {
            LosslessVerdict.HI_RES_VERIFIED,
            LosslessVerdict.LOSSLESS_VERIFIED,
            LosslessVerdict.LOSSY_SOURCE -> 0.9f
            LosslessVerdict.UPSAMPLED -> 0.8f
            LosslessVerdict.SIXTEEN_BIT_AUDIO -> 0.65f
            else -> 0.25f
        }

        return LosslessAnalysis(
            verdict = verdict,
            header = header,
            estimatedCutoffHz = spec.estimatedCutoffHz,
            highBandRatioDb = highDeltaDb,
            confidence = confidence,
        )
    }
}
