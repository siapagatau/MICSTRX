#pragma once
// VOKAL PRO: tambahan rantai mic "suara profesional" di atas MicStudio. Header-only, semua IIR / per-sample = NOL latency tambahan.
//
// Kenapa suara mic HP terdengar "murahan" walau sudah ada kompresor:
//   1. dengung / dentuman bawah (proximity, pop "p/b") masih ada          -> LOW CUT yang bisa diatur
//   2. level suara naik-turun (jarak mulut ke mic berubah)               -> LEVELER (pengatur level pelan, seperti engineer menggeser fader)
//   3. bagian 600-1000 Hz "nguk / kotak / kaleng" khas mic kecil          -> NGUK (potong sempit)
//   4. 2-5 kHz keras menusuk saat suara tinggi (bikin kuping capek)       -> KERAS (dynamic EQ: hanya menurun saat pita itu menonjol)
//   5. suara tipis & tidak "padat" walau dikompresi                       -> DENSITY (kompresi paralel ala studio: suara kecil terangkat, puncak tetap)
//   6. tepi digital 6-10 kHz (kasar / "pasir")                           -> SILK (rak tinggi turun halus)
//
// Posisi di KaraokeEngine::onAudioReady:
//   hum -> [processLowCut] -> HISS -> gate -> [processLeveler] -> ducking(detektor) -> kompresor -> DE-ESS -> volume -> EQ mic
//   -> [processBody: NGUK + DENSITY] -> MicStudio.processShape (body/mud/pres/air/exciter/limiter) -> [processTop: KERAS + SILK] -> reverb/echo
// KERAS dan SILK sesudah MicStudio supaya ikut menjinakkan PRES / EXCITE yang baru dinaikkan (hanya memotong, tidak menambah puncak).

#include <atomic>
#include <cmath>
#include <algorithm>
#include "MicStudio.h"   // Biquad + fastTanh

namespace studio {

class MicPro {
public:
    void prepare(int sampleRate) {
        sr_ = sampleRate > 0 ? (float) sampleRate : 48000.0f;
        mixStep_ = 1.0f / (0.015f * sr_);

        // LEVELER
        lvPowCoef_ = 1.0f - std::exp(-1.0f / (0.150f * sr_));       // rata-rata daya ~150 ms
        lvDownCoef_ = 1.0f - std::exp(-1.0f / (0.120f * sr_));      // turunkan gain: agak cepat (kata keras tidak melonjak)
        lvUpCoef_ = 1.0f - std::exp(-1.0f / (0.600f * sr_));        // naikkan gain: pelan (tidak "memompa" noise)

        // KERAS (pita 2,2 - 5,5 kHz)
        khHp_.highpass(sr_, 2200.0f, 0.7071f);
        khLp_.lowpass(sr_, 5500.0f, 0.7071f);
        khEnvAtk_ = 1.0f - std::exp(-1.0f / (0.0008f * sr_));
        khEnvRel_ = 1.0f - std::exp(-1.0f / (0.040f * sr_));
        khGainDown_ = 1.0f - std::exp(-1.0f / (0.0010f * sr_));
        khGainUp_ = 1.0f - std::exp(-1.0f / (0.060f * sr_));

        // DENSITY (kompresi paralel cepat)
        dnAtk_ = 1.0f - std::exp(-1.0f / (0.0015f * sr_));
        dnRel_ = 1.0f - std::exp(-1.0f / (0.110f * sr_));

        applied_[0] = applied_[1] = applied_[2] = applied_[3] = 1.0e9f;
        resetStates();
        mix_ = 0.0f;
    }

    // Satuan NYATA (Kotlin memetakan knob): lowCutHz = 0 -> mati; ngukDb <= 0; keras / level / density = 0..1; silkDb <= 0.
    void setParams(bool enabled, float lowCutHz, float ngukDb, float keras, float level, float density, float silkDb) {
        enabled_.store(enabled, std::memory_order_relaxed);
        lowCutHz_.store(clamp(lowCutHz, 0.0f, 400.0f), std::memory_order_relaxed);
        ngukDb_.store(clamp(ngukDb, -12.0f, 0.0f), std::memory_order_relaxed);
        keras_.store(clamp(keras, 0.0f, 1.0f), std::memory_order_relaxed);
        level_.store(clamp(level, 0.0f, 1.0f), std::memory_order_relaxed);
        density_.store(clamp(density, 0.0f, 1.0f), std::memory_order_relaxed);
        silkDb_.store(clamp(silkDb, -12.0f, 0.0f), std::memory_order_relaxed);
    }

