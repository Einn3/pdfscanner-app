package com.mobiledevpro.scanner.home.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class GeneratedPdfResult(
    val id: String,
    val title: String,
    val pdfPath: String,
    val thumbnailPath: String?,
    val pageCount: Int,
    val fileSizeBytes: Long,
    val createdAt: Long
)

class PdfBuilderEngine(
    private val context: Context
) {
    private val docsDir: File
        get() = File(context.filesDir, "scanned_pdfs").apply { mkdirs() }

    private val thumbsDir: File
        get() = File(context.filesDir, "thumbnails").apply { mkdirs() }

    suspend fun createPdfFromUris(
        uris: List<Uri>,
        customTitle: String? = null
    ): GeneratedPdfResult = withContext(Dispatchers.IO) {
        require(uris.isNotEmpty()) { "No hay páginas para armar el PDF" }

        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val title = customTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Escaneo_${now.toString().takeLast(6)}"

        val outFile = File(docsDir, "$id.pdf")
        val pdfDocument = PdfDocument()
        var validPages = 0

        try {
            uris.forEachIndexed { index, uri ->
                val bitmap = decodeUriSafely(uri, maxDimension = 1800) ?: return@forEachIndexed
                try {
                    // Tamaño carta/A4 proporcional manteniendo relación de aspecto
                    val pageWidth = 1240
                    val aspect = bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1).toFloat()
                    val pageHeight = (pageWidth * aspect).toInt().coerceIn(800, 2200)

                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, validPages + 1).create()
                    val page = pdfDocument.startPage(pageInfo)
                    drawBitmapCentered(page.canvas, bitmap, pageWidth, pageHeight)
                    pdfDocument.finishPage(page)
                    validPages++
                } finally {
                    bitmap.recycle()
                }
            }

            require(validPages > 0) { "No se pudieron leer las imágenes seleccionadas" }

            FileOutputStream(outFile).use { out ->
                pdfDocument.writeTo(out)
            }
        } finally {
            pdfDocument.close()
        }

        val thumbFile = renderThumbnail(outFile, id)

        GeneratedPdfResult(
            id = id,
            title = title,
            pdfPath = outFile.absolutePath,
            thumbnailPath = thumbFile?.absolutePath,
            pageCount = validPages,
            fileSizeBytes = outFile.length(),
            createdAt = now
        )
    }

    suspend fun ingestExistingPdf(
        sourceUri: Uri,
        customTitle: String? = null
    ): GeneratedPdfResult = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val title = customTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: "PDF_${now.toString().takeLast(6)}"

        val outFile = File(docsDir, "$id.pdf")
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output)
            }
        } ?: error("No se pudo abrir el PDF seleccionado")

        val pageCount = countPages(outFile).coerceAtLeast(1)
        val thumbFile = renderThumbnail(outFile, id)

        GeneratedPdfResult(
            id = id,
            title = title,
            pdfPath = outFile.absolutePath,
            thumbnailPath = thumbFile?.absolutePath,
            pageCount = pageCount,
            fileSizeBytes = outFile.length(),
            createdAt = now
        )
    }

    private fun decodeUriSafely(uri: Uri, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }

    private fun drawBitmapCentered(canvas: Canvas, bitmap: Bitmap, width: Int, height: Int) {
        canvas.drawColor(Color.WHITE)
        val scale = minOf(
            width.toFloat() / bitmap.width.toFloat(),
            height.toFloat() / bitmap.height.toFloat()
        )
        val scaledW = (bitmap.width * scale).toInt()
        val scaledH = (bitmap.height * scale).toInt()
        val left = (width - scaledW) / 2
        val top = (height - scaledH) / 2
        val destRect = Rect(left, top, left + scaledW, top + scaledH)
        canvas.drawBitmap(bitmap, null, destRect, null)
    }

    private fun countPages(pdfFile: File): Int {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            renderer.pageCount
        } catch (_: Exception) {
            1
        } finally {
            renderer?.close()
            pfd?.close()
        }
    }

    private fun renderThumbnail(pdfFile: File, docId: String): File? {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        return try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount <= 0) return null
            page = renderer.openPage(0)
            val thumbWidth = 480
            val thumbHeight = (thumbWidth * (page.height.toFloat() / page.width.coerceAtLeast(1))).toInt().coerceAtLeast(320)
            val bitmap = Bitmap.createBitmap(thumbWidth, thumbHeight, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

            val thumbFile = File(thumbsDir, "$docId.jpg")
            FileOutputStream(thumbFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            bitmap.recycle()
            thumbFile
        } catch (_: Exception) {
            null
        } finally {
            page?.close()
            renderer?.close()
            pfd?.close()
        }
    }
}
