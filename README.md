# Vale Explorer

Pengelola file Android (Kotlin + Jetpack Compose). minSdk 26, targetSdk 34.

## Fitur

- Tab: tiap tab punya lokasi, riwayat, pilihan dan posisi gulir sendiri. Tekan lama lokasi di Beranda untuk membukanya di tab baru.
- Multi jendela: split screen / freeform, dan menu "Buka di jendela baru" membuka task terpisah di samping jendela ini.
- Akses semua file (`MANAGE_EXTERNAL_STORAGE`) untuk membaca seluruh penyimpanan.
- Mode ADB bawaan: membuka `Android/data` dan `Android/obb` tanpa root dan tanpa aplikasi lain, seperti iADB. Sekali pasangkan lewat Wireless debugging (kode diketik di notifikasi), setelah itu menyambung otomatis. Shizuku tetap bisa dipakai sebagai alternatif.
- Mode root: semua operasi lewat `su`, termasuk `/`, `/data`, `/system`.
- Tombol (+) melayang dengan menu melingkar: folder/file baru, tempel, salin, pindah, urutkan, pilih semua, Sampah, hapus permanen.
- Sampah dengan pulihkan ke lokasi asal. Tema Otomatis, Terang, Gelap.
- Salin, pindah, hapus, ganti nama, folder/file baru, kompres dan ekstrak ZIP, bagikan, buka dengan, salin path, properti (termasuk ukuran folder).
- Cari berkas di dalam folder (rekursif), urutkan nama/ukuran/tanggal/jenis, tampilkan file tersembunyi.
- Penampil bawaan: foto (geser antar foto, cubit/ketuk dua kali untuk zoom, tarik ke bawah untuk menutup), pemutar video dan audio (Media3, daftar putar folder, kecepatan, ulang), pembaca PDF (PdfRenderer), editor teks (maks 512 KB).
- Salin, pindah, hapus, Sampah, ZIP berjalan sebagai tugas latar dengan progres per byte, kecepatan dan sisa waktu, animasi berkas terbang, bisa dikecilkan jadi gelembung dan dibatalkan; tetap jalan saat aplikasi ditinggal (notifikasi progres).
- Thumbnail foto dan video, ringkasan isi penyimpanan per jenis.
- Tentang aplikasi + update lewat APK, alurnya sama dengan Kasir BSJ.

## Build lokal

```
$env:JAVA_HOME="C:\Users\Valerie\.jdks\jbr-21.0.11"
.\gradlew.bat assembleRelease
```

APK: `app/build/outputs/apk/release/app-release.apk`.

Kunci tanda tangan ada di `keystore/` (tidak masuk git). Simpan cadangannya: kalau hilang, update ke perangkat yang sudah terpasang akan ditolak.

## Rilis dan update di aplikasi

1. Buat repo GitHub `ValerieXT/vale-explorer` (publik, supaya aplikasi bisa mengunduh `latest.json` tanpa login). Kalau nama repo lain, ubah `Updater.REPO`.
2. Isi secret repository:
   - `VALE_KEYSTORE_B64`: isi `keystore/vale-explorer.jks` dalam base64 (`[Convert]::ToBase64String([IO.File]::ReadAllBytes("keystore\vale-explorer.jks"))`).
   - `VALE_KEYSTORE_PASS`: password di `keystore/keystore.properties`.
3. Push ke `main`. Workflow membuat rilis `v1.0.N` berisi APK dan `latest.json`. Halaman Tentang membaca rilis terbaru itu dan menawarkan update.
