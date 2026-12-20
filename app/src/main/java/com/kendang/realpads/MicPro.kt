package com.kendang.realpads

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------------------------------
// VOKAL PRO: tambahan rantai mic "suara profesional" di atas STUDIO MIC (mesin native: cpp/MicPro.h, semua IIR per-sample =
// nol latency tambahan). Nilai berkunci NAMA FUNCTION (sama dengan skin, panel klasik, floating).
//
//   LOWCUT   mati..80-300 Hz  buang dentuman / pop "p b" / proximity (12 dB/oktaf); knob paling kiri = mati
//   LEVELER  0..1             pengatur level pelan: suara kecil diangkat (maks +10 dB), suara keras ditahan (maks -12 dB); noise tidak ikut naik
//   NGUK     0..-9 dB         potong sempit 780 Hz: hilangkan "kaleng / kotak / sengau" khas mic kecil
//   KERAS    0..1             dynamic EQ 2,2-5,5 kHz: hanya menurun saat pita itu menonjol (suara tinggi menusuk, kuping capek)
//   DENSITY  0..1             kompresi paralel: suara kecil terangkat -> suara lebih padat & "mahal", puncak tetap terjaga
//   SILK     0..-9 dB         rak tinggi 6,5 kHz turun halus: buang tepi digital / kasar
//
// Urutan: hum -> LOWCUT -> HISS -> gate -> LEVELER -> kompresor -> DE-ESS -> volume -> EQ mic -> NGUK + DENSITY
//         -> STUDIO (body/mud/pres/air/exciter/limiter) -> KERAS + SILK -> reverb/echo.
//
// PRESET MIC (BERSIH / HANGAT / PREMIUM / TEGAS) = satu ketukan mengisi 8 knob STUDIO MIC + 6 knob VOKAL PRO + 3 knob SIARAN (dan mematikan
// kompresor mic lama, digantikan PADAT di SIARAN). Preset yang aktif
// DIHITUNG dari nilai knob (bukan disimpan): bila ada satu knob yang digeser, tidak ada preset yang menyala (KUSTOM).
// ---------------------------------------------------------------------------------------------------------------------
object MicPro {
    const val TOGGLE = "mpro.toggle"
    const val LOWCUT = "mpro.lowcut"
    const val LEVELER = "mpro.leveler"
    const val NGUK = "mpro.nguk"
    const val KERAS = "mpro.keras"
    const val DENSITY = "mpro.density"
    const val SILK = "mpro.silk"

    /** Urutan = urutan knob di panel klasik. */
    val VALUES: List<String> = listOf(LOWCUT, LEVELER, NGUK, KERAS, DENSITY, SILK)

    const val NGUK_MAX_CUT_DB = 9f
    const val SILK_MAX_CUT_DB = 9f

    // Bawaan = preset PREMIUM (lihat PRESETS).
    val DEFAULTS: Map<String, Float> = mapOf(
        LOWCUT to 0.25f,     // 135 Hz
        LEVELER to 0.45f,
        NGUK to 0.4f,        // -3,6 dB
        KERAS to 0.55f,
        DENSITY to 0f,       // kompresi paralel lama mati: pemerataan level sekarang dikerjakan PADAT (SIARAN), lebih halus
        SILK to 0.3f,        // -2,7 dB
    )

    /** knob 0..1 -> frekuensi low cut (Hz); 0 = mati. */
    fun lowCutHz(k: Float): Float = if (k < 0.02f) 0f else 80f + 220f * k.coerceIn(0f, 1f)
    fun ngukDb(k: Float) = -NGUK_MAX_CUT_DB * k.coerceIn(0f, 1f)
    fun silkDb(k: Float) = -SILK_MAX_CUT_DB * k.coerceIn(0f, 1f)

    private fun sdb(v: Float): String = String.format(Locale.US, "%+.1f dB", if (abs(v) < 0.05f) 0f else v)

    fun display(fn: String, k: Float): String = when (fn) {
        LOWCUT -> lowCutHz(k).let { if (it <= 0f) "OFF" else "${it.roundToInt()} Hz" }
        NGUK -> sdb(ngukDb(k))
        SILK -> sdb(silkDb(k))
        LEVELER, KERAS, DENSITY -> "${(k.coerceIn(0f, 1f) * 100).roundToInt()}%"
        else -> ""
    }

    fun push(s: ReverbSettings) {
        AudioEngine.nativeSetMicPro(
            s.proEnabled, lowCutHz(s.proLowCut), ngukDb(s.proNguk), s.proKeras.coerceIn(0f, 1f),
            s.proLeveler.coerceIn(0f, 1f), s.proDensity.coerceIn(0f, 1f), silkDb(s.proSilk)
        )
    }
}

/** Satu preset mic: nama + nilai 17 knob (8 STUDIO MIC + 6 VOKAL PRO + 3 SIARAN) berkunci nama function. */
class MicPreset(val name: String, val values: Map<String, Float>)

