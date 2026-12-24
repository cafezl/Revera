package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.di.EqBands
import com.music.spotui.di.EqTuning
import com.music.spotui.di.Equalizer
import com.music.spotui.di.LocalOffload
import com.music.spotui.di.PlaybackPitch
import com.music.spotui.di.Reverb
import com.music.spotui.di.ReverbTuning
import com.music.spotui.di.Spatial
import kotlin.math.abs

private const val EQUALIZER_PREFS = "equalizer_prefs"

/** Start Android's preference-file read ahead of the first playback or settings screen. */
internal fun preloadEqualizerPreferences(context: Context) {
    context.getSharedPreferences(EQUALIZER_PREFS, Context.MODE_PRIVATE)
}

/** The equalizer's ready-made curves: ten band gains and the preamp that keeps them under full scale, in dB. */
enum class EqPreset(val gains: FloatArray, val preamp: Float) {
    FLAT(floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), 0f),
    BASS_BOOST(floatArrayOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f), -5f),
    BASS_CUT(floatArrayOf(-6f, -5f, -4f, -2f, 0f, 0f, 0f, 0f, 0f, 0f), 0f),
    TREBLE_BOOST(floatArrayOf(0f, 0f, 0f, 0f, 0f, 1f, 2f, 4f, 5f, 6f), -5f),
    TREBLE_CUT(floatArrayOf(0f, 0f, 0f, 0f, 0f, -1f, -2f, -4f, -5f, -6f), 0f),
    VOCAL(floatArrayOf(-2f, -2f, -1f, 0f, 2f, 4f, 4f, 2f, 0f, -1f), -3f),
    ROCK(floatArrayOf(5f, 4f, 2f, -1f, -2f, -1f, 1f, 3f, 4f, 5f), -4f),
    POP(floatArrayOf(-1f, 1f, 3f, 4f, 3f, 0f, -1f, -1f, 1f, 2f), -3f),
    JAZZ(floatArrayOf(3f, 2f, 1f, 2f, -1f, -1f, 0f, 1f, 2f, 3f), -2f),
    CLASSICAL(floatArrayOf(3f, 2f, 1f, 0f, 0f, 0f, -1f, -1f, 1f, 2f), -2f),
    ELECTRONIC(floatArrayOf(5f, 4f, 1f, 0f, -2f, 1f, 0f, 1f, 4f, 5f), -4f),
    HIP_HOP(floatArrayOf(5f, 4f, 2f, 3f, -1f, -1f, 1f, -1f, 2f, 3f), -4f),
    ACOUSTIC(floatArrayOf(4f, 4f, 3f, 1f, 2f, 1f, 3f, 3f, 3f, 2f), -4f),
    SPOKEN_WORD(floatArrayOf(-4f, -3f, 0f, 1f, 3f, 4f, 4f, 3f, 1f, -2f), -3f),
    /** The user's own curve (a band or the preamp moved by hand). */
    CUSTOM(FloatArray(10), 0f),
}

/** Ready-made stereo reverb tunings for [com.music.spotui.di.ReverbProcessor]. */
enum class ReverbPreset(val mix: Float, val roomSize: Float, val damping: Float) {
    OFF(mix = 0f, roomSize = 0.40f, damping = 0.50f),
    ROOM(mix = 0.22f, roomSize = 0.42f, damping = 0.45f),
    HALL(mix = 0.38f, roomSize = 0.72f, damping = 0.35f),
    SLOWED(mix = 0.48f, roomSize = 0.86f, damping = 0.62f),
    /** User-edited mix, room size, and damping values. */
    CUSTOM(mix = 0.30f, roomSize = 0.60f, damping = 0.50f),
}

/**
 * The equalizer, speed and silence skipping of the local player (ExoPlayer: extensions' streams,
 * downloads, the phone's files). Spotify's own songs play in the Web Player, whose decoded sound
 * the app never gets: none of this applies to them, nor to a Cast device. Kept across launches.
 *
 * Speed: 0.5× to 2× for everything the local player plays, 1× by default (podcasts streamed by
 * Spotify keep their own speed, the podcast player's). Off 1×, Spotify does not follow the song
 * (see AccountSync): its page plays at 1× only.
 *
 * Spatial audio: the stereo widened by mid/side processing (see SpatialProcessor), off by default,
 * on its own switch (the equalizer may be off).
 */
