package com.kendang.realpads

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------------------------------
// DINAMIKA MIC: KOMPRESOR MIC + DUCKING. Nilai berkunci NAMA FUNCTION (sama dengan skin, panel klasik, channel strip, floating).
//
// KOMPRESOR MIC (mesin native: cpp/MicDynamics.h, insert sesudah noise gate dan sebelum fader Mic Volume):
//   THRESH  -50..0 dB    ambang mulai dikompresi
//   RATIO   1:1..12:1    (skala log; tengah = 3,5:1)
//   ATTACK  1..100 ms    (skala log)
//   RELEASE 30..1000 ms  (skala log)
//   GAIN    -12..+12 dB  makeup (tengah = 0 dB), sama gaya dengan knob GAIN lain
//
// DUCKING (mic bicara -> musik diredam, mesin native menghitung, Ducker.kt menerapkannya ke YouTube di app + audio sistem):
//   DEPTH   0..-24 dB    seberapa dalam musik diredam
//   THRESH  -60..-10 dB  seberapa keras mic harus terdengar supaya ducking bekerja
//   RELEASE 100..2000 ms (skala log) kecepatan musik naik kembali (hold 250 ms tetap)
// ---------------------------------------------------------------------------------------------------------------------
object MicFx {
    const val COMP_TOGGLE = "micomp.toggle"
    const val COMP_THRESH = "micomp.threshold"
    const val COMP_RATIO = "micomp.ratio"
    const val COMP_ATTACK = "micomp.attack"
    const val COMP_RELEASE = "micomp.release"
    const val COMP_GAIN = "micomp.gain"

    const val DUCK_TOGGLE = "duck.toggle"
    const val DUCK_DEPTH = "duck.depth"
    const val DUCK_THRESH = "duck.threshold"
    const val DUCK_RELEASE = "duck.release"

    /** Urutan = urutan knob di panel klasik. */
    val COMP_VALUES: List<String> = listOf(COMP_THRESH, COMP_RATIO, COMP_ATTACK, COMP_RELEASE, COMP_GAIN)
    val DUCK_VALUES: List<String> = listOf(DUCK_DEPTH, DUCK_THRESH, DUCK_RELEASE)

    const val MAKEUP_RANGE_DB = 12f
    const val DUCK_MAX_DEPTH_DB = 24f

    // Meter di ui.meters (0..1) untuk channel strip / skin: tinggi = peredaman.
    const val METER_COMP = "meter.comp"
    const val METER_DUCK = "meter.duck"
    private const val COMP_METER_FULL_DB = 18f

    val DEFAULTS: Map<String, Float> = mapOf(
        COMP_THRESH to 0.6f,      // -20 dB
        COMP_RATIO to 0.5f,       // 3,5:1
        COMP_ATTACK to 0.4f,      // 6,3 ms
        COMP_RELEASE to 0.46f,    // ~150 ms
        COMP_GAIN to 0.625f,      // +3 dB
        DUCK_DEPTH to 0.5f,       // -12 dB
        DUCK_THRESH to 0.45f,     // -37,5 dB
        DUCK_RELEASE to 0.55f,    // ~520 ms
    )

    private fun logMap(k: Float, lo: Float, hi: Float): Float = lo * exp(ln(hi / lo) * k.coerceIn(0f, 1f))

    fun compThresholdDb(k: Float) = -50f + 50f * k.coerceIn(0f, 1f)
    fun compRatio(k: Float) = logMap(k, 1f, 12f)
    fun compAttackMs(k: Float) = logMap(k, 1f, 100f)
    fun compReleaseMs(k: Float) = logMap(k, 30f, 1000f)
    fun compMakeupDb(k: Float) = (k.coerceIn(0f, 1f) - 0.5f) * 2f * MAKEUP_RANGE_DB

    /** Selalu <= 0. */
    fun duckDepthDb(k: Float) = -DUCK_MAX_DEPTH_DB * k.coerceIn(0f, 1f)
    fun duckThresholdDb(k: Float) = -60f + 50f * k.coerceIn(0f, 1f)
    fun duckReleaseMs(k: Float) = logMap(k, 100f, 2000f)

    /** Peredaman kompresor (dB, >= 0) -> 0..1 untuk meter. */
    fun compMeter(grDb: Float) = (grDb / COMP_METER_FULL_DB).coerceIn(0f, 1f)

    /** Peredaman ducking (dB, <= 0) -> 0..1 untuk meter (penuh = kedalaman maksimum 24 dB). */
    fun duckMeter(gainDb: Float) = (-gainDb / DUCK_MAX_DEPTH_DB).coerceIn(0f, 1f)

    private fun sdb(v: Float): String = String.format(Locale.US, "%+.1f dB", if (abs(v) < 0.05f) 0f else v)

    private fun ms(v: Float): String = if (v >= 100f) "${v.roundToInt()} ms" else String.format(Locale.US, "%.1f ms", v)

    fun display(fn: String, k: Float): String = when (fn) {
        COMP_THRESH -> "${compThresholdDb(k).roundToInt()} dB"
        COMP_RATIO -> String.format(Locale.US, "%.1f:1", compRatio(k))
        COMP_ATTACK -> ms(compAttackMs(k))
        COMP_RELEASE -> ms(compReleaseMs(k))
        COMP_GAIN -> sdb(compMakeupDb(k))
        DUCK_DEPTH -> "${duckDepthDb(k).roundToInt()} dB"
        DUCK_THRESH -> "${duckThresholdDb(k).roundToInt()} dB"
        DUCK_RELEASE -> ms(duckReleaseMs(k))
        else -> ""
    }

    fun pushComp(s: ReverbSettings) {
        AudioEngine.nativeSetMicComp(
            s.compEnabled, compThresholdDb(s.compThresh), compRatio(s.compRatio),
            compAttackMs(s.compAttack), compReleaseMs(s.compRelease), compMakeupDb(s.compGain)
        )
    }

    fun pushDuck(s: ReverbSettings) {
        AudioEngine.nativeSetDuck(s.duckEnabled, duckDepthDb(s.duckDepth), duckThresholdDb(s.duckThresh), duckReleaseMs(s.duckRelease))
    }
}
