package com.zhang.scanpdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/** Filter halaman hasil scan. */
enum class PageFilter(val label: String) {
    ORIGINAL("Asli"),
    DOCUMENT("Dokumen warna"),
    GRAYSCALE("Grayscale"),
    BLACK_WHITE("Hitam-Putih")
}

/**
 * Editor halaman sederhana: rotasi, filter, kecerahan, kontras.
 * Hasil edit disimpan sebagai JPEG baru di cache/edits dan Uri-nya
 * menggantikan Uri halaman di daftar. 100% offline, tanpa library.
 */
object PageEditor {

    /**
     * Terapkan edit ke gambar [uri], simpan sebagai file baru, kembalikan
     * Uri file hasil. [rotationDegrees] kelipatan 90, [brightness] -100..100,
     * [contrast] -50..50 (0 = normal).
     */
    fun applyEdit(
        context: Context,
        uri: Uri,
        rotationDegrees: Int,
        filter: PageFilter,
        brightness: Int,
        contrast: Int
    ): Uri {
        var bmp = PdfBuilder.loadBitmap(context, uri, 2480)
        try {
            val rotation = ((rotationDegrees % 360) + 360) % 360
            if (rotation != 0) {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                val rotated = Bitmap.createBitmap(
                    bmp, 0, 0, bmp.width, bmp.height, matrix, true
                )
                if (rotated !== bmp) bmp.recycle()
                bmp = rotated
            }
            bmp = applyFilterAndAdjust(bmp, filter, brightness, contrast)

            val dir = File(context.cacheDir, "edits").apply { mkdirs() }
            val file = File(dir, "edit-${System.currentTimeMillis()}.jpg")
            FileOutputStream(file).buffered().use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            return FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file
            )
        } finally {
            bmp.recycle()
        }
    }

    private fun applyFilterAndAdjust(
        src: Bitmap,
        filter: PageFilter,
        brightness: Int,
        contrast: Int
    ): Bitmap {
        if (filter == PageFilter.ORIGINAL && brightness == 0 && contrast == 0) {
            return src
        }
        // Kontras: faktor 0.5..1.5 dari slider -50..50.
        // Kecerahan: geser nilai -100..100 (skala 0..255 -> -128..128).
        val contrastFactor = 1f + contrast / 100f
        val brightnessShift = brightness * 1.28f
        // translate supaya kontras berporos di abu tengah 128
        val translate = brightnessShift + 128f * (1f - contrastFactor)

        val matrix = ColorMatrix()
        when (filter) {
            PageFilter.ORIGINAL -> Unit
            PageFilter.DOCUMENT -> {
                // Naikkan saturasi + kontras ringan: kertas lebih putih,
                // tinta/stempel tetap berwarna.
                val sat = ColorMatrix().apply { setSaturation(1.25f) }
                matrix.postConcat(sat)
            }
            PageFilter.GRAYSCALE, PageFilter.BLACK_WHITE -> {
                val gray = ColorMatrix().apply { setSaturation(0f) }
                matrix.postConcat(gray)
            }
        }
        val adjust = ColorMatrix(
            floatArrayOf(
                contrastFactor, 0f, 0f, 0f, translate,
                0f, contrastFactor, 0f, 0f, translate,
                0f, 0f, contrastFactor, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        matrix.postConcat(adjust)

        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        canvas.drawBitmap(src, 0f, 0f, paint)
        src.recycle()

        if (filter == PageFilter.BLACK_WHITE) {
            thresholdInPlace(out)
        }
        return out
    }

    /** Threshold adaptif sederhana: piksel lebih gelap dari rata-rata
     *  lokal kasar (grid) jadi hitam, sisanya putih. */
    private fun thresholdInPlace(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)

        // Rata-rata kecerahan global sebagai ambang dasar
        var sum = 0L
        for (p in pixels) {
            sum += luminance(p)
        }
        val mean = (sum / max(1, pixels.size)).toInt()
        // Ambang sedikit di bawah rata-rata supaya bayangan kertas
        // tidak jadi hitam; dibatasi rentang wajar dokumen.
        val threshold = min(200, max(90, mean - 15))

        for (i in pixels.indices) {
            pixels[i] = if (luminance(pixels[i]) < threshold) {
                0xFF000000.toInt()
            } else {
                0xFFFFFFFF.toInt()
            }
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun luminance(pixel: Int): Int {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000
    }
}