object EqualizerPref {
    private fun prefs(c: Context) = c.getSharedPreferences(EQUALIZER_PREFS, Context.MODE_PRIVATE)
    private val p get() = prefs(com.music.spotui.di.Graph.app)

    val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

    var enabled by mutableStateOf(p.getBoolean("enabled", false))
        private set
    var preset by mutableStateOf(runCatching { EqPreset.valueOf(p.getString("preset", null) ?: "FLAT") }.getOrDefault(EqPreset.FLAT))
        private set
    private var customGains by mutableStateOf(FloatArray(EqBands.COUNT) { p.getFloat("gain$it", 0f) })
    private var customPreamp by mutableStateOf(p.getFloat("preamp", 0f))
    var autoEqName by mutableStateOf(p.getString("autoeq_name", null))
        private set
    var autoEqEnabled by mutableStateOf(p.getBoolean("autoeq_enabled", false) && p.getString("autoeq_name", null) != null)
        private set
    private var autoEqGains by mutableStateOf(FloatArray(EqBands.COUNT) { p.getFloat("autoeq_gain$it", 0f) })
    private var autoEqPreamp by mutableStateOf(p.getFloat("autoeq_preamp", 0f))
    private var fixedBands = p.getBoolean("autoeq_fixed_bands", false)
    var speed by mutableStateOf(p.getFloat("speed", 1f).coerceIn(0.5f, 2f))
        private set
    var pitch by mutableStateOf(p.getFloat("pitch", PlaybackPitch.DEFAULT_PITCH).coerceIn(PlaybackPitch.MIN_PITCH, PlaybackPitch.MAX_PITCH))
        private set
    var linkPitchToSpeed by mutableStateOf(p.getBoolean("link_pitch_to_speed", false))
        private set
    var skipSilence by mutableStateOf(p.getBoolean("skip_silence", false))
        private set
    var spatial by mutableStateOf(p.getBoolean("spatial", false))
        private set
    var spatialWidth by mutableStateOf(p.getFloat("spatial_width", Spatial.DEFAULT_WIDTH).coerceIn(Spatial.MIN_WIDTH, Spatial.MAX_WIDTH))
        private set
    var reverbEnabled by mutableStateOf(p.getBoolean("reverb_enabled", false))
        private set
    var reverbPreset by mutableStateOf(runCatching { ReverbPreset.valueOf(p.getString("reverb_preset", null) ?: "OFF") }.getOrDefault(ReverbPreset.OFF))
        private set
    private var customReverbMix by mutableStateOf(p.getFloat("reverb_mix", ReverbPreset.CUSTOM.mix).coerceIn(Reverb.MIN_PARAM, Reverb.MAX_PARAM))
    private var customReverbRoomSize by mutableStateOf(p.getFloat("reverb_room_size", ReverbPreset.CUSTOM.roomSize).coerceIn(Reverb.MIN_PARAM, Reverb.MAX_PARAM))
    private var customReverbDamping by mutableStateOf(p.getFloat("reverb_damping", ReverbPreset.CUSTOM.damping).coerceIn(Reverb.MIN_PARAM, Reverb.MAX_PARAM))

    /** The gains shown and heard: the preset's, or the user's own. */
    val gains: FloatArray get() = if (autoEqEnabled) autoEqGains else if (preset == EqPreset.CUSTOM) customGains else preset.gains
    val preamp: Float get() = if (autoEqEnabled) autoEqPreamp else if (preset == EqPreset.CUSTOM) customPreamp else preset.preamp

    /** The reverb parameters shown and heard: the active preset's, or the user's custom sliders. */
    val reverbMix: Float get() = if (reverbPreset == ReverbPreset.CUSTOM) customReverbMix else reverbPreset.mix
    val reverbRoomSize: Float get() = if (reverbPreset == ReverbPreset.CUSTOM) customReverbRoomSize else reverbPreset.roomSize
    val reverbDamping: Float get() = if (reverbPreset == ReverbPreset.CUSTOM) customReverbDamping else reverbPreset.damping
    val reverbActive: Boolean get() = reverbEnabled && reverbMix > ReverbTuning.SETTLED_MIX