    void beginBlock() {
        khAmt_ = keras_.load(std::memory_order_relaxed);
        lvAmt_ = level_.load(std::memory_order_relaxed);
        dnAmt_ = density_.load(std::memory_order_relaxed);
        const float lc = lowCutHz_.load(std::memory_order_relaxed);
        const float ng = ngukDb_.load(std::memory_order_relaxed);
        const float sk = silkDb_.load(std::memory_order_relaxed);
        if (lc != applied_[0]) {
            lowCutOn_ = lc >= 40.0f;
            if (lowCutOn_) lcHp_.highpass(sr_, lc, 0.7071f);
            applied_[0] = lc;
        }
        if (ng != applied_[1]) { ngukPk_.peaking(sr_, 780.0f, ng, 1.0f); applied_[1] = ng; }
        if (sk != applied_[2]) { silkHs_.highShelf(sr_, 6500.0f, sk, 0.7f); applied_[2] = sk; }

        if (!enabled_.load(std::memory_order_relaxed) && mix_ <= 0.0f && wasActive_) {
            resetStates();
            wasActive_ = false;
        }
    }

    // ---- LOW CUT (12 dB/oktaf): buang dentuman / pop / proximity di bawah titik potong ----
    inline float processLowCut(float x) {
        const bool on = enabled_.load(std::memory_order_relaxed);
        if (on) { mix_ += mixStep_; if (mix_ > 1.0f) mix_ = 1.0f; }
        else    { mix_ -= mixStep_; if (mix_ < 0.0f) mix_ = 0.0f; }
        if (mix_ <= 0.0f) return x;
        wasActive_ = true;
        if (!lowCutOn_) return x;
        const float y = lcHp_.process(x);
        return x + (y - x) * mix_;
    }

    // ---- LEVELER: pengatur level pelan menuju level sasaran. Tidak menyentuh dinamika cepat (itu tugas kompresor). ----
    // Gain mengikuti rata-rata daya ~150 ms; naik pelan (600 ms), turun lebih cepat (120 ms); DIBEKUKAN saat hampir senyap
    // supaya noise sela kata tidak ikut terangkat.
    inline float processLeveler(float x) {
        if (mix_ <= 0.0f) return x;
        lvPow_ += (x * x - lvPow_) * lvPowCoef_;
        if (++lvTick_ >= 16) {
            lvTick_ = 0;
            const float db = 10.0f * std::log10(lvPow_ + 1.0e-12f);
            float target = 0.0f;                                   // dB
            if (db > kLevelFloorDb && lvAmt_ > 0.001f) {
                target = lvAmt_ * (kLevelTargetDb - db);
                const float up = 2.0f + 8.0f * lvAmt_;             // maks +10 dB
                const float down = 3.0f + 9.0f * lvAmt_;           // maks -12 dB
                target = std::fmax(-down, std::fmin(up, target));
            }
            lvTargetLin_ = std::pow(10.0f, target / 20.0f);
        }
        lvGain_ += (lvTargetLin_ - lvGain_) * ((lvTargetLin_ < lvGain_) ? lvDownCoef_ : lvUpCoef_);
        const float y = x * lvGain_;
        return x + (y - x) * mix_;
    }

    // ---- NGUK (potong sempit 780 Hz) + DENSITY (kompresi paralel) ----
    inline float processBody(float x) {
        if (mix_ <= 0.0f) return x;
        float y = ngukPk_.process(x);
        if (dnAmt_ > 0.001f) {
            const float a = std::fabs(y);
            dnEnv_ += ((a > dnEnv_) ? dnAtk_ : dnRel_) * (a - dnEnv_);
            // ambang -36 dBFS, rasio 8:1; kurva statis di domain linear: gain = (env / thr)^(-(1 - 1/ratio))
            float g = 1.0f;
            if (dnEnv_ > kDenThr) g = std::pow(dnEnv_ / kDenThr, -0.875f);
            const float wet = y * g * kDenMakeup;                  // salinan padat (suara kecil terangkat)
            const float m = 0.85f * dnAmt_;
            y = (y + m * wet) / (1.0f + 0.45f * m);                // dinormalkan supaya hasil tidak melonjak keras
        }
        return x + (y - x) * mix_;
    }

