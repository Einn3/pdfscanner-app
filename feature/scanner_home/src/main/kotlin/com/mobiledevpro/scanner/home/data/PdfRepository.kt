package com.mobiledevpro.scanner.home.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.mobiledevpro.database.dao.ScannedDocumentDao
import com.mobiledevpro.database.entity.ScannedDocumentEntity
import com.mobiledevpro.domain.model.ScannedDocument
import com.mobiledevpro.util.FileFormatUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class PdfRepository(
    private val context: Context,
    private val dao: ScannedDocumentDao
) {

    private val docsDir: File
        get() = File(context.filesDir, "scanned_pdfs").apply { if (!exists()) mkdirs() }

    private val thumbsDir: File
        get() = File(context.filesDir, "scanned_thumbs").apply { if (!exists()) mkdirs() }

    fun observeDocuments(): Flow<List<ScannedDocument>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeDocument(id: String): Flow<ScannedDocument?> =
        dao.observeById(id).map { it?.toDomain() }

    suspend fun getDocument(id: String): ScannedDocument? =
        dao.getById(id)?.toDomain()

    /**
     * Construye un PDF limpio a partir de las páginas escaneadas (o imágenes importadas),
     * genera una miniatura de portada y lo registra en Room sin marcas de agua ni límites.
     */
    suspend fun savePagesAsPdf(
        pageUris: List<Uri>,
        customTitle: String? = null
    ): ScannedDocument = withContext(Dispatchers.IO) {
        require(pageUris.isNotEmpty()) { "No se recibieron páginas para guardar." }

        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val title = customTitle?.takeIf { it.isNotBlank() } ?: FileFormatUtil.defaultScanTitle(now)
        val pdfFile = File(docsDir, "$id.pdf")
        val thumbFile = File(thumbsDir, "$id.jpg")

        val pdfDocument = PdfDocument()
        var savedThumbnail = false

        try {
            pageUris.forEachIndexed { index, uri ->
                val bitmap = decodeScaledBitmap(uri, maxDimension = 2200)
                    ?: return@forEachIndexed

                if (!savedThumbnail) {
                    saveThumbnail(bitmap, thumbFile)
                    savedThumbnail = true
                }

                val pageInfo = PdfDocument.PageInfo.Builder(
                    bitmap.width,
                    bitmap.height,
                    index + 1
                ).create()

                val page = pdfDocument.startPage(pageInfo)
                page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                pdfDocument.finishPage(page)
                bitmap.recycle()
            }

            FileOutputStream(pdfFile).use { out ->
                pdfDocument.writeTo(out)
            }
        } finally {
            pdfDocument.close()
        }

        val entity = ScannedDocumentEntity(
            id = id,
            title = title,
            pdfPath = pdfFile.absolutePath,
            thumbnailPath = if (savedThumbnail) thumbFile.absolutePath else null,
            pageCount = pageUris.size,
            fileSizeBytes = pdfFile.length(),
            createdAt = now,
            updatedAt = now
        )
        dao.insert(entity)
        entity.toDomain()
    }

    /**
     * Si ML Kit ya entregó un PDF listo, lo copiamos al almacenamiento interno,
     * extraemos portada con PdfRenderer y lo guardamos en la biblioteca.
     */
    suspend fun importExistingPdf(
        pdfUri: Uri,
        pageCount: Int,
        customTitle: String? = null
    ): ScannedDocument = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val title = customTitle?.takeIf { it.isNotBlank() } ?: FileFormatUtil.defaultScanTitle(now)
        val pdfFile = File(docsDir, "$id.pdf")
        val thumbFile = File(thumbsDir, "$id.jpg")

        context.contentResolver.openInputStream(pdfUri)?.use { input ->
            FileOutputStream(pdfFile).use { output ->
                input.copyTo(output)
            }
        } ?: error("No se pudo leer el PDF generado.")

        val detectedPages = renderFirstPageThumbnail(pdfFile, thumbFile).coerceAtLeast(pageCount)

        val entity = ScannedDocumentEntity(
            id = id,
            title = title,
            pdfPath = pdfFile.absolutePath,
            thumbnailPath = if (thumbFile.exists()) thumbFile.absolutePath else null,
            pageCount = detectedPages,
            fileSizeBytes = pdfFile.length(),
            createdAt = now,
            updatedAt = now
        )
        dao.insert(entity)
        entity.toDomain()
    }

    suspend fun renameDocument(id: String, newTitle: String) = withContext(Dispatchers.IO) {
        val cleaned = newTitle.trim()
        if (cleaned.isNotEmpty()) {
            dao.rename(id = id, newTitle = cleaned, updatedAt = System.currentTimeMillis())
        }
    }

    suspend fun deleteDocument(id: String) = withContext(Dispatchers.IO) {
        val existing = dao.getById(id)
        if (existing != null) {
            File(existing.pdfPath).delete()
            existing.thumbnailPath?.let { File(it).delete() }
            dao.deleteById(id)
        }
    }

    private fun renderFirstPageThumbnail(pdfFile: File, thumbFile: File): Int {
        var pageCount = 1
        try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    pageCount = renderer.pageCount
                    if (pageCount > 0) {
                        renderer.openPage(0).use { page ->
                            val scale = 480f / maxOf(page.width, page.height).coerceAtLeast(1)
                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            saveThumbnail(bmp, thumbFile)
                            bmp.recycle()
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return pageCount
    }

    private fun saveThumbnail(source: Bitmap, target: File) {
        val maxSide = 480f
        val scale = (maxSide / maxOf(source.width, source.height)).coerceAtMost(1f)
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        val thumb = Bitmap.createScaledBitmap(source, width, height, true)
        FileOutputStream(target).use { out ->
            thumb.compress(Bitmap.CompressFormat.JPEG, 82, out)
        }
        if (thumb !== source) thumb.recycle()
    }

    private fun decodeScaledBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return null

        var sampleSize = 1
        while (origW / sampleSize > maxDimension || origH / sampleSize > maxDimension) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        }
    }

    private fun ScannedDocumentEntity.toDomain() = ScannedDocument(
        id = id,
        title = title,
        pdfPath = pdfPath,
        thumbnailPath = thumbnailPath,
        pageCount = pageCount,
        fileSizeBytes = fileSizeBytes,
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}
