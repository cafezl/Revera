/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.automix

/**
 * Native Rust DSP bridge (`liborpheon_audio.so`) for CPU-bound STFT onset & band energy
 * extraction. Falls back transparently to the pure-Kotlin implementation when the native
 * library is not bundled (e.g. JVM unit tests).
 */
internal object RustDsp {
    // Cap native offload to ~10 min of 22.05 kHz PCM so long DJ mixes never double-allocate across JNI.
    private const val MAX_NATIVE_SAMPLES = 22_050 * 600

    @Volatile var available: Boolean = runCatching {
        System.loadLibrary("orpheon_audio")
        true
    }.getOrDefault(false)
        private set

    class OnsetFeatures(
        val onset: FloatArray,
        val bassOnset: FloatArray,
        val lowDb: FloatArray,
        val midDb: FloatArray,
        val highDb: FloatArray,
        val rmsDb: FloatArray,
        val bassDb: FloatArray,
    )

    private external fun onsetFeaturesNative(
        mid: FloatArray,
        length: Int,
        bassLowHz: Double,
        bassHighHz: Double,
    ): FloatArray?

    fun onsetFeatures(mid: FloatArray, length: Int, bassLowHz: Double, bassHighHz: Double): OnsetFeatures? {
        if (!available || length <= 0 || length > MAX_NATIVE_SAMPLES) return null
        val packed = try {
            onsetFeaturesNative(mid, length, bassLowHz, bassHighHz)
        } catch (_: UnsatisfiedLinkError) {
            available = false
            null
        } catch (_: Throwable) {
            null
        } ?: return null
        if (packed.size % 7 != 0 || packed.isEmpty()) return null
        val frames = packed.size / 7
        return OnsetFeatures(
            onset = packed.copyOfRange(0, frames),
            bassOnset = packed.copyOfRange(frames, 2 * frames),
            lowDb = packed.copyOfRange(2 * frames, 3 * frames),
            midDb = packed.copyOfRange(3 * frames, 4 * frames),
            highDb = packed.copyOfRange(4 * frames, 5 * frames),
            rmsDb = packed.copyOfRange(5 * frames, 6 * frames),
            bassDb = packed.copyOfRange(6 * frames, 7 * frames),
        )
    }
}
