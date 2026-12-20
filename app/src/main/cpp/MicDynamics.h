#pragma once
// Dinamika mic: KOMPRESOR + DUCKING. Header-only, tanpa ketergantungan Oboe (bisa diuji sendiri di PC).
// Semua parameter atomic (aman diubah dari thread UI saat engine jalan); state per-sample hanya disentuh audio thread.
// Tanpa buffer / lookahead = NOL latency tambahan pada jalur mic->speaker.

#include <atomic>
#include <cmath>
#include <algorithm>

// ---------------------------------------------------------------------------------------------------------------------
// MicCompressor: feed-forward, detektor level di domain dB, soft knee 6 dB, attack/release terpisah (smooth decoupled peak
// detector, Giannoulis/Massberg/Reiss 2012). Dipasang SESUDAH noise gate dan SEBELUM Mic Volume (seperti insert pada channel
// strip mixer: ambangnya tetap walau fader mic digeser). Saat OFF/ON dibuat crossfade ~10 ms supaya tidak ada klik.
// Gain makeup dikalikan hanya bila kompresor ON.
// ---------------------------------------------------------------------------------------------------------------------
class MicCompressor {
public:
    void prepare(int sampleRate) {
        sampleRate_ = sampleRate > 0 ? sampleRate : 48000;
        mixStep_ = 1.0f / (0.010f * (float) sampleRate_);
        updateCoefs();
        grDb_ = 0.0f; mix_ = 0.0f; grMax_ = 0.0f;
        grOut_.store(0.0f, std::memory_order_relaxed);
    }

    void setParams(bool enabled, float thresholdDb, float ratio, float attackMs, float releaseMs, float makeupDb) {
        enabled_.store(enabled, std::memory_order_relaxed);
        thresh_.store(std::fmax(-80.0f, std::fmin(0.0f, thresholdDb)), std::memory_order_relaxed);
        ratio_.store(std::fmax(1.0f, std::fmin(20.0f, ratio)), std::memory_order_relaxed);
        attackMs_.store(std::fmax(0.1f, std::fmin(300.0f, attackMs)), std::memory_order_relaxed);
        releaseMs_.store(std::fmax(5.0f, std::fmin(3000.0f, releaseMs)), std::memory_order_relaxed);
        makeupDb_.store(std::fmax(-24.0f, std::fmin(24.0f, makeupDb)), std::memory_order_relaxed);
        updateCoefs();
    }

    inline float process(float in) {
        const bool on = enabled_.load(std::memory_order_relaxed);
        if (on) { mix_ += mixStep_; if (mix_ > 1.0f) mix_ = 1.0f; }
        else    { mix_ -= mixStep_; if (mix_ < 0.0f) mix_ = 0.0f; }
        if (!on && mix_ <= 0.0f) { grDb_ = 0.0f; return in; }   // OFF penuh: lewat apa adanya, tanpa beban

        const float T = thresh_.load(std::memory_order_relaxed);
        const float R = ratio_.load(std::memory_order_relaxed);
        const float atk = atkCoef_.load(std::memory_order_relaxed);
        const float rel = relCoef_.load(std::memory_order_relaxed);
        const float mk = makeupDb_.load(std::memory_order_relaxed);

        const float ax = std::fmax(std::fabs(in), 1.0e-6f);
        const float xDb = 8.685889f * std::log(ax);                 // 20*log10(ax)
        const float over = xDb - T;
        const float W = 6.0f;                                         // lebar soft knee (dB)
        float yDb;
        if (2.0f * over < -W) yDb = xDb;
        else if (2.0f * std::fabs(over) <= W) {
            const float t = over + W * 0.5f;
            yDb = xDb + (1.0f / R - 1.0f) * t * t / (2.0f * W);
        } else yDb = T + over / R;
        const float want = xDb - yDb;                                 // peredaman yang diminta (>= 0 dB)

        const float coef = (want > grDb_) ? atk : rel;
        grDb_ = coef * grDb_ + (1.0f - coef) * want;
        if (grDb_ < 1.0e-5f) grDb_ = 0.0f;                            // buang denormal
        if (grDb_ > grMax_) grMax_ = grDb_;

        const float g = std::exp(0.11512925f * (mk - grDb_));        // 10^((makeup - GR)/20)
        return in + (in * g - in) * mix_;
    }

    /** Dipanggil sekali per callback: umumkan puncak peredaman blok ini untuk meter UI. */
    void publish() {
        grOut_.store(grMax_, std::memory_order_relaxed);
        grMax_ = grDb_;
    }
    float getReductionDb() const { return grOut_.load(std::memory_order_relaxed); }

private:
    void updateCoefs() {
        const float sr = (float) sampleRate_;
        atkCoef_.store(std::exp(-1.0f / (attackMs_.load(std::memory_order_relaxed) * 0.001f * sr)), std::memory_order_relaxed);
        relCoef_.store(std::exp(-1.0f / (releaseMs_.load(std::memory_order_relaxed) * 0.001f * sr)), std::memory_order_relaxed);
    }

