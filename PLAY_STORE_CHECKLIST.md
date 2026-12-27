# Jalan ke Play Store (Cal Wave)

Urutan yang aman. Centang satu per satu.

## 0. Penghalang utama: Spotify
- [ ] Aplikasi Spotify "Cal ai" saat ini mode pengembangan (pemilik + maksimal sekitar 5 pengguna terdaftar). Rilis publik butuh persetujuan **Business / Extended Quota** dari Spotify. Draf jawabannya ada di `SPOTIFY_BUSINESS.md`.
- [ ] Jangan rilis ke publik sebelum disetujui. Pengguna lain tidak akan bisa login.

## 1. Akun Play Console
- [ ] Daftar di play.google.com/console. Biaya sekali bayar sekitar US$25 (cek ulang di situs).
- [ ] Akun pribadi baru wajib **closed testing dengan minimal 12 penguji selama 14 hari berturut-turut** sebelum boleh rilis produksi (sumber: Bantuan Google Play, "App testing requirements for new personal developer accounts"). Akun organisasi dikecualikan, tapi butuh verifikasi bisnis.
- [ ] Penguji harus memasang lewat tautan Play, bukan APK.

## 2. Kunci rilis (sekali saja, JANGAN HILANG)
1. Di komputer yang ada Java, buat kunci:
   `keytool -genkeypair -v -keystore cal-wave.jks -alias calwave -keyalg RSA -keysize 2048 -validity 10000`
2. Simpan file `cal-wave.jks` dan kata sandinya di tempat aman (dua salinan). Jangan unggah ke repo.
3. Ubah ke teks: `base64 -w0 cal-wave.jks`
4. Di GitHub: repo → Settings → Secrets and variables → Actions → New secret. Buat empat:
   `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` (calwave), `ANDROID_KEY_PASSWORD`.
5. Jalankan workflow "Build APK". Hasil bertanda tangan ada di Artifacts: `cal-wave.aab` (untuk Play Store) dan `cal-wave-release.apk`.
6. Saat membuat aplikasi di Play Console, pilih **Play App Signing** (disarankan). Kunci di atas jadi kunci unggah.

## 3. Syarat teknis Google
- [ ] Format **AAB** (sudah dihasilkan workflow).
- [ ] Target API: aplikasi baru dan pembaruan harus menargetkan Android 16 (API 36) mulai 31 Agustus 2026 (cek di Bantuan Google Play). Periksa nilai targetSdk dari Capacitor.
- [ ] Dukungan halaman memori **16 KB** untuk target API 35 ke atas. Pustaka native Vosk dan JNA harus lolos. Langkah "Cek keselarasan 16 KB" di workflow mencetak hasilnya. Vosk 0.3.47 (bawaan) belum 16 KB. Vosk 0.3.75 sudah, tapi perlu dites dulu di HP. Jalankan workflow "Build APK" dengan isian vosk = 0.3.75 untuk membuat versi Play Store.

## 4. Isi listing
- [ ] Teks toko: `STORE_LISTING.md`.
- [ ] Kebijakan privasi: https://cal9630.github.io/Music-ai/privacy.html
- [ ] Formulir **Data safety**: mikrofon (suara diproses, perintah teks dikirim ke layanan AI), data akun Spotify (token disimpan di perangkat), tidak dijual.
- [ ] Alasan izin: mikrofon, layanan latar depan (mikrofon), notifikasi, Bluetooth. Siapkan video singkat yang menunjukkan fungsinya bila diminta.
- [ ] Ikon 512x512, gambar fitur 1024x500, minimal 2 tangkapan layar.
- [ ] Penilaian konten dan negara target.
- [ ] Pernyataan "tidak berafiliasi dengan Spotify" sudah ada di aplikasi dan deskripsi.

## 5. Sebelum menekan Publish
- [ ] Lirik: ganti penyedia berlisensi atau biarkan mati secara bawaan (sudah).
- [ ] Merek: cek "Cal Wave" di pdki-indonesia.dgip.go.id.
- [ ] Uji satu hari penuh dengan headset (baterai, layar mati, Bluetooth).


## Jalur Lite (yang dikirim ke Play Store)
- Versi penuh (Spotify) hanya untuk pemilik dan sampai 5 pengguna terdaftar, jadi bukan untuk Play Store umum.
- Yang diajukan: Cal Wave Lite (com.cal9630.calwave.lite), dibangun lewat Actions dengan flavor `lite` (Vosk 0.3.75, lolos 16 KB).
- Teks toko: lihat STORE_LISTING_LITE.md.
- Formulir Foreground Service di Play Console: jenis mikrofon, alasan "pengguna menyalakan Mode Cal untuk mendengarkan perintah suara".
- Uji dulu di HP: Vosk 0.3.75 belum teruji (di versi penuh sempat bermasalah), jadi tes Lite dengan Mode tombol saja dan dengan kata panggil.
