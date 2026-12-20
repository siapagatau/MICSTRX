package com.kendang.realpads

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// ---------------------------------------------------------------------------------------------------------------------
// FX (fitur gaya taGunner yang belum ada di MIXDTX). Semuanya bekerja di suara SEMUA app lewat efek global yang SAMA dengan
// EQ / kompresor (GlobalEqEngine, audio session 0):
//   - SUBSONIC     : memotong bass terendah (di bawah frekuensi potong, 12 dB/oktaf) -> pre-EQ 31 band
//   - SUB BASS     : dorongan bass 40 Hz (0..+12 dB) -> pre-EQ 31 band
//   - TUBE DRIVE   : LoudnessEnhancer (hangat/padat ala tabung)
//   - 8D PAN       : suara berputar kiri-kanan (depth + kecepatan) lewat gain masuk per sisi
//   - BERSIH SOUND : pembersih suara musik (SUB / LOW / MID / HIGH bersih): buang rumble infrasonik, kempiskan "wung" (boom bass),
//                    "butek", "kotak", "nguk" (sengau), "kasar" dan bagian yang bikin kuping capek (2,5-5 kHz keras, desis 6-9 kHz,
//                    ujung atas yang terlalu tinggi), lalu TAMBAL dengan yang bagus (PADAT bass rapi, HANGAT isi suara, KILAU udara halus).
//                    4 preset (BERSIH / LEMBUT / JERNIH / MALAM); preset yang aktif dihitung dari nilai knob -> bila ada knob digeser = KUSTOM. Kurvanya ikut dihitung di pre-EQ 31 band (Fx.cleanDb) -> BERLAKU DI EFEK GLOBAL DAN DI
//                    PEMUTAR YOUTUBE sekaligus (kedua jalur membaca eqPlan yang sama).
//   - PARAMETRIC   : gaya Poweramp - 7 band tetap, tiap band punya tipe filter (Low Pass, High Pass, Band Pass, Peak,
//                    Low Shelf, High Shelf), Frekuensi, Gain, Q, kanal (L+R / L / R) + Preamp. Respons filter dihitung dari
//                    rumus biquad (RBJ) dan dipasang ke post-EQ 96 band.
// "Master" FX (fx.enabled) memegang semua efek di atas. Nilai awal semua efek OFF.
// ---------------------------------------------------------------------------------------------------------------------
object Fx {
    /** Jumlah band maksimum (bebas tambah/hapus 0..16) dan jumlah band awal. */
    const val MAX_BANDS = 16
    const val DEFAULT_BANDS = 7
    const val PEQ_BANDS = 96
    /** Batas gain per band post-EQ (dB) di mesin audio dan grafik. */
    const val PEQ_MAX_DB = 20f
    /** Rentang knob Gain band dan Preamp (+-). */
    const val GAIN_RANGE_DB = 15f
    const val Q_MIN = 0.1f
    const val Q_MAX = 16f
    const val HZ_MIN = 20f
    const val HZ_MAX = 20000f
    private const val SAMPLE_RATE = 48000.0

    const val T_LOWPASS = 0
    const val T_HIGHPASS = 1
    const val T_BANDPASS = 2
    const val T_PEAK = 3
    const val T_LOWSHELF = 4
    const val T_HIGHSHELF = 5
    val TYPE_NAMES = listOf("LOW PASS", "HIGH PASS", "BAND PASS", "PEAK", "LOW SHELF", "HIGH SHELF")
    /** Hanya Peak dan rak yang memakai Gain. */
    fun usesGain(type: Int) = type >= T_PEAK

    val DEFAULT_HZ = floatArrayOf(60f, 170f, 400f, 1000f, 2500f, 6000f, 12000f)
    fun defaultBands(): List<PeqBand> = List(DEFAULT_BANDS) { PeqBand(T_PEAK, DEFAULT_HZ[it], 0f, 1.0f, 0) }

    // knob 0..1 -> nilai nyata
    fun subsonicHz(k: Float) = 15f + 45f * k.coerceIn(0f, 1f)
    fun subBassDb(k: Float) = 12f * k.coerceIn(0f, 1f)
    fun tubeDb(k: Float) = 12f * k.coerceIn(0f, 1f)
    fun panDepthDb(k: Float) = 30f * k.coerceIn(0f, 1f)
    fun panPeriodSec(k: Float) = 20f - 18f * k.coerceIn(0f, 1f)

