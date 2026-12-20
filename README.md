# MIXJOS (mix.jos.android.lwbdgt)

APK **DTX** asli yang pad-nya diganti kontrol **mixer** (mic → reverb, echo, EQ, gate → speaker, EQ audio global, panel floating).
Tampilan, palet, panel, strip tombol, tema, background, visual sentuhan, pemilih skin, dan Skin Engine = DTX; yang diganti hanya isinya.

## Susunan layar
Bila skin aktif di APK, panel FLOATING ikut menampilkan skin yang sama (real time, proporsi asli, tinggi jendela menyesuaikan sekali per skin). Tanpa skin, layar utama dan panel FLOATING memakai **satu panel yang sama** (`MixerGrid` di `MixerPanel.kt`): kartu, urutan, warna, huruf, saklar, dan meter identik.
Yang menyesuaikan hanya susunannya terhadap lebar ruang, dari data `MixGroups` yang sama. Tampilan datar (tanpa garis tepi/bayangan).
Dua BAGIAN dengan pita judul berwarna TEMA (hanya judul, tanpa keterangan):
1. **MIKROFON**: kartu MIC (2 knob), REVERB (6), ECHO (3), EQ MIC (3), LEVEL (meter mic). Tiap kartu punya saklar ON/OFF sendiri (ketuk seluruh baris judul kartu).
2. **EQUALIZER AUDIO** (musik / audio HP, bukan mic): GAIN, SUB, LOW, MID, HIGH + meter OUT. Saklar ON/OFF di pita judul (ketuk seluruh pita).
- **LEBAR** (layar utama / floating dilebarkan ≥ 640dp): dua bagian berdampingan, tanpa gulir. MIKROFON 8 kolom `[MIC 2][REVERB 6]` / `[ECHO 3][EQ MIC 3][LEVEL 2]`; EQ AUDIO 3 kolom `[GAIN SUB LOW]` / `[MID HIGH OUT]`.
- **TEGAK** (floating sempit): bagian ditumpuk, 3 knob per baris, digulir: `[MIC 2][LEVEL 1]` / `[REVERB 3+3]` / `[ECHO 3]` / `[EQ MIC 3]`, lalu EQ AUDIO sama dengan susunan lebar.
Saklar/tombol hanya berubah saat DIKETUK (jari diangkat di tempat yang sama); menggeser/scroll tidak mengubahnya. Kelompok yang OFF tampil redup. Strip bawah (layar utama): **FLOATING · TEMA · SKIN**; tab tipis kanan = sembunyikan strip. Pegangan resize floating ada di baris bawah sendiri (tidak menutupi knob).
Knob: DIPUTAR dengan jari mengelilingi pusat knob (searah jarum jam = naik), halus, tidak loncat; ketuk dua kali = nilai awal. Knob EQ terisi dari tengah (0 dB).
Teks tombol (strip bawah, pemilih skin) putih netral, tidak ikut tema. Warna: INDIKATOR (busur knob, meter, LED saklar, FLOATING aktif) = hijau tetap (`IndicatorGreen`). Warna TEMA = pita judul bagian, judul kartu, teks tombol strip.

## Equalizer 31 band (v1.7.0)
Mode yang menyatu di BAWAH mixer (gulir ke bawah): tombol **EQUALIZER** (strip bawah layar utama) / **EQ** (baris bawah floating). L (atas) dan R (bawah) masing-masing 31 fader (20 Hz-20 kHz, ±12 dB) + knob GAIN; ketuk dua kali = 0 dB. Bekerja di suara semua app (efek yang sama dengan EQ AUDIO, dijumlahkan). Skin equalizer bertipe `eq` (repo `ALL-TYPE-SKIN-MIXJOS`, tab EQUALIZER di pemilih skin; lihat `PROMPT_SKIN_EQUALIZER.md`); mode skin: EQUALIZER menyambung tanpa celah di bawah skin mixer.

