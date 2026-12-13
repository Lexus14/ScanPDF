package com.zhang.scanpdf

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Pilihan kualitas kompres. Lantai kualitas JPEG anti-pecah: 60. */
enum class Quality(val label: String, val maxWidthPx: Int, val jpegQuality: Int) {
    HIGH("Tinggi", 2480, 90),
    MEDIUM("Sedang", 1654, 78),
    SMALL("Kecil", 1400, 65)
}

/**
 * Preset target ukuran file hasil. [targetKb] 0 = tanpa target,
 * -1 = kustom (diisi manual di UI).
 */
enum class SizePreset(val label: String, val targetKb: Int, val description: String) {
    NONE("Tanpa target", 0, "Ikuti kualitas pilihan, ukuran apa adanya"),
    MB_2("2 MB", 2048, "Sangat tajam, aman buat dokumen banyak halaman"),
    MB_1("1 MB", 1024, "Tajam, cocok buat kirim email/WA"),
    KB_500("500 KB", 500, "Seimbang, teks tetap tajam"),
    KB_200("200 KB", 200, "Kecil buat upload berkas, teks masih terbaca jelas"),
    KB_100("100 KB", 100, "Sangat kecil, teks bisa kurang tajam kalau banyak halaman"),
    CUSTOM("Kustom", -1, "Isi sendiri target KB-nya")
}

/** Ukuran kertas halaman PDF (point, 72 dpi). 0 = ikuti rasio gambar. */
enum class PaperSize(val label: String, val widthPt: Float, val heightPt: Float) {
    A4("A4", 595f, 842f),
    A5("A5", 420f, 595f),
    LETTER("Letter", 612f, 792f),
    LEGAL("Legal", 612f, 1008f),
    FOLLOW_IMAGE("Ikuti gambar", 0f, 0f)
}

data class PdfResult(
    val file: File,
    val sizeBytes: Long,
    val pageCount: Int,
    /** Kualitas JPEG akhir yang dipakai encode. */
    val jpegQualityUsed: Int = 0,
    /** Sisi panjang gambar halaman terkecil hasil akhir (px). */
    val longSidePx: Int = 0,
    /** Target ukuran yang diminta (KB), 0 = tanpa target. */
    val targetKb: Int = 0,
    /** true bila hasil akhir <= target (atau tanpa target). */
    val targetReached: Boolean = true
)

data class SavedPdf(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long
)

/**
 * Mesin PDF ScanPDF.
 *
 * PDF ditulis manual dengan gambar JPEG tertanam (DCTDecode), bukan
 * PdfDocument, supaya ukuran file benar-benar dikendalikan oleh
 * downscale + kualitas JPEG — inti fitur kompresnya.
 */
object PdfBuilder {

    private const val MARGIN = 24f
    /** "Ikuti gambar": px gambar dikonversi ke point pada 150 dpi. */
    private const val FOLLOW_IMAGE_DPI = 150f

    // --- Lantai anti-pecah ---
    /** Kualitas JPEG tidak diturunkan di bawah ini pada jalur normal. */
    private const val JPEG_FLOOR = 60
    /** Batas terakhir JPEG, hanya untuk target sangat kecil. */
    private const val JPEG_ABSOLUTE_FLOOR = 45
    /** Sisi panjang gambar dijaga tidak di bawah ini (px) jalur normal. */
    private const val LONG_SIDE_FLOOR = 1400
    /** Batas terakhir sisi panjang, hanya untuk target sangat kecil. */
    private const val LONG_SIDE_ABSOLUTE_FLOOR = 900
    /** Faktor downscale bertahap halus. */
    private const val SCALE_STEP = 0.85f

