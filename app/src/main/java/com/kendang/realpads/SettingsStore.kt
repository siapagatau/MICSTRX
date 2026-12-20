package com.kendang.realpads

import android.content.Context

// Nyimpen posisi semua knob + status on/off reverb ke SharedPreferences, biar
// gak balik ke default tiap kali app ditutup-buka lagi. SharedPreferences
// dipilih (bukan database) karena datanya cuma beberapa angka/boolean kecil -
// paling ringan & paling cepat buat kasus kayak gini.
data class ReverbSettings(
    val wet: Float,
    val dry: Float,
    val width: Float,
    val damp: Float,
    val roomSize: Float,
    val micVol: Float,
    val reverbEnabled: Boolean,
    // Echo terpisah dari Reverb - reverb bikin "dengung" nyampur, echo bikin
    // "repeat"/gema yang jelas kedengeran. Nilainya 0..1 sama kayak knob
    // lain (di-scale ke ms/feedback/mix asli pas dikirim ke native, lihat
    // MainActivity). echoEnabled default false biar instalasi baru /
    // update dari versi lama perilakunya SAMA PERSIS kayak sebelum fitur
    // ini ada - gak ada delay tambahan sama sekali sampai user sendiri
    // yang nyalain lewat tombol power di panel Echo.
    val echoDelay: Float,
    val echoFeedback: Float,
    val echoMix: Float,
    val echoEnabled: Boolean,
    // EQ 3-band ala channel strip Yamaha MG (Low 100Hz shelving, Mid 2.5kHz
    // peaking, High 10kHz shelving, +-15dB). Knob 0..1, 0.5 = tengah = 0dB
    // (flat, gak ngubah suara) - makanya eqEnabled default TRUE (beda sama
    // echoEnabled yang default false): EQ flat gak kedengeran bedanya sama
    // sekali sampai user geser salah satu knob-nya, jadi aman dinyalain
    // dari awal, persis kayak EQ di mixer fisik yang emang selalu "in
    // circuit" walau semua knob-nya di posisi jam 12.
    val eqLow: Float,
    val eqMid: Float,
    val eqHigh: Float,
    val eqEnabled: Boolean,
    // "Cess": panjang & terangnya desis huruf S di ekor reverb (karakter
    // reverb Alesis). 0 = reverb gelap/halus, 1 = desis paling panjang.
    val cess: Float = 0.6f,
    // Noise gate mic (0 = mati). Meredam desis/noise lantai saat tidak ada
    // suara - lihat NoiseGate di KaraokeEngine.h.
    val gate: Float = 0.5f,
    // EQ AUDIO GLOBAL (efek ke suara app lain: YouTube, TikTok, musik).
    // Terpisah dari EQ mic di atas. Knob 0..1, 0.5 = flat (0 dB).
    // Default OFF: butuh foreground service, jadi user yang nyalain sendiri.
    val gEqGain: Float = 0.5f,
    val gEqSub: Float = 0.5f,
    val gEqLow: Float = 0.5f,
    val gEqMid: Float = 0.5f,
    val gEqHigh: Float = 0.5f,
    val gEqEnabled: Boolean = false,
    // KOMPRESOR MIC (insert sesudah gate, sebelum Mic Volume) - lihat MicFx.kt. Default ON dengan setelan lembut supaya suara mic
    // langsung lebih rata / padat; knob 0..1 (arti nilai: MicFx).
    val compEnabled: Boolean = false,   // kompresor lama OFF bawaan: digantikan SIARAN (MicCast)
    val compThresh: Float = MicFx.DEFAULTS.getValue(MicFx.COMP_THRESH),
    val compRatio: Float = MicFx.DEFAULTS.getValue(MicFx.COMP_RATIO),
    val compAttack: Float = MicFx.DEFAULTS.getValue(MicFx.COMP_ATTACK),
    val compRelease: Float = MicFx.DEFAULTS.getValue(MicFx.COMP_RELEASE),
    val compGain: Float = MicFx.DEFAULTS.getValue(MicFx.COMP_GAIN),
    // DUCKING: mic bicara -> musik (YouTube di app + audio sistem) diredam. Default OFF.
    val duckEnabled: Boolean = false,
    val duckDepth: Float = MicFx.DEFAULTS.getValue(MicFx.DUCK_DEPTH),
    val duckThresh: Float = MicFx.DEFAULTS.getValue(MicFx.DUCK_THRESH),
    val duckRelease: Float = MicFx.DEFAULTS.getValue(MicFx.DUCK_RELEASE),
    // STUDIO MIC (MicStudio.kt): hiss reducer, de-esser, body/mud/presence/air, exciter, limiter. Default ON dengan setelan lembut
    // supaya suara mic langsung lebih bersih & "mahal"; knob 0..1 (arti nilai: MicStudio).
    val studioEnabled: Boolean = true,
    val studioNr: Float = MicStudio.DEFAULTS.getValue(MicStudio.NR),
    val studioDeess: Float = MicStudio.DEFAULTS.getValue(MicStudio.DEESS),
    val studioBody: Float = MicStudio.DEFAULTS.getValue(MicStudio.BODY),
    val studioMud: Float = MicStudio.DEFAULTS.getValue(MicStudio.MUD),
    val studioPresence: Float = MicStudio.DEFAULTS.getValue(MicStudio.PRESENCE),
    val studioAir: Float = MicStudio.DEFAULTS.getValue(MicStudio.AIR),
    val studioExcite: Float = MicStudio.DEFAULTS.getValue(MicStudio.EXCITE),
    val studioLimit: Float = MicStudio.DEFAULTS.getValue(MicStudio.LIMIT),
    // VOKAL PRO (MicPro.kt): low cut, leveler, nguk, keras (dynamic EQ), density (kompresi paralel), silk. Default ON (setelan PREMIUM).
    val proEnabled: Boolean = true,
    val proLowCut: Float = MicPro.DEFAULTS.getValue(MicPro.LOWCUT),
    val proLeveler: Float = MicPro.DEFAULTS.getValue(MicPro.LEVELER),
    val proNguk: Float = MicPro.DEFAULTS.getValue(MicPro.NGUK),
    val proKeras: Float = MicPro.DEFAULTS.getValue(MicPro.KERAS),
    val proDensity: Float = MicPro.DEFAULTS.getValue(MicPro.DENSITY),
    val proSilk: Float = MicPro.DEFAULTS.getValue(MicPro.SILK),
    // SIARAN (MicCast.kt): padat (pemerata level halus), hangat, jernih (anti-nusuk). Default ON (setelan PREMIUM).
    val castEnabled: Boolean = true,
    val castPadat: Float = MicCast.DEFAULTS.getValue(MicCast.PADAT),
    val castHangat: Float = MicCast.DEFAULTS.getValue(MicCast.HANGAT),
    val castJernih: Float = MicCast.DEFAULTS.getValue(MicCast.JERNIH),
)

