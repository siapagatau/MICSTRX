#pragma once
// MIC STUDIO: rantai "suara premium" untuk mic. Header-only, tanpa ketergantungan Oboe, SEMUA IIR / per-sample = NOL latency
// tambahan (tidak ada buffer, FFT, atau lookahead) pada jalur mic->speaker.
//
// Urutan di KaraokeEngine::onAudioReady:
//   HumFilter -> [processClean: HISS REDUCER] -> NoiseGate -> Ducking(detektor) -> MicCompressor -> [processDeEss: DE-ESSER]
//   -> Mic Volume -> EQ 3 band -> [processShape: BODY / MUD / PRESENCE / AIR -> EXCITER -> LIMITER] -> Reverb / Echo -> softClip
//
// Kenapa urutannya begitu (praktik studio vokal):
//   - hiss dibuang SEBELUM gate & kompresor: reducer melihat lantai hiss ASLI (bukan yang sudah diredam gate), dan kompresor +
//     makeup gain tidak sempat mengangkat hiss lantai,
//   - de-esser SESUDAH kompresor (kompresor menonjolkan desis "s"),
//   - warna suara (shelf/peak) + exciter SESUDAH volume & EQ, limiter paling akhir sebelum reverb supaya puncak tidak pecah.
//
// Parameter: atomic (aman diubah dari thread UI). Koefisien filter dihitung ulang di audio thread SEKALI per blok bila
// parameter berubah (beginBlock) -> tidak ada trig/pow per sample dan tidak ada koefisien setengah-tertulis.

#include <atomic>
#include <cmath>
#include <algorithm>

namespace studio {

inline float fastTanh(float x) {
    if (x > 3.0f) return 1.0f;
    if (x < -3.0f) return -1.0f;
    const float x2 = x * x;
    return x * (27.0f + x2) / (27.0f + 9.0f * x2);
}

// Biquad bentuk Transposed Direct Form II (stabil untuk koefisien yang berubah-ubah), rumus RBJ Audio EQ Cookbook.
struct Biquad {
    float b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0, z1 = 0, z2 = 0;

    inline float process(float x) {
        const float y = b0 * x + z1;
        z1 = b1 * x - a1 * y + z2;
        z2 = b2 * x - a2 * y;
        return y;
    }
    void reset() { z1 = z2 = 0.0f; }
    void identity() { b0 = 1; b1 = b2 = a1 = a2 = 0; }

    void set(float nb0, float nb1, float nb2, float na0, float na1, float na2) {
        const float inv = 1.0f / na0;
        b0 = nb0 * inv; b1 = nb1 * inv; b2 = nb2 * inv; a1 = na1 * inv; a2 = na2 * inv;
    }
    static float clampF(float fs, float f) { return std::fmax(20.0f, std::fmin(0.45f * fs, f)); }

