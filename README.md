# ScanPDF

Aplikasi Android untuk **scan dokumen jadi PDF + kompres PDF, gratis tanpa
watermark**. Dibuat untuk Zhang — banyak aplikasi sejenis gratisnya cuma
pancingan: hasil scan dikasih watermark, kompres dibatasi, sisanya bayar.
ScanPDF semua fiturnya gratis, tanpa akun, tanpa iklan, file tidak pernah
keluar dari HP.

## Fitur v0.3

- **Auto-edit setelah pilih gambar** — foto dari Kamera, gambar dari
  Galeri, dan Impor gambar langsung membuka editor halaman (preview,
  rotasi, filter, kecerahan/kontras) untuk halaman yang baru
  ditambahkan. Banyak gambar = diedit satu per satu berurutan dengan
  tombol **Simpan / Lanjut** dan **Lewati**. Hasil Scan ML Kit tidak
  auto-edit (sudah ada editor bawaannya), tetap bisa Edit manual.
- **OCR offline gratis tanpa batas** — ML Kit Text Recognition,
  model Latin **bundled** di APK (`com.google.mlkit:text-recognition`),
  jalan 100% di perangkat. Tombol **OCR** per halaman dan
  **OCR / Ambil Teks (semua halaman)**; hasil tampil di dialog,
  bisa disalin ke clipboard dan dibagikan.
  - Kenapa bukan API online (OCR.space, Google Cloud Vision, Azure,
    Mindee)? Semuanya butuh API key + internet, kuota gratisnya
    terbatas, dan dokumen terkirim ke server pihak ketiga. ML Kit
    bundled tidak butuh key/internet/kuota dan dokumen tidak keluar
    HP — sesuai arah ScanPDF 100% offline. Harga yang dibayar:
    APK ±4 MB lebih besar (model OCR).
- **PDF bisa dicari (searchable PDF)** — toggle di kartu
  Kualitas/kompres (default mati). Saat Buat PDF, tiap halaman
  di-OCR offline lalu lapisan teks tak terlihat (render mode 3,
  font Helvetica standar) ditaruh tepat di posisi baris aslinya,
  jadi teks di PDF hasil bisa dicari/diseleksi/disalin. Jalur tanpa
  toggle tidak berubah sama sekali.
- Perbaikan label "Halaman N" yang terpotong dua baris di daftar
  halaman.

## Fitur v0.2

- **UI sederhana ala scanner** — Beranda "Pindai" dengan tiga kartu besar
  (Pindai Dokumen, Galeri, Impor File), daftar "Terbaru", navigasi bawah
  Beranda + Dokumen dengan tombol **+** besar di tengah untuk scan baru.
  Tanpa "Alat Populer", tanpa paywall/limit, warna bersih biru-putih.
- **Pindai Dokumen (ML Kit Document Scanner)** — deteksi tepi otomatis,
  crop, luruskan perspektif, filter bawaan, multi-halaman (maks 50/sesi).
  Hasil JPEG masuk daftar halaman. Bila Google Play Services belum siap,
  muncul pesan jelas dan Kamera/Galeri tetap bisa dipakai.
- **Riwayat dokumen ringan** — PDF hasil tersimpan di Downloads dan
  tercatat di Terbaru/Dokumen (nama, tanggal, jumlah halaman, ukuran).
  Ketuk untuk buka, menu untuk bagikan / ganti nama / hapus dari riwayat
  (file tidak ikut terhapus).
- **Editor halaman** — ketuk thumbnail/Edit: preview besar, rotasi 90°,
  filter Asli / Dokumen warna / Grayscale / Hitam-Putih, slider
  kecerahan + kontras. Hasil edit disimpan sebagai file baru.
- **Ukuran kertas** — A4, A5, Letter, Legal, atau Ikuti gambar
  (halaman landscape otomatis mengikuti gambar landscape).
- **Hemat memori** — halaman di-encode satu per satu ke file sementara
  (streaming), tidak menahan semua bitmap sekaligus; aman untuk
  dokumen banyak halaman.

## Fitur v0.1 (tetap ada)

- **Scan/Foto dokumen** — buka kamera sistem, hasil foto langsung jadi halaman.
- **Pilih gambar dari galeri** — Photo Picker, bisa pilih banyak sekaligus.
- **Daftar halaman** — thumbnail bernomor, hapus halaman, geser urutan
  (tombol naik/turun).
- **Buat PDF A4** — semua halaman digabung jadi satu PDF ukuran A4,
  gambar dipaskan (fit) di tengah halaman.
- **Kompres saat buat PDF** — 3 pilihan kualitas:
  - Tinggi: lebar maks 2480px, JPEG 90 (tajam, file besar)
  - Sedang: lebar maks 1654px, JPEG 78 (seimbang, default)
  - Kecil: lebar maks 1400px, JPEG 65 (buat upload berkas)
