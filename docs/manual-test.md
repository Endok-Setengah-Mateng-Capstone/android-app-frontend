# Uji Manual Perangkat: Aplikasi Ujian MAN 3 Merangin

Jalankan di emulator dan 1-2 HP asli (Android 9 dan Android 13 ke atas). Catat hasil tiap butir (Lulus/Gagal) beserta versi Android.

## Persiapan

### 1. Backend lokal
Jalankan backend (lihat `backend/`), port default `3000` (`BIND_ADDR=0.0.0.0:3000`). Siapkan: 2 siswa (A dan B), 1 ujian terbit dengan jendela waktu aktif, dan token ujian.

### 2. Alamat server per build
- Build debug memakai `http://10.0.2.2:3000` (alamat host dari dalam emulator). Cocok untuk emulator tanpa perubahan.
- HP asli: ubah `API_BASE_URL` di blok `debug` pada `app/build.gradle` menjadi `http://<IP-LAN-PC>:3000` (cek dengan `ipconfig`). HP dan PC harus satu WiFi, firewall Windows mengizinkan port 3000.
- HTTP polos (cleartext) hanya diizinkan di build debug (`app/src/debug/AndroidManifest.xml`, `usesCleartextTraffic`). Build release tidak mengizinkan cleartext, wajib HTTPS.
- **Sebelum rilis:** `API_BASE_URL` pada blok `release` masih placeholder `https://ujian.man3merangin.sch.id`. Ganti dengan domain server sekolah yang sebenarnya, lalu bangun ulang `./gradlew :app:assembleRelease`. Tanpa ini aplikasi rilis tidak bisa masuk.

