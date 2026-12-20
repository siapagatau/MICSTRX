package com.kendang.realpads

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

// ---------------------------------------------------------------------------------------------------------------------
// REVERB AUDIO (versi baru): reverb + delay untuk suara pemutar YouTube di dalam app, memakai Web Audio API di halaman
// (lihat YtScripts.AUDIO). TIDAK ADA lagi rekam layar / MediaProjection / AudioPlaybackCapture / foreground service:
// suara diambil langsung dari elemen video di WebView, jadi tanpa dialog izin dan tanpa suara aplikasi lain ikut tertangkap.
//
// Konsekuensi: efek hanya berlaku untuk pemutar YouTube di app ini (bukan YouTube/TikTok app lain).
// Selain reverb, setelan EQ/kompresor/FX juga dikirim lewat pesan yang sama (kunci "fx", lihat YtFx.kt).
// REVERB dan DELAY OTOMATIS: parameter tetap, tanpa kartu setelan. Dua channel mandiri di MIXER CHANNEL (saklar ON + fader level
// masing-masing). Efek aktif di halaman hanya bila salah satunya ON, mode YOUTUBE nyala, dan floating TIDAK aktif.
// ---------------------------------------------------------------------------------------------------------------------
object YtReverb {
    private val _running = MutableStateFlow(false)

    /** Ada saklar REVERB atau DELAY yang ON (niat pengguna). Dihitung ulang oleh [refresh]. */
    val running = _running.asStateFlow()

    /** Rata-rata kuadrat keluaran REVERB (diisi dari halaman ~12x/dtk) -> meter channel REVERB. */
    @Volatile var meanSquare = 0f

    /** Rata-rata kuadrat keluaran DELAY -> meter channel DELAY. */
    @Volatile var delayMeanSquare = 0f

    /** Rata-rata kuadrat sinyal pemutar YouTube sesudah fader volume channel YOUTUBE (diisi dari halaman) -> meter channel. */
    @Volatile var inMeanSquare = 0f

    /** Sinkronkan status [running] dengan saklar di SysReverbUi (dipanggil tiap setelan berubah). */
    fun refresh() {
        val s = SysReverbUi.s
        val now = s.reverbOn || s.echoOn
        if (_running.value != now) _running.value = now
    }

    /** Efek benar-benar berjalan di halaman: salah satu ON, pemutar YouTube app nyala, dan floating tidak aktif. */
    fun effective(): Boolean = _running.value && YtUi.mode && !FloatingWindowService.running.value

    /** Saklar bersama (skin lama): nyalakan REVERB bila belum ada yang ON, selain itu matikan keduanya. */
    fun toggle(context: Context) = setEnabled(context, !_running.value)

    fun setEnabled(context: Context, on: Boolean) {
        if (on) setReverb(context, true)
        else {
            SysReverbUi.update(context) { it.copy(reverbOn = false, echoOn = false) }
            meanSquare = 0f; delayMeanSquare = 0f
        }
    }

    /** Saklar channel REVERB. */
    fun setReverb(context: Context, on: Boolean) = setPart(context, on) { s, v -> s.copy(reverbOn = v) }

    /** Saklar channel DELAY. */
    fun setDelay(context: Context, on: Boolean) = setPart(context, on) { s, v -> s.copy(echoOn = v) }

    private fun setPart(context: Context, on: Boolean, f: (SysReverbSettings, Boolean) -> SysReverbSettings) {
        val app = context.applicationContext
        // Efek hidup di pemutar YouTube app; saat floating aktif pemutar itu sengaja dimatikan (efek jadi global).
        if (on && FloatingWindowService.running.value) {
            Toast.makeText(app, "Reverb/Delay hanya untuk YouTube di app; tidak bisa dinyalakan saat floating aktif", Toast.LENGTH_SHORT).show()
            return
        }
        if (on) {
            YtUi.ensureLoaded(app)
            // Efek hidup di pemutar YouTube -> pastikan pemutarnya ada.
            if (!YtUi.mode) YtUi.setMode(app, true)
        }
        SysReverbUi.update(app) { f(it, on) }
        val s = SysReverbUi.s
        if (!s.reverbOn) meanSquare = 0f
        if (!s.echoOn) delayMeanSquare = 0f
        pushNow()
    }

