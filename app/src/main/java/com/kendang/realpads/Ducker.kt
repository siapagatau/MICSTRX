package com.kendang.realpads

import android.os.Handler
import android.os.Looper
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------------------------------
// DUCKING: saat mic terdengar, musik diredam; saat mic diam, musik naik kembali pelan.
//
// Pembagian kerja:
//   - MESIN NATIVE (cpp/MicDynamics.h, MicDucker) mendeteksi suara mic di audio thread dan menghitung peredaman (dB, <= 0) dengan
//     attack, hold, dan release yang halus. Nol beban tambahan pada jalur mic.
//   - OBJEK INI membaca peredaman itu ~30x/dtk dan MENERAPKANNYA ke musik:
//       * YOUTUBE di dalam app : dikalikan ke volume pemutar (ChUi.ytGain -> YtReverb.pushVol)
//       * audio app lain (sistem): gain masuk efek global (GlobalEqEngine.setDuckDb), jadi layanan efek global ikut dijaga hidup
//         selama ducking ON dan mic menyala (lihat [needsGlobalEffect]).
//   - Volume SISTEM (MASTER) tidak disentuh. Jalur mic tidak diredam.
// Nilai dikuantisasi 0,5 dB supaya tidak membanjiri WebView / efek dengan perubahan yang tak terdengar.
// ---------------------------------------------------------------------------------------------------------------------
object Ducker {
    @Volatile var enabled = false
        private set

    /** Peredaman yang SEDANG diterapkan ke musik (dB, <= 0). */
    @Volatile var gainDb = 0f
        private set

    /** Faktor linear 0..1 yang dikalikan ke volume musik. */
    val factor: Float get() = if (gainDb >= 0f) 1f else Math.pow(10.0, gainDb / 20.0).toFloat()

    private val handler = Handler(Looper.getMainLooper())
    private var armed = false

    private val tick = object : Runnable {
        override fun run() {
            val raw = if (enabled && AudioEngine.nativeIsRunning()) AudioEngine.nativeGetDuckGainDb().coerceIn(-48f, 0f) else 0f
            val snapped = if (raw > -0.25f) 0f else (raw * 2f).roundToInt() / 2f
            if (snapped != gainDb) apply(snapped)
            if (enabled || gainDb != 0f) handler.postDelayed(this, 33L) else armed = false
        }
    }

    /** Dipanggil tiap setelan berubah (MixerBridge.syncFrom). ON -> jalankan pembaca; OFF -> musik dikembalikan ke volume penuh. */
    fun update(on: Boolean) {
        enabled = on
        if (on || gainDb != 0f) arm()
    }

    private fun arm() {
        if (armed) return
        armed = true
        handler.post(tick)
    }

    private fun apply(db: Float) {
        gainDb = db
        YtReverb.pushVol()
        GlobalEqEngine.setDuckDb(db)
    }

    /**
     * Efek global (session 0) perlu hidup agar audio app lain bisa diredam: hanya bila ducking ON DAN mic sedang menyala
     * (mic mati = tidak ada yang diduck, jadi tidak perlu notifikasi / layanan tambahan).
     */
    fun needsGlobalEffect(s: ReverbSettings): Boolean = s.duckEnabled && AudioEngine.nativeIsRunning()
}