    private fun f0(v: Float) = String.format(Locale("id", "ID"), "%.0f", v)
    private fun f1(v: Float) = String.format(Locale("id", "ID"), "%.1f", v)
    fun subsonicText(k: Float) = f0(subsonicHz(k)) + " Hz"
    fun dbText(db: Float) = f1(db) + " dB"
    fun panPeriodText(k: Float) = f1(panPeriodSec(k)) + " dtk"
    fun qText(q: Float) = String.format(Locale("id", "ID"), "%.2f", q)
    /** dB dengan tanda (+3,0 dB / -2,5 dB / 0,0 dB) supaya naik atau turun langsung terlihat. */
    fun dbSigned(db: Float): String = (if (db > 0.04f) "+" else "") + f1(if (kotlin.math.abs(db) < 0.05f) 0f else db) + " dB"

    // Parametrik: knob 0..1 <-> nilai nyata
    fun hzOf(k: Float): Float = HZ_MIN * (HZ_MAX / HZ_MIN).pow(k.coerceIn(0f, 1f))
    fun hzToKnob(hz: Float): Float = (ln(hz.coerceIn(HZ_MIN, HZ_MAX) / HZ_MIN) / ln(HZ_MAX / HZ_MIN)).coerceIn(0f, 1f)
    fun gainOf(k: Float): Float = (k.coerceIn(0f, 1f) - 0.5f) * 2f * GAIN_RANGE_DB
    fun gainToKnob(db: Float): Float = (db / (2f * GAIN_RANGE_DB) + 0.5f).coerceIn(0f, 1f)
    fun qOf(k: Float): Float = Q_MIN * (Q_MAX / Q_MIN).pow(k.coerceIn(0f, 1f))
    fun qToKnob(q: Float): Float = (ln(q.coerceIn(Q_MIN, Q_MAX) / Q_MIN) / ln(Q_MAX / Q_MIN)).coerceIn(0f, 1f)
    fun hzText(hz: Float): String = if (hz >= 1000f) f1(hz / 1000f) + " kHz" else f0(hz) + " Hz"

    /** 96 pusat band post-EQ (20 Hz .. 20 kHz, log). */
    val PEQ_CENTERS: FloatArray = FloatArray(PEQ_BANDS) { i -> HZ_MIN * (HZ_MAX / HZ_MIN).pow(i / (PEQ_BANDS - 1f)) }

    /** Batas ATAS tiap band post-EQ (rata-rata geometrik pusat bertetangga; band terakhir 20 kHz). */
    val PEQ_CUTOFFS: FloatArray = FloatArray(PEQ_BANDS) { i ->
        if (i == PEQ_BANDS - 1) 20000f else sqrt(PEQ_CENTERS[i] * PEQ_CENTERS[i + 1])
    }