    // ---- KERAS (dynamic EQ 2,2-5,5 kHz) + SILK (rak tinggi turun) ----
    // Detektor tidak bergantung level: energi pita keras dibanding energi seluruh pita. Hanya pita itu yang diturunkan saat menonjol.
    inline float processTop(float x) {
        if (mix_ <= 0.0f) return x;
        float y = x;
        if (khAmt_ > 0.001f) {
            const float band = khLp_.process(khHp_.process(y));
            const float ab = std::fabs(band), af = std::fabs(y);
            khBandEnv_ += ((ab > khBandEnv_) ? khEnvAtk_ : khEnvRel_) * (ab - khBandEnv_);
            khFullEnv_ += ((af > khFullEnv_) ? khEnvAtk_ : khEnvRel_) * (af - khFullEnv_);
            float target = 1.0f;
            if (khFullEnv_ > 2.0e-5f) {
                const float ratio = khBandEnv_ / (khFullEnv_ + 1.0e-9f);
                const float thr = std::fmax(0.22f, 0.62f - 0.40f * khAmt_);
                if (ratio > thr) {
                    const float maxRed = 3.0f + 9.0f * khAmt_;     // dB, maks 12
                    float red = 24.0f * std::log10(ratio / thr);
                    if (red > maxRed) red = maxRed;
                    target = std::pow(10.0f, -red / 20.0f);
                }
            }
            khGain_ += (target - khGain_) * ((target < khGain_) ? khGainDown_ : khGainUp_);
            if (khGain_ > 0.9999f) khGain_ = 1.0f;
            y -= (1.0f - khGain_) * band;
        }
        y = silkHs_.process(y);
        return x + (y - x) * mix_;
    }

private:
    static float clamp(float v, float lo, float hi) { return std::fmax(lo, std::fmin(hi, v)); }

    void resetStates() {
        lcHp_.reset(); ngukPk_.reset(); khHp_.reset(); khLp_.reset(); silkHs_.reset();
        lvPow_ = 0.0f; lvGain_ = 1.0f; lvTargetLin_ = 1.0f; lvTick_ = 0;
        khBandEnv_ = khFullEnv_ = 0.0f; khGain_ = 1.0f;
        dnEnv_ = 0.0f;
    }

    static constexpr float kLevelTargetDb = -26.0f;   // dBFS (RMS) level sasaran suara mic sebelum fader
    static constexpr float kLevelFloorDb = -52.0f;    // di bawah ini gain dibekukan menuju 0 dB
    static constexpr float kDenThr = 0.0158f;         // -36 dBFS
    static constexpr float kDenMakeup = 2.0f;         // +6 dB

    // parameter (UI thread)
    std::atomic<bool> enabled_{false};
    std::atomic<float> lowCutHz_{0.0f}, ngukDb_{0.0f}, keras_{0.0f}, level_{0.0f}, density_{0.0f}, silkDb_{0.0f};

    // salinan kerja (audio thread)
    float khAmt_ = 0.0f, lvAmt_ = 0.0f, dnAmt_ = 0.0f;
    float applied_[4] = {1.0e9f, 1.0e9f, 1.0e9f, 1.0e9f};
    bool lowCutOn_ = false;

    float sr_ = 48000.0f;
    float mix_ = 0.0f, mixStep_ = 0.0014f;
    bool wasActive_ = false;

    Biquad lcHp_, ngukPk_, khHp_, khLp_, silkHs_;

    float lvPow_ = 0.0f, lvGain_ = 1.0f, lvTargetLin_ = 1.0f, lvPowCoef_ = 0.001f, lvDownCoef_ = 0.001f, lvUpCoef_ = 0.0001f;
    int lvTick_ = 0;
    float khBandEnv_ = 0.0f, khFullEnv_ = 0.0f, khGain_ = 1.0f, khEnvAtk_ = 0.05f, khEnvRel_ = 0.001f, khGainDown_ = 0.05f, khGainUp_ = 0.001f;
    float dnEnv_ = 0.0f, dnAtk_ = 0.05f, dnRel_ = 0.001f;
};

} // namespace studio
