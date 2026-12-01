package com.mobiledevpro.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

object PdfStorageManager {

    private const val DOCS_DIR = "scanned_pdfs"
    private const val THUMBS_DIR = "scanned_thumbs"

    fun generateDefaultTitle(): String {
        val formatter = DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm")
        return "Escaneo ${LocalDateTime.now().format(formatter)}"
    }

    fun formatTimestamp(epochMillis: Long): String {
        val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault())
        return dt.format(DateTimeFormatter.ofPattern("dd MMM, HH:mm"))
    }

    suspend fun importFromScannerUri(
        context: Context,
        sourcePdfUri: Uri,
        pageCount: Int,
        customTitle: String? = null
    ): ImportedPdfResult = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val docsDir = File(context.filesDir, DOCS_DIR).apply { mkdirs() }
        val thumbsDir = File(context.filesDir, THUMBS_DIR).apply { mkdirs() }

        val destPdf = File(docsDir, "$id.pdf")
        context.contentResolver.openInputStream(sourcePdfUri)?.use { input ->
            FileOutputStream(destPdf).use { output ->
                input.copyTo(output)
            }
        } ?: error("No se pudo leer el PDF generado por el escáner")

        val destThumb = File(thumbsDir, "$id.jpg")
        val renderedPages = renderFirstPageThumbnail(destPdf, destThumb)

        ImportedPdfResult(
            id = id,
            title = customTitle?.takeIf { it.isNotBlank() } ?: generateDefaultTitle(),
            pdfPath = destPdf.absolutePath,
            thumbnailPath = destThumb.takeIf { it.exists() }?.absolutePath,
            pageCount = if (pageCount > 0) pageCount else renderedPages.coerceAtLeast(1),
            fileSizeBytes = destPdf.length()
        )
    }

    private fun renderFirstPageThumbnail(pdfFile: File, outThumb: File): Int {
        var pageCount = 0
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                pageCount = renderer.pageCount
                if (pageCount > 0) {
                    renderer.openPage(0).use { page ->
                        val targetWidth = 480
                        val scale = targetWidth.toFloat() / page.width.toFloat()
                        val targetHeight = (page.height * scale).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(
                            targetWidth,
                            targetHeight,
                            Bitmap.Config.ARGB_8888
                        )
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        FileOutputStream(outThumb).use { fos ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 86, fos)
                        }
                        bitmap.recycle()
                    }
                }
            }
        }
        return pageCount
    }

    suspend fun renderAllPages(pdfPath: String, maxWidth: Int = 1080): List<Bitmap> =
        withContext(Dispatchers.IO) {
            val file = File(pdfPath)
            if (!file.exists()) return@withContext emptyList()
            val bitmaps = mutableListOf<Bitmap>()
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    for (i in 0 until renderer.pageCount) {
                        renderer.openPage(i).use { page ->
                            val scale = maxWidth.toFloat() / page.width.toFloat()
                            val height = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(maxWidth, height, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmaps.add(bmp)
                        }
                    }
                }
            }
            bitmaps
        }

    fun deleteFiles(pdfPath: String, thumbnailPath: String?) {
        runCatching { File(pdfPath).takeIf { it.exists() }?.delete() }
        runCatching { thumbnailPath?.let { File(it).takeIf { f -> f.exists() }?.delete() } }
    }

    fun buildShareIntent(context: Context, pdfPath: String, title: String): Intent? {
        val file = File(pdfPath)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$title.pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Compartir PDF")
    }
}

data class ImportedPdfResult(
    val id: String,
    val title: String,
    val pdfPath: String,
    val thumbnailPath: String?,
    val pageCount: Int,
    val fileSizeBytes: Long
)