    init { push() }

    /** Apply the saved settings before a playback engine starts, including after a cold launch. */
    fun initialize() = Unit

    fun setEnabled(c: Context, on: Boolean) {
        enabled = on
        prefs(c).edit().putBoolean("enabled", on).apply()
        push()
    }

    fun setPreset(c: Context, value: EqPreset) {
        // Custom picked from the list: the curve last made by hand.
        autoEqEnabled = false
        preset = value
        prefs(c).edit().putString("preset", value.name).putBoolean("autoeq_enabled", false).apply()
        push()
    }

    fun setAutoEqEnabled(c: Context, on: Boolean) {
        if (on && autoEqName == null) return
        autoEqEnabled = on
        if (on) enabled = true
        prefs(c).edit().putBoolean("autoeq_enabled", on).putBoolean("enabled", enabled).apply()
        push()
    }

    fun setAutoEqProfile(c: Context, profile: AutoEqProfile) {
        autoEqName = profile.name
        autoEqGains = profile.gains.copyOf(EqBands.COUNT)
        autoEqPreamp = profile.preamp
        fixedBands = profile.fixedBands
        autoEqEnabled = true
        enabled = true
        prefs(c).edit().apply {
            putString("autoeq_name", autoEqName)
            putBoolean("autoeq_fixed_bands", fixedBands)
            putBoolean("autoeq_enabled", true)
            putBoolean("enabled", true)
            autoEqGains.forEachIndexed { i, gain -> putFloat("autoeq_gain$i", gain) }
            putFloat("autoeq_preamp", autoEqPreamp)
        }.apply()
        push()
    }

    /**
     * A band moved by hand: the curve shown becomes the user's own, from where it was. Heard at
     * once; kept when [save] (a slider saves once, at the end of its drag, see [save]).
     */
    fun setGain(c: Context, band: Int, db: Float, save: Boolean = true) {
        if (band !in 0 until EqBands.COUNT) return
        val g = gains.copyOf().also { it[band] = db.coerceIn(EqBands.MIN_DB, EqBands.MAX_DB) }
        custom(c, g, preamp, save)
    }

    fun setPreamp(c: Context, db: Float, save: Boolean = true) =
        custom(c, gains.copyOf(), db.coerceIn(EqBands.PREAMP_MIN_DB, EqBands.PREAMP_MAX_DB), save)

    private fun custom(c: Context, g: FloatArray, pre: Float, save: Boolean) {
        autoEqEnabled = false
        customGains = g; customPreamp = pre; preset = EqPreset.CUSTOM
        push()
        if (save) save(c)
    }

    /** Keeps the user's own curve as it is now. */
    fun save(c: Context) {
        prefs(c).edit().apply {
            customGains.forEachIndexed { i, v -> putFloat("gain$i", v) }
            putBoolean("autoeq_enabled", autoEqEnabled)
            putFloat("preamp", customPreamp); putString("preset", preset.name)
        }.apply()
    }

    fun setSpeed(c: Context, value: Float) {
        val clamped = value.coerceIn(0.5f, 2f)
        speed = if (abs(clamped - 1f) < 0.001f) 1f else clamped
        prefs(c).edit().putFloat("speed", speed).apply()
        com.music.spotui.di.LocalPlayer.applyPlayback()
        // Spotify's page plays at 1× only: the listen sync stops off 1×, and starts again at 1×.
        com.music.spotui.di.AccountSync.listen.refresh()
    }

    fun setPitch(c: Context, value: Float, save: Boolean = true) {
        val clamped = value.coerceIn(PlaybackPitch.MIN_PITCH, PlaybackPitch.MAX_PITCH)
        pitch = if (abs(clamped - 1f) < 0.001f) 1f else clamped
        if (save) prefs(c).edit().putFloat("pitch", pitch).apply()
        com.music.spotui.di.LocalPlayer.applyPlayback()
    }