    /** Respons magnitudo SATU band di frekuensi f (dB): biquad RBJ sesuai tipe. */
    fun bandDb(b: PeqBand, f: Float): Float {
        val w0 = 2.0 * PI * b.hz / SAMPLE_RATE
        val cw = cos(w0)
        val sw = sin(w0)
        val q = b.q.coerceAtLeast(0.1f).toDouble()
        val alpha = sw / (2.0 * q)
        val a = 10.0.pow(b.db.toDouble() / 40.0)
        val sa = sqrt(a)
        val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
        when (b.type) {
            T_LOWPASS -> { b0 = (1 - cw) / 2; b1 = 1 - cw; b2 = (1 - cw) / 2; a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha }
            T_HIGHPASS -> { b0 = (1 + cw) / 2; b1 = -(1 + cw); b2 = (1 + cw) / 2; a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha }
            T_BANDPASS -> { b0 = alpha; b1 = 0.0; b2 = -alpha; a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha }
            T_LOWSHELF -> {
                b0 = a * ((a + 1) - (a - 1) * cw + 2 * sa * alpha); b1 = 2 * a * ((a - 1) - (a + 1) * cw)
                b2 = a * ((a + 1) - (a - 1) * cw - 2 * sa * alpha)
                a0 = (a + 1) + (a - 1) * cw + 2 * sa * alpha; a1 = -2 * ((a - 1) + (a + 1) * cw); a2 = (a + 1) + (a - 1) * cw - 2 * sa * alpha
            }
            T_HIGHSHELF -> {
                b0 = a * ((a + 1) + (a - 1) * cw + 2 * sa * alpha); b1 = -2 * a * ((a - 1) + (a + 1) * cw)
                b2 = a * ((a + 1) + (a - 1) * cw - 2 * sa * alpha)
                a0 = (a + 1) - (a - 1) * cw + 2 * sa * alpha; a1 = 2 * ((a - 1) - (a + 1) * cw); a2 = (a + 1) - (a - 1) * cw - 2 * sa * alpha
            }
            else -> { b0 = 1 + alpha * a; b1 = -2 * cw; b2 = 1 - alpha * a; a0 = 1 + alpha / a; a1 = -2 * cw; a2 = 1 - alpha / a }
        }
        val w = 2.0 * PI * f / SAMPLE_RATE
        val c1 = cos(w)
        val c2 = cos(2 * w)
        val num = b0 * b0 + b1 * b1 + b2 * b2 + 2 * (b0 * b1 + b1 * b2) * c1 + 2 * b0 * b2 * c2
        val den = a0 * a0 + a1 * a1 + a2 * a2 + 2 * (a0 * a1 + a1 * a2) * c1 + 2 * a0 * a2 * c2
        if (num <= 0.0 || den <= 0.0) return -40f
        return (10.0 * log10(num / den)).toFloat().coerceIn(-40f, 40f)
    }

    /** Apakah band ikut di kanal ch (0 = kiri, 1 = kanan). PeqBand.ch: 0 = L+R, 1 = L, 2 = R. */
    fun inChannel(b: PeqBand, ch: Int) = b.ch == 0 || b.ch == ch + 1

    /** Jumlah respons semua band di kanal ch pada frekuensi f (dB), dibatasi +-PEQ_MAX_DB seperti di mesin audio. */
    fun totalDb(bands: List<PeqBand>, f: Float, ch: Int): Float {
        var t = 0f
        for (b in bands) if (inChannel(b, ch)) t += bandDb(b, f)
        return t.coerceIn(-PEQ_MAX_DB, PEQ_MAX_DB)
    }

    /** Gain tiap band post-EQ (dB) untuk kanal ch. */
    fun peqBandDb(bands: List<PeqBand>, ch: Int): FloatArray = FloatArray(PEQ_BANDS) { i -> totalDb(bands, PEQ_CENTERS[i], ch) }

    // ---- BERSIH SOUND: knob 0..1 -> nilai nyata ----
    const val CLEAN_SUB_MIN_HZ = 18f
    const val CLEAN_SUB_MAX_HZ = 45f
    const val CLEAN_TIGHT_MAX_DB = 7f     // rapat sub 35-60 Hz (sub yang lembek / bergetar)
    const val CLEAN_WUNG_MAX_DB = 12f     // boom 150 Hz
    const val CLEAN_BUTEK_MAX_DB = 10f    // butek 330 Hz
    const val CLEAN_KOTAK_MAX_DB = 9f     // kotak / tertutup 500 Hz
    const val CLEAN_NGUK_MAX_DB = 9f      // sengau 1 kHz
    const val CLEAN_KASAR_MAX_DB = 8f     // kasar / berpasir 2 kHz
    const val CLEAN_CAPEK_MAX_DB = 10f    // keras bikin capek 3,5 kHz
    const val CLEAN_DESIS_MAX_DB = 9f     // desis / cess 7,5 kHz
    const val CLEAN_HALUS_MAX_DB = 9f     // ujung atas > 12 kHz diperhalus
    // TAMBAL (tambahan bagus, naik)
    const val CLEAN_PADAT_MAX_DB = 6f     // bass padat & rapi 70 Hz
    const val CLEAN_HANGAT_MAX_DB = 5f    // isi / kehangatan 220 Hz
    const val CLEAN_KILAU_MAX_DB = 5f     // udara halus 10 kHz

