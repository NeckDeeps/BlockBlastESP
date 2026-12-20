# BlockBlast ESP Overlay (Android Kotlin)

Aplikasi overlay Android offline untuk menampilkan garis panduan (*wireframe ESP*) posisi penempatan 3 balok **Block Blast 8×8** langsung di atas layar game — **tembus sentuhan**, tanpa *root*, dan tanpa *AccessibilityService*.

## Fitur Utama
- **ESP Wireframe Tembus Sentuhan (`FLAG_NOT_TOUCHABLE`)**: garis luar gabungan utuh berwarna **Cyan (1)**, **Pink/Magenta (2)**, dan **Kuning (3)** dengan nomor urutan opsional.
- **Offline `MediaProjection` + Pixel Detector**: membaca papan 8×8 (titik tengah sel, aman dari garis ESP sendiri) dan 3 slot tray bawah secara lokal.
- **Solver Bitboard 64-bit Beam Search**: menguji semua permutasi (3! = 6 urutan) dan memberi skor ruang terbuka, *line clear*, serta menghindari lubang 1×1 terisolasi.
- **Kalibrasi Interaktif (`KAL`)**: geser & ubah ukuran kotak papan 8×8 (cyan) serta area 3 balok bawah (kuning) langsung di atas layar game. Tersimpan otomatis di `SharedPreferences`.
- **Panel Melayang Ringkas**: tombol `SCAN`, `AUTO`, `ALL`/`S1..S3`, `▶` (step berikutnya), `KAL`, `◉` (hide/show garis), `–` (ciutkan jadi bubble `ESP`), `×` (stop), serta **3 pratinjau balok kecil** yang bisa diketuk untuk koreksi bentuk manual dalam 1 tap.
- **Aman Android 14+**: `foregroundServiceType="mediaProjection"` + `MediaProjection.Callback` sudah diterapkan sebelum `createVirtualDisplay`.

## Cara Build APK via GitHub Actions (Tanpa Android Studio)
1. Buat repository baru di GitHub (mis. `BlockBlastESP`).
2. Ekstrak seluruh isi ZIP ini dan upload isi folder `BlockBlastESP/` ke root repository (pastikan folder `.github/workflows/build.yml` ikut ter-upload).
3. Buka tab **Actions** → pilih workflow **Build BlockBlast ESP APK** (otomatis jalan saat push ke `main`/`master`, atau tekan **Run workflow**).
4. Setelah centang hijau (±1–2 menit), unduh artifact **`BlockBlastESP-debug-apk`**, ekstrak, lalu instal `app-debug.apk` di HP Android (min. Android 8.0 / API 26).

## Cara Build via Android Studio
1. Buka folder `BlockBlastESP` di Android Studio.
2. Tunggu Gradle Sync selesai (JDK 17, AGP 8.5.2, Gradle 8.7).
3. Pilih **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

## Tips Penggunaan
- Saat pertama kali masuk Block Blast, tekan **KAL**, pas-kan kotak cyan tepat ke batas luar grid 8×8 (garis tipisnya harus sejajar dengan batas tiap sel), dan pas-kan kotak kuning mencakup ketiga balok bawah (garis putus-putus membagi Slot 1 | 2 | 3).
- Jika memakai tema Block Blast yang warnanya berbeda dan deteksi kurang pas, atur slider **Ambang warna papan** di aplikasi utama.
- Saat auto-scan aktif, aplikasi hanya mengecek perubahan area tray (tanpa menyembunyikan garis ESP). Ketika balok tray berubah, overlay bersembunyi sekejap (~75 ms) untuk membaca papan bersih lalu menampilkan solusi baru.
- Pada Android 14+, saat dialog izin berbagi layar muncul, pilih **Seluruh layar** (*Entire screen*), bukan satu aplikasi saja.
