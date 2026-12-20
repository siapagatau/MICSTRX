package com.kendang.realpads

import java.util.Locale
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------------------------------
// STUDIO MIC: rantai "suara premium" untuk mic (mesin native: cpp/MicStudio.h, semua IIR per-sample = nol latency tambahan).
// Nilai berkunci NAMA FUNCTION (sama dengan skin, panel klasik, floating).
//
//   HISS      0..1      pereduksi hiss otomatis (menelusuri lantai noise sendiri; hanya menurunkan pita atas saat tinggal noise)
//   DE-ESS    0..1      peredam desis "s/sy/c" tanpa mengubah vokal lain (detektor tidak bergantung level)
//   BODY      -5..+5 dB rak rendah 170 Hz (kehangatan dada), tengah = 0 dB
//   MUD       0..-9 dB  potong "butek" 320 Hz
//   PRES      0..+6 dB  kejelasan kata 3,3 kHz
//   AIR       0..+6 dB  kilau/udara rak tinggi 11 kHz
//   EXCITE    0..1      kepadatan halus + harmonik pita atas (seperti tabung / exciter studio)
//   LIMIT     -12..-0,5 dBFS pembatas puncak sebelum reverb
//
// Urutan di jalur mic: gate -> HISS -> kompresor -> DE-ESS -> volume -> EQ mic -> BODY/MUD/PRES/AIR -> EXCITE -> LIMIT -> reverb.
// ---------------------------------------------------------------------------------------------------------------------
object MicStudio {
    const val TOGGLE = "mstudio.toggle"
    const val NR = "mstudio.nr"
    const val DEESS = "mstudio.deess"
    const val BODY = "mstudio.body"
    const val MUD = "mstudio.mud"
    const val PRESENCE = "mstudio.presence"
    const val AIR = "mstudio.air"
    const val EXCITE = "mstudio.excite"
    const val LIMIT = "mstudio.limit"

    /** Urutan = urutan knob di panel klasik. */
    val VALUES: List<String> = listOf(NR, DEESS, BODY, MUD, PRESENCE, AIR, EXCITE, LIMIT)

    const val BODY_RANGE_DB = 5f
    const val MUD_MAX_CUT_DB = 9f
    const val PRESENCE_MAX_DB = 6f
    const val AIR_MAX_DB = 6f

    val DEFAULTS: Map<String, Float> = mapOf(
        NR to 0.45f,
        DEESS to 0.5f,
        BODY to 0.6f,       // +1,0 dB
        MUD to 0.45f,       // -4,1 dB
        PRESENCE to 0.1f,   // +0,6 dB (kejelasan sekarang dari JERNIH di SIARAN, ada penjaga anti-nusuk)
        AIR to 0.1f,        // +0,6 dB
        EXCITE to 0.1f,
        LIMIT to 0.8f,      // -2,8 dBFS
    )

    fun nrAmount(k: Float) = k.coerceIn(0f, 1f)
    fun deessAmount(k: Float) = k.coerceIn(0f, 1f)
    fun bodyDb(k: Float) = (k.coerceIn(0f, 1f) - 0.5f) * 2f * BODY_RANGE_DB
    fun mudDb(k: Float) = -MUD_MAX_CUT_DB * k.coerceIn(0f, 1f)
    fun presenceDb(k: Float) = PRESENCE_MAX_DB * k.coerceIn(0f, 1f)
    fun airDb(k: Float) = AIR_MAX_DB * k.coerceIn(0f, 1f)
    fun exciteAmount(k: Float) = k.coerceIn(0f, 1f)
    fun limitDb(k: Float) = -12f + 11.5f * k.coerceIn(0f, 1f)

    private fun sdb(v: Float): String = String.format(Locale.US, "%+.1f dB", if (kotlin.math.abs(v) < 0.05f) 0f else v)

    fun display(fn: String, k: Float): String = when (fn) {
        NR, DEESS, EXCITE -> "${(k.coerceIn(0f, 1f) * 100).roundToInt()}%"
        BODY -> sdb(bodyDb(k))
        MUD -> sdb(mudDb(k))
        PRESENCE -> sdb(presenceDb(k))
        AIR -> sdb(airDb(k))
        LIMIT -> String.format(Locale.US, "%.1f dB", limitDb(k))
        else -> ""
    }

    fun push(s: ReverbSettings) {
        AudioEngine.nativeSetStudio(
            s.studioEnabled, nrAmount(s.studioNr), deessAmount(s.studioDeess), bodyDb(s.studioBody), mudDb(s.studioMud),
            presenceDb(s.studioPresence), airDb(s.studioAir), exciteAmount(s.studioExcite), limitDb(s.studioLimit)
        )
    }
}
