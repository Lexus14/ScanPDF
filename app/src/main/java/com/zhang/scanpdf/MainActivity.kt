package com.zhang.scanpdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ScanPdfScreen()
                }
            }
        }
    }
}

private data class ResultInfo(
    val saved: SavedPdf,
    val beforeBytes: Long,
    val pageCount: Int,
    val label: String,
    val qualityNote: String,
    val warning: String?
)

@Composable
private fun ScanPdfScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pages = remember { mutableStateListOf<Uri>() }
    var quality by remember { mutableStateOf(Quality.MEDIUM) }
    var sizePreset by remember { mutableStateOf(SizePreset.KB_500) }
    var targetKbText by remember { mutableStateOf("") }
    val targetKb: Int = if (sizePreset == SizePreset.CUSTOM) {
        targetKbText.toIntOrNull() ?: 0
    } else {
        sizePreset.targetKb
    }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ResultInfo?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            pages.add(uri)
            status = null
        }
        pendingCameraUri = null
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            pages.addAll(uris)
            status = null
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            busy = true
            status = "Mengompres PDF…"
            result = null
            scope.launch {
                try {
                    val before = querySize(context, uri)
                    val name = "ScanPDF-kompres-${timestamp()}.pdf"
                    val outFile = File(File(context.cacheDir, "pdfs"), name)
                    val built = withContext(Dispatchers.IO) {
                        PdfBuilder.compressPdf(context, uri, quality, targetKb, outFile)
                    }
                    val saved = withContext(Dispatchers.IO) {
                        PdfBuilder.saveToDownloads(context, built.file, name)
                    }
                    result = ResultInfo(
                        saved, before, built.pageCount, "PDF terkompres",
                        qualityNote(built), targetWarning(built)
                    )
                    status = null
                } catch (e: Exception) {
                    status = "Gagal kompres: ${e.message}"
                } finally {
                    busy = false
                }
            }
        }
    }

    fun createPdf() {
        if (pages.isEmpty()) return
        busy = true
        status = "Membuat PDF…"
        result = null
        val snapshot = pages.toList()
        scope.launch {
            try {
                val before = snapshot.sumOf { querySize(context, it) }
                val name = "ScanPDF-${timestamp()}.pdf"
                val outFile = File(File(context.cacheDir, "pdfs"), name)
                val built = withContext(Dispatchers.IO) {
                    PdfBuilder.buildPdf(context, snapshot, quality, targetKb, outFile)
                }
                val saved = withContext(Dispatchers.IO) {
                    PdfBuilder.saveToDownloads(context, built.file, name)
                }
                result = ResultInfo(
                    saved, before, built.pageCount, "PDF dibuat",
                    qualityNote(built), targetWarning(built)
                )
                status = null
            } catch (e: Exception) {
                status = "Gagal buat PDF: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("ScanPDF", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(
            "Scan dokumen jadi PDF + kompres gratis, tanpa watermark.",
            style = MaterialTheme.typography.bodyMedium
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val dir = File(context.cacheDir, "scans").apply { mkdirs() }
                    val file = File(dir, "scan-${System.currentTimeMillis()}.jpg")
                    val uri = FileProvider.getUriForFile(
                        context, "${context.packageName}.fileprovider", file
                    )
                    pendingCameraUri = uri
                    cameraLauncher.launch(uri)
                },
                enabled = !busy,
                modifier = Modifier.weight(1f)
            ) { Text("📷 Scan / Foto") }
            OutlinedButton(
                onClick = {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(
                            ActivityResultContracts.PickVisualMedia.ImageOnly
                        )
                    )
                },
                enabled = !busy,
                modifier = Modifier.weight(1f)
            ) { Text("🖼 Galeri") }
        }

        if (pages.isEmpty()) {
            Text(
                "Belum ada halaman. Foto dokumen atau pilih gambar dari galeri.",
                style = MaterialTheme.typography.bodySmall
            )
        } else {
            Text(
                "Halaman (${pages.size})",
                fontWeight = FontWeight.SemiBold
            )
            pages.forEachIndexed { index, uri ->
                PageRow(
                    index = index,
                    uri = uri,
                    isFirst = index == 0,
                    isLast = index == pages.lastIndex,
                    onUp = {
                        val tmp = pages[index - 1]
                        pages[index - 1] = pages[index]
                        pages[index] = tmp
                    },
                    onDown = {
                        val tmp = pages[index + 1]
                        pages[index + 1] = pages[index]
                        pages[index] = tmp
                    },
                    onDelete = { pages.removeAt(index) }
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Kualitas / kompres", fontWeight = FontWeight.SemiBold)
                Quality.entries.forEach { q ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = quality == q,
                            onClick = { quality = q }
                        )
                        Text(
                            when (q) {
                                Quality.HIGH -> "Tinggi — tajam, file besar"
                                Quality.MEDIUM -> "Sedang — seimbang (disarankan)"
                                Quality.SMALL -> "Kecil — buat upload berkas, tetap dijaga tidak pecah"
                            }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Target ukuran file", fontWeight = FontWeight.SemiBold)
                Text(
                    "Kompres dijaga anti-pecah: kualitas JPEG turun bertahap " +
                        "dulu, resolusi diperkecil halus belakangan.",
                    style = MaterialTheme.typography.bodySmall
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SizePreset.entries.forEach { preset ->
                        PresetChip(
                            label = preset.label,
                            selected = sizePreset == preset,
                            onClick = { sizePreset = preset }
                        )
                    }
                }
                Text(
                    sizePreset.description,
                    style = MaterialTheme.typography.bodySmall
                )
                if (sizePreset == SizePreset.CUSTOM) {
                    OutlinedTextField(
                        value = targetKbText,
                        onValueChange = { v ->
                            targetKbText = v.filter { it.isDigit() }.take(6)
                        },
                        label = { Text("Target ukuran maks (KB)") },
                        placeholder = { Text("mis. 750") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number
                        ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    PdfBuilder.estimateText(quality, targetKb, pages.size),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Button(
            onClick = { createPdf() },
            enabled = !busy && pages.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Buat PDF (${pages.size} halaman)") }

        OutlinedButton(
            onClick = { pdfLauncher.launch(arrayOf("application/pdf")) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Kompres PDF yang sudah ada") }

        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(status ?: "Memproses…")
            }
        } else if (status != null) {
            Text(status!!, color = MaterialTheme.colorScheme.error)
        }

        result?.let { r ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("✅ ${r.label}", fontWeight = FontWeight.SemiBold)
                    Text(r.saved.displayName)
                    Text("${r.pageCount} halaman • tersimpan di Downloads")
                    if (r.beforeBytes > 0) {
                        Text(
                            "Ukuran: ${PdfBuilder.formatSize(r.beforeBytes)} → " +
                                PdfBuilder.formatSize(r.saved.sizeBytes)
                        )
                    } else {
                        Text("Ukuran: ${PdfBuilder.formatSize(r.saved.sizeBytes)}")
                    }
                    Text(
                        r.qualityNote,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (r.warning != null) {
                        Text(
                            r.warning,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { sharePdf(context, r.saved.uri) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Bagikan PDF") }
                }
            }
        }
    }
}

@Composable
private fun PresetChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        border = BorderStroke(
            1.dp,
            if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline
            }
        ),
        modifier = Modifier.clickable { onClick() }
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge
        )
    }
}

private fun qualityNote(result: PdfResult): String =
    "Kualitas akhir: JPEG ${result.jpegQualityUsed}, " +
        "sisi panjang gambar ±${result.longSidePx}px"

private fun targetWarning(result: PdfResult): String? =
    if (!result.targetReached && result.targetKb > 0) {
        "⚠ Target ${PdfBuilder.formatSize(result.targetKb * 1024L)} tidak " +
            "tercapai tanpa membuat gambar pecah parah — ini hasil terbaik " +
            "yang masih tajam (${PdfBuilder.formatSize(result.sizeBytes)}). " +
            "Naikkan target atau kurangi halaman bila harus di bawah target."
    } else {
        null
    }

@Composable
private fun PageRow(
    index: Int,
    uri: Uri,
    isFirst: Boolean,
    isLast: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) { loadThumbnail(context, uri) }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumb
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Halaman ${index + 1}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("…")
                }
            }
            Spacer(Modifier.width(12.dp))
            Text("Halaman ${index + 1}", modifier = Modifier.weight(1f))
            TextButton(onClick = onUp, enabled = !isFirst) { Text("↑") }
            TextButton(onClick = onDown, enabled = !isLast) { Text("↓") }
            TextButton(onClick = onDelete) { Text("Hapus") }
        }
    }
}

private fun loadThumbnail(context: Context, uri: Uri): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, bounds)
    }
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= 200) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, opts)
    }
} catch (e: Exception) {
    null
}

private fun querySize(context: Context, uri: Uri): Long = try {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else 0L
            } else 0L
        } ?: 0L
} catch (e: Exception) {
    0L
}

private fun sharePdf(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Bagikan PDF"))
}

private fun timestamp(): String =
    SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
