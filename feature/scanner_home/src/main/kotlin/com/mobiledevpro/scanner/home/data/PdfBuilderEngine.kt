package com.mobiledevpro.scanner.home.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PointF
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

    /**
     * Detecta la región real del documento/hoja/recuadro mediante proyección de bordes
     * y gradiente Sobel, evitando que textos, logos o reflejos aislados desvíen el recorte.
     */
    private fun cropDocumentFrame(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 120 || h < 120) return bitmap

        val sampleW = 240
        val sampleH = (sampleW * (h.toFloat() / w.toFloat())).toInt().coerceAtLeast(160)
        val small = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)

        val luma = FloatArray(sampleW * sampleH)
        val sat = FloatArray(sampleW * sampleH)
        val pixels = IntArray(sampleW * sampleH)
        small.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        small.recycle()

        for (i in pixels.indices) {
            val p = pixels[i]
            val r = ((p ushr 16) and 0xFF).toFloat()
            val g = ((p ushr 8) and 0xFF).toFloat()
            val b = (p and 0xFF).toFloat()
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
            val maxC = maxOf(r, g, b)
            val minC = minOf(r, g, b)
            sat[i] = maxC - minC
        }

        // Gradiente Sobel para localizar bordes estructurales del documento
        val grad = FloatArray(sampleW * sampleH)
        var gradSum = 0.0
        var gradSamples = 0
        for (y in 1 until sampleH - 1) {
            val rowOff = y * sampleW
            for (x in 1 until sampleW - 1) {
                val gx = -luma[rowOff - sampleW + x - 1] + luma[rowOff - sampleW + x + 1] -
                    2f * luma[rowOff + x - 1] + 2f * luma[rowOff + x + 1] -
                    luma[rowOff + sampleW + x - 1] + luma[rowOff + sampleW + x + 1]
                val gy = -luma[rowOff - sampleW + x - 1] - 2f * luma[rowOff - sampleW + x] - luma[rowOff - sampleW + x + 1] +
                    luma[rowOff + sampleW + x - 1] + 2f * luma[rowOff + sampleW + x] + luma[rowOff + sampleW + x + 1]
                val mag = kotlin.math.hypot(gx.toDouble(), gy.toDouble()).toFloat()
                grad[rowOff + x] = mag
                gradSum += mag
                gradSamples++
            }
        }
        val meanGrad = (gradSum / gradSamples.coerceAtLeast(1)).toFloat()
        val gradThreshold = maxOf(meanGrad * 1.35f, 15f)

        // Estima luminancia y saturación de fondo con la mediana de una franja perimetral de 4 px
        val borderLuma = ArrayList<Float>(sampleW * 8 + sampleH * 8)
        val borderSat = ArrayList<Float>(sampleW * 8 + sampleH * 8)
        for (b in 0 until 4) {
            for (x in 0 until sampleW) {
                val topIdx = b * sampleW + x
                val botIdx = (sampleH - 1 - b) * sampleW + x
                borderLuma.add(luma[topIdx])
                borderLuma.add(luma[botIdx])
                borderSat.add(sat[topIdx])
                borderSat.add(sat[botIdx])
            }
            for (y in 4 until sampleH - 4) {
                val leftIdx = y * sampleW + b
                val rightIdx = y * sampleW + (sampleW - 1 - b)
                borderLuma.add(luma[leftIdx])
                borderLuma.add(luma[rightIdx])
                borderSat.add(sat[leftIdx])
                borderSat.add(sat[rightIdx])
            }
        }
        borderLuma.sort()
        borderSat.sort()
        val bgLuma = borderLuma[borderLuma.size / 2]
        val bgSat = borderSat[borderSat.size / 2]

        fun isDocPixel(idx: Int): Boolean {
            val lDiff = kotlin.math.abs(luma[idx] - bgLuma)
            val sDiff = kotlin.math.abs(sat[idx] - bgSat)
            val isLightPaper = luma[idx] > bgLuma + 16f && sat[idx] < 50f
            val isColorPanel = sDiff > 22f && lDiff > 8f
            return grad[idx] > gradThreshold || lDiff > 20f || isLightPaper || isColorPanel
        }

        // Acumula energía de documento por fila y por columna para ubicar la caja del documento
        val rowEnergy = FloatArray(sampleH)
        val colEnergy = FloatArray(sampleW)
        for (y in 0 until sampleH) {
            var count = 0
            for (x in 2 until sampleW - 2) {
                if (isDocPixel(y * sampleW + x)) count++
            }
            rowEnergy[y] = count.toFloat() / (sampleW - 4).coerceAtLeast(1)
        }
        for (x in 0 until sampleW) {
            var count = 0
            for (y in 2 until sampleH - 2) {
                if (isDocPixel(y * sampleW + x)) count++
            }
            colEnergy[x] = count.toFloat() / (sampleH - 4).coerceAtLeast(1)
        }

        // Busca el inicio y fin de la región principal donde la densidad de documento supera el umbral
        val rowThresh = 0.24f
        val colThresh = 0.24f

        var topS = 0
        while (topS < (sampleH * 0.48f).toInt()) {
            val e0 = rowEnergy[topS]
            val e1 = rowEnergy[(topS + 1).coerceAtMost(sampleH - 1)]
            val e2 = rowEnergy[(topS + 2).coerceAtMost(sampleH - 1)]
            if (e0 > rowThresh && e1 > rowThresh * 0.85f && e2 > rowThresh * 0.85f) break
            topS++
        }

        var bottomS = sampleH - 1
        while (bottomS > (sampleH * 0.52f).toInt()) {
            val e0 = rowEnergy[bottomS]
            val e1 = rowEnergy[(bottomS - 1).coerceAtLeast(0)]
            val e2 = rowEnergy[(bottomS - 2).coerceAtLeast(0)]
            if (e0 > rowThresh && e1 > rowThresh * 0.85f && e2 > rowThresh * 0.85f) break
            bottomS--
        }
        bottomS = bottomS.coerceAtLeast(topS + 12)

        var leftS = 0
        while (leftS < (sampleW * 0.48f).toInt()) {
            val e0 = colEnergy[leftS]
            val e1 = colEnergy[(leftS + 1).coerceAtMost(sampleW - 1)]
            val e2 = colEnergy[(leftS + 2).coerceAtMost(sampleW - 1)]
            if (e0 > colThresh && e1 > colThresh * 0.85f && e2 > colThresh * 0.85f) break
            leftS++
        }

        var rightS = sampleW - 1
        while (rightS > (sampleW * 0.52f).toInt()) {
            val e0 = colEnergy[rightS]
            val e1 = colEnergy[(rightS - 1).coerceAtLeast(0)]
            val e2 = colEnergy[(rightS - 2).coerceAtLeast(0)]
            if (e0 > colThresh && e1 > colThresh * 0.85f && e2 > colThresh * 0.85f) break
            rightS--
        }
        rightS = rightS.coerceAtLeast(leftS + 12)

        val normLeft = (leftS.toFloat() / sampleW).coerceIn(0f, 0.45f)
        val normTop = (topS.toFloat() / sampleH).coerceIn(0f, 0.45f)
        val normRight = ((rightS + 1).toFloat() / sampleW).coerceIn(0.55f, 1f)
        val normBottom = ((bottomS + 1).toFloat() / sampleH).coerceIn(0.55f, 1f)

        // Margen de respiro del 1.2% para no morder bordes exteriores ni dejar franjas amplias
        val padX = (w * 0.012f).toInt()
        val padY = (h * 0.012f).toInt()

        val cropLeft = ((w * normLeft).toInt() - padX).coerceIn(0, w - 2)
        val cropTop = ((h * normTop).toInt() - padY).coerceIn(0, h - 2)
        val cropRight = ((w * normRight).toInt() + padX).coerceIn(cropLeft + 1, w)
        val cropBottom = ((h * normBottom).toInt() + padY).coerceIn(cropTop + 1, h)

        val cropW = cropRight - cropLeft
        val cropH = cropBottom - cropTop

        val origArea = (w * h).toFloat()
        val croppedArea = (cropW * cropH).toFloat()
        val ratio = croppedArea / origArea.coerceAtLeast(1f)
        if (ratio !in 0.18f..0.985f) {
            return bitmap
        }

        val rectCropped = Bitmap.createBitmap(bitmap, cropLeft, cropTop, cropW, cropH)
        return deskewAndRectifyQuad(rectCropped)
    }

    /**
     * Estima la inclinación real de los bordes superior e inferior del documento
     * y endereza la imagen manteniendo todo el contenido dentro del lienzo sin recortes agresivos.
     */
    private fun deskewAndRectifyQuad(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w < 120 || h < 120) return source

        val sampleW = 160
        val sampleH = (sampleW * (h.toFloat() / w.toFloat())).toInt().coerceAtLeast(120)
        val small = Bitmap.createScaledBitmap(source, sampleW, sampleH, true)

        val luma = FloatArray(sampleW * sampleH)
        val pixels = IntArray(sampleW * sampleH)
        small.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        small.recycle()

        for (i in pixels.indices) {
            val p = pixels[i]
            luma[i] = 0.299f * ((p ushr 16) and 0xFF) +
                0.587f * ((p ushr 8) and 0xFF) +
                0.114f * (p and 0xFF)
        }

        fun firstContentRowInBand(xFrom: Int, xTo: Int, yStart: Int, yEnd: Int, step: Int): Float? {
            val bg = luma[yStart.coerceIn(0, sampleH - 1) * sampleW + ((xFrom + xTo) / 2)]
            var y = yStart
            while (y != yEnd) {
                var active = 0
                for (x in xFrom..xTo) {
                    if (kotlin.math.abs(luma[y * sampleW + x] - bg) > 22f) active++
                }
                if (active > (xTo - xFrom + 1) * 0.30f) {
                    return y.toFloat() / sampleH
                }
                y += step
            }
            return null
        }

        val midX = sampleW / 2
        val topBandLimit = (sampleH * 0.25f).toInt().coerceAtLeast(4)
        val botBandLimit = (sampleH * 0.75f).toInt().coerceAtMost(sampleH - 5)

        val topLeft = firstContentRowInBand(6, midX - 6, 1, topBandLimit, 1)
        val topRight = firstContentRowInBand(midX + 6, sampleW - 7, 1, topBandLimit, 1)
        val botLeft = firstContentRowInBand(6, midX - 6, sampleH - 2, botBandLimit, -1)
        val botRight = firstContentRowInBand(midX + 6, sampleW - 7, sampleH - 2, botBandLimit, -1)

        val angles = ArrayList<Double>(2)
        if (topLeft != null && topRight != null) {
            angles.add(kotlin.math.atan2(((topRight - topLeft) * h).toDouble(), (w * 0.5).toDouble()))
        }
        if (botLeft != null && botRight != null) {
            angles.add(kotlin.math.atan2(((botRight - botLeft) * h).toDouble(), (w * 0.5).toDouble()))
        }
        if (angles.isEmpty()) return source

        val angleDeg = Math.toDegrees(angles.average()).toFloat()
        if (kotlin.math.abs(angleDeg) !in 1.5f..15f) {
            return source
        }

        val rotMatrix = android.graphics.Matrix().apply {
            postRotate(-angleDeg, w * 0.5f, h * 0.5f)
        }
        val rotated = Bitmap.createBitmap(source, 0, 0, w, h, rotMatrix, true)
        source.recycle()
        return rotated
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
