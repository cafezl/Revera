package com.music.spotui.di

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ReverbProcessorTest {
    private fun configureAndFlush(
        source: () -> ReverbTuning?,
        sampleRate: Int = 44_100,
        channels: Int = 2,
        encoding: Int = C.ENCODING_PCM_16BIT,
    ): ReverbProcessor = ReverbProcessor(source).also {
        it.configure(AudioProcessor.AudioFormat(sampleRate, channels, encoding))
        it.flush()
    }

    private fun run16Bit(
        p: ReverbProcessor,
        input: ShortArray,
        channels: Int = 2,
        chunkFrames: Int = 4096,
    ): ShortArray {
        val out = ArrayList<Short>(input.size)
        var at = 0
        while (at < input.size) {
            val n = minOf(chunkFrames * channels, input.size - at)
            val buf = ByteBuffer.allocateDirect(n * 2).order(ByteOrder.nativeOrder())
            for (i in 0 until n) buf.putShort(input[at + i])
            buf.flip()
            p.queueInput(buf)
            assertFalse("all input consumed", buf.hasRemaining())
            val o = p.output
            while (o.hasRemaining()) out += o.short
            at += n
        }
        return out.toShortArray()
    }

    private fun runFloat(
        p: ReverbProcessor,
        input: FloatArray,
        channels: Int = 2,
        chunkFrames: Int = 4096,
    ): FloatArray {
        val out = ArrayList<Float>(input.size)
        var at = 0
        while (at < input.size) {
            val n = minOf(chunkFrames * channels, input.size - at)
            val buf = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
            for (i in 0 until n) buf.putFloat(input[at + i])
            buf.flip()
            p.queueInput(buf)
            assertFalse("all input consumed", buf.hasRemaining())
            val o = p.output
            while (o.hasRemaining()) out += o.float
            at += n
        }
        return out.toFloatArray()
    }

    private fun stereoSine16(sampleRate: Int, hz: Double, amp: Double, frames: Int): ShortArray =
        ShortArray(frames * 2) { i ->
            val v = sin(2.0 * PI * hz * (i / 2) / sampleRate)
            (amp * 32767.0 * v).roundToInt().toShort()
        }

    private fun stereoSineFloat(sampleRate: Int, hz: Double, amp: Float, frames: Int): FloatArray =
        FloatArray(frames * 2) { i ->
            (amp * sin(2.0 * PI * hz * (i / 2) / sampleRate)).toFloat()
        }

    private fun noise16(samples: Int): ShortArray {
        val rng = java.util.Random(42)
        return ShortArray(samples) { (rng.nextInt(65536) - 32768).toShort() }
    }

    private fun rms16(samples: ShortArray): Double {
        var sum = 0.0
        for (s in samples) sum += s.toDouble() * s.toDouble()
        return sqrt(sum / samples.size)
    }

    private fun rmsFloat(samples: FloatArray): Double {
        var sum = 0.0
        for (s in samples) sum += s.toDouble() * s.toDouble()
        return sqrt(sum / samples.size)
    }

    @Test fun disabledIsInactiveAndCopiesExactBytes() {
        val fmt = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT)
        val p = ReverbProcessor { null }
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, p.configure(fmt))
        assertFalse(p.isActive)
        p.flush()
        assertFalse(p.isActive)
        val input = noise16(2 * 8192)
        assertArrayEquals(input, run16Bit(p, input))
    }

    @Test fun zeroAndSubThresholdMixAreInactiveAndBypassBitExact() {
        for (mix in listOf(0f, 0.0005f, 0.001f)) {
            val tuning = ReverbTuning(mix = mix, roomSize = 0.8f, damping = 0.4f)
            val p16 = ReverbProcessor { tuning }
            assertEquals(
                AudioProcessor.AudioFormat.NOT_SET,
                p16.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)),
            )
            assertFalse("mix=$mix should be inactive", p16.isActive)
            p16.flush()
            val pcm16 = noise16(2 * 4096)
            assertArrayEquals(pcm16, run16Bit(p16, pcm16))

            val pFloat = configureAndFlush({ tuning }, sampleRate = 48_000, encoding = C.ENCODING_PCM_FLOAT)
            assertFalse("float mix=$mix should be inactive", pFloat.isActive)
            val rng = java.util.Random(19)
            val pcmFloat = FloatArray(2 * 2048) { rng.nextFloat() * 2f - 1f }
            assertArrayEquals(pcmFloat, runFloat(pFloat, pcmFloat), 0f)
        }
    }

    @Test fun unsupportedFormatsRemainInactive() {
        val active = ReverbTuning(mix = 0.4f, roomSize = 0.7f, damping = 0.4f)
        val deep = ReverbProcessor { active }.apply {
            configure(AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_24BIT))
        }
        assertFalse(deep.isActive)
        val surround = ReverbProcessor { active }.apply {
            configure(AudioProcessor.AudioFormat(44_100, 6, C.ENCODING_PCM_16BIT))
        }
        assertFalse(surround.isActive)
        val stereoFloat = ReverbProcessor { active }.apply {
            configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        }
        assertTrue(stereoFloat.isActive)
    }

    @Test fun preservesFormatAndLengthAcrossEncodingsAndChunkSizes() {
        val tuning = ReverbTuning(mix = 0.45f, roomSize = 0.75f, damping = 0.4f)
        val fmt16 = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        val p16 = ReverbProcessor { tuning }
        assertEquals(fmt16, p16.configure(fmt16))
        assertTrue(p16.isActive)
        p16.flush()
        val in16 = stereoSine16(48_000, 440.0, 0.4, 12_345)
        for (chunk in listOf(4096, 513, 31)) {
            p16.flush()
            val out16 = run16Bit(p16, in16, chunkFrames = chunk)
            assertEquals("16-bit sample count preserved for chunk=$chunk", in16.size, out16.size)
        }

        val fmtFloat = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)
        val pFloat = ReverbProcessor { tuning }
        assertEquals(fmtFloat, pFloat.configure(fmtFloat))
        assertTrue(pFloat.isActive)
        pFloat.flush()
        val inFloat = stereoSineFloat(48_000, 440.0, 0.4f, 12_345)
        val outFloat = runFloat(pFloat, inFloat, chunkFrames = 333)
        assertEquals("float sample count preserved", inFloat.size, outFloat.size)
    }

    @Test fun producesStereoSpreadTailAndFlushClearsTail() {
        val rate = 44_100
        val tuning = ReverbTuning(mix = 0.5f, roomSize = 0.85f, damping = 0.35f)
        val p = configureAndFlush({ tuning }, sampleRate = rate, encoding = C.ENCODING_PCM_16BIT)
        val burst = stereoSine16(rate, 440.0, 0.5, rate / 4)
        val silence = ShortArray(2 * (rate / 4))
        run16Bit(p, burst)
        val tail = run16Bit(p, silence)
        assertTrue("reverb tail should be audible in silence", rms16(tail) > 50.0)
        var stereoDiff = 0L
        for (i in tail.indices step 2) stereoDiff += abs(tail[i].toInt() - tail[i + 1].toInt())
        assertTrue("stereo spread should produce distinct L/R tails", stereoDiff > 0L)

        // Flush clears delay lines completely so no tail bleeds after a seek or track change.
        p.flush()
        val afterFlush = run16Bit(p, silence)
        assertTrue("flush must silence tail completely", afterFlush.all { it.toInt() == 0 })
    }

    @Test fun noNanAndNoClippingOnFullScale16BitAndFloat() {
        val maxTuning = ReverbTuning(mix = 1.0f, roomSize = 1.0f, damping = 0.0f)

        val p16 = configureAndFlush({ maxTuning }, sampleRate = 48_000, encoding = C.ENCODING_PCM_16BIT)
        val hot16 = stereoSine16(48_000, 110.0, 0.99, 48_000)
        val out16 = run16Bit(p16, hot16)
        val peak16 = out16.maxOf { abs(it.toInt()) }
        assertTrue("16-bit peak should stay under limiter ceiling: $peak16", peak16 <= (0.9886 * 32768).toInt() + 2)

        val pFloat = configureAndFlush({ maxTuning }, sampleRate = 48_000, encoding = C.ENCODING_PCM_FLOAT)
        val hotFloat = stereoSineFloat(48_000, 110.0, 1.0f, 48_000)
        // Inject non-finite floats to verify delay loops never poison into NaN.
        hotFloat[100] = Float.NaN
        hotFloat[101] = Float.POSITIVE_INFINITY
        hotFloat[102] = Float.NEGATIVE_INFINITY
        val outFloat = runFloat(pFloat, hotFloat)
        for (sample in outFloat) {
            assertTrue("output float must be finite: $sample", sample.isFinite())
            assertTrue("output float must not clip past [-1, 1]: $sample", abs(sample) <= 1.0f)
        }
        assertTrue("float reverb should produce non-silent output", rmsFloat(outFloat) > 0.05)
    }

    @Test fun worksCleanlyAt44100_48000_96000Hz() {
        val tuning = ReverbTuning(mix = 0.48f, roomSize = 0.86f, damping = 0.62f)
        for (rate in listOf(44_100, 48_000, 96_000)) {
            val frames = rate / 4
            val p16 = configureAndFlush({ tuning }, sampleRate = rate, encoding = C.ENCODING_PCM_16BIT)
            val out16 = run16Bit(p16, stereoSine16(rate, 330.0, 0.7, frames))
            assertEquals(frames * 2, out16.size)
            val tail16 = run16Bit(p16, ShortArray(frames * 2))
            assertTrue("tail audible at $rate Hz (16-bit)", rms16(tail16) > 20.0)
            p16.flush()
            val cleared16 = run16Bit(p16, ShortArray(frames * 2))
            assertTrue("flush clears tail at $rate Hz (16-bit)", cleared16.all { it.toInt() == 0 })

            val pFloat = configureAndFlush({ tuning }, sampleRate = rate, encoding = C.ENCODING_PCM_FLOAT)
            val outFloat = runFloat(pFloat, stereoSineFloat(rate, 330.0, 0.9f, frames))
            assertEquals(frames * 2, outFloat.size)
            assertTrue("all samples finite and within [-1, 1] at $rate Hz", outFloat.all { it.isFinite() && abs(it) <= 1.0f })
            val tailFloat = runFloat(pFloat, FloatArray(frames * 2))
            assertTrue("tail audible at $rate Hz (float)", rmsFloat(tailFloat) > 0.001)
            pFloat.flush()
            val clearedFloat = runFloat(pFloat, FloatArray(frames * 2))
            assertTrue("flush clears tail at $rate Hz (float)", clearedFloat.all { it == 0f })
        }
    }

    @Test fun turningOffGlidesSmoothlyBackToExactCopy() {
        val rate = 44_100
        var tuning: ReverbTuning? = ReverbTuning(mix = 0.5f, roomSize = 0.8f, damping = 0.4f)
        val p = configureAndFlush({ tuning }, sampleRate = rate, encoding = C.ENCODING_PCM_16BIT)
        run16Bit(p, stereoSine16(rate, 440.0, 0.4, rate / 4))
        tuning = null
        val input = noise16(2 * (rate / 2))
        val out = run16Bit(p, input)
        val settledStart = 2 * (rate / 4)
        assertArrayEquals(
            input.copyOfRange(settledStart, input.size),
            out.copyOfRange(settledStart, out.size),
        )
        assertFalse("processor becomes inactive once faded out", p.isActive)
    }

    @Test fun pipelineRefreshRequestFiresOnceWhenEnabledMidStream() {
        var tuning: ReverbTuning? = null
        val p = configureAndFlush({ tuning }, sampleRate = 48_000, encoding = C.ENCODING_PCM_16BIT)
        assertFalse(p.isActive)
        assertFalse(p.consumePipelineRefreshRequest())

        tuning = ReverbTuning(mix = 0.4f, roomSize = 0.7f, damping = 0.4f)
        assertTrue(p.consumePipelineRefreshRequest())
        assertFalse("refresh request should not repeat while pending", p.consumePipelineRefreshRequest())

        p.flush()
        assertTrue(p.isActive)
        assertFalse("refresh request clears once attached on flush", p.consumePipelineRefreshRequest())
    }
}