## Kompresor (v1.8.0)
Mode yang menyatu di bawah mixer dan DI ATAS equalizer: tombol **KOMPRESOR** (strip bawah) / **KOMP** (baris bawah floating). Knob Attack, Release, Rasio, Frekuensi, Threshold, Gain + Keseimbangan (fokus L/R) + Volume + Setel ulang, bekerja di suara semua app (efek yang sama dengan EQ). Skin bertipe `comp` (repo `ALL-TYPE-SKIN-MIXJOS`, tab KOMPRESOR di pemilih skin; lihat `PROMPT_SKIN_KOMPRESOR.md`).

## FX (v1.9.0, gaya taGunner)
Mode ke-3: tombol **FX** (strip bawah) / **FX** (baris bawah floating). Bagian FX di bawah KOMPRESOR, di atas EQUALIZER: FX RACK (SUBSONIC, SUB BASS, TUBE DRIVE, 8D PAN), PARAMETRIC (gaya Poweramp: band bebas 0..16, tipe filter, Frekuensi/Gain/Q, kanal L+R/L/R, Preamp). Efek yang sama dengan EQ/kompresor (session 0). Kode: `TaFx.kt`, `TaFxPanel.kt`, `GlobalEqEngine.kt`.

## Skin mixer
Skin Engine DTX + 3 tambahan: `toggle`, `slider`, lampu `meter`. Katalog function dan aturan lengkap: `PROMPT_SKIN_MIXER.md` (ada di repo `ALL-TYPE-SKIN-MIXJOS`, folder `prompts/`).
Tidak ada skin bawaan di APK: semua skin diunduh dari repo (cache offline setelah diunduh). Repo skin: SATU repo untuk semua jenis, `https://github.com/siapagatau/ALL-TYPE-SKIN-MIXJOS` (branch master). `index.json` memuat field `type` per skin (`mixer` | `comp` | `eq`); tiap tab pemilih skin hanya menampilkan tipenya. `assets/config/skin-repo.json`, `eq-skin-repo.json`, dan `comp-skin-repo.json` menunjuk index yang SAMA.

## Struktur kode (package com.kendang.realpads)
- `MainActivity.kt` — activity + `MixerScreen`, `MixActionStrip`, daftar kelompok `MixGroups`.
- `MixerPanel.kt` — `MixerGrid`: SATU-SATUNYA panel mixer (susunan lebar & tegak), dipakai layar utama dan floating.
- `MixerTiles.kt` — `GroupCard`, `MixSection`, `KnobTile`, `Knob`, `MeterTile` (mendatar/tegak otomatis), `VerticalSlider`.
- `DtxPalette.kt`, `ThemeState.kt`, `BackgroundState.kt`, `TouchFx.kt`, `ColorPickerDialog.kt` — dari DTX.
- `FloatingBody.kt`, `FloatingWindowService.kt`, `GlobalEq*`, `SettingsStore/Bus`, `MusicMeter`, `AudioEngine.kt` + `cpp/` (Oboe `KaraokeEngine`) — mesin mixer.
- `skin/` — Skin Engine DTX + `MixerBridge` (satu-satunya penghubung skin/UI → engine; nilai berkunci nama function).

Menambah kontrol mixer baru: tambah function di `FunctionRegistry` + `MixerBridge.values/pushValue`, lalu daftarkan di `MixGroups`. Bila kontrol baru perlu tempat khusus, atur di `MixerWide`/`MixerNarrow` (`MixerPanel.kt`); layar & floating ikut.

## Build
GitHub Actions → **Build Debug APK** (JDK 17, SDK 36, NDK 28.2, CMake 3.22.1, Gradle 9.3.1). Artefak `apk-mixjos-debug`; bila gagal unduh `build-reports`.

## Status verifikasi (jujur)
Kode BELUM dikompilasi dan BELUM dijalankan di perangkat (sandbox tanpa Android SDK/jaringan ke Google Maven); hanya diperiksa statis
(impor, simbol, kurung seimbang). Kirim log Actions bila ada error kompilasi.

## Zoom floating (skin) - v1.3.0
Saat skin aktif, panel floating bisa di-zoom (1x-4x): cubit dua jari, geser dua jari untuk pindah, atau tombol **- / 1x / +** di tengah baris bawah. Zoom hanya memperbesar gambar (tanpa render ulang), jadi instan tapi agak buram di zoom besar. Satu jari tetap mengoperasikan kontrol skin.