    fun cleanSubHz(k: Float) = CLEAN_SUB_MIN_HZ + (CLEAN_SUB_MAX_HZ - CLEAN_SUB_MIN_HZ) * k.coerceIn(0f, 1f)
    fun cleanCutDb(k: Float, maxDb: Float) = -maxDb * k.coerceIn(0f, 1f)

    /** Bentuk lonceng (Gauss) di skala oktaf: 1 di f0, turun ke kiri-kanan dengan sigma [widthOct] oktaf. */
    private fun bell(c: Float, f0: Float, widthOct: Float): Float {
        val x = (ln(c / f0) / 0.6931472f) / widthOct
        return kotlin.math.exp(-0.5f * x * x)
    }

    /**
     * Kurva pembersih (dB) pada frekuensi pusat band [c] (Hz). Semuanya POTONGAN (tidak ada boost) -> tidak menambah noise
     * ataupun risiko pecah, dan tidak mengangkat headroom. Dihitung hanya bila BERSIH SOUND ON.
     */
    fun cleanDb(s: FxSettings, c: Float): Float {
        var db = 0f
        // SUB BERSIH: buang rumble infrasonik (12 dB/oktaf di bawah titik potong) + rapatkan sub yang "lembek".
        val hz = cleanSubHz(s.cleanSub)
        if (c < hz) db -= minOf(24f, 12f * (ln(hz / c) / 0.6931f))
        db += cleanCutDb(s.cleanTight, CLEAN_TIGHT_MAX_DB) * bell(c, 45f, 0.5f)
        // LOW BERSIH: anti-wung (boom) + anti-butek + anti-kotak.
        db += cleanCutDb(s.cleanWung, CLEAN_WUNG_MAX_DB) * bell(c, 150f, 0.8f)
        db += cleanCutDb(s.cleanButek, CLEAN_BUTEK_MAX_DB) * bell(c, 330f, 0.8f)
        db += cleanCutDb(s.cleanKotak, CLEAN_KOTAK_MAX_DB) * bell(c, 500f, 0.7f)
        // MID BERSIH: anti-nguk (sengau) + anti-kasar.
        db += cleanCutDb(s.cleanNguk, CLEAN_NGUK_MAX_DB) * bell(c, 1000f, 0.8f)
        db += cleanCutDb(s.cleanKasar, CLEAN_KASAR_MAX_DB) * bell(c, 2000f, 0.6f)
        // HIGH BERSIH: anti-capek (2,5-5 kHz keras), anti-desis (6-9 kHz), halus (rak turun di atas ~12 kHz).
        db += cleanCutDb(s.cleanCapek, CLEAN_CAPEK_MAX_DB) * bell(c, 3500f, 0.9f)
        db += cleanCutDb(s.cleanDesis, CLEAN_DESIS_MAX_DB) * bell(c, 7500f, 0.7f)
        val shelf = 1f / (1f + kotlin.math.exp(-(ln(c / 12000f) / 0.6931f) * 4f))   // 0,5 di 12 kHz; ~0,1 di 8 kHz; ~0,85 di 16 kHz
        db += cleanCutDb(s.cleanHalus, CLEAN_HALUS_MAX_DB) * shelf
        // TAMBAL: tambahan bagus SESUDAH bagian jelek dipotong.
        db += CLEAN_PADAT_MAX_DB * s.cleanPadat.coerceIn(0f, 1f) * bell(c, 70f, 0.45f)
        db += CLEAN_HANGAT_MAX_DB * s.cleanHangat.coerceIn(0f, 1f) * bell(c, 220f, 0.6f)
        val air = 1f / (1f + kotlin.math.exp(-(ln(c / 9000f) / 0.6931f) * 3f))
        db += CLEAN_KILAU_MAX_DB * s.cleanKilau.coerceIn(0f, 1f) * air * (1f - 0.7f * shelf * s.cleanHalus.coerceIn(0f, 1f))
        return db
    }