    /** Dipanggil SysReverbUi.update() tiap saklar/fader berubah. Hanya setelan reverb/delay yang dikirim (tanpa EQ/kompresor/FX). */
    fun push(@Suppress("UNUSED_PARAMETER") s: SysReverbSettings) = pushReverb()

    // Menggeser fader / knob memanggil push*() puluhan kali per detik. Menyusun JSON besar (EQ 31 band, kompresor, ...) dan menjalankannya
    // di halaman membebani thread utama + WebView (geseran berat, suara YouTube patah-patah). Maka:
    //  1. panggilan DIGABUNG: paling sering sekali tiap PUSH_MIN_MS, dan setelan TERAKHIR selalu terkirim (tidak ada yang hilang);
    //  2. isi kiriman dipilih seperlunya: hanya volume (fader channel), hanya reverb/delay (knob reverb), atau semuanya (EQ/kompresor/FX/status).
    //     Skrip halaman (YtScripts.AUDIO set) menerima objek sebagian, jadi kunci yang tidak dikirim tidak berubah.
    private const val PUSH_MIN_MS = 50L
    private val pushHandler = Handler(Looper.getMainLooper())
    private var lastPushAt = 0L
    private var pushQueued = false
    private var needFull = false
    private var needReverb = false
    private var needVol = false
    private val pushRun = Runnable {
        pushQueued = false
        lastPushAt = SystemClock.uptimeMillis()
        sendNow()
    }

    private fun schedule() {
        if (pushQueued) return
        pushQueued = true
        val wait = PUSH_MIN_MS - (SystemClock.uptimeMillis() - lastPushAt)
        if (wait <= 0L) pushHandler.post(pushRun) else pushHandler.postDelayed(pushRun, wait)
    }

    /** Kirim SEMUA setelan + status ON ke halaman (aman dipanggil kapan saja; diabaikan bila pemutar belum ada). Digabung, lihat atas. */
    fun pushNow() { needFull = true; schedule() }

    /** Hanya setelan reverb/delay (+ volume): untuk knob reverb. */
    fun pushReverb() { needReverb = true; schedule() }

    /** Hanya volume channel YOUTUBE: untuk fader. Paling ringan. */
    fun pushVol() { needVol = true; schedule() }

    private fun sendNow() {
        val full = needFull
        val rev = needReverb
        needFull = false; needReverb = false; needVol = false
        val js = when {
            full -> json(SysReverbUi.s, effective(), withFx = true)
            rev -> json(SysReverbUi.s, effective(), withFx = false)
            else -> "{\"vol\":" + f(ChUi.ytGain()) + "}"
        }
        YtWeb.eval("window.__mixjos&&window.__mixjos.set($js)")
    }

    private fun f(x: Float) = String.format(Locale.US, "%.4f", x)

    // Hanya kunci yang berubah-ubah yang dikirim: saklar, dua fader, volume YOUTUBE. Parameter reverb/delay (ruang, redaman, waktu, feedback,
    // kirim per band) OTOMATIS dan tetap di skrip halaman, jadi tidak perlu dikirim ulang tiap geseran.
    private fun json(s: SysReverbSettings, on: Boolean, withFx: Boolean): String = buildString {
        append('{')
        append("\"on\":").append(on)
        append(",\"reverbOn\":").append(s.reverbOn)
        append(",\"echoOn\":").append(s.echoOn)
        append(",\"gain\":").append(f(s.gain))
        append(",\"delayGain\":").append(f(s.delayGain))
        // Fader volume channel YOUTUBE (gain linear, 1 = 0 dB, maks +6 dB).
        append(",\"vol\":").append(f(ChUi.ytGain()))
        append(",\"ch\":").append(ChUi.metering && YtUi.mode)   // tab CHANNEL terlihat -> halaman mengukur level YouTube (indikator YOUTUBE / REVERB / DELAY)
        // Efek lain (EQ AUDIO, EQ 31 band, kompresor, FX): ikut diproses di halaman, lihat YtFx.
        if (withFx) append(",\"fx\":").append(YtFx.json())
        append('}')
    }
}
