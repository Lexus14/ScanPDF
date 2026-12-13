package com.zhang.scanpdf

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Satu dokumen PDF hasil ScanPDF di riwayat "Terbaru/Dokumen". */
data class DocRecord(
    val id: Long,
    val name: String,
    val uri: Uri,
    val timestamp: Long,
    val pageCount: Int,
    val sizeBytes: Long
)

/**
 * Riwayat dokumen sederhana di SharedPreferences (JSON).
 * File PDF-nya sendiri tetap di Downloads; riwayat hanya menyimpan
 * nama, tanggal, halaman, ukuran, dan Uri untuk buka/bagikan.
 * Menghapus dari riwayat tidak menghapus file.
 */
object DocHistory {
    private const val PREFS = "scanpdf_history"
    private const val KEY = "documents"

    fun load(context: Context): List<DocRecord> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                DocRecord(
                    id = o.getLong("id"),
                    name = o.getString("name"),
                    uri = Uri.parse(o.getString("uri")),
                    timestamp = o.getLong("ts"),
                    pageCount = o.getInt("pages"),
                    sizeBytes = o.getLong("size")
                )
            }.sortedByDescending { it.timestamp }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun add(context: Context, record: DocRecord): List<DocRecord> {
        val updated = listOf(record) + load(context).filter { it.id != record.id }
        save(context, updated)
        return updated
    }

    fun rename(context: Context, id: Long, newName: String): List<DocRecord> {
        val updated = load(context).map {
            if (it.id == id) it.copy(name = newName) else it
        }
        save(context, updated)
        return updated
    }

    fun remove(context: Context, id: Long): List<DocRecord> {
        val updated = load(context).filter { it.id != id }
        save(context, updated)
        return updated
    }

    private fun save(context: Context, records: List<DocRecord>) {
        val arr = JSONArray()
        records.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("uri", r.uri.toString())
                    .put("ts", r.timestamp)
                    .put("pages", r.pageCount)
                    .put("size", r.sizeBytes)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, arr.toString())
            .apply()
    }
}
