#pragma once
// SIARAN (MicCast): efek mic "suara streamer / siaran" -- pengganti kompresor mic lama. Tiga knob saja, semuanya TERASA:
//
//   PADAT   0..1  pemerata level halus: suara kecil terangkat, suara keras ditahan, volume terdengar stabil & maju ke depan
//   HANGAT  0..1  isi suara dada (bukit 160 Hz + buang "butek" 340 Hz): suara jadi tebal & enak, tidak tipis seperti mic HP
//   JERNIH  0..1  kata jelas + udara (puncak lebar 2,8 kHz + rak 8,5 kHz) TANPA menusuk: penjaga "anti-nusuk" otomatis di 3,4-6 kHz
//
// Kenapa kompresor lama terdengar rusak / tidak terasa, dan apa bedanya di sini:
//   1. kompresor lama bereaksi pada puncak sample dengan attack tetap 6 ms: huruf awal kata ("p", "t", "k") langsung terpotong & suara terdengar
//      "tercekik" -> di sini detektor = RATA-RATA DAYA ~10 ms (RMS): gain mengikuti tinggi-rendah kata, bukan puncak sesaat,
//   2. lepas lama selalu sama (mudah "memompa") -> di sini lepas OTOMATIS 60..400 ms: sebentar kalau hanya puncak, pelan kalau suara keras terus,
//   3. makeup manual (salah atur = pecah / kecil) -> di sini makeup OTOMATIS menjaga level bicara normal tetap, hanya yang kecil naik,
//   4. noise ikut naik saat makeup -> di sini angkatan makeup dikunci menuju 0 di bawah ~-52 dBFS (sela kata tetap sunyi).
// Tidak ada jalur paralel yang ditunda / filter sempit beresonansi -> tidak ada efek "ngaleng" / kaleng. Semua IIR / per-sample = NOL latency.
//
// Posisi di KaraokeEngine::onAudioReady:
//   ... -> LEVELER -> ducking(detektor) -> [processLevel] (menggantikan kompresor lama) -> DE-ESS -> volume -> EQ mic
//   -> NGUK + DENSITY -> [processTone] -> STUDIO (body/mud/pres/air/exciter/LIMITER) -> KERAS + SILK -> reverb/echo.
// processTone sebelum limiter studio -> naiknya level dari HANGAT / JERNIH tetap dijaga limiter.

#include <atomic>
#include <cmath>
#include <algorithm>
#include "MicStudio.h"   // Biquad

namespace studio {

class MicCast {
public:
    void prepare(int sampleRate) {
        sr_ = sampleRate > 0 ? (float) sampleRate : 48000.0f;
        mixStep_ = 1.0f / (0.015f * sr_);

        pwrCoef_ = 1.0f - std::exp(-1.0f / (0.010f * sr_));          // rata-rata daya ~10 ms
        atkCoef_ = 1.0f - std::exp(-1.0f / (0.008f * sr_));          // gain turun ~8 ms (transien awal kata tetap hidup)
        grAvgCoef_ = 1.0f - std::exp(-1.0f / (0.300f * sr_));        // penanda "keras terus" ~300 ms

        // penjaga anti-nusuk 3,4 - 6 kHz
        gdHp_.highpass(sr_, 3400.0f, 0.7071f);
        gdLp_.lowpass(sr_, 6000.0f, 0.7071f);
        gdEnvAtk_ = 1.0f - std::exp(-1.0f / (0.0008f * sr_));
        gdEnvRel_ = 1.0f - std::exp(-1.0f / (0.040f * sr_));
        gdGainDown_ = 1.0f - std::exp(-1.0f / (0.0012f * sr_));
        gdGainUp_ = 1.0f - std::exp(-1.0f / (0.080f * sr_));

        applied_[0] = applied_[1] = 1.0e9f;
        resetStates();
        mix_ = 0.0f;
    }

    // padat / hangat / jernih = 0..1 (Kotlin memetakan nama; arti nilai di MicCast.kt).
    void setParams(bool enabled, float padat, float hangat, float jernih) {
        enabled_.store(enabled, std::memory_order_relaxed);
        padat_.store(clamp(padat, 0.0f, 1.0f), std::memory_order_relaxed);
        hangat_.store(clamp(hangat, 0.0f, 1.0f), std::memory_order_relaxed);
        jernih_.store(clamp(jernih, 0.0f, 1.0f), std::memory_order_relaxed);
    }