    void lowpass(float fs, float f, float q) {
        const float w0 = 2.0f * (float) M_PI * clampF(fs, f) / fs, cw = std::cos(w0), al = std::sin(w0) / (2.0f * q);
        set((1 - cw) * 0.5f, 1 - cw, (1 - cw) * 0.5f, 1 + al, -2 * cw, 1 - al);
    }
    void highpass(float fs, float f, float q) {
        const float w0 = 2.0f * (float) M_PI * clampF(fs, f) / fs, cw = std::cos(w0), al = std::sin(w0) / (2.0f * q);
        set((1 + cw) * 0.5f, -(1 + cw), (1 + cw) * 0.5f, 1 + al, -2 * cw, 1 - al);
    }
    void peaking(float fs, float f, float gainDb, float q) {
        if (std::fabs(gainDb) < 0.05f) { identity(); return; }
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = 2.0f * (float) M_PI * clampF(fs, f) / fs, cw = std::cos(w0), al = std::sin(w0) / (2.0f * q);
        set(1 + al * A, -2 * cw, 1 - al * A, 1 + al / A, -2 * cw, 1 - al / A);
    }
    void lowShelf(float fs, float f, float gainDb, float slope) {
        if (std::fabs(gainDb) < 0.05f) { identity(); return; }
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = 2.0f * (float) M_PI * clampF(fs, f) / fs, cw = std::cos(w0), sw = std::sin(w0);
        const float al = sw * 0.5f * std::sqrt((A + 1.0f / A) * (1.0f / slope - 1.0f) + 2.0f);
        const float beta = 2.0f * std::sqrt(A) * al;
        set(A * ((A + 1) - (A - 1) * cw + beta), 2 * A * ((A - 1) - (A + 1) * cw), A * ((A + 1) - (A - 1) * cw - beta),
            (A + 1) + (A - 1) * cw + beta, -2 * ((A - 1) + (A + 1) * cw), (A + 1) + (A - 1) * cw - beta);
    }
    void highShelf(float fs, float f, float gainDb, float slope) {
        if (std::fabs(gainDb) < 0.05f) { identity(); return; }
        const float A = std::pow(10.0f, gainDb / 40.0f);
        const float w0 = 2.0f * (float) M_PI * clampF(fs, f) / fs, cw = std::cos(w0), sw = std::sin(w0);
        const float al = sw * 0.5f * std::sqrt((A + 1.0f / A) * (1.0f / slope - 1.0f) + 2.0f);
        const float beta = 2.0f * std::sqrt(A) * al;
        set(A * ((A + 1) + (A - 1) * cw + beta), -2 * A * ((A - 1) + (A + 1) * cw), A * ((A + 1) + (A - 1) * cw - beta),
            (A + 1) - (A - 1) * cw + beta, 2 * ((A - 1) - (A + 1) * cw), (A + 1) - (A - 1) * cw - beta);
    }
};

class MicStudio {
public:
    void prepare(int sampleRate) {
        sr_ = sampleRate > 0 ? (float) sampleRate : 48000.0f;
        mixStep_ = 1.0f / (0.015f * sr_);                       // crossfade ON/OFF ~15 ms (tanpa klik)

        // HISS REDUCER: pemisah pita pelengkap (high = x - low), jadi nol kehilangan saat reduksi 0.
        nrLp_.lowpass(sr_, 3800.0f, 0.7071f);
        nrEnvAtk_ = 1.0f - std::exp(-1.0f / (0.0015f * sr_));
        nrEnvRel_ = 1.0f - std::exp(-1.0f / (0.050f * sr_));
        nrGainUp_ = 1.0f - std::exp(-1.0f / (0.0025f * sr_));    // buka cepat: awal kata tidak termakan
        nrGainDown_ = 1.0f - std::exp(-1.0f / (0.060f * sr_));   // tutup pelan: ekor kata alami
        nrRise_ = std::pow(10.0f, (1.5f / 20.0f) / sr_);         // lantai noise boleh naik maks 1,5 dB / detik

        // DE-ESSER
        dsHp_.highpass(sr_, 5000.0f, 0.7071f);
        dsEnvAtk_ = 1.0f - std::exp(-1.0f / (0.0005f * sr_));
        dsEnvRel_ = 1.0f - std::exp(-1.0f / (0.030f * sr_));
        dsGainDown_ = 1.0f - std::exp(-1.0f / (0.0003f * sr_));
        dsGainUp_ = 1.0f - std::exp(-1.0f / (0.020f * sr_));

        // EXCITER
        exHp_.highpass(sr_, 3500.0f, 0.7071f);
        exLp_.lowpass(sr_, 14000.0f, 0.7071f);

        // LIMITER
        limRel_ = 1.0f - std::exp(-1.0f / (0.080f * sr_));

        applied_[0] = applied_[1] = applied_[2] = applied_[3] = 1.0e9f;   // paksa hitung koefisien di beginBlock berikutnya
        resetStates();
        mix_ = 0.0f;
    }

    // Satuan NYATA (Kotlin yang memetakan knob): nr/deess/excite = 0..1; body/mud/presence/air = dB; limitDb = dBFS (<= 0).
    void setParams(bool enabled, float nr, float deess, float bodyDb, float mudDb, float presenceDb, float airDb,
                   float excite, float limitDb) {
        enabled_.store(enabled, std::memory_order_relaxed);
        nr_.store(clamp(nr, 0.0f, 1.0f), std::memory_order_relaxed);
        deess_.store(clamp(deess, 0.0f, 1.0f), std::memory_order_relaxed);
        bodyDb_.store(clamp(bodyDb, -12.0f, 12.0f), std::memory_order_relaxed);
        mudDb_.store(clamp(mudDb, -12.0f, 6.0f), std::memory_order_relaxed);
        presDb_.store(clamp(presenceDb, -12.0f, 12.0f), std::memory_order_relaxed);
        airDb_.store(clamp(airDb, -12.0f, 12.0f), std::memory_order_relaxed);
        excite_.store(clamp(excite, 0.0f, 1.0f), std::memory_order_relaxed);
        limitDb_.store(clamp(limitDb, -24.0f, 0.0f), std::memory_order_relaxed);
    }