    std::atomic<bool> enabled_{false};
    std::atomic<float> thresh_{-20.0f}, ratio_{3.0f}, attackMs_{6.0f}, releaseMs_{150.0f}, makeupDb_{0.0f};
    std::atomic<float> atkCoef_{0.0f}, relCoef_{0.0f};
    std::atomic<float> grOut_{0.0f};
    float grDb_ = 0.0f, grMax_ = 0.0f, mix_ = 0.0f, mixStep_ = 0.002f;
    int sampleRate_ = 48000;
};

// ---------------------------------------------------------------------------------------------------------------------
// MicDucker: mendeteksi suara mic (sesudah gate, sebelum kompresor & fader) lalu menghitung PEREDAMAN untuk musik (dB, <= 0).
// Peredaman tidak dipakai di jalur mic itu sendiri: Kotlin membaca [getGainDb] dan menerapkannya ke volume YouTube / audio sistem.
// Perilaku profesional: ambang buka + ambang tutup (histeresis 3 dB), HOLD 250 ms supaya musik tidak naik-turun di sela kata,
// turun cepat (attack 40 ms), naik pelan (release diatur pengguna). Gerak halus dihitung di domain dB.
// ---------------------------------------------------------------------------------------------------------------------
class MicDucker {
public:
    void prepare(int sampleRate) {
        sampleRate_ = sampleRate > 0 ? sampleRate : 48000;
        const float sr = (float) sampleRate_;
        envAtk_ = 1.0f - std::exp(-1.0f / (0.002f * sr));      // detektor naik ~2 ms
        envRel_ = std::exp(-1.0f / (0.050f * sr));             // detektor turun ~50 ms
        atkCoef_ = std::exp(-1.0f / (0.040f * sr));            // peredaman turun ~40 ms
        holdSamples_ = (int) (0.250f * sr);
        updateRelease();
        env_ = 0.0f; gDb_ = 0.0f; active_ = false; hold_ = 0;
        gOut_.store(0.0f, std::memory_order_relaxed);
    }

    void setParams(bool enabled, float depthDb, float thresholdDb, float releaseMs) {
        enabled_.store(enabled, std::memory_order_relaxed);
        depthDb_.store(std::fmax(-48.0f, std::fmin(0.0f, depthDb)), std::memory_order_relaxed);
        thrOn_.store(std::pow(10.0f, std::fmax(-80.0f, std::fmin(0.0f, thresholdDb)) / 20.0f), std::memory_order_relaxed);
        releaseMs_.store(std::fmax(20.0f, std::fmin(5000.0f, releaseMs)), std::memory_order_relaxed);
        updateRelease();
    }

    inline void process(float in) {
        if (!enabled_.load(std::memory_order_relaxed)) {
            // OFF: kembali ke 0 dB dengan cepat (50 ms) supaya musik tidak tertahan redup.
            if (gDb_ != 0.0f) { gDb_ *= 0.9995f; if (gDb_ > -0.01f) gDb_ = 0.0f; }
            env_ = 0.0f; active_ = false; hold_ = 0;
            return;
        }
        const float a = std::fabs(in);
        if (a > env_) env_ += envAtk_ * (a - env_); else env_ *= envRel_;
        const float on = thrOn_.load(std::memory_order_relaxed);
        if (env_ > on) { active_ = true; hold_ = holdSamples_; }
        else if (active_) {
            if (env_ < on * 0.708f) { if (hold_ > 0) --hold_; else active_ = false; }   // tutup 3 dB di bawah ambang buka
            else hold_ = holdSamples_;
        }
        const float target = active_ ? depthDb_.load(std::memory_order_relaxed) : 0.0f;
        const float coef = (target < gDb_) ? atkCoef_ : relCoef_.load(std::memory_order_relaxed);
        gDb_ = target + coef * (gDb_ - target);
        if (target == 0.0f && gDb_ > -0.005f) gDb_ = 0.0f;
    }

    void publish() { gOut_.store(gDb_, std::memory_order_relaxed); }
    float getGainDb() const { return gOut_.load(std::memory_order_relaxed); }

private:
    void updateRelease() {
        relCoef_.store(std::exp(-1.0f / (releaseMs_.load(std::memory_order_relaxed) * 0.001f * (float) sampleRate_)),
                       std::memory_order_relaxed);
    }

    std::atomic<bool> enabled_{false};
    std::atomic<float> depthDb_{-12.0f}, thrOn_{0.0125f}, releaseMs_{500.0f}, relCoef_{0.0f};
    std::atomic<float> gOut_{0.0f};
    float env_ = 0.0f, gDb_ = 0.0f, envAtk_ = 0.1f, envRel_ = 0.999f, atkCoef_ = 0.999f;
    int holdSamples_ = 12000, hold_ = 0;
    bool active_ = false;
    int sampleRate_ = 48000;
};