    /** Boost TAMBAL terbesar (dB, >= 0): gain masuk diturunkan sebagian supaya naiknya tidak memicu limiter / pecah. Hanya bila BERSIH SOUND ON. */
    fun cleanHeadroomDb(s: FxSettings): Float {
        if (!s.enabled || !s.cleanOn) return 0f
        val boost = maxOf(
            CLEAN_PADAT_MAX_DB * s.cleanPadat.coerceIn(0f, 1f),
            CLEAN_HANGAT_MAX_DB * s.cleanHangat.coerceIn(0f, 1f),
            CLEAN_KILAU_MAX_DB * s.cleanKilau.coerceIn(0f, 1f)
        )
        return -0.7f * boost
    }

    /** Preset BERSIH SOUND: nama + 13 knob (urutan: sub, rapat, wung, butek, kotak, nguk, kasar, capek, desis, halus, padat, hangat, kilau). */
    class CleanPreset(val name: String, val knobs: FloatArray)

    val CLEAN_PRESETS: List<CleanPreset> = listOf(
        // BERSIH: seimbang (bawaan) - buang kotoran tanpa mengubah karakter.
        CleanPreset("BERSIH", floatArrayOf(0.50f, 0.35f, 0.55f, 0.45f, 0.35f, 0.40f, 0.35f, 0.50f, 0.45f, 0.30f, 0.25f, 0.20f, 0.20f)),
        // LEMBUT: anti kuping capek - atas ditekan kuat, isi bawah dihangatkan.
        CleanPreset("LEMBUT", floatArrayOf(0.60f, 0.45f, 0.65f, 0.50f, 0.40f, 0.45f, 0.60f, 0.80f, 0.70f, 0.65f, 0.15f, 0.35f, 0.00f)),
        // JERNIH: detail tetap terang - hanya "butek / kotak" dibuang, atas dibiarkan + sedikit kilau.
        CleanPreset("JERNIH", floatArrayOf(0.50f, 0.30f, 0.50f, 0.65f, 0.50f, 0.50f, 0.25f, 0.30f, 0.30f, 0.00f, 0.30f, 0.10f, 0.45f)),
        // MALAM: paling nyaman untuk dengar lama / volume pelan - bass tertib, atas paling lembut.
        CleanPreset("MALAM", floatArrayOf(0.80f, 0.60f, 0.80f, 0.60f, 0.50f, 0.50f, 0.75f, 0.90f, 0.80f, 0.85f, 0.00f, 0.45f, 0.00f)),
    )

    private const val CLEAN_EPS = 0.012f

    /** Indeks preset yang cocok dengan knob saat ini, atau -1 (KUSTOM) bila ada satu knob saja yang beda. Tidak ada status yang disimpan. */
    fun activeCleanPreset(s: FxSettings): Int {
        val cur = s.cleanKnobs()
        for ((i, p) in CLEAN_PRESETS.withIndex()) {
            var same = true
            for (n in cur.indices) if (kotlin.math.abs(cur[n] - p.knobs[n]) > CLEAN_EPS) { same = false; break }
            if (same) return i
        }
        return -1
    }

    fun cleanSubText(k: Float) = f0(cleanSubHz(k)) + " Hz"
    fun cleanCutText(k: Float, maxDb: Float) = dbSigned(cleanCutDb(k, maxDb))

    /** Tambahan dB per band pre-EQ 31 band dari SUBSONIC + SUB BASS + BERSIH SOUND (sama untuk L dan R). */
    fun preBandDb(s: FxSettings, band: Int): Float {
        if (!s.enabled) return 0f
        val c = Eq31.CENTERS[band]
        var db = if (s.cleanOn) cleanDb(s, c) else 0f
        if (s.subsonicOn) {
            val hz = subsonicHz(s.subsonic)
            if (c < hz) db -= minOf(20f, 12f * (ln(hz / c) / 0.6931f))
        }
        if (s.subBassOn) {
            val d = ln(c / 40f) / 0.5f
            db += subBassDb(s.subBass) * kotlin.math.exp(-0.5f * d * d)
        }
        return db
    }
}

/** Satu band parametrik (gaya Poweramp). type: lihat Fx.T_*. ch: 0 = L+R, 1 = L, 2 = R. */
data class PeqBand(val type: Int, val hz: Float, val db: Float, val q: Float, val ch: Int)

