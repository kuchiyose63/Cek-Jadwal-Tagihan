# Changelog — Cek Jadwal Tagihan

Semua perubahan penting pada aplikasi **Cek Jadwal Tagihan** dicatat dalam berkas ini.

## [1.1.0] - 2026-11-29
### Diperbaiki
- **Dukungan Link OneDrive Format Baru (`1drv.ms/x/c/...`):** Mengatasi error `HTTP 401` pada tautan publik OneDrive versi terbaru menggunakan manajemen cookie sesi sementara (`CookieManager`) dan deteksi otomatis URL unduhan langsung tanpa memerlukan login akun Microsoft.
- **Stabilitas Kompilasi Parser Excel:** Menyederhanakan struktur data baris pada `XlsxParser.kt` (`RowData`) untuk mencegah error kompilasi Kotlin saat menyalin kode melalui browser seluler.

## [1.0.0] - 2026-11-28
### Ditambahkan
- **Input URL OneDrive Dinamis:** Kolom input tautan publik OneDrive (`1drv.ms`) lengkap dengan tombol **Paste** dan **Riwayat Link** bulanan (hingga 12 riwayat tersimpan dengan label yang dapat diubah).
- **Parser Excel Ringan Tanpa Login:** Pembacaan langsung file `.xlsx` menggunakan `ZipInputStream` dan `XmlPullParser` bawaan Android tanpa dependensi library eksternal berat.
- **Pemilih Multi-Sheet & Mode Offline Cache:** Deteksi otomatis seluruh tab/sheet dalam file Excel serta penyimpanan salinan lokal (`cached_tagihan.xlsx`) agar data tetap dapat diakses saat sinyal lemah.
- **Ringkasan & Kartu Tagihan Reseller:**
  - Kartu header berisi judul laporan, total nominal tagihan, dan jumlah toko.
  - Pemisahan kode jadwal (`6`, `G6`, `6+`, `6+K`) dengan badge catatan lapangan.
  - Indikator status **SUSPEND**, tampilan nominal **Saldo Tagihan**, **Limit**, dan **Aktivitas Terakhir**.
- **Pencarian & Filter Cepat:** Pencarian instan berdasarkan ID (`BEP...`), Nama Toko, atau Penjab, disertai filter chip (`Semua`, `Suspend (TRUE)`, `Ada Catatan Jadwal`, dan `Limit 0`).
- **Otomatisasi Build GitHub Actions:** Workflow CI untuk merapikan struktur folder proyek dan menghasilkan artefak `CekJadwalTagihan-debug.apk`.