    // Dipanggil SEKALI di awal tiap callback audio: ambil parameter, hitung ulang koefisien hanya bila berubah.
    void beginBlock() {
        nrAmt_ = nr_.load(std::memory_order_relaxed);
        dsAmt_ = deess_.load(std::memory_order_relaxed);
        exAmt_ = excite_.load(std::memory_order_relaxed);
        const float lim = limitDb_.load(std::memory_order_relaxed);
        limThr_ = std::pow(10.0f, lim / 20.0f);

        // BODY / MUD / PRESENCE / AIR (biquad)
        const float body = bodyDb_.load(std::memory_order_relaxed);
        const float mud = mudDb_.load(std::memory_order_relaxed);
        const float pres = presDb_.load(std::memory_order_relaxed);
        const float air = airDb_.load(std::memory_order_relaxed);
        if (body != applied_[0] || mud != applied_[1] || pres != applied_[2] || air != applied_[3]) {
            bodyLs_.lowShelf(sr_, 170.0f, body, 0.8f);       // kehangatan dada
            mudPk_.peaking(sr_, 320.0f, mud, 0.9f);          // "butek / kotak" (biasanya dipotong)
            presPk_.peaking(sr_, 3300.0f, pres, 0.8f);       // kejelasan kata
            airHs_.highShelf(sr_, 11000.0f, air, 0.7f);      // udara / kilau
            applied_[0] = body; applied_[1] = mud; applied_[2] = pres; applied_[3] = air;
        }

        // OFF penuh: bersihkan state sekali supaya saat ON lagi tidak ada ekor lama.
        if (!enabled_.load(std::memory_order_relaxed) && mix_ <= 0.0f && wasActive_) {
            resetStates();
            wasActive_ = false;
        }
    }

    // ---- TAHAP A: HISS REDUCER (sebelum kompresor) ----
    // Pita atas (> ~3,8 kHz, tempat hiss mic HP hidup) diperlakukan sebagai EXPANDER yang kuncinya LANTAI NOISE hasil
    // penelusuran otomatis (minimum-follower). Selama pita itu jauh di atas lantai (suara / desis "s" yang nyata) ia TIDAK disentuh;
    // hanya saat tinggal sebesar lantai noise (sela kata, napas) ia diturunkan. Pita bawah tidak disentuh sama sekali.
    inline float processClean(float x) {
        const bool on = enabled_.load(std::memory_order_relaxed);
        if (on) { mix_ += mixStep_; if (mix_ > 1.0f) mix_ = 1.0f; }
        else    { mix_ -= mixStep_; if (mix_ < 0.0f) mix_ = 0.0f; }
        if (mix_ <= 0.0f) return x;
        wasActive_ = true;

        const float lo = nrLp_.process(x);
        const float hi = x - lo;
        const float a = std::fabs(hi);
        nrEnv_ += ((a > nrEnv_) ? nrEnvAtk_ : nrEnvRel_) * (a - nrEnv_);

        // Lantai noise: minimum-follower. Dalam 0,4 detik pertama setelah ON (fase BELAJAR) lantai boleh naik cepat mengikuti
        // amplop (amplop baru mulai naik dari 0 di sample pertama, jadi tanpa ini lantai tertinggal jauh di bawah hiss sungguhan);
        // sesudahnya hanya naik 1,5 dB/detik dan turun seketika saat amplop lebih rendah (napas / sela kata).
        if (learn_ > 0) { --learn_; if (nrEnv_ > nrNoise_) nrNoise_ += (nrEnv_ - nrNoise_) * 0.01f; }
        else nrNoise_ *= nrRise_;
        if (nrEnv_ < nrNoise_ && learn_ <= 0) nrNoise_ = nrEnv_;
        if (nrNoise_ < 1.0e-6f) nrNoise_ = 1.0e-6f;

        float target = 1.0f;
        if (nrAmt_ > 0.001f) {
            const float thr = nrNoise_ * 2.2f;                          // ~7 dB di atas lantai
            if (nrEnv_ < thr) {
                const float r = nrEnv_ / thr;                           // 0..1
                const float k = 1.0f + 3.0f * nrAmt_;                   // makin besar knob makin curam (1:2 .. 1:5)
                target = std::pow(r, k);
                const float minGain = std::pow(10.0f, -(nrAmt_ * 22.0f) / 20.0f);   // maks 22 dB di sela kata
                if (target < minGain) target = minGain;
            }
        }
        nrGain_ += (target - nrGain_) * ((target > nrGain_) ? nrGainUp_ : nrGainDown_);
        const float y = lo + hi * nrGain_;
        return x + (y - x) * mix_;
    }