    fun setLinkPitchToSpeed(c: Context, on: Boolean) {
        linkPitchToSpeed = on
        prefs(c).edit().putBoolean("link_pitch_to_speed", on).apply()
        com.music.spotui.di.LocalPlayer.applyPlayback()
    }

    fun setSkipSilence(c: Context, on: Boolean) {
        skipSilence = on
        prefs(c).edit().putBoolean("skip_silence", on).apply()
        com.music.spotui.di.LocalPlayer.applyPlayback()
    }

    fun setSpatial(c: Context, on: Boolean) {
        spatial = on
        prefs(c).edit().putBoolean("spatial", on).apply()
        push()
    }

    /** Heard at once, gliding; kept when [save] (a slider saves once, at the end of its drag). */
    fun setSpatialWidth(c: Context, value: Float, save: Boolean = true) {
        spatialWidth = value.coerceIn(Spatial.MIN_WIDTH, Spatial.MAX_WIDTH)
        push()
        if (save) prefs(c).edit().putFloat("spatial_width", spatialWidth).apply()
    }

    fun setReverbEnabled(c: Context, on: Boolean) {
        reverbEnabled = on
        if (on && reverbPreset == ReverbPreset.OFF) {
            reverbPreset = ReverbPreset.ROOM
        }
        prefs(c).edit()
            .putBoolean("reverb_enabled", reverbEnabled)
            .putString("reverb_preset", reverbPreset.name)
            .apply()
        push()
    }

    fun setReverbPreset(c: Context, value: ReverbPreset) {
        reverbPreset = value
        reverbEnabled = value != ReverbPreset.OFF
        prefs(c).edit()
            .putBoolean("reverb_enabled", reverbEnabled)
            .putString("reverb_preset", reverbPreset.name)
            .apply()
        push()
    }

    fun setReverbMix(c: Context, value: Float, save: Boolean = true) {
        updateCustomReverb(c, mix = value, roomSize = reverbRoomSize, damping = reverbDamping, save = save)
    }

    fun setReverbRoomSize(c: Context, value: Float, save: Boolean = true) {
        updateCustomReverb(c, mix = reverbMix, roomSize = value, damping = reverbDamping, save = save)
    }

    fun setReverbDamping(c: Context, value: Float, save: Boolean = true) {
        updateCustomReverb(c, mix = reverbMix, roomSize = reverbRoomSize, damping = value, save = save)
    }

    fun saveReverb(c: Context) {
        prefs(c).edit()
            .putBoolean("reverb_enabled", reverbEnabled)
            .putString("reverb_preset", reverbPreset.name)
            .putFloat("reverb_mix", customReverbMix)
            .putFloat("reverb_room_size", customReverbRoomSize)
            .putFloat("reverb_damping", customReverbDamping)
            .apply()
    }

    private fun updateCustomReverb(c: Context, mix: Float, roomSize: Float, damping: Float, save: Boolean) {
        customReverbMix = mix.coerceIn(Reverb.MIN_PARAM, Reverb.MAX_PARAM)
        customReverbRoomSize = roomSize.coerceIn(Reverb.MIN_PARAM, Reverb.MAX_PARAM)
        customReverbDamping = damping.coerceIn(Reverb.MIN_PARAM, Reverb.MAX_PARAM)
        reverbPreset = ReverbPreset.CUSTOM
        push()
        if (save) saveReverb(c)
    }

    /** Hands the EQ curve, spatial width, and reverb tuning to the players' audio stages. */
    private fun push() {
        val previouslyFlat = LocalOffload.flatEffects(Equalizer.current, Spatial.current, Reverb.current)
        Equalizer.current = if (enabled) EqTuning(gains, preamp, autoEqEnabled && fixedBands) else null
        Spatial.current = if (spatial) spatialWidth else null
        Reverb.current = if (reverbActive) ReverbTuning(reverbMix, reverbRoomSize, reverbDamping) else null
        if (previouslyFlat != LocalOffload.flatEffects(Equalizer.current, Spatial.current, Reverb.current)) {
            com.music.spotui.di.LocalPlayer.applyOffload()
        }
    }
}