## Panggung (live stage)
Tombol **PANGGUNG** di strip bawah menampilkan panggung di atas mixer (skin bertipe `stage` dari repo `ALL-TYPE-SKIN-MIXJOS`, diunduh otomatis). Scene mengikuti jam HP (cerah / sunset / malam) atau dikunci manual. Layar green screen bisa diisi foto, GIF, atau video (diputar berulang, tanpa suara) dengan ukuran & posisi bebas. Mode **EDIT**: tambah lampu sorot (gerak diam/ayun/sapu, atur sudut & waktu) dan lampu biasa, warna bebas, kedip/denyut sesuai tempo, geser lampu ke mana saja.

## Mode CHANNEL (v1.10.0)
Tombol **CHANNEL** (strip bawah) menampilkan bagian **MIXER CHANNEL** di atas mixer klasik: deretan strip seperti mixer sungguhan. Tiap strip: SEND (knob) -> INSERT (tombol ON/OFF) -> FADER vertikal + METER -> tombol ON. Bawaan hanya channel **MIC**; tile **TAMBAH** menawarkan **AUDIO** (gain EQ audio, EQ 31 band, kompresor), **YOUTUBE** (volume pemutar), serta **REVERB** dan **DELAY** (dua channel mandiri: tombol ON + fader level masing-masing); tombol **x** di judul strip menghapus channel. Satu sumber = satu channel. Strip hanya papan kontrol untuk fungsi yang sudah ada, jadi nilainya sinkron dengan panel klasik, skin, dan floating. Kode: `ChannelMixer.kt`.

## Browser penuh + jendela MIXJOS (v1.13.0)
Tombol **YOUTUBE** membuka browser YouTube layar penuh (bar bawah tipis: mundur, beranda, muat ulang, MIXJOS, tutup). Tombol **MIXJOS** (ada di bar browser dan di strip bawah layar mixer) membuka jendela setelan yang naik dari bawah: tab MIXER, CHANNEL, KOMPRESOR, EQUALIZER, FX, LAINNYA (tema, skin, reset). Tutup dengan tarik ke bawah, ketuk area gelap, atau tombol Kembali. Tidak ada lagi "mode" yang harus dinyalakan: membuka tab efek pertama kali langsung menyalakan efeknya. Strip bawah layar mixer: FLOATING, PANGGUNG, YOUTUBE, MIXJOS. Kode: `MixjosBrowser.kt`.

## REVERB + DELAY otomatis (v1.14.0)
Reverb audio dan delay untuk pemutar YouTube sekarang **otomatis**: tidak ada lagi bagian/kartu setelan REVERB AUDIO di aplikasi (aplikasi lebih ringan). Semua parameter tetap; yang bisa diatur hanya di **MIXER CHANNEL**: channel **REVERB** dan channel **DELAY** (masing-masing tombol ON + fader level, mandiri: reverb saja yang ON tidak menyalakan / membebani delay). Jalur DSP yang OFF diputus di halaman (tanpa beban), dan tiap channel punya meter sendiri.
Channel **YOUTUBE**, **REVERB**, dan **DELAY** hanya berfungsi saat mode YouTube di dalam app: di **floating** ketiganya tidak tampil dan pilihannya di daftar TAMBAH **pudar** (tidak bisa ditambahkan). Kode: `SysReverbEngine.kt` (setelan + penyimpanan), `YtReverb.kt`, `YtScripts.kt` (Web Audio), `ChannelMixer.kt`.

## Indikator channel + delay dobel + reset (v1.14.1)
- ~~Indikator MIXER CHANNEL = pemanis~~ (diganti di v1.15: kembali ke indikator lama yang membaca level suara).
- **DELAY** otomatis dibuat tipis seperti "dobel" (jeda ~88 ms, ulangan sedikit, kirim ke band LOW/MID/HIGH) supaya dekat dengan suara asli dan kendang terdengar dobel, bukan gema panjang.
- Membuang channel **REVERB** / **DELAY** (tombol x) mengembalikannya ke awal dan **mematikannya** (saklar OFF, fader 0 dB).

