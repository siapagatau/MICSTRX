package com.kendang.realpads

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// REVERB + DELAY UNTUK PEMUTAR YOUTUBE DI DALAM APP - OTOMATIS.
// DSP-nya Web Audio di halaman (YtScripts.AUDIO, dikendalikan YtReverb.kt) - TANPA rekam layar.
//
// Tidak ada lagi kartu setelan reverb/delay di aplikasi: semua parameter (ruang, redaman, lebar, pre-delay, waktu delay, feedback,
// kirim per band) TETAP di nilai bawaan di bawah ini (dan di YtScripts.AUDIO). Yang bisa diatur pengguna hanya di MIXER CHANNEL:
//   - channel REVERB : tombol ON + fader level reverb  (reverbOn, gain)
//   - channel DELAY  : tombol ON + fader level delay   (echoOn, delayGain)
// Keduanya MANDIRI: reverb saja yang ON tidak menyalakan delay, dan sebaliknya. Fader 0..1 = skala VOLUME channel (0,5 = 0 dB).
data class SysReverbSettings(
    val reverbOn: Boolean = false,
    val echoOn: Boolean = false,
    /** Fader channel REVERB (level keluaran reverb). 0,5 = 0 dB. */
    val gain: Float = 0.5f,
    /** Fader channel DELAY (level keluaran delay). 0,5 = 0 dB. */
    val delayGain: Float = 0.5f,
    // ---- Parameter OTOMATIS (tidak ada UI; hanya dipakai skin lama / dokumentasi, nilai sebenarnya ada di skrip halaman) ----
    val wet: Float = 0.5f,
    val room: Float = 0.6f,
    val damp: Float = 0.4f,
    val width: Float = 1.0f,
    val cess: Float = 0.4f,
    val preDelay: Float = 0.2f,
    // DELAY "dobel" tipis: jeda 50 + 0,07 x 550 = ~88 ms (dekat dengan suara asli), feedback 0,25 x 0,75 = ~0,19, campuran 35%.
    val echoDelay: Float = 0.07f,
    val echoFeedback: Float = 0.25f,
    val echoMix: Float = 0.35f,
    // Kirim per band: [Sub <90Hz, Low 90-400Hz, Mid 400-4kHz, High >4kHz]
    val revSend: List<Float> = listOf(0.0f, 0.3f, 0.8f, 1.0f),
    val echoSend: List<Float> = listOf(0.0f, 0.5f, 0.8f, 0.5f),
)

/** Hanya 4 nilai yang disimpan (saklar + fader kedua channel); sisanya otomatis. */
object SysReverbStore {
    private const val PREFS = "sys_reverb_settings"

    fun load(context: Context): SysReverbSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Migrasi sekali: versi lama menyimpan saklar bagian REVERB AUDIO (reverbOn bawaan = true) -> mulai dari OFF.
        if (!p.getBoolean("auto_v2", false)) {
            p.edit().clear().putBoolean("auto_v2", true).apply()
            return SysReverbSettings()
        }
        val d = SysReverbSettings()
        return d.copy(
            reverbOn = p.getBoolean("reverbOn", d.reverbOn),
            echoOn = p.getBoolean("echoOn", d.echoOn),
            gain = p.getFloat("gain", d.gain).coerceIn(0f, 1f),
            delayGain = p.getFloat("delayGain", d.delayGain).coerceIn(0f, 1f),
        )
    }

    fun save(context: Context, s: SysReverbSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("auto_v2", true)
            .putBoolean("reverbOn", s.reverbOn)
            .putBoolean("echoOn", s.echoOn)
            .putFloat("gain", s.gain)
            .putFloat("delayGain", s.delayGain)
            .apply()
    }
}

/** Keadaan REVERB + DELAY yang dipakai bersama layar utama, floating, dan skin (satu sumber, tersimpan ke SysReverbStore). */
object SysReverbUi {
    var s: SysReverbSettings by mutableStateOf(SysReverbSettings())
        private set
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (!loaded) {
            s = SysReverbStore.load(context.applicationContext)
            loaded = true
            YtReverb.refresh()
        }
    }

    // Fader digeser puluhan kali per detik: simpan ke penyimpanan setelah berhenti menggeser sebentar, bukan tiap gerakan.
    private val saveHandler = Handler(Looper.getMainLooper())
    private var saveRun: Runnable? = null

    fun update(context: Context, f: (SysReverbSettings) -> SysReverbSettings) {
        ensureLoaded(context)
        val n = f(s)
        s = n
        val app = context.applicationContext
        saveRun?.let { saveHandler.removeCallbacks(it) }
        val r = Runnable { saveRun = null; SysReverbStore.save(app, s) }
        saveRun = r
        saveHandler.postDelayed(r, 300)
        YtReverb.refresh()
        YtReverb.push(n)
    }
}