    /**
     * Gabung daftar gambar jadi PDF ukuran [paperSize].
     * [targetKb] bila > 0: kualitas diturunkan bertahap sampai di bawah target
     * (atau mentok di kualitas/resolusi minimum).
     * Halaman diproses satu per satu (streaming ke file sementara) supaya
     * dokumen banyak halaman tidak menahan semua bitmap di memori.
     */
    fun buildPdf(
        context: Context,
        imageUris: List<Uri>,
        quality: Quality,
        targetKb: Int,
        outFile: File,
        paperSize: PaperSize = PaperSize.A4,
        ocrPages: List<OcrPageResult?>? = null
    ): PdfResult {
        require(imageUris.isNotEmpty()) { "Belum ada halaman" }
        val tmpDir = File(context.cacheDir, "encode-tmp")
        val encoded = encodePages(imageUris.size, tmpDir, quality, targetKb) { i ->
            loadBitmap(context, imageUris[i], quality.maxWidthPx)
        }
        try {
            writePdf(encoded.pages, outFile, paperSize, ocrPages)
            return PdfResult(
                outFile, outFile.length(), encoded.pages.size,
                encoded.jpegQuality, encoded.longSidePx, targetKb, encoded.targetReached
            )
        } finally {
            encoded.pages.forEach { it.jpegFile.delete() }
        }
    }