    // Sekali per callback: ambil parameter, hitung ulang koefisien filter hanya bila berubah.
    void beginBlock() {
        pdAmt_ = padat_.load(std::memory_order_relaxed);
        const float h = hangat_.load(std::memory_order_relaxed);
        const float j = jernih_.load(std::memory_order_relaxed);
        jrAmt_ = j;
        if (h != applied_[0]) {
            warmLs_.peaking(sr_, 160.0f, 4.0f * h, 0.7f);            // isi dada (bukit lebar, bukan rak: dengung < 80 Hz tidak ikut naik), maks +4 dB
            mudPk_.peaking(sr_, 340.0f, -3.2f * h, 1.0f);            // buang butek, maks -3,2 dB
            applied_[0] = h;
        }
        if (j != applied_[1]) {
            clearPk_.peaking(sr_, 2800.0f, 3.0f * j, 0.7f);          // kata jelas (lebar, lembut), maks +3 dB
            airHs_.highShelf(sr_, 8500.0f, 5.0f * j, 0.7f);          // udara, maks +5 dB
            applied_[1] = j;
        }
        if (!enabled_.load(std::memory_order_relaxed) && mix_ <= 0.0f && wasActive_) {
            resetStates();
            wasActive_ = false;
        }
    }

    // ---- PADAT: pemerata level halus (RMS, lepas otomatis, makeup otomatis, makeup dikunci saat senyap) ----
    inline float processLevel(float x) {
        const bool on = enabled_.load(std::memory_order_relaxed);
        if (on) { mix_ += mixStep_; if (mix_ > 1.0f) mix_ = 1.0f; }
        else    { mix_ -= mixStep_; if (mix_ < 0.0f) mix_ = 0.0f; }
        if (mix_ <= 0.0f) { gDb_ = 0.0f; return x; }
        wasActive_ = true;
        if (pdAmt_ < 0.01f) { gDb_ *= 0.999f; if (std::fabs(gDb_) < 1.0e-4f) gDb_ = 0.0f; grNow_ = 0.0f; return x; }

        pwr_ += (x * x - pwr_) * pwrCoef_;
        if (++tick_ >= 8) {
            tick_ = 0;
            const float lvDb = 10.0f * std::log10(pwr_ + 1.0e-12f);                // dBFS (RMS)
            const float ratio = 1.5f + 3.0f * pdAmt_;                              // 1,5:1 .. 4,5:1
            const float over = lvDb - kThreshDb;
            const float W = kKneeDb;
            float gr;                                                              // peredaman (>= 0 dB)
            if (2.0f * over <= -W) gr = 0.0f;
            else if (2.0f * over < W) { const float t = over + W * 0.5f; gr = (1.0f - 1.0f / ratio) * t * t / (2.0f * W); }
            else gr = over * (1.0f - 1.0f / ratio);

            // makeup otomatis: level bicara normal (kRefDb) tetap, hanya yang lebih kecil terangkat. Dikunci menuju 0 di bawah ~-52 dBFS.
            const float refOver = kRefDb - kThreshDb;
            const float refGr = (refOver > 0.0f) ? refOver * (1.0f - 1.0f / ratio) : 0.0f;
            const float makeup = std::fmin(9.0f, refGr + 1.0f * pdAmt_);
            float gate = (lvDb - kFloorLoDb) / (kFloorHiDb - kFloorLoDb);
            gate = clamp(gate, 0.0f, 1.0f);
            gate = gate * gate * (3.0f - 2.0f * gate);                            // smoothstep
            targetDb_ = makeup * gate - gr;
            grNow_ = gr;
            if (gr > grMax_) grMax_ = gr;

            // lepas otomatis: keras terus (grAvg tinggi) -> pelan; hanya puncak singkat -> cepat.
            grAvg_ += (gr - grAvg_) * (grAvgCoef_ * 8.0f);
            const float k = clamp(grAvg_ / 6.0f, 0.0f, 1.0f);
            const float relMs = 60.0f + 340.0f * k;
            relCoef_ = 1.0f - std::exp(-1.0f / (relMs * 0.001f * sr_));
        }
        gDb_ += (targetDb_ - gDb_) * ((targetDb_ < gDb_) ? atkCoef_ : relCoef_);
        const float g = std::exp(0.11512925f * gDb_);                              // 10^(gDb/20)
        return x + (x * g - x) * mix_;
    }

