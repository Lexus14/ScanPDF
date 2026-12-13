# ScanPDF

Aplikasi Android untuk **scan dokumen jadi PDF + kompres PDF, gratis tanpa
watermark**. Dibuat untuk Zhang — banyak aplikasi sejenis gratisnya cuma
pancingan: hasil scan dikasih watermark, kompres dibatasi, sisanya bayar.
ScanPDF semua fiturnya gratis, tanpa akun, tanpa iklan, file tidak pernah
keluar dari HP.

## Fitur prototipe v0.1 (sudah ada di kode ini)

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

Catatan jujur v0.1: hasil scan masih foto apa adanya (belum deteksi tepi /
luruskan perspektif), dan kompres PDF lama mengubah halaman jadi gambar
(teks tidak bisa diseleksi lagi) — itu konsekuensi kompres berbasis render,
sama seperti kebanyakan kompresor gratis.

## Roadmap

- **v0.2 — ML Kit Document Scanner**: deteksi tepi dokumen otomatis,
  luruskan perspektif, crop rapi. Ini fitur yang bikin hasil scan
  kelihatan "scan beneran", bukan foto miring.
- **v0.3 — Filter dokumen**: hitam-putih (threshold), grayscale,
  tingkatkan kontras, hapus bayangan. B/W juga bikin ukuran PDF
  jauh lebih kecil.
- **v0.4 — OCR**: teks hasil scan bisa diseleksi/dicari
  (ML Kit Text Recognition, on-device, gratis).
- **v0.5 — Lainnya**: tanda tangan di PDF, gabung/pecah PDF,
  atur ulang halaman PDF lama, mode batch, nama file otomatis
  dari tanggal/OCR baris pertama.

## Arsitektur

- Kotlin + Jetpack Compose (Material 3), satu Activity.
- `MainActivity.kt` — UI + state daftar halaman.
- `PdfBuilder.kt` — mesin PDF:
  - `buildPdf(...)`: daftar Uri gambar → PDF A4 (PDF ditulis manual,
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
3. APK debug ada di artifact `ScanPDF-v0.1-debug` pada run tersebut.
   Download, rename kalau ekstensi `.apk` hilang, install di HP.

Stack: AGP 8.9.2, Kotlin 2.0.21, Compose BOM 2025.05.01,
Gradle 8.11.1, JDK 17.
