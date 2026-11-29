# Changelog — Cek Jadwal Tagihan

Semua perubahan penting pada aplikasi **Cek Jadwal Tagihan** dicatat dalam berkas ini.

# Changelog — Cek Jadwal Tagihan

Semua perubahan penting pada aplikasi **Cek Jadwal Tagihan** dicatat dalam berkas ini.

## [1.6.0] - 2026-11-29
### Ditambahkan
- **Catatan Hasil Follow-Up per ID RS:** Tambahkan catatan hasil telp, chat WA, atau janji bayar langsung saat mengetuk kartu/ID RS (lengkap dengan pilihan catatan cepat dan pratinjau di kartu monitoring **Belum Tuntas**).
- **Tombol & Dialog Rekap Follow-Up:** Masukkan RS ke daftar **Rekap** dari popup detail, lengkap dengan tombol **Chat WA**, **Salin Rekap WA**, dan **Bagikan**.
- **Tabel Histori Deposit Masuk:** Format tabel 4 kolom (*Tanggal*, *Jumlah*, *Saldo Akhir*, *Keterangan*) di tab **Histori Depo** maupun di popup detail ID, dengan filter otomatis khusus mutasi deposit masuk.

## [1.5.0] - 2026-11-29
### Ditambahkan
- Popup Detail ID lintas tab, filter pengirim **Semua / WA / Tele**, pencarian khusus ID & Nama, format tanggal otomatis, dan ikon aplikasi resmi.

## [1.5.0] - 2026-11-29
### Ditambahkan
- **Popup Detail ID (Bottom Sheet):** Ketuk kartu atau ID di menu mana pun untuk melihat ringkasan saldo/limit, daftar nomor pengirim WA & Telegram, serta riwayat mutasi deposit untuk ID tersebut.
- **Filter Tipe Pengirim (WA & Tele):** Menampilkan seluruh data pengirim dilengkapi filter cepat **Semua**, **WhatsApp (WA)**, dan **Telegram (Tele)**, serta tombol aksi yang menyesuaikan tipe pengirim.
- **Ikon Aplikasi Resmi:** Penambahan Adaptive Icon berbasis vektor XML untuk layar utama Android.

### Diperbaiki
- **Pencarian Khusus ID & Nama:** Pencarian pada **Data All RS**, **Histori Depo**, dan **No. Pengirim** hanya mencocokkan ID atau Nama (tanpa ikut menyaring kolom Upline), disertai warna teks pencarian yang lebih kontras.
- **Format Tanggal Aktif Terakhir:** Mengonversi angka serial Excel pada kolom *Aktif Terakhir* menjadi format `dd/MM/yyyy HH.mm`.
- **Tampilan Header Tab Lokal:** Menyembunyikan dropdown pemilihan sheet pada tab **Data All RS**, **Histori Depo**, dan **No. Pengirim**.

## [1.4.0] - 2026-11-29
### Ditambahkan
- **Navigasi Bawah 5 Menu & Import Excel Lokal:** Penambahan menu **Data All RS**, **Histori Depo**, dan **No. Pengirim** dengan impor berkas `.xlsx` lokal.

## [1.3.0] - 2026-11-29
### Ditambahkan
- **Tab Menu Belum Tuntas:** Memisahkan daftar *BELUM TUNTAS & RS SUSPEND/ZERO* dari tabel jadwal utama pada sheet OneDrive.

## [1.2.0] - 2026-11-29
### Ditambahkan
- **Menu Tentang & Riwayat Versi, Filter Sales/Penjab, dan Otomatisasi Sheet Terakhir.**

## [1.1.0] & [1.0.0] - 2026-11-28
### Ditambahkan
- Dukungan tautan publik OneDrive format baru (`1drv.ms/x/c/...`) tanpa login, auto-increment versi build GitHub Actions, riwayat link bulanan, dan mode offline cache.