    // ---- HANGAT + JERNIH + penjaga anti-nusuk ----
    inline float processTone(float x) {
        if (mix_ <= 0.0f) return x;
        float y = warmLs_.process(x);
        y = mudPk_.process(y);
        y = clearPk_.process(y);
        y = airHs_.process(y);

        // ANTI-NUSUK: hanya menurunkan pita 3,4-6 kHz saat ia MENONJOL dibanding seluruh suara (detektor tidak bergantung level).
        // Selalu aktif ringan; makin tinggi JERNIH makin kuat dijaga (karena puncak / udara dinaikkan).
        const float band = gdLp_.process(gdHp_.process(y));
        const float ab = std::fabs(band), af = std::fabs(y);
        gdBandEnv_ += ((ab > gdBandEnv_) ? gdEnvAtk_ : gdEnvRel_) * (ab - gdBandEnv_);
        gdFullEnv_ += ((af > gdFullEnv_) ? gdEnvAtk_ : gdEnvRel_) * (af - gdFullEnv_);
        float target = 1.0f;
        if (gdFullEnv_ > 2.0e-5f) {
            const float ratio = gdBandEnv_ / (gdFullEnv_ + 1.0e-9f);
            const float thr = 0.30f - 0.06f * jrAmt_;
            if (ratio > thr) {
                float red = 22.0f * std::log10(ratio / thr);
                const float maxRed = 5.0f + 3.0f * jrAmt_;                         // dB, maks 8
                if (red > maxRed) red = maxRed;
                target = std::pow(10.0f, -red / 20.0f);
            }
        }
        gdGain_ += (target - gdGain_) * ((target < gdGain_) ? gdGainDown_ : gdGainUp_);
        if (gdGain_ > 0.9999f) gdGain_ = 1.0f;
        y -= (1.0f - gdGain_) * band;
        return x + (y - x) * mix_;
    }

    /** Dipanggil sekali per callback: umumkan puncak peredaman blok ini untuk meter UI. */
    void publish() {
        grOut_.store(grMax_, std::memory_order_relaxed);
        grMax_ = grNow_;
    }
    float getReductionDb() const { return grOut_.load(std::memory_order_relaxed); }

private:
    static float clamp(float v, float lo, float hi) { return std::fmax(lo, std::fmin(hi, v)); }

    void resetStates() {
        warmLs_.reset(); mudPk_.reset(); clearPk_.reset(); airHs_.reset(); gdHp_.reset(); gdLp_.reset();
        pwr_ = 0.0f; gDb_ = 0.0f; targetDb_ = 0.0f; grAvg_ = 0.0f; grNow_ = 0.0f; grMax_ = 0.0f; tick_ = 0;
        relCoef_ = 1.0f - std::exp(-1.0f / (0.150f * sr_));
        gdBandEnv_ = gdFullEnv_ = 0.0f; gdGain_ = 1.0f;
    }

    static constexpr float kThreshDb = -32.0f;    // ambang (dBFS RMS)
    static constexpr float kKneeDb = 12.0f;       // lebar soft knee: tidak ada "patahan" kompresi
    static constexpr float kRefDb = -26.0f;       // level bicara normal yang dijaga tetap (sama dengan sasaran LEVELER)
    static constexpr float kFloorLoDb = -58.0f;   // di bawah ini makeup = 0 (noise sela kata tidak terangkat)
    static constexpr float kFloorHiDb = -46.0f;   // di atas ini makeup penuh

    std::atomic<bool> enabled_{false};
    std::atomic<float> padat_{0.5f}, hangat_{0.5f}, jernih_{0.5f};

    float pdAmt_ = 0.5f, jrAmt_ = 0.5f;
    float applied_[2] = {1.0e9f, 1.0e9f};
    float sr_ = 48000.0f;
    float mix_ = 0.0f, mixStep_ = 0.0014f;
    bool wasActive_ = false;

    Biquad warmLs_, mudPk_, clearPk_, airHs_, gdHp_, gdLp_;

    float pwr_ = 0.0f, pwrCoef_ = 0.002f, atkCoef_ = 0.003f, relCoef_ = 0.0001f, grAvgCoef_ = 0.0001f;
    float gDb_ = 0.0f, targetDb_ = 0.0f, grAvg_ = 0.0f, grNow_ = 0.0f, grMax_ = 0.0f;
    int tick_ = 0;
    std::atomic<float> grOut_{0.0f};

    float gdBandEnv_ = 0.0f, gdFullEnv_ = 0.0f, gdGain_ = 1.0f;
    float gdEnvAtk_ = 0.05f, gdEnvRel_ = 0.001f, gdGainDown_ = 0.05f, gdGainUp_ = 0.001f;
};

} // namespace studio
