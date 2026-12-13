package com.zhang.scanpdf

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Satu baris teks hasil OCR + kotak posisinya (px, relatif gambar OCR). */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

/** Hasil OCR satu halaman: teks utuh + baris-baris berposisi. */
data class OcrPageResult(
    val text: String,
    val lines: List<OcrLine>,
    val imageWidth: Int,
    val imageHeight: Int
)

/**
 * OCR offline ML Kit Text Recognition (model Latin bundled di APK).
 *
 * Kenapa bukan API online (OCR.space / Google Vision / Azure / Mindee):
 * semuanya butuh API key + internet, kuota gratis terbatas, dan dokumen
 * pengguna terkirim ke server pihak ketiga. ML Kit bundled jalan 100%
 * di perangkat: gratis tanpa batas, tanpa key, tanpa internet, privat.
 * Konsekuensinya APK lebih besar (~4 MB model) — diterima demi offline.
 */
object OcrEngine {

    /**
     * Kenali teks pada gambar [uri]. Bitmap dimuat lewat
     * [PdfBuilder.loadBitmap] (EXIF + HEIC ditangani, maks lebar 2480px
     * supaya teks kecil tetap terbaca), lalu dilepas setelah OCR.
     */
    suspend fun recognize(context: Context, uri: Uri): OcrPageResult {
        val bmp = withContext(Dispatchers.IO) {
            PdfBuilder.loadBitmap(context, uri, 2480)
        }
        val recognizer = TextRecognition.getClient(
            TextRecognizerOptions.DEFAULT_OPTIONS
        )
        try {
            val image = InputImage.fromBitmap(bmp, 0)
            val result = suspendCancellableCoroutine { cont ->
                recognizer.process(image)
                    .addOnSuccessListener { text ->
                        if (cont.isActive) cont.resume(text)
                    }
                    .addOnFailureListener { e ->
                        if (cont.isActive) cont.resumeWithException(e)
                    }
            }
            val lines = result.textBlocks.flatMap { block ->
                block.lines.mapNotNull { line ->
                    val box = line.boundingBox ?: return@mapNotNull null
                    if (line.text.isBlank()) {
                        null
                    } else {
                        OcrLine(
                            text = line.text,
                            left = box.left,
                            top = box.top,
                            right = box.right,
                            bottom = box.bottom
                        )
                    }
                }
            }
            return OcrPageResult(
                text = result.text,
                lines = lines,
                imageWidth = bmp.width,
                imageHeight = bmp.height
            )
        } finally {
            recognizer.close()
            bmp.recycle()
        }
    }
}
