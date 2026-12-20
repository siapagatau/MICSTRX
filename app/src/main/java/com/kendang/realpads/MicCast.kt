package com.kendang.realpads

import java.util.Locale
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------------------------------
// SIARAN: efek mic "suara streamer / siaran" (mesin native: cpp/MicCast.h, semua IIR per-sample = nol latency tambahan).
// Pengganti KOMPRESOR MIC lama: tiga knob saja, semuanya terasa. Nilai berkunci NAMA FUNCTION (sama dengan skin, panel klasik, floating).
//
//   PADAT   0..1   pemerata level halus: suara kecil naik, suara keras ditahan (rasio 1,5:1 .. 4,5:1), makeup otomatis, noise tidak ikut naik
//   HANGAT  0..1   isi suara dada: bukit 160 Hz sampai +4 dB dan buang "butek" 340 Hz sampai -3,2 dB
//   JERNIH  0..1   kata jelas + udara: puncak lebar 2,8 kHz sampai +3 dB, rak 8,5 kHz sampai +5 dB; penjaga ANTI-NUSUK 3,4-6 kHz otomatis
//
// Urutan di jalur mic: ... LEVELER -> [PADAT] -> DE-ESS -> volume -> EQ mic -> NGUK + DENSITY -> [HANGAT + JERNIH] -> STUDIO (limiter) -> ...
// ---------------------------------------------------------------------------------------------------------------------
object MicCast {
    const val TOGGLE = "mcast.toggle"
    const val PADAT = "mcast.padat"
    const val HANGAT = "mcast.hangat"
    const val JERNIH = "mcast.jernih"

    /** Urutan = urutan knob di panel klasik. */
    val VALUES: List<String> = listOf(PADAT, HANGAT, JERNIH)

    const val WARM_MAX_DB = 4f
    const val AIR_MAX_DB = 5f

    // Bawaan = preset PREMIUM (lihat MicPresets).
    val DEFAULTS: Map<String, Float> = mapOf(
        PADAT to 0.6f,
        HANGAT to 0.55f,
        JERNIH to 0.55f,
    )

    private fun sdb(v: Float): String = String.format(Locale.US, "+%.1f dB", v)

    fun display(fn: String, k: Float): String {
        val v = k.coerceIn(0f, 1f)
        return when (fn) {
            PADAT -> "${(v * 100).roundToInt()}%"
            HANGAT -> sdb(WARM_MAX_DB * v)
            JERNIH -> sdb(AIR_MAX_DB * v)
            else -> ""
        }
    }

    fun push(s: ReverbSettings) {
        AudioEngine.nativeSetMicCast(
            s.castEnabled, s.castPadat.coerceIn(0f, 1f), s.castHangat.coerceIn(0f, 1f), s.castJernih.coerceIn(0f, 1f)
        )
    }
}