## Indikator channel lama kembali + REVERB/DELAY ikut YouTube (v1.15)
- **Indikator MIXER CHANNEL kembali ke yang lama**: meter segmen yang membaca level suara sungguhan (tinggi = posisi fader x keaktifan musik; tanpa musik meter mati). Animasi pemanis v1.14.1 dibuang.
- Channel **REVERB** dan **DELAY**: sumber suaranya dari YouTube, jadi indikatornya **mengikuti indikator YOUTUBE** (level pemutar, tidak lagi mengukur keluaran efek yang sebelumnya bisa diam / tidak jalan). Tinggi puncak tetap mengikuti **fader** masing-masing (REVERB = fader reverb, DELAY = fader delay), jadi tetap sesuai dan rapi. Meter hanya menyala bila saklar channel-nya ON dan mode YouTube nyala.
- Halaman YouTube mengukur level lagi (satu pengukur, sesudah fader volume YouTube) hanya selama tab CHANNEL terlihat. Kode: `ChannelMixer.kt`, `YtScripts.kt`, `YtReverb.kt`.
- **Indikator OFF = padam**: bila channel OFF (tombol ON mati / channel terkunci) tidak ada segmen yang menyala, jadi sesuai dengan posisi slider/fader.
- **Perbaikan mic** (tetap v1.15): (1) tombol ON mic mengambil keputusan dari keadaan engine sebenarnya (bukan salinan yang bisa basi), mencoba ulang sekali bila gagal menyala dan memberi toast bila tetap gagal; (2) engine native memulihkan diri otomatis bila stream mic (input) putus / macet, yang sebelumnya membuat mic terlihat ON tapi diam; (3) EQ mic tidak lagi tiba-tiba rata saat stream disambung ulang. Kode: `skin/MixerBridge.kt` (toggleMic), `KaraokeEngine.cpp/.h`.

## Ikon MJS + KOMPRESOR MIC + DUCKING (v1.16)
- **Ikon**: simbol mixer (tiga fader putih) di latar hijau indikator `#3DDC84`, datar seperti ikon WhatsApp / Discord. Adaptive icon + monokrom + PNG lama; dibuat ulang dengan `python3 tools/make_icon.py` (Pillow), pratinjau `tools/icon_preview.png`.
- **COMP MIC**: kompresor untuk mic (insert sesudah noise gate, sebelum Mic Volume; soft knee 6 dB, nol latency tambahan). Knob THRESH, RATIO, ATTACK, RELEASE, GAIN (makeup). Default ON dengan setelan lembut (-20 dB, 3,5:1, 6 ms, 150 ms, +3 dB). Kode: `cpp/MicDynamics.h` (`MicCompressor`), `MicFx.kt`.
- **DUCKING**: saat mic bicara, musik diredam (YouTube di app + audio app lain), naik pelan saat mic diam. Knob DEPTH (0..-24 dB), THRESH, RELEASE; hold 250 ms tetap. Default OFF. Mesin native menghitung peredaman (`MicDucker`), `Ducker.kt` menerapkannya: YouTube lewat `ChUi.ytGain`, audio sistem lewat gain masuk efek global (`GlobalEqEngine.setDuckDb`; efek global dijaga hidup selama ducking ON dan mic menyala). Volume MASTER dan jalur mic tidak disentuh.
- **Tampilan**: bagian **DINAMIKA MIC** tepat di bawah MIKROFON (lebar: `[COMP MIC 5][DUCKING 3]` + bagian REDUKSI berisi meter COMP / DUCK; tegak: kartu bertumpuk). Saat skin mixer aktif bagian ini tampil di bawah skin. Di **MIXER CHANNEL** ada channel **COMP MIC** (fader = gain makeup) dan **DUCKING** (fader = kedalaman); indikator keduanya = peredaman yang sedang terjadi (tinggi = makin dalam).
- Function skin baru: `micomp.toggle`, `micomp.threshold/ratio/attack/release/gain`, `duck.toggle`, `duck.depth/threshold/release`, meter `meter.comp`, `meter.duck`.