### 3. Memasang APK
```
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
Emulator: `adb` memilih emulator otomatis. HP asli: aktifkan Opsi pengembang dan Debugging USB, sambungkan kabel, `adb devices` harus menampilkan perangkat. Alternatif: salin `app-debug.apk` ke HP dan buka dari pengelola berkas (izinkan pemasangan dari sumber ini). Rilis: `app/build/outputs/apk/release/` (butuh penandatanganan sebelum dibagikan).

### 4. Ekspektasi umum
- Layar ujian tidak bisa di-screenshot (FLAG_SECURE): layar hitam di tangkapan layar dan Recents.
- Aplikasi tidak mengunci atau menghukum siswa otomatis. Pelanggaran hanya dicatat (baris log) dan alarm berbunyi untuk kategori pelanggaran. Kategori info tidak membunyikan alarm.
- Pelanggaran: `APP_EXIT, SPLIT_SCREEN, FLOATING_PIP, NOTIFICATION_PANEL, COPY_PASTE`. Info: `INCOMING_CALL, ROTATION, NETWORK_LOST, LOW_BATTERY, CLOCK_UNVERIFIED`.
- Cara melihat baris log di server: halaman guru, pantauan ujian, atau tabel violations di database.

---

## (a) Setiap kategori menghasilkan log yang benar, alarm hanya untuk pelanggaran
Mulai ujian sebagai siswa A (token benar, online). Untuk tiap langkah, periksa log di halaman guru.

| Langkah | Hasil yang diharapkan |
|---|---|
| Tekan Home, buka lagi aplikasi | `APP_EXIT` tercatat, alarm berbunyi, dialog peringatan |
| Buka Recents, pilih aplikasi lain, kembali | `APP_EXIT`, alarm |
| Android 9-13: tekan lama Recents, split screen | ditolak (aplikasi tidak resizeable) atau `SPLIT_SCREEN` tercatat + alarm |
| Android 8-11 dengan jendela mengambang/PiP bila tersedia | `FLOATING_PIP`, alarm |
| Tarik panel notifikasi dari atas | `NOTIFICATION_PANEL`, alarm |
| Salin teks (long press, copy) dari soal | `COPY_PASTE`, alarm |
| Putar layar | `ROTATION`, tanpa alarm |
| Matikan WiFi dan data | `NETWORK_LOST`, tanpa alarm |
| Emulator: atur baterai di bawah 15% (Extended controls > Battery) | `LOW_BATTERY`, tanpa alarm |
| Dapatkan panggilan masuk (lihat butir k) | `INCOMING_CALL`, tanpa alarm |
| Ubah jam HP lalu reboot (lihat butir g) | `CLOCK_UNVERIFIED`, tanpa alarm |

Lulus bila setiap kategori tercatat tepat satu kali per kejadian, alarm hanya untuk lima kategori pelanggaran, dan siswa tidak pernah terkunci.

## (b) Mode pesawat, force-stop, reboot: jawaban aman, sinkron tanpa duplikat
1. Mulai ujian, jawab soal 1-3 saat online.
2. Aktifkan mode pesawat. Jawab soal 4-6.
3. Pengaturan > Aplikasi > Ujian > Paksa berhenti. Buka lagi, lanjutkan ujian (token jika diminta). Soal 1-6 masih terisi. Jawab soal 7.
4. Reboot HP, buka aplikasi, lanjutkan. Soal 1-7 masih terisi.
5. Matikan mode pesawat. Tunggu hingga 1 menit.
Diharapkan: server menerima tepat 7 jawaban (satu per soal, tanpa duplikat) dan log pelanggaran dari langkah 3-4 juga masuk sekali.

## (c) Ujian diterbitkan saat HP diam di WiFi: paket muncul sendiri
1. Login siswa A, pastikan terhubung WiFi, daftar ujian terbuka atau aplikasi di latar belakang.
2. Dari halaman guru, terbitkan ujian baru.
3. Tunggu hingga 15 menit (pekerja periodik) tanpa menekan apa pun. Buka aplikasi.
Diharapkan: ujian tampil `Siap vX` tanpa menekan "Unduh sekarang".

## (d) Ubah jam HP: jendela ujian tidak berubah
1. Sinkronkan online sekali (buka daftar ujian). Catat jam mulai dan selesai ujian.
2. Matikan "Tanggal dan waktu otomatis". Majukan jam 3 jam, lalu mundurkan 3 jam, di tiap keadaan buka daftar ujian.
Diharapkan: ujian tidak terbuka lebih awal, tidak tertutup lebih awal, dan sisa waktu tidak berubah mengikuti jam HP.

## (e) Token salah dan benar, offline
1. Unduh paket ujian saat online. Aktifkan mode pesawat.
2. Masukkan token salah. Diharapkan: pesan token salah, ujian tidak terbuka, tidak ada permintaan jaringan.
3. Masukkan token benar. Diharapkan: ujian terbuka dan soal terdekripsi, tanpa jaringan.
Token tidak pernah dikirim ke server (periksa log backend: tidak ada token pada permintaan).

## (f) Split screen ditolak atau dicatat
Saat ujian berjalan, coba masuk split screen (Recents > ikon aplikasi > Split screen, atau geser dari tepi di tablet).
Diharapkan: gagal membuka, atau jika terbuka `SPLIT_SCREEN` tercatat dan alarm berbunyi. Ujian tidak terkunci.

## (g) Reboot saat offline: sisa waktu benar dan `CLOCK_UNVERIFIED`
1. Mulai ujian saat online, catat sisa waktu (mis. 40:00).
2. Aktifkan mode pesawat, tunggu 5 menit, reboot HP (tetap mode pesawat).
3. Buka aplikasi dan lanjutkan ujian.
Diharapkan: sisa waktu kira-kira 35:00 (selisih beberapa detik), bukan 40:00 dan bukan 0. Satu baris `CLOCK_UNVERIFIED` tercatat setelah sinkron.

## (h) Waktu habis: kirim otomatis, jawaban terkunci
1. Gunakan ujian berdurasi pendek (mis. 3 menit) atau jendela ujian yang segera berakhir.
2. Jawab sebagian soal, biarkan waktu mencapai nol.
Diharapkan: ujian terkirim otomatis, layar bukti selesai tampil, jawaban tidak bisa diubah. Ulangi dengan menutup aplikasi sebelum waktu habis dan membukanya sesudahnya: ujian langsung terkirim saat aplikasi dibuka. Server menerima jawaban dan status selesai.

## (i) Perangkat kedua dengan NISN yang sama
1. Siswa A sudah login di HP 1. Di HP 2, login dengan NISN A.
Diharapkan: pesan "Perangkat ini belum diizinkan" dan ujian tidak terbuka.
2. Guru mereset perangkat siswa A di halaman guru.
Diharapkan: login di HP 2 berhasil dan jawaban yang sudah tersimpan di server dipulihkan.

## (j) Daftar ujian dan "Unduh sekarang" saat penghemat baterai aktif
1. Aktifkan Penghemat baterai.
2. Terbitkan ujian baru. Buka daftar ujian.
Diharapkan: ujian belum terunduh tampil `Belum diunduh`; yang sudah ada tampil `Siap vX`.
3. Tekan "Unduh sekarang".
Diharapkan: unduhan berjalan langsung (tanpa menunggu pekerja latar), status berubah menjadi `Siap vX`.

## (k) Telepon masuk saat ujian
Emulator: Extended controls > Phone > Call device.
- **Dengan izin READ_PHONE_STATE** (tekan "Lanjut" pada dialog izin saat pertama kali membuka aplikasi dan izinkan): telepon masuk dan diangkat/ditolak.
  Diharapkan: satu baris `INCOMING_CALL` (info), tanpa `APP_EXIT`, tanpa alarm.
- **Tanpa izin** (tekan "Lewati", atau cabut izin di Pengaturan > Aplikasi > Izin): ulangi.
  Diharapkan: panggilan tampil sebagai `APP_EXIT` (batas yang diketahui), alarm berbunyi. Guru memutuskan.

## (l) Swipe-kill saat keluar: satu `APP_EXIT` setelah dibuka lagi
1. Dalam ujian, tekan Home (satu `APP_EXIT` akan tercatat).
2. Dari Recents, geser aplikasi hingga tertutup (swipe-kill). Tunggu 1 menit.
3. Buka aplikasi lagi, lanjutkan ujian.
Diharapkan: tepat satu baris `APP_EXIT` untuk jeda ini (bukan nol, bukan dua), dengan durasi yang menjangkau jeda saat aplikasi mati.

## (m) Token panjang pilihan guru
1. Di halaman guru, atur token ujian yang panjang (mis. 32 karakter, huruf besar kecil dan angka, atau frasa dengan spasi bila diizinkan).
2. Di HP offline, masukkan token persis sama, lalu varian dengan huruf berbeda.
Diharapkan: token tepat membuka ujian, varian ditolak. Bidang input menerima seluruh panjang token tanpa terpotong.

## (n) Siswa kedua di HP yang sama setelah siswa pertama keluar offline
1. Login siswa A, mulai ujian, jawab soal, selesai atau keluar (logout). Lakukan saat mode pesawat aktif.
2. Masih offline, login/masuk sebagai siswa B di HP yang sama bila paket sudah terunduh (login butuh jaringan; jika tidak bisa, nyalakan jaringan hanya untuk login lalu matikan lagi sebelum menjawab). Jawab soal.
3. Nyalakan jaringan, tunggu sinkron (hingga 1 menit).
Diharapkan: di server, baris jawaban/pelanggaran siswa A tersimpan di bawah NISN A dan baris siswa B di bawah NISN B, tidak ada yang tertukar atau hilang.

---

## Pemeriksaan keamanan cepat (sekali per rilis)
- `adb shell dumpsys package id.sch.man3merangin.ujian | findstr allowBackup`: tidak mengandung `ALLOW_BACKUP`.
- Build rilis: buka `http://` ke server harus gagal (tidak ada cleartext).
- `adb logcat | findstr /i "token password kata"` saat login dan ujian: tidak ada token atau kata sandi di log.