object SettingsStore {
    private const val PREFS_NAME = "karaoke_settings"

    // Versi tuning reverb. Engine reverb dirombak total (lebih terang, ekor
    // desis panjang), jadi nilai Damp/Room Size lama yang kesimpen di HP
    // (dibuat buat engine lama yang gelap) bakal bikin suara baru tetap
    // terdengar kurang "cess". Pas naik versi, 3 nilai itu direset SEKALI ke
    // default baru; knob lain (wet/dry/echo/eq/mic) tetap seperti punya user.
    private const val TUNING_VERSION = 2

    fun load(context: Context): ReverbSettings {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (p.getInt("tuningVersion", 0) < TUNING_VERSION) {
            p.edit()
                .putFloat("damp", 0.3f)
                .putFloat("roomSize", 0.6f)
                .putFloat("cess", 0.6f)
                .putInt("tuningVersion", TUNING_VERSION)
                .apply()
        }
        // Sekali saja (v1.19): kompresor mic lama diganti SIARAN (MicCast) -> semua knob STUDIO MIC + VOKAL PRO + SIARAN diisi preset PREMIUM
        // yang baru, kompresor lama dimatikan. Sesudah ini nilai yang diubah pengguna tidak ditimpa lagi.
        if (p.getInt("micProVersion", 0) < 2) {
            val e = p.edit()
            val pr = MicPresets.PRESETS.first { it.name == "PREMIUM" }.values
            val keys = mapOf(
                MicStudio.NR to "studioNr", MicStudio.DEESS to "studioDeess", MicStudio.BODY to "studioBody", MicStudio.MUD to "studioMud",
                MicStudio.PRESENCE to "studioPresence", MicStudio.AIR to "studioAir", MicStudio.EXCITE to "studioExcite", MicStudio.LIMIT to "studioLimit",
                MicPro.LOWCUT to "proLowCut", MicPro.LEVELER to "proLeveler", MicPro.NGUK to "proNguk", MicPro.KERAS to "proKeras",
                MicPro.DENSITY to "proDensity", MicPro.SILK to "proSilk",
            )
            for ((fn, key) in keys) e.putFloat(key, pr.getValue(fn))
            e.putFloat("castPadat", pr.getValue(MicCast.PADAT)).putFloat("castHangat", pr.getValue(MicCast.HANGAT))
                .putFloat("castJernih", pr.getValue(MicCast.JERNIH))
            e.putBoolean("studioEnabled", true).putBoolean("proEnabled", true).putBoolean("castEnabled", true)
                .putBoolean("compEnabled", false).putInt("micProVersion", 2).apply()
        }
        return ReverbSettings(
            wet = p.getFloat("wet", 0.35f),
            dry = p.getFloat("dry", 0.85f),
            width = p.getFloat("width", 1.0f),
            damp = p.getFloat("damp", 0.3f),
            roomSize = p.getFloat("roomSize", 0.6f),
            micVol = p.getFloat("micVol", 0.5f),
            reverbEnabled = p.getBoolean("reverbEnabled", true),
            echoDelay = p.getFloat("echoDelay", 0.45f),
            echoFeedback = p.getFloat("echoFeedback", 0.45f),
            echoMix = p.getFloat("echoMix", 0.3f),
            echoEnabled = p.getBoolean("echoEnabled", false),
            eqLow = p.getFloat("eqLow", 0.5f),
            eqMid = p.getFloat("eqMid", 0.5f),
            eqHigh = p.getFloat("eqHigh", 0.5f),
            eqEnabled = p.getBoolean("eqEnabled", true),
            cess = p.getFloat("cess", 0.6f),
            gate = p.getFloat("gate", 0.5f),
            gEqGain = p.getFloat("gEqGain", 0.5f),
            gEqSub = p.getFloat("gEqSub", 0.5f),
            gEqLow = p.getFloat("gEqLow", 0.5f),
            gEqMid = p.getFloat("gEqMid", 0.5f),
            gEqHigh = p.getFloat("gEqHigh", 0.5f),
            gEqEnabled = p.getBoolean("gEqEnabled", false),
            compEnabled = p.getBoolean("compEnabled", false),
            compThresh = p.getFloat("compThresh", MicFx.DEFAULTS.getValue(MicFx.COMP_THRESH)),
            compRatio = p.getFloat("compRatio", MicFx.DEFAULTS.getValue(MicFx.COMP_RATIO)),
            compAttack = p.getFloat("compAttack", MicFx.DEFAULTS.getValue(MicFx.COMP_ATTACK)),
            compRelease = p.getFloat("compRelease", MicFx.DEFAULTS.getValue(MicFx.COMP_RELEASE)),
            compGain = p.getFloat("compGain", MicFx.DEFAULTS.getValue(MicFx.COMP_GAIN)),
            duckEnabled = p.getBoolean("duckEnabled", false),
            duckDepth = p.getFloat("duckDepth", MicFx.DEFAULTS.getValue(MicFx.DUCK_DEPTH)),
            duckThresh = p.getFloat("duckThresh", MicFx.DEFAULTS.getValue(MicFx.DUCK_THRESH)),
            duckRelease = p.getFloat("duckRelease", MicFx.DEFAULTS.getValue(MicFx.DUCK_RELEASE)),
            studioEnabled = p.getBoolean("studioEnabled", true),
            studioNr = p.getFloat("studioNr", MicStudio.DEFAULTS.getValue(MicStudio.NR)),
            studioDeess = p.getFloat("studioDeess", MicStudio.DEFAULTS.getValue(MicStudio.DEESS)),
            studioBody = p.getFloat("studioBody", MicStudio.DEFAULTS.getValue(MicStudio.BODY)),
            studioMud = p.getFloat("studioMud", MicStudio.DEFAULTS.getValue(MicStudio.MUD)),
            studioPresence = p.getFloat("studioPresence", MicStudio.DEFAULTS.getValue(MicStudio.PRESENCE)),
            studioAir = p.getFloat("studioAir", MicStudio.DEFAULTS.getValue(MicStudio.AIR)),
            studioExcite = p.getFloat("studioExcite", MicStudio.DEFAULTS.getValue(MicStudio.EXCITE)),
            studioLimit = p.getFloat("studioLimit", MicStudio.DEFAULTS.getValue(MicStudio.LIMIT)),
            proEnabled = p.getBoolean("proEnabled", true),
            proLowCut = p.getFloat("proLowCut", MicPro.DEFAULTS.getValue(MicPro.LOWCUT)),
            proLeveler = p.getFloat("proLeveler", MicPro.DEFAULTS.getValue(MicPro.LEVELER)),
            proNguk = p.getFloat("proNguk", MicPro.DEFAULTS.getValue(MicPro.NGUK)),
            proKeras = p.getFloat("proKeras", MicPro.DEFAULTS.getValue(MicPro.KERAS)),
            proDensity = p.getFloat("proDensity", MicPro.DEFAULTS.getValue(MicPro.DENSITY)),
            proSilk = p.getFloat("proSilk", MicPro.DEFAULTS.getValue(MicPro.SILK)),
            castEnabled = p.getBoolean("castEnabled", true),
            castPadat = p.getFloat("castPadat", MicCast.DEFAULTS.getValue(MicCast.PADAT)),
            castHangat = p.getFloat("castHangat", MicCast.DEFAULTS.getValue(MicCast.HANGAT)),
            castJernih = p.getFloat("castJernih", MicCast.DEFAULTS.getValue(MicCast.JERNIH)),
        )
    }