## STUDIO MIC + BERSIH SOUND (v1.17)
**Mic (suara premium)** - kartu baru **STUDIO MIC** di bagian DINAMIKA MIC (layar utama, floating, halaman skin). Default ON dengan setelan lembut. Kode: `cpp/MicStudio.h` (DSP), `MicStudio.kt` (pemetaan knob), nilai berkunci function `mstudio.*`.
**Mic VOKAL PRO + PRESET MIC (v1.18)** - kartu **VOKAL PRO** (LOWCUT, LEVELER, NGUK, KERAS, DENSITY, SILK) di bawah STUDIO MIC + kartu **PRESET: <nama>** (BERSIH / HANGAT / PREMIUM / TEGAS; judulnya menunjukkan preset yang sedang dipakai, KUSTOM bila ada knob diubah). Kode: `cpp/MicPro.h` (DSP), `MicPro.kt` (pemetaan + preset), nilai berkunci function `mpro.*`.
**BERSIH SOUND musik (v1.18)** - penanda "PRESET AKTIF" + 4 preset (BERSIH / LEMBUT / JERNIH / MALAM), knob baru Kotak, Kasar, dan kartu TAMBAL (Padat, Hangat, Kilau); rentang potongan lebih besar supaya terasa.
- **HISS**: pereduksi hiss otomatis. Pita > 3,8 kHz diperlakukan sebagai expander yang kuncinya lantai noise yang ditelusuri sendiri (fase belajar 0,4 dtk, lalu naik maks 1,5 dB/dtk); suara dan desis "s" yang nyata tidak disentuh. Ditaruh SEBELUM gate dan kompresor.
- **DE-ESS**: peredam desis sesudah kompresor; detektor membandingkan energi > 5 kHz dengan energi seluruh pita (tidak bergantung level), hanya pita desis yang diturunkan.
- **BODY** (rak rendah 170 Hz, +-5 dB), **MUD** (potong 320 Hz, 0..-9 dB), **PRES** (3,3 kHz, 0..+6 dB), **AIR** (rak tinggi 11 kHz, 0..+6 dB).
- **EXCITE**: kepadatan halus + harmonik pita atas dari sisa nonlinier (tanh), jadi hiss tidak ikut terangkat.
- **LIMIT**: pembatas puncak -12..-0,5 dBFS sebelum reverb (softClip akhir tetap ada).
Semua IIR per-sample: **nol latency tambahan**. Uji DSP mandiri di PC: `g++ -O2 -std=c++17 tools/test_micstudio.cpp -o t && ./t`.

**Musik (BERSIH SOUND)** - bagian baru di tab FX (paling atas). Semuanya POTONGAN (tidak ada boost) yang dilipat ke pre-EQ 31 band lewat `Fx.cleanDb`, jadi berlaku di efek global (session 0) DAN di pemutar YouTube (mode YOUTUBE) sekaligus.
- **SUB BERSIH**: *Buang* = titik potong rumble infrasonik (18-45 Hz, 12 dB/oktaf), *Rapat* = rapatkan sub yang lembek (40-70 Hz, sampai -4 dB).
- **LOW BERSIH**: *Wung* (boom 150 Hz, sampai -8 dB), *Butek* (330 Hz, sampai -7 dB), *Nguk* (sengau / kotak 1 kHz, sampai -6 dB).
- **HIGH BERSIH**: *Capek* (keras 3,5 kHz, sampai -7 dB), *Desis* (cess 7,5 kHz, sampai -6 dB), *Halus* (rak turun di atas ~12 kHz, sampai -6 dB).
- Preset sekali ketuk: **BERSIH** (seimbang), **LEMBUT** (anti kuping capek), **JERNIH** (detail tetap terang). Menyalakannya otomatis menyalakan master FX.
Catatan: kurva ini STATIS (EQ), bukan dinamis; satu-satunya efek dinamis di jalur musik tetap kompresor yang sudah ada.