- **Preset target ukuran file** (chips di UI, berlaku buat Buat PDF
  maupun Kompres PDF lama):
  - Tanpa target — ukuran mengikuti kualitas pilihan
  - 2 MB — sangat tajam, aman buat banyak halaman
  - 1 MB — tajam, cocok kirim email/WA
  - 500 KB — seimbang, teks tetap tajam (default)
  - 200 KB — kecil buat upload berkas, teks masih terbaca jelas
  - 100 KB — sangat kecil, teks bisa kurang tajam kalau banyak halaman
  - Kustom — isi sendiri target KB-nya
  - Di bawah preset tampil **perkiraan hasil**: target per halaman,
    lantai kualitas/resolusi yang dijaga, dan peringatan bila target
    berisiko membuat teks buram.

### Kompres anti-pecah

Target ukuran dicapai bertahap, urut dari yang paling tidak merusak
ketajaman teks:

1. **Kualitas JPEG turun dulu**, pelan-pelan (-5 per langkah) sampai
   lantai **JPEG 60** — di bawah itu artefak mulai kelihatan di teks.
2. Baru **resolusi diperkecil halus** (×0,85 per langkah, filter
   bilinear bertahap) selama sisi panjang gambar masih
   **≥ 1400px** — cukup tajam untuk dokumen A4.
3. Hanya target sangat kecil (<45 KB/halaman) yang boleh menembus
   lantai: JPEG sampai 45, sisi panjang sampai 900px.
4. Kalau target tetap tidak muat di lantai itu, aplikasi
   **tidak memaksa pecah parah**: hasil terbaik yang masih tajam
   disimpan dan ditampilkan peringatan bahwa target tidak tercapai,
   lengkap dengan kualitas JPEG + resolusi akhir yang dipakai.
- **Kompres PDF yang sudah ada** — pilih file PDF dari penyimpanan,
  tiap halaman di-render lalu dibuat ulang dengan kualitas pilihan
  (atau target KB). Ukuran sebelum/sesudah ditampilkan.
- **Simpan ke Downloads** lewat MediaStore (tanpa izin penyimpanan).
- **Bagikan** hasil PDF lewat share sheet Android.
- Tanpa izin berbahaya: kamera lewat intent sistem, galeri lewat
  Photo Picker, file PDF lewat document picker.

Catatan jujur: kompres PDF lama mengubah halaman jadi gambar
(teks tidak bisa diseleksi lagi) — itu konsekuensi kompres berbasis render,
sama seperti kebanyakan kompresor gratis. ML Kit Document Scanner butuh
Google Play Services; modelnya diunduh sekali lalu jalan offline.

## Roadmap

- **v0.4 — PDF editor**: gabung/pecah PDF, atur ulang & hapus halaman
  PDF lama, tanda tangan.
- **v0.5 — Document manager lanjutan**: folder, pencarian, urutkan,
  nama file otomatis dari tanggal/OCR baris pertama.
- **v1.0 — Optimasi performa dan UI final.**

## Arsitektur

- Kotlin + Jetpack Compose (Material 3), satu Activity.
- `MainActivity.kt` — UI Beranda/Dokumen/Editor + state daftar halaman,
  integrasi ML Kit Document Scanner.
- `PageEditor.kt` — rotasi/filter/kecerahan/kontras per halaman.
- `OcrEngine.kt` — OCR offline ML Kit Text Recognition (model Latin
  bundled): teks utuh + baris berposisi untuk searchable PDF.
- `DocHistory.kt` — riwayat dokumen (SharedPreferences JSON).
- `PdfBuilder.kt` — mesin PDF:
  - `buildPdf(...)`: daftar Uri gambar → PDF sesuai ukuran kertas (PDF ditulis manual,
    JPEG tertanam DCTDecode), downscale bilinear bertahap + JPEG
    recompress, loop anti-pecah untuk target ukuran preset/kustom.
  - `estimateText(...)`: perkiraan hasil + peringatan target berisiko
    untuk ditampilkan di UI sebelum proses.
  - `compressPdf(...)`: PDF lama → `PdfRenderer` per halaman →
    bitmap → PDF baru dengan kualitas pilihan.
  - `saveToDownloads(...)`: MediaStore Downloads.
- Semua proses berat di `Dispatchers.IO`, UI menampilkan progress.
- Package `com.zhang.scanpdf`, minSdk 26, targetSdk 35.

## Cara build

Sama seperti CloneX: **build di GitHub Actions** (build lokal berat).

1. Buat repo GitHub baru (mis. `ScanPDF`), push folder ini.
2. Workflow `.github/workflows/android.yml` otomatis jalan tiap push
   ke `main` (atau manual lewat tab Actions → Run workflow).
3. APK debug ada di artifact `ScanPDF-v0.3-debug` pada run tersebut.
   Download, rename kalau ekstensi `.apk` hilang, install di HP.

Stack: AGP 8.9.2, Kotlin 2.0.21, Compose BOM 2025.05.01,
Gradle 8.11.1, JDK 17.