    // ---- TAHAP B: DE-ESSER (sesudah kompresor) ----
    // Detektor tidak bergantung level: membandingkan energi pita desis (> 5 kHz) terhadap energi seluruh pita. Hanya pita desis
    // yang diturunkan (x - (1-g) * pita_desis), jadi vokal lain tetap utuh.
    inline float processDeEss(float x) {
        if (mix_ <= 0.0f) return x;
        const float hp = dsHp_.process(x);
        const float ah = std::fabs(hp), af = std::fabs(x);
        dsHiEnv_ += ((ah > dsHiEnv_) ? dsEnvAtk_ : dsEnvRel_) * (ah - dsHiEnv_);
        dsFullEnv_ += ((af > dsFullEnv_) ? dsEnvAtk_ : dsEnvRel_) * (af - dsFullEnv_);

        float target = 1.0f;
        if (dsAmt_ > 0.001f && dsFullEnv_ > 2.0e-5f) {
            const float ratio = dsHiEnv_ / (dsFullEnv_ + 1.0e-9f);
            const float thr = std::fmax(0.18f, 0.60f - 0.40f * dsAmt_);
            if (ratio > thr) {
                const float maxRed = 4.0f + 10.0f * dsAmt_;                              // dB
                float red = 30.0f * std::log10(ratio / thr);                              // 1,5 x selisih dB
                if (red > maxRed) red = maxRed;
                target = std::pow(10.0f, -red / 20.0f);
            }
        }
        dsGain_ += (target - dsGain_) * ((target < dsGain_) ? dsGainDown_ : dsGainUp_);
        if (dsGain_ > 0.9999f) dsGain_ = 1.0f;
        const float y = x - (1.0f - dsGain_) * hp;
        return x + (y - x) * mix_;
    }

    // ---- TAHAP C: WARNA SUARA + EXCITER + LIMITER (sesudah volume & EQ, sebelum reverb) ----
    inline float processShape(float x) {
        if (mix_ <= 0.0f) return x;
        float y = bodyLs_.process(x);
        y = mudPk_.process(y);
        y = presPk_.process(y);
        y = airHs_.process(y);

        if (exAmt_ > 0.001f) {
            // (1) kepadatan halus pita penuh: hanya sisa nonlinier (tanh) -> level kecil nyaris tidak berubah, hiss TIDAK terangkat.
            const float d1 = 1.0f + 2.5f * exAmt_;
            const float warm = fastTanh(d1 * y) / d1 - y;
            // (2) harmonik pita atas ("kilau"): sisa nonlinier dari pita > 3,5 kHz, dibatasi sampai 14 kHz.
            const float h = exHp_.process(y);
            const float d2 = 3.0f + 6.0f * exAmt_;
            const float spark = exLp_.process(fastTanh(d2 * h) / d2 - h);
            y += warm * 0.8f + spark * 1.2f;
        }

        // LIMITER puncak: serang cepat (beberapa sample), lepas 80 ms. softClip di engine menangkap sisa puncak kilat.
        const float ay = std::fabs(y);
        const float need = (ay > limThr_) ? (limThr_ / ay) : 1.0f;
        if (need < limG_) limG_ += (need - limG_) * 0.85f; else limG_ += (need - limG_) * limRel_;
        if (limG_ > 0.9999f) limG_ = 1.0f;
        y *= limG_;

        return x + (y - x) * mix_;
    }

private:
    static float clamp(float v, float lo, float hi) { return std::fmax(lo, std::fmin(hi, v)); }

    void resetStates() {
        nrLp_.reset(); dsHp_.reset(); exHp_.reset(); exLp_.reset();
        bodyLs_.reset(); mudPk_.reset(); presPk_.reset(); airHs_.reset();
        nrEnv_ = 0.0f; nrNoise_ = 1.0e-6f; nrGain_ = 1.0f;
        learn_ = (int) (0.4f * sr_);
        dsHiEnv_ = dsFullEnv_ = 0.0f; dsGain_ = 1.0f;
        limG_ = 1.0f;
    }

    // parameter (ditulis UI thread)
    std::atomic<bool> enabled_{false};
    std::atomic<float> nr_{0.35f}, deess_{0.4f}, bodyDb_{1.0f}, mudDb_{-2.7f}, presDb_{2.1f}, airDb_{1.8f}, excite_{0.25f}, limitDb_{-2.8f};

    // salinan kerja (HANYA audio thread)
    float nrAmt_ = 0.35f, dsAmt_ = 0.4f, exAmt_ = 0.25f, limThr_ = 0.72f;
    float applied_[4] = {1.0e9f, 1.0e9f, 1.0e9f, 1.0e9f};

    float sr_ = 48000.0f;
    float mix_ = 0.0f, mixStep_ = 0.0014f;
    bool wasActive_ = false;
    int learn_ = 19200;

    Biquad nrLp_, dsHp_, exHp_, exLp_, bodyLs_, mudPk_, presPk_, airHs_;
    float nrEnv_ = 0.0f, nrNoise_ = 1.0e-3f, nrGain_ = 1.0f, nrEnvAtk_ = 0.1f, nrEnvRel_ = 0.001f;
    float nrGainUp_ = 0.01f, nrGainDown_ = 0.0003f, nrRise_ = 1.0f;
    float dsHiEnv_ = 0.0f, dsFullEnv_ = 0.0f, dsGain_ = 1.0f, dsEnvAtk_ = 0.04f, dsEnvRel_ = 0.001f;
    float dsGainDown_ = 0.06f, dsGainUp_ = 0.001f;
    float limG_ = 1.0f, limRel_ = 0.0003f;
};

} // namespace studio