data class FxSettings(
    /** Master FX (butuh GlobalEqService). Default OFF. */
    val enabled: Boolean = false,
    /** Bagian FX tampil di bawah kompresor. */
    val mode: Boolean = false,
    val subsonicOn: Boolean = false, val subsonic: Float = 0.3f,
    val subBassOn: Boolean = false, val subBass: Float = 0.4f,
    val tubeOn: Boolean = false, val tube: Float = 0.3f,
    val panOn: Boolean = false, val panDepth: Float = 0.7f, val panCycle: Float = 0.4f,
    val peqOn: Boolean = true,
    /** Preamp parametrik, knob 0..1 (0,5 = 0 dB, +-15 dB). */
    val peqPre: Float = 0.5f,
    /** BERSIH SOUND (butuh FX master ON; menyalakannya otomatis menyalakan master). Semua knob 0..1 = kekuatan potongan. */
    val cleanOn: Boolean = false,
    // Bawaan = preset BERSIH (lihat Fx.CLEAN_PRESETS).
    val cleanSub: Float = 0.5f, val cleanTight: Float = 0.35f,
    val cleanWung: Float = 0.55f, val cleanButek: Float = 0.45f, val cleanKotak: Float = 0.35f,
    val cleanNguk: Float = 0.4f, val cleanKasar: Float = 0.35f,
    val cleanCapek: Float = 0.5f, val cleanDesis: Float = 0.45f, val cleanHalus: Float = 0.3f,
    // TAMBAL: tambahan bagus (naik) sesudah bagian jelek dipotong.
    val cleanPadat: Float = 0.25f, val cleanHangat: Float = 0.2f, val cleanKilau: Float = 0.2f,
    val bands: List<PeqBand> = Fx.defaultBands(),
) {
    /** 13 knob BERSIH SOUND dalam urutan tetap (sama dengan Fx.CLEAN_PRESETS). */
    fun cleanKnobs(): FloatArray = floatArrayOf(
        cleanSub, cleanTight, cleanWung, cleanButek, cleanKotak, cleanNguk, cleanKasar,
        cleanCapek, cleanDesis, cleanHalus, cleanPadat, cleanHangat, cleanKilau
    )

    fun withCleanKnobs(k: FloatArray): FxSettings = copy(
        cleanSub = k[0], cleanTight = k[1], cleanWung = k[2], cleanButek = k[3], cleanKotak = k[4], cleanNguk = k[5], cleanKasar = k[6],
        cleanCapek = k[7], cleanDesis = k[8], cleanHalus = k[9], cleanPadat = k[10], cleanHangat = k[11], cleanKilau = k[12]
    )
}

object FxStore {
    private const val PREFS = "fx_settings"

    fun encodeBands(list: List<PeqBand>): String =
        if (list.isEmpty()) "none" else list.joinToString(";") { "%d,%.2f,%.2f,%.3f,%d".format(Locale.US, it.type, it.hz, it.db, it.q, it.ch) }

    /** Belum pernah disimpan / salah format -> bawaan (7 band). "none" = pengguna menghapus semua band. */
    fun decodeBands(s: String?): List<PeqBand> {
        if (s.isNullOrBlank()) return Fx.defaultBands()
        if (s == "none") return emptyList()
        val list = s.split(';').mapNotNull { part ->
            val v = part.split(',').mapNotNull { it.trim().toFloatOrNull() }
            if (v.size == 5) PeqBand(
                v[0].toInt().coerceIn(0, Fx.TYPE_NAMES.size - 1), v[1].coerceIn(Fx.HZ_MIN, Fx.HZ_MAX),
                v[2].coerceIn(-Fx.GAIN_RANGE_DB, Fx.GAIN_RANGE_DB), v[3].coerceIn(Fx.Q_MIN, Fx.Q_MAX), v[4].toInt().coerceIn(0, 2)
            ) else null
        }
        return if (list.isEmpty()) Fx.defaultBands() else list.take(Fx.MAX_BANDS)
    }