    /**
     * Kompres PDF yang sudah ada: render tiap halaman, buat ulang
     * dengan kualitas pilihan. Halaman jadi gambar (teks tidak bisa
     * diseleksi lagi) — konsekuensi kompres berbasis render.
     * Render + encode satu halaman per satu (streaming), bitmap halaman
     * sebelumnya sudah dilepas sebelum halaman berikutnya diproses.
     */
    fun compressPdf(
        context: Context,
        pdfUri: Uri,
        quality: Quality,
        targetKb: Int,
        outFile: File,
        paperSize: PaperSize = PaperSize.A4
    ): PdfResult {
        val pfd: ParcelFileDescriptor = context.contentResolver
            .openFileDescriptor(pdfUri, "r")
            ?: throw IllegalStateException("File PDF tidak bisa dibuka")
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                require(renderer.pageCount > 0) { "PDF kosong" }
                val tmpDir = File(context.cacheDir, "encode-tmp")
                val encoded = encodePages(
                    renderer.pageCount, tmpDir, quality, targetKb
                ) { i ->
                    renderer.openPage(i).use { page ->
                        // Render selebar maxWidthPx, tinggi proporsional
                        val scale = quality.maxWidthPx.toFloat() / page.width
                        val w = quality.maxWidthPx
                        val h = max(1, (page.height * scale).roundToInt())
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        bmp
                    }
                }
                try {
                    writePdf(encoded.pages, outFile, paperSize)
                    return PdfResult(
                        outFile, outFile.length(), encoded.pages.size,
                        encoded.jpegQuality, encoded.longSidePx, targetKb,
                        encoded.targetReached
                    )
                } finally {
                    encoded.pages.forEach { it.jpegFile.delete() }
                }
            }
        }
    }

    /** Simpan PDF hasil ke folder Downloads. */
    fun saveToDownloads(context: Context, file: File, displayName: String): SavedPdf {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Gagal membuat file di Downloads")
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            } ?: throw IllegalStateException("Gagal menulis file di Downloads")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return SavedPdf(uri, displayName, file.length())
        }
        // Android 8-9: folder Downloads khusus aplikasi (tanpa izin)
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: context.filesDir
        val dest = File(dir, displayName)
        file.copyTo(dest, overwrite = true)
        return SavedPdf(Uri.fromFile(dest), displayName, dest.length())
    }

    fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format("%.2f MB", bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> String.format("%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    /**
     * Perkiraan hasil untuk ditampilkan di UI sebelum proses.
     * [pageCount] 0 = belum diketahui (kompres PDF lama).
     * Mengembalikan teks keterangan + peringatan bila target berisiko pecah.
     */
    fun estimateText(quality: Quality, targetKb: Int, pageCount: Int): String {
        if (targetKb <= 0) {
            return "Perkiraan: JPEG ${quality.jpegQuality}, lebar maks " +
                "${quality.maxWidthPx}px — ukuran mengikuti isi dokumen."
        }
        if (pageCount <= 0) {
            return "Target maks ${formatSize(targetKb * 1024L)} — kualitas JPEG " +
                "diturunkan bertahap (lantai $JPEG_FLOOR), resolusi dijaga " +
                "sisi panjang ≥ ${LONG_SIDE_FLOOR}px selama masih muat."
        }
        val perPageKb = targetKb / pageCount
        val base = "Target maks ${formatSize(targetKb * 1024L)} untuk " +
            "$pageCount halaman (±$perPageKb KB/halaman). JPEG diturunkan " +
            "bertahap dulu (lantai $JPEG_FLOOR), baru resolusi diperkecil " +
            "halus — sisi panjang dijaga ≥ ${LONG_SIDE_FLOOR}px."
        return when {
            perPageKb >= 150 -> "$base Teks harusnya tetap tajam."
            perPageKb >= 80 -> "$base Teks masih terbaca jelas."
            perPageKb >= 45 -> "$base ⚠ Target cukup kecil: teks bisa " +
                "kurang tajam, apalagi tulisan kecil."
            else -> "$base ⚠ Target sangat kecil untuk $pageCount halaman: " +
                "hasil mungkin di atas target demi menjaga gambar tidak " +
                "pecah parah, atau teks jadi buram. Pertimbangkan target " +
                "lebih besar / pisah jadi beberapa PDF."
        }
    }

    // ---------- internal ----------

    private class PageImage(val jpegFile: File, val widthPx: Int, val heightPx: Int) {
        val jpegSize: Long get() = jpegFile.length()
    }

    private class Encoded(
        val pages: List<PageImage>,
        val jpegQuality: Int,
        val longSidePx: Int,
        val targetReached: Boolean
    )

    /**
     * Encode semua halaman ke JPEG dengan strategi anti-pecah.
     *
     * Urutan penurunan bila ada target ukuran:
     * 1. Kualitas JPEG turun bertahap (-5) sampai lantai [JPEG_FLOOR] —
     *    ini yang paling tidak merusak ketajaman teks.
     * 2. Resolusi diperkecil halus (x[SCALE_STEP]) selama sisi panjang
     *    masih >= [LONG_SIDE_FLOOR]px.
     * 3. Hanya bila target sangat kecil (<45 KB/halaman): JPEG boleh
     *    turun ke [JPEG_ABSOLUTE_FLOOR] dan sisi panjang ke
     *    [LONG_SIDE_ABSOLUTE_FLOOR]px.
     * Bila tetap tidak muat, hasil terbaik di lantai itu dikembalikan
     * dengan targetReached=false (UI menampilkan peringatan), bukan
     * dipaksa pecah parah.
     */
    private fun encodePages(
        pageCount: Int,
        tmpDir: File,
        quality: Quality,
        targetKb: Int,
        loadPage: (Int) -> Bitmap
    ): Encoded {
        tmpDir.mkdirs()
        var jpegQuality = quality.jpegQuality
        var scale = 1f
        val tinyTarget = targetKb > 0 && targetKb / pageCount < 45
        val jpegFloor = if (tinyTarget) JPEG_ABSOLUTE_FLOOR else JPEG_FLOOR
        val longFloor =
            if (tinyTarget) LONG_SIDE_ABSOLUTE_FLOOR else LONG_SIDE_FLOOR
        while (true) {
            // Satu halaman per satu: muat bitmap -> encode ke file
            // sementara -> lepas bitmap, baru halaman berikutnya.
            val pages = ArrayList<PageImage>(pageCount)
            try {
                for (i in 0 until pageCount) {
                    val bmp = loadPage(i)
                    try {
                        val scaled = if (scale < 1f) {
                            scaleBitmapBilinear(
                                bmp,
                                max(1, (bmp.width * scale).roundToInt()),
                                max(1, (bmp.height * scale).roundToInt())
                            )
                        } else bmp
                        val tmp = File.createTempFile("page-", ".jpg", tmpDir)
                        FileOutputStream(tmp).buffered().use { out ->
                            scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
                        }
                        pages.add(PageImage(tmp, scaled.width, scaled.height))
                        if (scaled !== bmp) scaled.recycle()
                    } finally {
                        bmp.recycle()
                    }
                }
            } catch (e: Exception) {
                pages.forEach { it.jpegFile.delete() }
                throw e
            }
            val longSide = pages.minOf { max(it.widthPx, it.heightPx) }
            if (targetKb <= 0) {
                return Encoded(pages, jpegQuality, longSide, true)
            }
            // Total JPEG + overhead struktur PDF per halaman (~1 KB)
            val totalKb = pages.sumOf { it.jpegSize } / 1024 + pages.size
            if (totalKb <= targetKb) {
                return Encoded(pages, jpegQuality, longSide, true)
            }
            val nextLongSide = (longSide * SCALE_STEP).roundToInt()
            val nextStep: (() -> Unit)? = when {
                // Fase 1: JPEG dulu, bertahap halus
                jpegQuality > JPEG_FLOOR ->
                    ({ jpegQuality = max(JPEG_FLOOR, jpegQuality - 5) })
                // Fase 2: resolusi halus, jaga lantai sisi panjang
                nextLongSide >= longFloor -> ({ scale *= SCALE_STEP })
                // Fase 3 (target sangat kecil saja): JPEG di bawah lantai
                jpegQuality > jpegFloor ->
                    ({ jpegQuality = max(jpegFloor, jpegQuality - 5) })
                // Sudah di lantai semua: terima hasil terbaik
                else -> null
            }
            if (nextStep == null) {
                return Encoded(pages, jpegQuality, longSide, false)
            }
            // Putaran berikutnya encode ulang dari sumber; file
            // sementara putaran ini dibuang dulu.
            pages.forEach { it.jpegFile.delete() }
            nextStep()
        }
    }

    /**
     * Downscale dengan filter bilinear bertahap (maksimal separuh per
     * langkah) supaya teks tidak aliasing/pecah seperti sekali lompat.
     */
    private fun scaleBitmapBilinear(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        var current = src
        var ownCurrent = false
        while (current.width > targetW * 2 || current.height > targetH * 2) {
            val half = Bitmap.createScaledBitmap(
                current,
                max(targetW, current.width / 2),
                max(targetH, current.height / 2),
                true // filter bilinear
            )
            if (ownCurrent) current.recycle()
            current = half
            ownCurrent = true
        }
        if (current.width == targetW && current.height == targetH) return current
        val result = Bitmap.createScaledBitmap(current, targetW, targetH, true)
        if (ownCurrent && result !== current) current.recycle()
        return result
    }

    /**
     * Tulis PDF 1.4 sederhana: tiap halaman 1 gambar JPEG full-fit kertas.
     * Bila [ocrPages] diberikan (toggle "PDF bisa dicari"), tiap halaman
     * yang punya hasil OCR ditambah lapisan teks tak terlihat (render
     * mode 3, font Helvetica standar) tepat di posisi baris aslinya,
     * sehingga teks bisa dicari/diseleksi di pembaca PDF. Tanpa OCR,
     * struktur file persis seperti sebelumnya.
     */
    private fun writePdf(
        pages: List<PageImage>,
        outFile: File,
        paperSize: PaperSize,
        ocrPages: List<OcrPageResult?>? = null
    ) {
        outFile.parentFile?.mkdirs()
        val offsets = ArrayList<Long>()
        FileOutputStream(outFile).buffered().use { out ->
            var pos = 0L
            fun write(bytes: ByteArray) {
                out.write(bytes)
                pos += bytes.size
            }
            fun write(text: String) = write(text.toByteArray(Charsets.US_ASCII))

            write("%PDF-1.4\n")
            // Object 1: Catalog, 2: Pages. Halaman mulai object 3,
            // tiap halaman 3 object: Page, Content, Image.
            // Font OCR (bila ada) jadi object terakhir setelah halaman.
            val pageObj = { i: Int -> 3 + i * 3 }
            val hasOcr = ocrPages?.any { it != null && it.lines.isNotEmpty() }
                ?: false
            val fontObj = 3 + pages.size * 3
            offsets.add(pos)
            write("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
            offsets.add(pos)
            val kids = pages.indices.joinToString(" ") { "${pageObj(it)} 0 R" }
            write("2 0 obj\n<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>\nendobj\n")

            pages.forEachIndexed { i, page ->
                val pObj = pageObj(i)
                val cObj = pObj + 1
                val iObj = pObj + 2
                // Ukuran halaman: kertas pilihan (di-landscape-kan bila
                // gambar landscape) atau mengikuti rasio gambar.
                val landscape = page.widthPx > page.heightPx
                val pageW: Float
                val pageH: Float
                val margin: Float
                if (paperSize == PaperSize.FOLLOW_IMAGE) {
                    pageW = page.widthPx * 72f / FOLLOW_IMAGE_DPI
                    pageH = page.heightPx * 72f / FOLLOW_IMAGE_DPI
                    margin = 0f
                } else {
                    pageW = if (landscape) paperSize.heightPt else paperSize.widthPt
                    pageH = if (landscape) paperSize.widthPt else paperSize.heightPt
                    margin = MARGIN
                }
                // Fit gambar ke area halaman minus margin, jaga rasio
                val availW = pageW - margin * 2
                val availH = pageH - margin * 2
                val ratio = min(availW / page.widthPx, availH / page.heightPx)
                val drawW = page.widthPx * ratio
                val drawH = page.heightPx * ratio
                val x = (pageW - drawW) / 2
                val y = (pageH - drawH) / 2
                val ocr = ocrPages?.getOrNull(i)
                val content = buildString {
                    append("q\n${fmt(drawW)} 0 0 ${fmt(drawH)} ${fmt(x)} ${fmt(y)} cm\n/Im0 Do\nQ\n")
                    if (ocr != null && ocr.lines.isNotEmpty()) {
                        append(ocrTextLayer(ocr, x, y, drawW, drawH))
                    }
                }
                val contentBytes = content.toByteArray(Charsets.ISO_8859_1)
                val fontResource = if (ocr != null && ocr.lines.isNotEmpty()) {
                    " /Font << /F0 $fontObj 0 R >>"
                } else {
                    ""
                }

                offsets.add(pos)
                write(
                    "$pObj 0 obj\n<< /Type /Page /Parent 2 0 R " +
                        "/MediaBox [0 0 ${fmt(pageW)} ${fmt(pageH)}] " +
                        "/Resources << /XObject << /Im0 $iObj 0 R >>" +
                        "$fontResource >> " +
                        "/Contents $cObj 0 R >>\nendobj\n"
                )
                offsets.add(pos)
                write("$cObj 0 obj\n<< /Length ${contentBytes.size} >>\nstream\n")
                write(contentBytes)
                write("endstream\nendobj\n")
                offsets.add(pos)
                write(
                    "$iObj 0 obj\n<< /Type /XObject /Subtype /Image " +
                        "/Width ${page.widthPx} /Height ${page.heightPx} " +
                        "/ColorSpace /DeviceRGB /BitsPerComponent 8 " +
                        "/Filter /DCTDecode /Length ${page.jpegSize} >>\nstream\n"
                )
                // Stream JPEG dari file sementara, jangan muat ke memori
                page.jpegFile.inputStream().buffered().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        write(buf.copyOf(n))
                    }
                }
                write("\nendstream\nendobj\n")
            }

            if (hasOcr) {
                offsets.add(pos)
                write(
                    "$fontObj 0 obj\n<< /Type /Font /Subtype /Type1 " +
                        "/BaseFont /Helvetica /Encoding /WinAnsiEncoding >>\n" +
                        "endobj\n"
                )
            }

            val xrefPos = pos
            val count = offsets.size + 1
            write("xref\n0 $count\n")
            write("0000000000 65535 f \n")
            offsets.forEach { write(String.format(Locale.US, "%010d 00000 n \n", it)) }
            write("trailer\n<< /Size $count /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        }
    }

    /**
     * Lapisan teks OCR tak terlihat untuk satu halaman. Posisi baris
     * (px gambar OCR) dipetakan ke persegi gambar yang digambar di PDF
     * ([drawX],[drawY] sudut kiri-bawah, [drawW]x[drawH] point).
     * Render mode 3 = tidak digambar, tapi bisa dicari/diseleksi.
     * Skala horizontal (Tz) disesuaikan supaya lebar teks kira-kira
     * selebar kotak baris aslinya.
     */
    private fun ocrTextLayer(
        ocr: OcrPageResult,
        drawX: Float,
        drawY: Float,
        drawW: Float,
        drawH: Float
    ): String {
        if (ocr.imageWidth <= 0 || ocr.imageHeight <= 0) return ""
        val sb = StringBuilder()
        sb.append("BT\n3 Tr\n")
        for (line in ocr.lines) {
            val text = pdfEscapeText(line.text)
            if (text.isBlank()) continue
            val lineW = (line.right - line.left).coerceAtLeast(1)
            val lineH = (line.bottom - line.top).coerceAtLeast(1)
            val textX = drawX + line.left.toFloat() / ocr.imageWidth * drawW
            // Baseline kira-kira di dasar kotak baris (PDF y dari bawah)
            val baselineY = drawY + drawH -
                line.bottom.toFloat() / ocr.imageHeight * drawH
            val fontSize = (lineH.toFloat() / ocr.imageHeight * drawH)
                .coerceIn(4f, 72f)
            val targetW = lineW.toFloat() / ocr.imageWidth * drawW
            // Lebar rata-rata glyph Helvetica ±0,5 em
            val approxW = 0.5f * fontSize * text.length
            val horizScale = if (approxW > 0f) {
                (100f * targetW / approxW).coerceIn(30f, 300f)
            } else {
                100f
            }
            sb.append("1 0 0 1 ${fmt(textX)} ${fmt(baselineY)} Tm\n")
            sb.append("/F0 ${fmt(fontSize)} Tf ${fmt(horizScale)} Tz\n")
            sb.append("($text) Tj\n")
        }
        sb.append("ET\n")
        return sb.toString()
    }

    /**
     * Siapkan teks untuk string PDF WinAnsi: buang diakritik, ganti
     * karakter di luar Latin-1 dengan spasi, escape ( ) dan backslash.
     */
    private fun pdfEscapeText(raw: String): String {
        val normalized = java.text.Normalizer.normalize(
            raw, java.text.Normalizer.Form.NFD
        ).replace(Regex("\\p{Mn}+"), "")
        val sb = StringBuilder(normalized.length)
        for (ch in normalized) {
            when {
                ch == '(' || ch == ')' || ch == '\\' -> sb.append('\\').append(ch)
                ch.code in 32..126 || ch.code in 160..255 -> sb.append(ch)
                else -> sb.append(' ')
            }
        }
        return sb.toString().trim()
    }

    private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)

    /** Muat gambar dari Uri, putar sesuai EXIF, downscale ke [maxWidthPx]. */
    fun loadBitmap(context: Context, uri: Uri, maxWidthPx: Int): Bitmap {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = resolver.openInputStream(uri)
            ?: throw IllegalStateException("Gambar tidak bisa dibuka")
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }

        // BitmapFactory gagal untuk HEIC/HEIF (kamera Xiaomi) -> ImageDecoder
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = android.graphics.ImageDecoder.createSource(resolver, uri)
                var decoded = android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    if (w > maxWidthPx) {
                        val h = max(1, (info.size.height.toFloat() * maxWidthPx / w).roundToInt())
                        decoder.setTargetSize(maxWidthPx, h)
                    }
                }
                if (decoded.config == Bitmap.Config.HARDWARE) {
                    val copy = decoded.copy(Bitmap.Config.ARGB_8888, false)
                    decoded.recycle()
                    decoded = copy
                }
                return decoded
            }
            throw IllegalStateException("Format gambar tidak didukung")
        }

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidthPx) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decodeStream = resolver.openInputStream(uri)
            ?: throw IllegalStateException("Gambar tidak bisa dibaca")
        var bmp = decodeStream.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IllegalStateException("Gambar tidak bisa dibaca")

        // Rotasi EXIF (foto kamera biasanya landscape + flag rotasi)
        val rotation = resolver.openInputStream(uri)?.use { input ->
            when (ExifInterface(input).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        if (rotation != 0f) {
            val matrix = Matrix().apply { postRotate(rotation) }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            if (rotated !== bmp) bmp.recycle()
            bmp = rotated
        }

        if (bmp.width > maxWidthPx) {
            val h = max(1, (bmp.height.toFloat() * maxWidthPx / bmp.width).roundToInt())
            val scaled = scaleBitmapBilinear(bmp, maxWidthPx, h)
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }
        return bmp
    }
}
