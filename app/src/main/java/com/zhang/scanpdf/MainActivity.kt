package com.zhang.scanpdf

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ColorMatrixColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val BluePrimary = Color(0xFF1565C0)
private val BlueLight = Color(0xFFE3F0FB)
private val PageBackground = Color(0xFFF7FAFD)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = BluePrimary,
                    onPrimary = Color.White,
                    primaryContainer = BlueLight,
                    onPrimaryContainer = BluePrimary,
                    background = PageBackground,
                    surface = Color.White
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ScanPdfApp()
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

private enum class Tab { HOME, DOCUMENTS }

@Composable
private fun ScanPdfApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(Tab.HOME) }
    var inEditor by remember { mutableStateOf(false) }
    val pages = remember { mutableStateListOf<Uri>() }
    var quality by remember { mutableStateOf(Quality.MEDIUM) }
    var sizePreset by remember { mutableStateOf(SizePreset.KB_500) }
    var targetKbText by remember { mutableStateOf("") }
    val targetKb: Int = if (sizePreset == SizePreset.CUSTOM) {
        targetKbText.toIntOrNull() ?: 0
    } else {
        sizePreset.targetKb
    }
    var paperSize by remember { mutableStateOf(PaperSize.A4) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ResultInfo?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var previewIndex by remember { mutableStateOf<Int?>(null) }
    var compressUri by remember { mutableStateOf<Uri?>(null) }
    var history by remember { mutableStateOf(DocHistory.load(context)) }
    var renameTarget by remember { mutableStateOf<DocRecord?>(null) }
    // Auto-edit: antrean indeks halaman yang baru ditambahkan dari
    // Galeri/Kamera/Impor gambar, diedit satu per satu berurutan.
    val autoEditQueue = remember { mutableStateListOf<Int>() }
    var autoEditTotal by remember { mutableStateOf(0) }
    var searchablePdf by remember { mutableStateOf(false) }
    var ocrResultTitle by remember { mutableStateOf<String?>(null) }
    var ocrResultText by remember { mutableStateOf<String?>(null) }

    fun queueAutoEdit(indices: List<Int>) {
        if (indices.isEmpty()) return
        autoEditQueue.addAll(indices)
        autoEditTotal = autoEditQueue.size
        previewIndex = autoEditQueue.first()
    }

    /** Selesai/lewati halaman auto-edit saat ini, lanjut ke berikutnya. */
    fun advanceAutoEdit() {
        if (autoEditQueue.isNotEmpty()) autoEditQueue.removeAt(0)
        previewIndex = autoEditQueue.firstOrNull()
        if (autoEditQueue.isEmpty()) autoEditTotal = 0
    }

    fun recordResult(saved: SavedPdf, pageCount: Int) {
        history = DocHistory.add(
            context,
            DocRecord(
                id = System.currentTimeMillis(),
                name = saved.displayName,
                uri = saved.uri,
                timestamp = System.currentTimeMillis(),
                pageCount = pageCount,
                sizeBytes = saved.sizeBytes
            )
        )
    }

    fun compressPdf(uri: Uri) {
        busy = true
        status = "Mengompres PDF…"
        result = null
        scope.launch {
            try {
                val before = querySize(context, uri)
                val name = "ScanPDF-kompres-${timestamp()}.pdf"
                val outFile = File(File(context.cacheDir, "pdfs"), name)
                val built = withContext(Dispatchers.IO) {
                    PdfBuilder.compressPdf(
                        context, uri, quality, targetKb, outFile, paperSize
                    )
                }
                val saved = withContext(Dispatchers.IO) {
                    PdfBuilder.saveToDownloads(context, built.file, name)
                }
                recordResult(saved, built.pageCount)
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

    fun createPdf() {
        if (pages.isEmpty()) return
        busy = true
        status = "Membuat PDF…"
        result = null
        val snapshot = pages.toList()
        val withOcr = searchablePdf
        scope.launch {
            try {
                val before = snapshot.sumOf { querySize(context, it) }
                // Toggle searchable: OCR offline tiap halaman dulu.
                // Gagal OCR satu halaman tidak menggagalkan PDF-nya.
                val ocrPages: List<OcrPageResult?>? = if (withOcr) {
                    snapshot.mapIndexed { i, uri ->
                        status = "OCR halaman ${i + 1}/${snapshot.size}…"
                        try {
                            OcrEngine.recognize(context, uri)
                        } catch (e: Exception) {
                            null
                        }
                    }
                } else {
                    null
                }
                status = "Membuat PDF…"
                val name = "ScanPDF-${timestamp()}.pdf"
                val outFile = File(File(context.cacheDir, "pdfs"), name)
                val built = withContext(Dispatchers.IO) {
                    PdfBuilder.buildPdf(
                        context, snapshot, quality, targetKb, outFile,
                        paperSize, ocrPages
                    )
                }
                val saved = withContext(Dispatchers.IO) {
                    PdfBuilder.saveToDownloads(context, built.file, name)
                }
                recordResult(saved, built.pageCount)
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

    /** OCR offline halaman terpilih, hasil tampil di dialog teks. */
    fun runOcr(indices: List<Int>) {
        if (indices.isEmpty() || busy) return
        busy = true
        status = "OCR berjalan (offline)…"
        val snapshot = indices.map { it to pages[it] }
        scope.launch {
            try {
                val parts = snapshot.map { (index, uri) ->
                    status = "OCR halaman ${index + 1}…"
                    val text = OcrEngine.recognize(context, uri).text.trim()
                    index to text.ifEmpty { "(tidak ada teks terdeteksi)" }
                }
                ocrResultTitle = if (parts.size == 1) {
                    "Teks halaman ${parts[0].first + 1}"
                } else {
                    "Teks ${parts.size} halaman"
                }
                ocrResultText = if (parts.size == 1) {
                    parts[0].second
                } else {
                    parts.joinToString("\n\n") { (index, text) ->
                        "— Halaman ${index + 1} —\n$text"
                    }
                }
                status = null
            } catch (e: Exception) {
                status = "Gagal OCR: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            val startIndex = pages.size
            pages.add(uri)
            status = null
            inEditor = true
            // Langsung buka mode edit untuk foto yang baru diambil
            queueAutoEdit(listOf(startIndex))
        }
        pendingCameraUri = null
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val startIndex = pages.size
            pages.addAll(uris)
            status = null
            inEditor = true
            // Langsung edit satu per satu gambar yang baru dipilih
            queueAutoEdit((startIndex until pages.size).toList())
        }
    }

    // Impor File: PDF -> mode kompres, gambar -> halaman baru
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val type = context.contentResolver.getType(uri) ?: ""
            status = null
            inEditor = true
            if (type == "application/pdf") {
                compressUri = uri
            } else {
                val startIndex = pages.size
                pages.add(uri)
                queueAutoEdit(listOf(startIndex))
            }
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            compressUri = uri
            inEditor = true
        }
    }

    // ML Kit Document Scanner: deteksi tepi + crop + perspektif + filter.
    val scannerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        if (activityResult.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult
                .fromActivityResultIntent(activityResult.data)
            val imageUris = scanResult?.pages?.map { it.imageUri } ?: emptyList()
            if (imageUris.isNotEmpty()) {
                busy = true
                status = "Menyiapkan hasil scan…"
                scope.launch {
                    try {
                        val copied = withContext(Dispatchers.IO) {
                            imageUris.map { copyToScansCache(context, it) }
                        }
                        pages.addAll(copied)
                        status = null
                        inEditor = true
                    } catch (e: Exception) {
                        status = "Gagal mengambil hasil scan: ${e.message}"
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }

    fun launchDocumentScanner() {
        val activity = context as? Activity
        if (activity == null) {
            status = "Scanner tidak bisa dibuka dari sini. Pakai tombol Kamera."
            return
        }
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(50)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(activity)
            .addOnSuccessListener { intentSender ->
                scannerLauncher.launch(
                    IntentSenderRequest.Builder(intentSender).build()
                )
            }
            .addOnFailureListener { e ->
                status = "Scan Dokumen tidak tersedia (Google Play Services " +
                    "mungkin belum siap / model belum terunduh): ${e.message}. " +
                    "Pakai Kamera atau Galeri sebagai gantinya."
                inEditor = true
            }
    }

    fun launchCamera() {
        val dir = File(context.cacheDir, "scans").apply { mkdirs() }
        val file = File(dir, "scan-${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        pendingCameraUri = uri
        cameraLauncher.launch(uri)
    }

    fun launchGallery() {
        galleryLauncher.launch(
            PickVisualMediaRequest(
                ActivityResultContracts.PickVisualMedia.ImageOnly
            )
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (!inEditor) {
                NavigationBar(containerColor = Color.White) {
                    NavigationBarItem(
                        selected = tab == Tab.HOME,
                        onClick = { tab = Tab.HOME },
                        icon = {
                            Icon(
                                painterResource(R.drawable.ic_home),
                                contentDescription = "Beranda"
                            )
                        },
                        label = { Text("Beranda") }
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(BluePrimary)
                            .clickable(enabled = !busy) {
                                launchDocumentScanner()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_plus),
                            contentDescription = "Scan baru",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    NavigationBarItem(
                        selected = tab == Tab.DOCUMENTS,
                        onClick = { tab = Tab.DOCUMENTS },
                        icon = {
                            Icon(
                                painterResource(R.drawable.ic_doc),
                                contentDescription = "Dokumen"
                            )
                        },
                        label = { Text("Dokumen") }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (inEditor) {
                EditorScreen(
                    pages = pages,
                    quality = quality,
                    onQualityChange = { quality = it },
                    sizePreset = sizePreset,
                    onPresetChange = { sizePreset = it },
                    targetKbText = targetKbText,
                    onTargetKbTextChange = { targetKbText = it },
                    targetKb = targetKb,
                    paperSize = paperSize,
                    onPaperSizeChange = { paperSize = it },
                    compressUri = compressUri,
                    busy = busy,
                    status = status,
                    result = result,
                    onBack = { inEditor = false },
                    onScan = { launchDocumentScanner() },
                    onCamera = { launchCamera() },
                    onGallery = { launchGallery() },
                    onPreview = { previewIndex = it },
                    searchablePdf = searchablePdf,
                    onSearchablePdfChange = { searchablePdf = it },
                    onOcrPage = { runOcr(listOf(it)) },
                    onOcrAll = { runOcr(pages.indices.toList()) },
                    onCreatePdf = { createPdf() },
                    onCompress = { uri -> compressPdf(uri) },
                    onPickPdf = {
                        pdfLauncher.launch(arrayOf("application/pdf"))
                    }
                )
            } else if (tab == Tab.HOME) {
                Text("Pindai", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Scan dokumen jadi PDF + kompres gratis, tanpa watermark.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionCard(
                        iconRes = R.drawable.ic_scan,
                        label = "Pindai Dokumen",
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                        onClick = { launchDocumentScanner() }
                    )
                    ActionCard(
                        iconRes = R.drawable.ic_gallery,
                        label = "Galeri",
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                        onClick = { launchGallery() }
                    )
                    ActionCard(
                        iconRes = R.drawable.ic_folder,
                        label = "Impor File",
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                        onClick = {
                            importLauncher.launch(
                                arrayOf("application/pdf", "image/*")
                            )
                        }
                    )
                }
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(status ?: "Memproses…")
                    }
                } else if (status != null) {
                    Text(status!!, color = MaterialTheme.colorScheme.error)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Terbaru",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (history.isNotEmpty()) {
                        TextButton(onClick = { tab = Tab.DOCUMENTS }) {
                            Text("Lihat semua")
                        }
                    }
                }
                if (history.isEmpty()) {
                    Text(
                        "Belum ada dokumen. Pindai dokumen pertamamu, " +
                            "hasilnya muncul di sini.",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    history.take(5).forEach { record ->
                        DocRow(
                            record = record,
                            onOpen = { openPdf(context, record.uri) },
                            onShare = { sharePdf(context, record.uri) },
                            onRename = { renameTarget = record },
                            onDelete = {
                                history = DocHistory.remove(context, record.id)
                            }
                        )
                    }
                }
            } else {
                Text("Dokumen", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                if (history.isEmpty()) {
                    Text(
                        "Belum ada dokumen tersimpan.",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    history.forEach { record ->
                        DocRow(
                            record = record,
                            onOpen = { openPdf(context, record.uri) },
                            onShare = { sharePdf(context, record.uri) },
                            onRename = { renameTarget = record },
                            onDelete = {
                                history = DocHistory.remove(context, record.id)
                            }
                        )
                    }
                }
            }
        }
    }

    val previewIdx = previewIndex
    if (previewIdx != null && previewIdx in pages.indices) {
        val isAutoEdit = autoEditQueue.firstOrNull() == previewIdx
        PagePreviewEditor(
            index = previewIdx,
            uri = pages[previewIdx],
            autoEditPosition = if (isAutoEdit && autoEditTotal > 0) {
                (autoEditTotal - autoEditQueue.size + 1) to autoEditTotal
            } else {
                null
            },
            onDismiss = {
                // Di mode auto-edit, tutup/Lewati = lanjut halaman berikut
                if (isAutoEdit) advanceAutoEdit() else previewIndex = null
            },
            onSaved = { newUri ->
                pages[previewIdx] = newUri
                if (isAutoEdit) advanceAutoEdit() else previewIndex = null
            }
        )
    }

    val ocrText = ocrResultText
    if (ocrText != null) {
        val clipboard = LocalClipboardManager.current
        AlertDialog(
            onDismissRequest = { ocrResultText = null },
            title = { Text(ocrResultTitle ?: "Hasil OCR") },
            text = {
                Column(
                    modifier = Modifier
                        .height(360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    SelectionContainer {
                        Text(ocrText, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(ocrText))
                    }
                ) { Text("Salin teks") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = { shareText(context, ocrText) }
                    ) { Text("Bagikan") }
                    TextButton(onClick = { ocrResultText = null }) {
                        Text("Tutup")
                    }
                }
            }
        )
    }

    renameTarget?.let { record ->
        var nameText by remember(record.id) {
            mutableStateOf(record.name.removeSuffix(".pdf"))
        }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Ganti nama dokumen") },
            text = {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Nama file") },
                    suffix = { Text(".pdf") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val newName = nameText.trim()
                            .ifEmpty { record.name.removeSuffix(".pdf") } + ".pdf"
                        renameInDownloads(context, record.uri, newName)
                        history = DocHistory.rename(context, record.id, newName)
                        renameTarget = null
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun ActionCard(
    iconRes: Int,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .height(112.dp)
            .clickable(enabled = enabled) { onClick() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(BlueLight),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(iconRes),
                    contentDescription = label,
                    tint = BluePrimary,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                label,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 2
            )
        }
    }
}

@Composable
private fun DocRow(
    record: DocRecord,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BlueLight),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(R.drawable.ic_doc),
                    contentDescription = null,
                    tint = BluePrimary
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    record.name,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${formatDate(record.timestamp)} • ${record.pageCount} " +
                        "halaman • ${PdfBuilder.formatSize(record.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        painterResource(R.drawable.ic_more),
                        contentDescription = "Menu dokumen"
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Buka") },
                        onClick = { menuOpen = false; onOpen() }
                    )
                    DropdownMenuItem(
                        text = { Text("Bagikan") },
                        onClick = { menuOpen = false; onShare() }
                    )
                    DropdownMenuItem(
                        text = { Text("Ganti nama") },
                        onClick = { menuOpen = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text("Hapus dari riwayat") },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorScreen(
    pages: MutableList<Uri>,
    quality: Quality,
    onQualityChange: (Quality) -> Unit,
    sizePreset: SizePreset,
    onPresetChange: (SizePreset) -> Unit,
    targetKbText: String,
    onTargetKbTextChange: (String) -> Unit,
    targetKb: Int,
    paperSize: PaperSize,
    onPaperSizeChange: (PaperSize) -> Unit,
    compressUri: Uri?,
    busy: Boolean,
    status: String?,
    result: ResultInfo?,
    onBack: () -> Unit,
    onScan: () -> Unit,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onPreview: (Int) -> Unit,
    searchablePdf: Boolean,
    onSearchablePdfChange: (Boolean) -> Unit,
    onOcrPage: (Int) -> Unit,
    onOcrAll: () -> Unit,
    onCreatePdf: () -> Unit,
    onCompress: (Uri) -> Unit,
    onPickPdf: () -> Unit
) {
    val context = LocalContext.current
    TextButton(onClick = onBack) { Text("← Kembali") }
    Text("Editor Dokumen", fontSize = 24.sp, fontWeight = FontWeight.Bold)

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = onScan,
            enabled = !busy,
            modifier = Modifier.weight(1.4f)
        ) {
            Icon(
                painterResource(R.drawable.ic_scan),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text("Scan")
        }
        OutlinedButton(
            onClick = onCamera,
            enabled = !busy,
            modifier = Modifier.weight(1f)
        ) { Text("Kamera") }
        OutlinedButton(
            onClick = onGallery,
            enabled = !busy,
            modifier = Modifier.weight(1f)
        ) { Text("Galeri") }
    }

    if (pages.isEmpty()) {
        Text(
            "Belum ada halaman. Scan dokumen, foto, atau pilih dari galeri.",
            style = MaterialTheme.typography.bodySmall
        )
    } else {
        Text("Halaman (${pages.size})", fontWeight = FontWeight.SemiBold)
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
                onDelete = { pages.removeAt(index) },
                onPreview = { onPreview(index) },
                onOcr = { onOcrPage(index) }
            )
        }
        OutlinedButton(
            onClick = onOcrAll,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text("OCR / Ambil Teks (semua halaman)") }
    }

    if (compressUri != null) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = BlueLight)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("PDF untuk dikompres", fontWeight = FontWeight.SemiBold)
                Text(
                    queryDisplayName(context, compressUri) ?: "Dokumen PDF",
                    style = MaterialTheme.typography.bodySmall
                )
                Button(
                    onClick = { onCompress(compressUri) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Kompres PDF ini") }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("Kualitas / kompres", fontWeight = FontWeight.SemiBold)
            Quality.entries.forEach { q ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = quality == q,
                        onClick = { onQualityChange(q) }
                    )
                    Text(
                        when (q) {
                            Quality.HIGH -> "Tinggi — tajam, file besar"
                            Quality.MEDIUM -> "Sedang — seimbang (disarankan)"
                            Quality.SMALL ->
                                "Kecil — buat upload berkas, tetap dijaga tidak pecah"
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
                        onClick = { onPresetChange(preset) }
                    )
                }
            }
            Text(sizePreset.description, style = MaterialTheme.typography.bodySmall)
            if (sizePreset == SizePreset.CUSTOM) {
                OutlinedTextField(
                    value = targetKbText,
                    onValueChange = { v ->
                        onTargetKbTextChange(v.filter { it.isDigit() }.take(6))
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
            Spacer(Modifier.height(8.dp))
            Text("Ukuran kertas", fontWeight = FontWeight.SemiBold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PaperSize.entries.forEach { paper ->
                    PresetChip(
                        label = paper.label,
                        selected = paperSize == paper,
                        onClick = { onPaperSizeChange(paper) }
                    )
                }
            }
            Text(
                PdfBuilder.estimateText(quality, targetKb, pages.size),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "PDF bisa dicari (OCR)",
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "OCR offline saat Buat PDF: teks bisa dicari/" +
                            "diseleksi di PDF hasil. Proses lebih lama.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(
                    checked = searchablePdf,
                    onCheckedChange = onSearchablePdfChange,
                    enabled = !busy
                )
            }
        }
    }

    Button(
        onClick = onCreatePdf,
        enabled = !busy && pages.isNotEmpty(),
        modifier = Modifier.fillMaxWidth()
    ) { Text("Buat PDF (${pages.size} halaman)") }

    OutlinedButton(
        onClick = onPickPdf,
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
        Text(status, color = MaterialTheme.colorScheme.error)
    }

    result?.let { r ->
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(r.label, fontWeight = FontWeight.SemiBold)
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
                Text(r.qualityNote, style = MaterialTheme.typography.bodySmall)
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

@Composable
private fun PresetChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) BluePrimary else Color.White,
        contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, if (selected) BluePrimary else Color(0xFFB9CBD9)),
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
        "Target ${PdfBuilder.formatSize(result.targetKb * 1024L)} tidak " +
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
    onDelete: () -> Unit,
    onPreview: () -> Unit,
    onOcr: () -> Unit
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) { loadThumbnail(context, uri) }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onPreview() },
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
            Text(
                "Halaman ${index + 1}",
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val compact = PaddingValues(horizontal = 4.dp)
            TextButton(
                onClick = onUp, enabled = !isFirst, contentPadding = compact
            ) { Text("↑") }
            TextButton(
                onClick = onDown, enabled = !isLast, contentPadding = compact
            ) { Text("↓") }
            TextButton(onClick = onPreview, contentPadding = compact) {
                Text("Edit")
            }
            TextButton(onClick = onOcr, contentPadding = compact) {
                Text("OCR")
            }
            TextButton(onClick = onDelete, contentPadding = compact) {
                Text("Hapus")
            }
        }
    }
}

/** Preview halaman besar + editor: rotasi, filter, kecerahan, kontras. */
@Composable
private fun PagePreviewEditor(
    index: Int,
    uri: Uri,
    autoEditPosition: Pair<Int, Int>? = null,
    onDismiss: () -> Unit,
    onSaved: (Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rotation by remember { mutableStateOf(0) }
    var filter by remember { mutableStateOf(PageFilter.ORIGINAL) }
    var brightness by remember { mutableStateOf(0f) }
    var contrast by remember { mutableStateOf(0f) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val preview by produceState<Bitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) {
            try {
                PdfBuilder.loadBitmap(context, uri, 1200)
            } catch (e: Exception) {
                null
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(16.dp),
            color = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    if (autoEditPosition != null) {
                        "Edit halaman ${index + 1} " +
                            "(${autoEditPosition.first}/${autoEditPosition.second})"
                    } else {
                        "Halaman ${index + 1}"
                    },
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFEFF4F9)),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = preview
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Preview halaman ${index + 1}",
                            contentScale = ContentScale.Fit,
                            colorFilter = ColorMatrixColorFilter(
                                previewColorMatrix(
                                    filter, brightness.toInt(), contrast.toInt()
                                )
                            ),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { rotationZ = rotation.toFloat() }
                        )
                    } else {
                        CircularProgressIndicator()
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { rotation = (rotation + 270) % 360 },
                        modifier = Modifier.weight(1f)
                    ) { Text("Putar kiri") }
                    OutlinedButton(
                        onClick = { rotation = (rotation + 90) % 360 },
                        modifier = Modifier.weight(1f)
                    ) { Text("Putar kanan") }
                }
                Text("Filter", fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PageFilter.entries.forEach { f ->
                        PresetChip(
                            label = f.label,
                            selected = filter == f,
                            onClick = { filter = f }
                        )
                    }
                }
                Text("Kecerahan (${brightness.toInt()})")
                Slider(
                    value = brightness,
                    onValueChange = { brightness = it },
                    valueRange = -100f..100f
                )
                Text("Kontras (${contrast.toInt()})")
                Slider(
                    value = contrast,
                    onValueChange = { contrast = it },
                    valueRange = -50f..50f
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            rotation = 0
                            filter = PageFilter.ORIGINAL
                            brightness = 0f
                            contrast = 0f
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Reset") }
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (autoEditPosition != null) "Lewati" else "Batal",
                            maxLines = 1
                        )
                    }
                    Button(
                        onClick = {
                            saving = true
                            error = null
                            scope.launch {
                                try {
                                    val newUri = withContext(Dispatchers.IO) {
                                        PageEditor.applyEdit(
                                            context, uri, rotation, filter,
                                            brightness.toInt(), contrast.toInt()
                                        )
                                    }
                                    onSaved(newUri)
                                } catch (e: Exception) {
                                    error = "Gagal menyimpan edit: ${e.message}"
                                    saving = false
                                }
                            }
                        },
                        enabled = !saving,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            when {
                                saving -> "Menyimpan…"
                                autoEditPosition != null &&
                                    autoEditPosition.first <
                                    autoEditPosition.second -> "Simpan / Lanjut"
                                else -> "Simpan"
                            },
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/** Matriks warna pratinjau editor (pendekatan; hasil akhir di PageEditor). */
private fun previewColorMatrix(
    filter: PageFilter,
    brightness: Int,
    contrast: Int
): ColorMatrix {
    val matrix = android.graphics.ColorMatrix()
    when (filter) {
        PageFilter.ORIGINAL -> Unit
        PageFilter.DOCUMENT ->
            matrix.postConcat(
                android.graphics.ColorMatrix().apply { setSaturation(1.25f) }
            )
        PageFilter.GRAYSCALE, PageFilter.BLACK_WHITE ->
            matrix.postConcat(
                android.graphics.ColorMatrix().apply { setSaturation(0f) }
            )
    }
    val contrastFactor = 1f + contrast / 100f
    val translate = brightness * 1.28f + 128f * (1f - contrastFactor)
    matrix.postConcat(
        android.graphics.ColorMatrix(
            floatArrayOf(
                contrastFactor, 0f, 0f, 0f, translate,
                0f, contrastFactor, 0f, 0f, translate,
                0f, 0f, contrastFactor, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    return ColorMatrix(matrix.array)
}

/** Salin hasil scan ML Kit ke cache sendiri supaya Uri awet. */
private fun copyToScansCache(context: Context, uri: Uri): Uri {
    val dir = File(context.cacheDir, "scans").apply { mkdirs() }
    val file = File(dir, "scan-ml-${System.nanoTime()}.jpg")
    val input = context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("Hasil scan tidak bisa dibaca")
    input.use { stream ->
        file.outputStream().buffered().use { out -> stream.copyTo(out) }
    }
    return FileProvider.getUriForFile(
        context, "${context.packageName}.fileprovider", file
    )
}

private fun loadThumbnail(context: Context, uri: Uri): Bitmap? = try {
    PdfBuilder.loadBitmap(context, uri, 200)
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

private fun queryDisplayName(context: Context, uri: Uri): String? = try {
    context.contentResolver.query(
        uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
        } else null
    }
} catch (e: Exception) {
    null
}

private fun renameInDownloads(context: Context, uri: Uri, newName: String) {
    try {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, newName)
        }
        context.contentResolver.update(uri, values, null, null)
    } catch (e: Exception) {
        // Gagal rename file fisik tidak fatal: nama riwayat tetap berubah.
    }
}

private fun openPdf(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/pdf")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        // Tidak ada aplikasi pembuka PDF: abaikan diam-diam.
    }
}

private fun sharePdf(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Bagikan PDF"))
}

private fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Bagikan teks"))
}

private fun timestamp(): String =
    SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

private fun formatDate(millis: Long): String =
    SimpleDateFormat("d MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(millis))