    fun load(context: Context): FxSettings {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val d = FxSettings()
        return FxSettings(
            enabled = p.getBoolean("enabled", d.enabled), mode = p.getBoolean("mode", d.mode),
            subsonicOn = p.getBoolean("subsonicOn", d.subsonicOn), subsonic = p.getFloat("subsonic", d.subsonic).coerceIn(0f, 1f),
            subBassOn = p.getBoolean("subBassOn", d.subBassOn), subBass = p.getFloat("subBass", d.subBass).coerceIn(0f, 1f),
            tubeOn = p.getBoolean("tubeOn", d.tubeOn), tube = p.getFloat("tube", d.tube).coerceIn(0f, 1f),
            panOn = p.getBoolean("panOn", d.panOn), panDepth = p.getFloat("panDepth", d.panDepth).coerceIn(0f, 1f),
            panCycle = p.getFloat("panCycle", d.panCycle).coerceIn(0f, 1f),
            peqOn = p.getBoolean("peqOn", d.peqOn), peqPre = p.getFloat("peqPre", d.peqPre).coerceIn(0f, 1f),
            cleanOn = p.getBoolean("cleanOn", d.cleanOn),
            cleanKotak = p.getFloat("cleanKotak", d.cleanKotak).coerceIn(0f, 1f), cleanKasar = p.getFloat("cleanKasar", d.cleanKasar).coerceIn(0f, 1f),
            cleanPadat = p.getFloat("cleanPadat", d.cleanPadat).coerceIn(0f, 1f), cleanHangat = p.getFloat("cleanHangat", d.cleanHangat).coerceIn(0f, 1f),
            cleanKilau = p.getFloat("cleanKilau", d.cleanKilau).coerceIn(0f, 1f),
            cleanSub = p.getFloat("cleanSub", d.cleanSub).coerceIn(0f, 1f), cleanTight = p.getFloat("cleanTight", d.cleanTight).coerceIn(0f, 1f),
            cleanWung = p.getFloat("cleanWung", d.cleanWung).coerceIn(0f, 1f), cleanButek = p.getFloat("cleanButek", d.cleanButek).coerceIn(0f, 1f),
            cleanNguk = p.getFloat("cleanNguk", d.cleanNguk).coerceIn(0f, 1f), cleanCapek = p.getFloat("cleanCapek", d.cleanCapek).coerceIn(0f, 1f),
            cleanDesis = p.getFloat("cleanDesis", d.cleanDesis).coerceIn(0f, 1f), cleanHalus = p.getFloat("cleanHalus", d.cleanHalus).coerceIn(0f, 1f),
            bands = decodeBands(p.getString("bands", null)),
        )
    }

    fun save(context: Context, s: FxSettings) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", s.enabled).putBoolean("mode", s.mode)
            .putBoolean("subsonicOn", s.subsonicOn).putFloat("subsonic", s.subsonic)
            .putBoolean("subBassOn", s.subBassOn).putFloat("subBass", s.subBass)
            .putBoolean("tubeOn", s.tubeOn).putFloat("tube", s.tube)
            .putBoolean("panOn", s.panOn).putFloat("panDepth", s.panDepth).putFloat("panCycle", s.panCycle)
            .putBoolean("peqOn", s.peqOn).putFloat("peqPre", s.peqPre).putString("bands", encodeBands(s.bands))
            .putBoolean("cleanOn", s.cleanOn)
            .putFloat("cleanSub", s.cleanSub).putFloat("cleanTight", s.cleanTight)
            .putFloat("cleanWung", s.cleanWung).putFloat("cleanButek", s.cleanButek).putFloat("cleanNguk", s.cleanNguk)
            .putFloat("cleanCapek", s.cleanCapek).putFloat("cleanDesis", s.cleanDesis).putFloat("cleanHalus", s.cleanHalus)
            .putFloat("cleanKotak", s.cleanKotak).putFloat("cleanKasar", s.cleanKasar)
            .putFloat("cleanPadat", s.cleanPadat).putFloat("cleanHangat", s.cleanHangat).putFloat("cleanKilau", s.cleanKilau)
            .apply()
    }
}