    /** Nilai bawaan semua knob/saklar mixer (sama dengan default di load()): dipakai tombol RESET semua setelan audio. */
    fun defaults() = ReverbSettings(
        wet = 0.35f, dry = 0.85f, width = 1.0f, damp = 0.3f, roomSize = 0.6f, micVol = 0.5f, reverbEnabled = true,
        echoDelay = 0.45f, echoFeedback = 0.45f, echoMix = 0.3f, echoEnabled = false,
        eqLow = 0.5f, eqMid = 0.5f, eqHigh = 0.5f, eqEnabled = true,
    )

    fun save(context: Context, s: ReverbSettings) {
        // apply() nulis di background thread sendiri (non-blocking), jadi
        // aman dipanggil tiap knob digeser tanpa bikin UI nge-lag.
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat("wet", s.wet)
            .putFloat("dry", s.dry)
            .putFloat("width", s.width)
            .putFloat("damp", s.damp)
            .putFloat("roomSize", s.roomSize)
            .putFloat("micVol", s.micVol)
            .putBoolean("reverbEnabled", s.reverbEnabled)
            .putFloat("echoDelay", s.echoDelay)
            .putFloat("echoFeedback", s.echoFeedback)
            .putFloat("echoMix", s.echoMix)
            .putBoolean("echoEnabled", s.echoEnabled)
            .putFloat("eqLow", s.eqLow)
            .putFloat("eqMid", s.eqMid)
            .putFloat("eqHigh", s.eqHigh)
            .putBoolean("eqEnabled", s.eqEnabled)
            .putFloat("cess", s.cess)
            .putFloat("gate", s.gate)
            .putFloat("gEqGain", s.gEqGain)
            .putFloat("gEqSub", s.gEqSub)
            .putFloat("gEqLow", s.gEqLow)
            .putFloat("gEqMid", s.gEqMid)
            .putFloat("gEqHigh", s.gEqHigh)
            .putBoolean("gEqEnabled", s.gEqEnabled)
            .putBoolean("compEnabled", s.compEnabled)
            .putFloat("compThresh", s.compThresh)
            .putFloat("compRatio", s.compRatio)
            .putFloat("compAttack", s.compAttack)
            .putFloat("compRelease", s.compRelease)
            .putFloat("compGain", s.compGain)
            .putBoolean("duckEnabled", s.duckEnabled)
            .putFloat("duckDepth", s.duckDepth)
            .putFloat("duckThresh", s.duckThresh)
            .putFloat("duckRelease", s.duckRelease)
            .putBoolean("studioEnabled", s.studioEnabled)
            .putFloat("studioNr", s.studioNr)
            .putFloat("studioDeess", s.studioDeess)
            .putFloat("studioBody", s.studioBody)
            .putFloat("studioMud", s.studioMud)
            .putFloat("studioPresence", s.studioPresence)
            .putFloat("studioAir", s.studioAir)
            .putFloat("studioExcite", s.studioExcite)
            .putFloat("studioLimit", s.studioLimit)
            .putBoolean("proEnabled", s.proEnabled)
            .putFloat("proLowCut", s.proLowCut)
            .putFloat("proLeveler", s.proLeveler)
            .putFloat("proNguk", s.proNguk)
            .putFloat("proKeras", s.proKeras)
            .putFloat("proDensity", s.proDensity)
            .putFloat("proSilk", s.proSilk)
            .putBoolean("castEnabled", s.castEnabled)
            .putFloat("castPadat", s.castPadat)
            .putFloat("castHangat", s.castHangat)
            .putFloat("castJernih", s.castJernih)
            .apply()
    }
}
