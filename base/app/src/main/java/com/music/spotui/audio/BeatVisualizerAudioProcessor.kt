package com.music.spotui.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Passthrough Media3 [AudioProcessor] that taps incoming PCM16 / PCM Float audio
 * into [BeatSpectrumAnalyzer] and publishes throttled [BeatSpectrumFrame] updates.
 *
 * Audio bytes pass through completely unmodified.
 */
@OptIn(UnstableApi::class)
class BeatVisualizerAudioProcessor(
    fftSize: Int = 1024,
    private val barCount: Int = 32,
    private val minFrameIntervalMs: Long = 16L,
) : BaseAudioProcessor() {

    @Volatile var enabled: Boolean = false

    private val analyzer = BeatSpectrumAnalyzer(fftSize = fftSize, barCount = barCount)
    private val window = FloatArray(fftSize)
    private var windowPos = 0
    private var lastEmitMs = 0L

    private val _frames = MutableStateFlow(BeatSpectrumFrame.empty(barCount))
    val frames: StateFlow<BeatSpectrumFrame> = _frames.asStateFlow()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        return if (supported) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val out = replaceOutputBuffer(remaining)
        val tapCopy = if (enabled) inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN) else null
        out.put(inputBuffer)
        out.flip()

        if (tapCopy != null) {
            consumeSamples(tapCopy)
        }
    }

    override fun onFlush() {
        windowPos = 0
        analyzer.reset()
        _frames.value = BeatSpectrumFrame.empty(barCount)
    }

    override fun onReset() {
        windowPos = 0
        lastEmitMs = 0L
        analyzer.reset()
        _frames.value = BeatSpectrumFrame.empty(barCount)
    }

    private fun consumeSamples(buf: ByteBuffer) {
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                while (buf.remaining() >= channels * 2) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        sum += buf.short / 32768f
                    }
                    pushSample(sum / channels)
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                while (buf.remaining() >= channels * 4) {
                    var sum = 0f
                    for (c in 0 until channels) {
                        sum += buf.float
                    }
                    pushSample((sum / channels).coerceIn(-1f, 1f))
                }
            }
        }
    }

    private fun pushSample(mono: Float) {
        window[windowPos++] = mono
        if (windowPos < window.size) return
        windowPos = 0

        val now = System.currentTimeMillis()
        if (now - lastEmitMs < minFrameIntervalMs) return
        lastEmitMs = now

        _frames.value = analyzer.analyze(window, inputAudioFormat.sampleRate, now)
    }
}