/** Keadaan FX yang dipakai BERSAMA oleh layar utama dan panel floating (satu proses), state Compose. */
object FxUi {
    var s: FxSettings by mutableStateOf(FxSettings())
        private set
    /** Band parametrik yang sedang dipilih (-1 = tidak ada; tidak disimpan). */
    var selected: Int by mutableIntStateOf(0)
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (!loaded) {
            s = FxStore.load(context.applicationContext)
            loaded = true
        }
    }

    fun update(context: Context, f: (FxSettings) -> FxSettings) {
        ensureLoaded(context)
        val n = f(s)
        s = n
        FxStore.save(context, n)
        GlobalEqEngine.refresh()
    }

    fun setEnabled(context: Context, on: Boolean) {
        update(context) { it.copy(enabled = on) }
        syncGlobalEqService(context)
    }

    /** Mode dinyalakan -> master ikut dinyalakan. Dimatikan -> hanya menyembunyikan bagian FX. */
    fun setMode(context: Context, on: Boolean) {
        ensureLoaded(context)
        val enableNow = on && !s.enabled
        update(context) { it.copy(mode = on, enabled = it.enabled || on) }
        if (enableNow) syncGlobalEqService(context)
    }

    fun forceDisabled(context: Context) {
        update(context) { it.copy(enabled = false) }
    }

    /** BERSIH SOUND ON/OFF. Menyalakan -> master FX ikut menyala (efek global dibuat bila belum ada). */
    fun setClean(context: Context, on: Boolean) {
        ensureLoaded(context)
        val enableNow = on && !s.enabled
        update(context) { it.copy(cleanOn = on, enabled = it.enabled || on) }
        if (enableNow) syncGlobalEqService(context)
    }

    /** Preset sekali ketuk (Fx.CLEAN_PRESETS): 0 = BERSIH, 1 = LEMBUT, 2 = JERNIH, 3 = MALAM. Menyalakan BERSIH SOUND + master FX. */
    fun applyCleanPreset(context: Context, preset: Int) {
        ensureLoaded(context)
        val pr = Fx.CLEAN_PRESETS.getOrNull(preset) ?: return
        val enableNow = !s.enabled
        update(context) { it.withCleanKnobs(pr.knobs).copy(cleanOn = true, enabled = true) }
        if (enableNow) syncGlobalEqService(context)
    }

    fun setBand(context: Context, i: Int, f: (PeqBand) -> PeqBand) {
        ensureLoaded(context)
        if (i !in s.bands.indices) return
        update(context) { cur ->
            cur.copy(bands = cur.bands.mapIndexed { idx, b ->
                if (idx == i) f(b).let {
                    PeqBand(
                        it.type.coerceIn(0, Fx.TYPE_NAMES.size - 1), it.hz.coerceIn(Fx.HZ_MIN, Fx.HZ_MAX),
                        it.db.coerceIn(-Fx.GAIN_RANGE_DB, Fx.GAIN_RANGE_DB), it.q.coerceIn(Fx.Q_MIN, Fx.Q_MAX), it.ch.coerceIn(0, 2)
                    )
                } else b
            })
        }
    }

    /** Tambah band bebas di mana saja; mengembalikan false bila sudah penuh. */
    fun addBand(context: Context, hz: Float, db: Float): Boolean {
        ensureLoaded(context)
        if (s.bands.size >= Fx.MAX_BANDS) return false
        update(context) {
            it.copy(bands = it.bands + PeqBand(
                Fx.T_PEAK, hz.coerceIn(Fx.HZ_MIN, Fx.HZ_MAX), db.coerceIn(-Fx.GAIN_RANGE_DB, Fx.GAIN_RANGE_DB), 1.0f, 0
            ))
        }
        selected = s.bands.size - 1
        return true
    }

    fun removeSelected(context: Context) {
        ensureLoaded(context)
        val i = selected
        if (i !in s.bands.indices) return
        update(context) { it.copy(bands = it.bands.filterIndexed { idx, _ -> idx != i }) }
        selected = if (s.bands.isEmpty()) -1 else (i - 1).coerceAtLeast(0)
    }

    fun resetBands(context: Context) {
        update(context) { it.copy(bands = Fx.defaultBands(), peqPre = 0.5f) }
        selected = 0
    }
}
