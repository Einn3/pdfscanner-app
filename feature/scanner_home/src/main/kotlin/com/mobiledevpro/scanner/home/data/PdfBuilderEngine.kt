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

    private fun cropDocumentFrame(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 120 || h < 120) return bitmap

        val sampleW = 240
        val sampleH = (sampleW * (h.toFloat() / w.toFloat())).toInt().coerceAtLeast(160)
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

        // Gradiente Sobel para localizar bordes reales del documento o recuadro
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
        val gradThreshold = maxOf(meanGrad * 1.45f, 18f)

        // Mediana aproximada del borde exterior para estimar el fondo real sin que una esquina con texto/logo lo contamine
        val borderValues = ArrayList<Float>(sampleW * 2 + sampleH * 2)
        for (x in 0 until sampleW) {
            borderValues.add(luma[x])
            borderValues.add(luma[(sampleH - 1) * sampleW + x])
        }
        for (y in 1 until sampleH - 1) {
            borderValues.add(luma[y * sampleW])
            borderValues.add(luma[y * sampleW + (sampleW - 1)])
        }
        borderValues.sort()
        val bgLuma = borderValues[borderValues.size / 2]
        val lumaDiffThreshold = 20f

        // Busca el primer borde consistente (al menos 2 filas/columnas seguidas con actividad)
        fun findTopEdge(): Int {
            val limit = (sampleH * 0.42f).toInt()
            var y = 1
            while (y < limit) {
                var hits = 0
                for (x in 3 until sampleW - 3) {
                    if (grad[y * sampleW + x] > gradThreshold ||
                        kotlin.math.abs(luma[y * sampleW + x] - bgLuma) > lumaDiffThreshold
                    ) hits++
                }
                if (hits > sampleW * 0.22f) {
                    var nextHits = 0
                    val ny = (y + 1).coerceAtMost(sampleH - 2)
                    for (x in 3 until sampleW - 3) {
                        if (grad[ny * sampleW + x] > gradThreshold ||
                            kotlin.math.abs(luma[ny * sampleW + x] - bgLuma) > lumaDiffThreshold
                        ) nextHits++
                    }
                    if (nextHits > sampleW * 0.20f) return y
                }
                y++
            }
            return 0
        }

        fun findBottomEdge(): Int {
            val limit = (sampleH * 0.58f).toInt()
            var y = sampleH - 2
            while (y > limit) {
                var hits = 0
                for (x in 3 until sampleW - 3) {
                    if (grad[y * sampleW + x] > gradThreshold ||
                        kotlin.math.abs(luma[y * sampleW + x] - bgLuma) > lumaDiffThreshold
                    ) hits++
                }
                if (hits > sampleW * 0.22f) {
                    var prevHits = 0
                    val py = (y - 1).coerceAtLeast(1)
                    for (x in 3 until sampleW - 3) {
                        if (grad[py * sampleW + x] > gradThreshold ||
                            kotlin.math.abs(luma[py * sampleW + x] - bgLuma) > lumaDiffThreshold
                        ) prevHits++
                    }
                    if (prevHits > sampleW * 0.20f) return y
                }
                y--
            }
            return sampleH - 1
        }

        val topS = findTopEdge()
        val bottomS = findBottomEdge().coerceAtLeast(topS + 10)

        fun findLeftEdge(): Int {
            val limit = (sampleW * 0.42f).toInt()
            val span = (bottomS - topS + 1).coerceAtLeast(1)
            var x = 1
            while (x < limit) {
                var hits = 0
                for (y in topS..bottomS) {
                    if (grad[y * sampleW + x] > gradThreshold ||
                        kotlin.math.abs(luma[y * sampleW + x] - bgLuma) > lumaDiffThreshold
                    ) hits++
                }
                if (hits > span * 0.22f) {
                    var nextHits = 0
                    val nx = (x + 1).coerceAtMost(sampleW - 2)
                    for (y in topS..bottomS) {
                        if (grad[y * sampleW + nx] > gradThreshold ||
                            kotlin.math.abs(luma[y * sampleW + nx] - bgLuma) > lumaDiffThreshold
                        ) nextHits++
                    }
                    if (nextHits > span * 0.20f) return x
                }
                x++
            }
            return 0
        }

        fun findRightEdge(): Int {
            val limit = (sampleW * 0.58f).toInt()
            val span = (bottomS - topS + 1).coerceAtLeast(1)
            var x = sampleW - 2
            while (x > limit) {
                var hits = 0
                for (y in topS..bottomS) {
                    if (grad[y * sampleW + x] > gradThreshold ||
                        kotlin.math.abs(luma[y * sampleW + x] - bgLuma) > lumaDiffThreshold
                    ) hits++
                }
                if (hits > span * 0.22f) {
                    var prevHits = 0
                    val px = (x - 1).coerceAtLeast(1)
                    for (y in topS..bottomS) {
                        if (grad[y * sampleW + px] > gradThreshold ||
                            kotlin.math.abs(luma[y * sampleW + px] - bgLuma) > lumaDiffThreshold
                        ) prevHits++
                    }
                    if (prevHits > span * 0.20f) return x
                }
                x--
            }
            return sampleW - 1
        }

        val leftS = findLeftEdge()
        val rightS = findRightEdge().coerceAtLeast(leftS + 10)

        val normLeft = (leftS.toFloat() / sampleW).coerceIn(0f, 0.45f)
        val normTop = (topS.toFloat() / sampleH).coerceIn(0f, 0.45f)
        val normRight = ((rightS + 1).toFloat() / sampleW).coerceIn(0.55f, 1f)
        val normBottom = ((bottomS + 1).toFloat() / sampleH).coerceIn(0.55f, 1f)

        // Margen mínimo del 0.8% para encuadrar el documento sin dejar franjas gruesas
        val padX = (w * 0.008f).toInt()
        val padY = (h * 0.008f).toInt()

        val cropLeft = ((w * normLeft).toInt() - padX).coerceIn(0, w - 2)
        val cropTop = ((h * normTop).toInt() - padY).coerceIn(0, h - 2)
        val cropRight = ((w * normRight).toInt() + padX).coerceIn(cropLeft + 1, w)
        val cropBottom = ((h * normBottom).toInt() + padY).coerceIn(cropTop + 1, h)

        val cropW = cropRight - cropLeft
        val cropH = cropBottom - cropTop

        val origArea = (w * h).toFloat()
        val croppedArea = (cropW * cropH).toFloat()
        val ratio = croppedArea / origArea.coerceAtLeast(1f)
        if (ratio !in 0.20f..0.985f) {
            return bitmap
        }

        val rectCropped = Bitmap.createBitmap(bitmap, cropLeft, cropTop, cropW, cropH)
        return deskewAndRectifyQuad(rectCropped)
    }

    /**
     * Estima las 4 esquinas del documento dentro del recuadro y endereza/encuadra
     * con transformación perspectiva cuando hay inclinación o trapecio visible.
     */
    private fun deskewAndRectifyQuad(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w < 120 || h < 120) return source

        val sampleW = 140
        val sampleH = (sampleW * (h.toFloat() / w.toFloat())).toInt().coerceAtLeast(100)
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

        // Busca el primer píxel de contenido/borde desde cada esquina hacia el centro
        fun firstHitFrom(startX: Int, startY: Int, dx: Float, dy: Float): PointF {
            var x = startX.toFloat()
            var y = startY.toFloat()
            val maxSteps = kotlin.math.hypot(sampleW.toDouble(), sampleH.toDouble()).toInt() / 2
            var prev = luma[(y.toInt().coerceIn(0, sampleH - 1)) * sampleW + (x.toInt().coerceIn(0, sampleW - 1))]
            for (step in 0 until maxSteps) {
                x += dx
                y += dy
                val ix = x.toInt()
                val iy = y.toInt()
                if (ix !in 1 until sampleW - 1 || iy !in 1 until sampleH - 1) break
                val cur = luma[iy * sampleW + ix]
                if (kotlin.math.abs(cur - prev) > 18f) {
                    return PointF(
                        (ix.toFloat() / sampleW).coerceIn(0f, 0.25f),
                        (iy.toFloat() / sampleH).coerceIn(0f, 0.25f)
                    )
                }
                prev = cur
            }
            return PointF(0f, 0f)
        }

        val tlN = firstHitFrom(0, 0, 1f, 0.85f)
        val trN = firstHitFrom(sampleW - 1, 0, -1f, 0.85f)
        val blN = firstHitFrom(0, sampleH - 1, 1f, -0.85f)
        val brN = firstHitFrom(sampleW - 1, sampleH - 1, -1f, -0.85f)

        val tl = PointF(tlN.x * w, tlN.y * h)
        val tr = PointF(w - trN.x * w, trN.y * h)
        val bl = PointF(blN.x * w, h - blN.y * h)
        val br = PointF(w - brN.x * w, h - brN.y * h)

        val topWidth = kotlin.math.hypot((tr.x - tl.x).toDouble(), (tr.y - tl.y).toDouble()).toFloat()
        val bottomWidth = kotlin.math.hypot((br.x - bl.x).toDouble(), (br.y - bl.y).toDouble()).toFloat()
        val leftHeight = kotlin.math.hypot((bl.x - tl.x).toDouble(), (bl.y - tl.y).toDouble()).toFloat()
        val rightHeight = kotlin.math.hypot((br.x - tr.x).toDouble(), (br.y - tr.y).toDouble()).toFloat()

        val targetW = maxOf(topWidth, bottomWidth).toInt().coerceAtLeast(100)
        val targetH = maxOf(leftHeight, rightHeight).toInt().coerceAtLeast(100)

        // Si el cuadrilátero ya es prácticamente un rectángulo alineado, conserva el recorte directo
        val skewDelta = kotlin.math.abs(tl.y - tr.y) + kotlin.math.abs(bl.y - br.y) +
            kotlin.math.abs(tl.x - bl.x) + kotlin.math.abs(tr.x - br.x)
        if (skewDelta < (w + h) * 0.03f) {
            return source
        }

        val srcQuad = floatArrayOf(
            tl.x, tl.y,
            tr.x, tr.y,
            br.x, br.y,
            bl.x, bl.y
        )
        val dstQuad = floatArrayOf(
            0f, 0f,
            targetW.toFloat(), 0f,
            targetW.toFloat(), targetH.toFloat(),
            0f, targetH.toFloat()
        )
        val perspective = android.graphics.Matrix().apply {
            setPolyToPoly(srcQuad, 0, dstQuad, 0, 4)
        }

        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, perspective, paint)
        source.recycle()
        return out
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