object MicPresets {
    /** Semua function yang diisi / dibandingkan oleh preset. */
    val FUNCTIONS: List<String> = MicStudio.VALUES + MicPro.VALUES + MicCast.VALUES

    private fun p(
        name: String,
        nr: Float, deess: Float, body: Float, mud: Float, pres: Float, air: Float, excite: Float, limit: Float,
        lowcut: Float, leveler: Float, nguk: Float, keras: Float, density: Float, silk: Float,
        padat: Float, hangat: Float, jernih: Float,
    ) = MicPreset(
        name, mapOf(
            MicStudio.NR to nr, MicStudio.DEESS to deess, MicStudio.BODY to body, MicStudio.MUD to mud,
            MicStudio.PRESENCE to pres, MicStudio.AIR to air, MicStudio.EXCITE to excite, MicStudio.LIMIT to limit,
            MicPro.LOWCUT to lowcut, MicPro.LEVELER to leveler, MicPro.NGUK to nguk, MicPro.KERAS to keras,
            MicPro.DENSITY to density, MicPro.SILK to silk,
            MicCast.PADAT to padat, MicCast.HANGAT to hangat, MicCast.JERNIH to jernih,
        )
    )

    // PREMIUM = bawaan. Urutan chip di panel = urutan daftar ini.
    // Semua preset: density 0 (kompresi paralel lama mati), kompresor lama mati; kilau/isi suara dari SIARAN (ada penjaga anti-nusuk).
    val PRESETS: List<MicPreset> = listOf(
        // BERSIH: ucapan jelas & rapi, noise ditekan kuat, bawah dibuang lebih tinggi (podcast / ngobrol / live).
        p("BERSIH", 0.55f, 0.50f, 0.55f, 0.45f, 0.10f, 0.10f, 0.00f, 0.80f, 0.35f, 0.45f, 0.50f, 0.50f, 0.00f, 0.30f, 0.50f, 0.35f, 0.45f),
        // HANGAT: tebal & lembut ala radio malam, atas dijinakkan (suara tipis / cempreng jadi enak didengar lama).
        p("HANGAT", 0.45f, 0.55f, 0.70f, 0.50f, 0.05f, 0.05f, 0.10f, 0.80f, 0.20f, 0.40f, 0.40f, 0.60f, 0.00f, 0.45f, 0.55f, 0.80f, 0.30f),
        // PREMIUM: seimbang ala streamer gamer (bawaan): padat, berisi, jernih, tidak menusuk.
        p("PREMIUM", 0.45f, 0.50f, 0.60f, 0.45f, 0.10f, 0.10f, 0.10f, 0.80f, 0.25f, 0.45f, 0.40f, 0.55f, 0.00f, 0.30f, 0.60f, 0.55f, 0.55f),
        // TEGAS: padat, terang, maju ke depan (main game ramai / karaoke di atas musik keras).
        p("TEGAS", 0.40f, 0.60f, 0.60f, 0.50f, 0.15f, 0.15f, 0.15f, 0.85f, 0.30f, 0.55f, 0.50f, 0.65f, 0.00f, 0.25f, 0.80f, 0.45f, 0.70f),
    )

    private const val EPS = 0.012f

    /**
     * Indeks preset yang cocok dengan nilai knob saat ini, atau -1 (KUSTOM) bila ada satu saja knob yang berbeda.
     * [get] membaca nilai knob berkunci nama function.
     */
    fun activeIndex(get: (String) -> Float): Int {
        for ((i, pr) in PRESETS.withIndex()) {
            var same = true
            for (fn in FUNCTIONS) {
                if (abs(get(fn) - (pr.values[fn] ?: continue)) > EPS) { same = false; break }
            }
            if (same) return i
        }
        return -1
    }

    /** Terapkan preset ke pengaturan (nyalakan STUDIO MIC + VOKAL PRO + SIARAN, matikan kompresor lama). */
    fun apply(s: ReverbSettings, i: Int): ReverbSettings {
        val v = PRESETS.getOrNull(i)?.values ?: return s
        fun g(fn: String) = v.getValue(fn)
        return s.copy(
            studioEnabled = true, proEnabled = true,
            studioNr = g(MicStudio.NR), studioDeess = g(MicStudio.DEESS), studioBody = g(MicStudio.BODY), studioMud = g(MicStudio.MUD),
            studioPresence = g(MicStudio.PRESENCE), studioAir = g(MicStudio.AIR), studioExcite = g(MicStudio.EXCITE), studioLimit = g(MicStudio.LIMIT),
            proLowCut = g(MicPro.LOWCUT), proLeveler = g(MicPro.LEVELER), proNguk = g(MicPro.NGUK), proKeras = g(MicPro.KERAS),
            proDensity = g(MicPro.DENSITY), proSilk = g(MicPro.SILK),
            castEnabled = true, castPadat = g(MicCast.PADAT), castHangat = g(MicCast.HANGAT), castJernih = g(MicCast.JERNIH),
            compEnabled = false,   // kompresor mic lama diganti PADAT (SIARAN)
        )
    }
}
