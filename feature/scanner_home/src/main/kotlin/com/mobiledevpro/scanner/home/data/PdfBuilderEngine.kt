package com.mobiledevpro.scanner.home.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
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
                val rawBitmap = decodeUriSafely(uri, maxDimension = 1800) ?: return@forEachIndexed
                val bitmap = enhanceGalleryDocumentBitmap(rawBitmap)
                if (bitmap !== rawBitmap) {
                    rawBitmap.recycle()
                }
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
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val orientation = readExifOrientation(uri)
        val rotated = applyExifOrientation(decoded, orientation)
        if (rotated !== decoded) {
            decoded.recycle()
        }
        return rotated
    }

    private fun readExifOrientation(uri: Uri): Int =
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = android.graphics.Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /**
     * Detecta bordes de documento/recuadro con alto contraste respecto al fondo,
     * recorta con margen de seguridad y aplica realce de legibilidad tipo escáner.
     */
    private fun enhanceGalleryDocumentBitmap(source: Bitmap): Bitmap {
        val cropped = cropDocumentFrame(source)
        val enhanced = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(enhanced)

        // Realce sutil de contraste y brillo para aclarar fondo de hoja/recuadro sin reventar texto
        val contrast = 1.24f
        val brightness = 10f
        val translate = (-0.5f * contrast + 0.5f) * 255f + brightness
        val matrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(cropped, 0f, 0f, paint)

        if (cropped !== source) {
            cropped.recycle()
        }
        return enhanced
    }

    private fun cropDocumentFrame(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 120 || h < 120) return bitmap

        val sampleW = 160
        val sampleH = (sampleW * (h.toFloat() / w.toFloat())).toInt().coerceAtLeast(120)
        val small = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)

        val luma = FloatArray(sampleW * sampleH)
        val pixels = IntArray(sampleW * sampleH)
        small.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        small.recycle()

        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }

        // Promedio de luminancia en el borde exterior para identificar el fondo
        var borderSum = 0f
        var borderCount = 0
        for (x in 0 until sampleW) {
            borderSum += luma[x]
            borderSum += luma[(sampleH - 1) * sampleW + x]
            borderCount += 2
        }
        for (y in 1 until sampleH - 1) {
            borderSum += luma[y * sampleW]
            borderSum += luma[y * sampleW + (sampleW - 1)]
            borderCount += 2
        }
        val bgLuma = borderSum / borderCount.coerceAtLeast(1)

        // Detecta filas y columnas con suficiente diferencia de luminancia respecto al fondo
        val rowDiffThreshold = 22f
        val colDiffThreshold = 22f

        var topS = 0
        while (topS < sampleH / 3) {
            var hits = 0
            for (x in 0 until sampleW) {
                if (kotlin.math.abs(luma[topS * sampleW + x] - bgLuma) > rowDiffThreshold) hits++
            }
            if (hits > sampleW * 0.25f) break
            topS++
        }

        var bottomS = sampleH - 1
        while (bottomS > (sampleH * 2) / 3) {
            var hits = 0
            for (x in 0 until sampleW) {
                if (kotlin.math.abs(luma[bottomS * sampleW + x] - bgLuma) > rowDiffThreshold) hits++
            }
            if (hits > sampleW * 0.25f) break
            bottomS--
        }

        var leftS = 0
        while (leftS < sampleW / 3) {
            var hits = 0
            for (y in topS..bottomS) {
                if (kotlin.math.abs(luma[y * sampleW + leftS] - bgLuma) > colDiffThreshold) hits++
            }
            if (hits > (bottomS - topS + 1) * 0.25f) break
            leftS++
        }

        var rightS = sampleW - 1
        while (rightS > (sampleW * 2) / 3) {
            var hits = 0
            for (y in topS..bottomS) {
                if (kotlin.math.abs(luma[y * sampleW + rightS] - bgLuma) > colDiffThreshold) hits++
            }
            if (hits > (bottomS - topS + 1) * 0.25f) break
            rightS--
        }

        val normLeft = (leftS.toFloat() / sampleW).coerceIn(0f, 0.35f)
        val normTop = (topS.toFloat() / sampleH).coerceIn(0f, 0.35f)
        val normRight = ((rightS + 1).toFloat() / sampleW).coerceIn(0.65f, 1f)
        val normBottom = ((bottomS + 1).toFloat() / sampleH).coerceIn(0.65f, 1f)

        // Margen pequeño del 2% para no cortar bordes de texto/recuadro
        val padX = (w * 0.02f).toInt()
        val padY = (h * 0.02f).toInt()

        val cropLeft = ((w * normLeft).toInt() - padX).coerceIn(0, w - 2)
        val cropTop = ((h * normTop).toInt() - padY).coerceIn(0, h - 2)
        val cropRight = ((w * normRight).toInt() + padX).coerceIn(cropLeft + 1, w)
        val cropBottom = ((h * normBottom).toInt() + padY).coerceIn(cropTop + 1, h)

        val cropW = cropRight - cropLeft
        val cropH = cropBottom - cropTop

        // Solo aplica recorte si realmente recorta al menos 6% del área y conserva al menos 35%
        val origArea = (w * h).toFloat()
        val croppedArea = (cropW * cropH).toFloat()
        val ratio = croppedArea / origArea.coerceAtLeast(1f)
        if (ratio !in 0.35f..0.94f) {
            return bitmap
        }

        return Bitmap.createBitmap(bitmap, cropLeft, cropTop, cropW, cropH)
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
            val rawThumb = Bitmap.createBitmap(thumbWidth, thumbHeight, Bitmap.Config.ARGB_8888)
            rawThumb.eraseColor(Color.WHITE)
            page.render(rawThumb, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

            val bitmap = enhanceGalleryDocumentBitmap(rawThumb)
            if (bitmap !== rawThumb) {
                rawThumb.recycle()
            }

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
