package com.mobiledevpro.scanner.home.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.mobiledevpro.scanner.home.domain.model.DocumentQuad
import com.mobiledevpro.scanner.home.domain.model.GalleryPageDraft
import com.mobiledevpro.scanner.home.domain.model.NormalizedPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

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

    suspend fun loadPreviewBitmap(uri: Uri, maxDimension: Int = 1280): Bitmap? =
        withContext(Dispatchers.IO) {
            decodeUriSafely(uri, maxDimension = maxDimension)
        }

    suspend fun detectDocumentQuad(uri: Uri): DocumentQuad =
        withContext(Dispatchers.IO) {
            val bitmap = decodeUriSafely(uri, maxDimension = 720) ?: return@withContext DocumentQuad.DefaultInset
            try {
                detectQuadFromBitmap(bitmap)
            } finally {
                bitmap.recycle()
            }
        }

    suspend fun createPdfFromUris(
        uris: List<Uri>,
        customTitle: String? = null
    ): GeneratedPdfResult = withContext(Dispatchers.IO) {
        require(uris.isNotEmpty()) { "No hay páginas para armar el PDF" }
        val drafts = uris.map { uri ->
            val quad = detectDocumentQuad(uri)
            GalleryPageDraft(uri = uri, quad = quad, rotationDegrees = 0)
        }
        createPdfFromDrafts(drafts = drafts, customTitle = customTitle)
    }

    suspend fun createPdfFromDrafts(
        drafts: List<GalleryPageDraft>,
        customTitle: String? = null
    ): GeneratedPdfResult = withContext(Dispatchers.IO) {
        require(drafts.isNotEmpty()) { "No hay páginas para armar el PDF" }

        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val title = customTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Escaneo_${now.toString().takeLast(6)}"

        val outFile = File(docsDir, "$id.pdf")
        val pdfDocument = PdfDocument()
        var validPages = 0

        try {
            drafts.forEach { draft ->
                val rawBitmap = decodeUriSafely(draft.uri, maxDimension = 2000) ?: return@forEach
                val rectified = rectifyPerspective(
                    source = rawBitmap,
                    quad = draft.quad,
                    rotationDegrees = draft.rotationDegrees
                )
                if (rectified !== rawBitmap) {
                    rawBitmap.recycle()
                }
                val enhanced = enhanceDocumentReadability(rectified)
                if (enhanced !== rectified) {
                    rectified.recycle()
                }

                try {
                    val pageWidth = 1240
                    val aspect = enhanced.height.toFloat() / enhanced.width.coerceAtLeast(1).toFloat()
                    val pageHeight = (pageWidth * aspect).toInt().coerceIn(760, 2300)

                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, validPages + 1).create()
                    val page = pdfDocument.startPage(pageInfo)
                    drawBitmapCentered(page.canvas, enhanced, pageWidth, pageHeight)
                    pdfDocument.finishPage(page)
                    validPages++
                } finally {
                    enhanced.recycle()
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
        val matrix = Matrix()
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
     * Realce limpio tipo escáner para mejorar contraste de texto/tinta sobre papel.
     */
    private fun enhanceDocumentReadability(source: Bitmap): Bitmap {
        val enhanced = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(enhanced)

        val contrast = 1.22f
        val brightness = 8f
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
        canvas.drawBitmap(source, 0f, 0f, paint)
        return enhanced
    }

    /**
     * Transformación proyectiva de 4 puntos (homografía) desde el cuadrilátero detectado o
     * ajustado por el usuario hacia un rectángulo ortogonal con compensación de escorzo.
     */
    private fun rectifyPerspective(
        source: Bitmap,
        quad: DocumentQuad,
        rotationDegrees: Int = 0
    ): Bitmap {
        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        val orientedSource: Bitmap = if (normalizedRotation == 0) {
            source
        } else {
            val rotMatrix = Matrix().apply {
                postRotate(normalizedRotation.toFloat())
            }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, rotMatrix, true)
        }

        val w = orientedSource.width
        val h = orientedSource.height
        if (w < 64 || h < 64) return orientedSource

        val safeQuad = if (quad.isConvex() && quad.area() >= 0.03f) quad else DocumentQuad.Full
        if (safeQuad.isNearlyFull(tolerance = 0.01f)) {
            return orientedSource
        }

        val tl = PointF(safeQuad.topLeft.x * w, safeQuad.topLeft.y * h)
        val tr = PointF(safeQuad.topRight.x * w, safeQuad.topRight.y * h)
        val br = PointF(safeQuad.bottomRight.x * w, safeQuad.bottomRight.y * h)
        val bl = PointF(safeQuad.bottomLeft.x * w, safeQuad.bottomLeft.y * h)

        val topWidth = hypot((tr.x - tl.x).toDouble(), (tr.y - tl.y).toDouble()).toFloat()
        val bottomWidth = hypot((br.x - bl.x).toDouble(), (br.y - bl.y).toDouble()).toFloat()
        val leftHeight = hypot((bl.x - tl.x).toDouble(), (bl.y - tl.y).toDouble()).toFloat()
        val rightHeight = hypot((br.x - tr.x).toDouble(), (br.y - tr.y).toDouble()).toFloat()

        var targetW = max(topWidth, bottomWidth).coerceAtLeast(120f)
        var targetH = max(leftHeight, rightHeight).coerceAtLeast(120f)

        // Compensa el acortamiento visual (escorzo) cuando la cámara estaba inclinada
        val horizRatio = max(topWidth, bottomWidth) / min(topWidth, bottomWidth).coerceAtLeast(1f)
        val vertRatio = max(leftHeight, rightHeight) / min(leftHeight, rightHeight).coerceAtLeast(1f)
        if (horizRatio > 1.06f && horizRatio >= vertRatio) {
            val boost = (1f + (horizRatio - 1f) * 0.55f).coerceIn(1f, 1.38f)
            targetH *= boost
        } else if (vertRatio > 1.06f) {
            val boost = (1f + (vertRatio - 1f) * 0.55f).coerceIn(1f, 1.38f)
            targetW *= boost
        }

        // Limita dimensión máxima para evitar OOM en recortes muy amplificados
        val maxSide = max(targetW, targetH)
        if (maxSide > 2200f) {
            val down = 2200f / maxSide
            targetW *= down
            targetH *= down
        }

        val outW = targetW.toInt().coerceAtLeast(120)
        val outH = targetH.toInt().coerceAtLeast(120)

        val srcQuad = floatArrayOf(
            tl.x, tl.y,
            tr.x, tr.y,
            br.x, br.y,
            bl.x, bl.y
        )
        val dstQuad = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )

        val perspective = Matrix()
        val mapped = perspective.setPolyToPoly(srcQuad, 0, dstQuad, 0, 4)
        if (!mapped) {
            return orientedSource
        }

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(orientedSource, perspective, paint)
        if (orientedSource !== source) {
            orientedSource.recycle()
        }
        return out
    }

    /**
     * Detecta el cuadrilátero (4 esquinas) del documento en una imagen de galería:
     * 1. Gradiente Sobel multicanal (R, G, B) + contraste respecto al fondo perimetral.
     * 2. Cierre morfológico + componente conectado principal para aislar la hoja/tarjeta.
     * 3. Ajuste RANSAC de las 4 rectas de borde (superior, inferior, izquierda, derecha)
     *    e intersección de sus 4 vértices para obtener las esquinas reales con perspectiva.
     */
    private fun detectQuadFromBitmap(bitmap: Bitmap): DocumentQuad {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 120 || h < 120) return DocumentQuad.DefaultInset

        val sampleW = 240
        val sampleH = (sampleW * (h.toFloat() / w.toFloat())).toInt().coerceIn(140, 360)
        val small = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)

        val size = sampleW * sampleH
        val rArr = FloatArray(size)
        val gArr = FloatArray(size)
        val bArr = FloatArray(size)
        val luma = FloatArray(size)
        val sat = FloatArray(size)
        val pixels = IntArray(size)
        small.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        small.recycle()

        for (i in 0 until size) {
            val p = pixels[i]
            val r = ((p ushr 16) and 0xFF).toFloat()
            val g = ((p ushr 8) and 0xFF).toFloat()
            val b = (p and 0xFF).toFloat()
            rArr[i] = r
            gArr[i] = g
            bArr[i] = b
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
            sat[i] = maxOf(r, g, b) - minOf(r, g, b)
        }

        // Gradiente Sobel multicanal para detectar bordes cromáticos y de luminancia
        val grad = FloatArray(size)
        var gradSum = 0.0
        var gradSamples = 0
        for (y in 1 until sampleH - 1) {
            val rowOff = y * sampleW
            for (x in 1 until sampleW - 1) {
                val idx = rowOff + x
                val gR = sobelAt(rArr, sampleW, rowOff, x)
                val gG = sobelAt(gArr, sampleW, rowOff, x)
                val gB = sobelAt(bArr, sampleW, rowOff, x)
                val mag = maxOf(gR, gG, gB)
                grad[idx] = mag
                gradSum += mag
                gradSamples++
            }
        }
        val meanGrad = (gradSum / gradSamples.coerceAtLeast(1)).toFloat()
        val gradThreshold = maxOf(meanGrad * 1.45f, 18f)

        // Estima color de fondo mediante mediana del anillo perimetral de 4 px
        val borderR = ArrayList<Float>(sampleW * 8 + sampleH * 8)
        val borderG = ArrayList<Float>(sampleW * 8 + sampleH * 8)
        val borderB = ArrayList<Float>(sampleW * 8 + sampleH * 8)
        val borderL = ArrayList<Float>(sampleW * 8 + sampleH * 8)
        for (b in 0 until 4) {
            for (x in 0 until sampleW) {
                val t = b * sampleW + x
                val bt = (sampleH - 1 - b) * sampleW + x
                borderR.add(rArr[t]); borderR.add(rArr[bt])
                borderG.add(gArr[t]); borderG.add(gArr[bt])
                borderB.add(bArr[t]); borderB.add(bArr[bt])
                borderL.add(luma[t]); borderL.add(luma[bt])
            }
            for (y in 4 until sampleH - 4) {
                val l = y * sampleW + b
                val r = y * sampleW + (sampleW - 1 - b)
                borderR.add(rArr[l]); borderR.add(rArr[r])
                borderG.add(gArr[l]); borderG.add(gArr[r])
                borderB.add(bArr[l]); borderB.add(bArr[r])
                borderL.add(luma[l]); borderL.add(luma[r])
            }
        }
        borderR.sort(); borderG.sort(); borderB.sort(); borderL.sort()
        val bgR = borderR[borderR.size / 2]
        val bgG = borderG[borderG.size / 2]
        val bgB = borderB[borderB.size / 2]
        val bgLuma = borderL[borderL.size / 2]

        // Máscara binaria de documento
        val rawMask = BooleanArray(size)
        for (y in 2 until sampleH - 2) {
            val rowOff = y * sampleW
            for (x in 2 until sampleW - 2) {
                val idx = rowOff + x
                val dr = rArr[idx] - bgR
                val dg = gArr[idx] - bgG
                val db = bArr[idx] - bgB
                val colorDist = sqrt((dr * dr + dg * dg + db * db).toDouble()).toFloat()
                val lDiff = abs(luma[idx] - bgLuma)
                val isLightSheet = luma[idx] > bgLuma + 18f && sat[idx] < 55f
                rawMask[idx] = colorDist > 28f || lDiff > 22f || isLightSheet || grad[idx] > gradThreshold * 1.15f
            }
        }

        // Cierre morfológico 3x3 (dilatación + erosión) para unir bordes discontinuos
        val dilated = morphOp(rawMask, sampleW, sampleH, dilate = true)
        val closed = morphOp(dilated, sampleW, sampleH, dilate = false)

        // Componente conectado más grande (el cuerpo del documento)
        val docMask = extractLargestComponent(closed, sampleW, sampleH)
        var docPixels = 0
        for (v in docMask) if (v) docPixels++
        val docCoverage = docPixels.toFloat() / size.toFloat()

        // Si el documento ya ocupa casi todo el encuadre sin margen de fondo, devuelve recuadro completo
        if (docCoverage > 0.93f) {
            return DocumentQuad.Full
        }
        if (docCoverage < 0.12f) {
            return DocumentQuad.DefaultInset
        }

        // Obtiene caja envolvente del componente principal
        var minX = sampleW
        var maxX = 0
        var minY = sampleH
        var maxY = 0
        for (y in 2 until sampleH - 2) {
            val rowOff = y * sampleW
            for (x in 2 until sampleW - 2) {
                if (docMask[rowOff + x]) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX - minX < 24 || maxY - minY < 24) {
            return DocumentQuad.DefaultInset
        }

        // Recolecta puntos de contorno sobre las 4 caras del documento
        val spanX = maxX - minX
        val spanY = maxY - minY
        val trimX = (spanX * 0.08f).toInt()
        val trimY = (spanY * 0.08f).toInt()

        val topPts = ArrayList<PointF>()
        val botPts = ArrayList<PointF>()
        for (x in (minX + trimX)..(maxX - trimX)) {
            for (y in max(2, minY - 4)..min(sampleH - 3, minY + (spanY * 0.35f).toInt())) {
                if (docMask[y * sampleW + x]) {
                    topPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
            for (y in min(sampleH - 3, maxY + 4) downTo max(2, maxY - (spanY * 0.35f).toInt())) {
                if (docMask[y * sampleW + x]) {
                    botPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
        }

        val leftPts = ArrayList<PointF>()
        val rightPts = ArrayList<PointF>()
        for (y in (minY + trimY)..(maxY - trimY)) {
            for (x in max(2, minX - 4)..min(sampleW - 3, minX + (spanX * 0.35f).toInt())) {
                if (docMask[y * sampleW + x]) {
                    leftPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
            for (x in min(sampleW - 3, maxX + 4) downTo max(2, maxX - (spanX * 0.35f).toInt())) {
                if (docMask[y * sampleW + x]) {
                    rightPts.add(PointF(x.toFloat(), y.toFloat()))
                    break
                }
            }
        }

        val topLine = fitLineRansac(topPts, horizontal = true)
            ?: Line2D(0f, 1f, -minY.toFloat())
        val botLine = fitLineRansac(botPts, horizontal = true)
            ?: Line2D(0f, 1f, -maxY.toFloat())
        val leftLine = fitLineRansac(leftPts, horizontal = false)
            ?: Line2D(1f, 0f, -minX.toFloat())
        val rightLine = fitLineRansac(rightPts, horizontal = false)
            ?: Line2D(1f, 0f, -maxX.toFloat())

        val tlRaw = intersectLines(topLine, leftLine) ?: PointF(minX.toFloat(), minY.toFloat())
        val trRaw = intersectLines(topLine, rightLine) ?: PointF(maxX.toFloat(), minY.toFloat())
        val brRaw = intersectLines(botLine, rightLine) ?: PointF(maxX.toFloat(), maxY.toFloat())
        val blRaw = intersectLines(botLine, leftLine) ?: PointF(minX.toFloat(), maxY.toFloat())

        // Pequeño respiro del 0.8% hacia afuera para no cortar el borde del papel
        val cx = (tlRaw.x + trRaw.x + brRaw.x + blRaw.x) * 0.25f
        val cy = (tlRaw.y + trRaw.y + brRaw.y + blRaw.y) * 0.25f

        fun expandAndNormalize(p: PointF): NormalizedPoint {
            val ex = cx + (p.x - cx) * 1.016f
            val ey = cy + (p.y - cy) * 1.016f
            return NormalizedPoint(
                x = (ex / sampleW.toFloat()).coerceIn(0f, 1f),
                y = (ey / sampleH.toFloat()).coerceIn(0f, 1f)
            )
        }

        val candidate = DocumentQuad(
            topLeft = expandAndNormalize(tlRaw),
            topRight = expandAndNormalize(trRaw),
            bottomRight = expandAndNormalize(brRaw),
            bottomLeft = expandAndNormalize(blRaw)
        )

        if (!candidate.isConvex() || candidate.area() !in 0.12f..0.99f) {
            return DocumentQuad.DefaultInset
        }
        return candidate
    }

    private fun sobelAt(channel: FloatArray, width: Int, rowOff: Int, x: Int): Float {
        val gx = -channel[rowOff - width + x - 1] + channel[rowOff - width + x + 1] -
            2f * channel[rowOff + x - 1] + 2f * channel[rowOff + x + 1] -
            channel[rowOff + width + x - 1] + channel[rowOff + width + x + 1]
        val gy = -channel[rowOff - width + x - 1] - 2f * channel[rowOff - width + x] - channel[rowOff - width + x + 1] +
            channel[rowOff + width + x - 1] + 2f * channel[rowOff + width + x] + channel[rowOff + width + x + 1]
        return hypot(gx.toDouble(), gy.toDouble()).toFloat()
    }

    private fun morphOp(mask: BooleanArray, w: Int, h: Int, dilate: Boolean): BooleanArray {
        val out = BooleanArray(w * h)
        for (y in 1 until h - 1) {
            val rowOff = y * w
            for (x in 1 until w - 1) {
                var hit = !dilate
                loop@ for (dy in -1..1) {
                    val r = (y + dy) * w
                    for (dx in -1..1) {
                        val v = mask[r + x + dx]
                        if (dilate && v) {
                            hit = true
                            break@loop
                        }
                        if (!dilate && !v) {
                            hit = false
                            break@loop
                        }
                    }
                }
                out[rowOff + x] = hit
            }
        }
        return out
    }

    private fun extractLargestComponent(mask: BooleanArray, w: Int, h: Int): BooleanArray {
        val visited = BooleanArray(w * h)
        var bestComponent = IntArray(0)
        val queue = ArrayDeque<Int>()

        for (y in 2 until h - 2) {
            for (x in 2 until w - 2) {
                val start = y * w + x
                if (!mask[start] || visited[start]) continue
                visited[start] = true
                queue.clear()
                queue.add(start)
                val comp = ArrayList<Int>(512)
                while (queue.isNotEmpty()) {
                    val cur = queue.removeFirst()
                    comp.add(cur)
                    val cx = cur % w
                    val cy = cur / w
                    if (cx > 1 && mask[cur - 1] && !visited[cur - 1]) {
                        visited[cur - 1] = true; queue.add(cur - 1)
                    }
                    if (cx < w - 2 && mask[cur + 1] && !visited[cur + 1]) {
                        visited[cur + 1] = true; queue.add(cur + 1)
                    }
                    if (cy > 1 && mask[cur - w] && !visited[cur - w]) {
                        visited[cur - w] = true; queue.add(cur - w)
                    }
                    if (cy < h - 2 && mask[cur + w] && !visited[cur + w]) {
                        visited[cur + w] = true; queue.add(cur + w)
                    }
                }
                if (comp.size > bestComponent.size) {
                    bestComponent = comp.toIntArray()
                }
            }
        }

        val out = BooleanArray(w * h)
        for (idx in bestComponent) {
            out[idx] = true
        }
        return out
    }

    private data class Line2D(val a: Float, val b: Float, val c: Float)

    /**
     * Ajusta una recta 2D (a*x + b*y + c = 0) con RANSAC determinista + mínimos cuadrados sobre inliers.
     */
    private fun fitLineRansac(points: List<PointF>, horizontal: Boolean): Line2D? {
        if (points.size < 6) return null
        val n = points.size
        var bestInliers = emptyList<PointF>()
        val distThresh = 2.4f

        val step = max(1, n / 18)
        var i = 0
        while (i < n - 2) {
            var j = i + max(3, n / 4)
            while (j < n) {
                val p1 = points[i]
                val p2 = points[j]
                val dx = p2.x - p1.x
                val dy = p2.y - p1.y
                val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                if (len > 8f) {
                    val a = -dy / len
                    val b = dx / len
                    val c = -(a * p1.x + b * p1.y)
                    val inliers = ArrayList<PointF>(n)
                    for (p in points) {
                        if (abs(a * p.x + b * p.y + c) <= distThresh) {
                            inliers.add(p)
                        }
                    }
                    if (inliers.size > bestInliers.size) {
                        bestInliers = inliers
                    }
                }
                j += step
            }
            i += step
        }

        val fitPts = if (bestInliers.size >= 5) bestInliers else points
        return if (horizontal) {
            // y = m*x + b0 -> m*x - y + b0 = 0
            var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0
            for (p in fitPts) {
                sx += p.x; sy += p.y; sxx += p.x * p.x; sxy += p.x * p.y
            }
            val k = fitPts.size.toDouble()
            val denom = k * sxx - sx * sx
            if (abs(denom) < 1e-4) {
                Line2D(0f, 1f, -(sy / k).toFloat())
            } else {
                val m = ((k * sxy - sx * sy) / denom).toFloat()
                val b0 = ((sy - m * sx) / k).toFloat()
                Line2D(m, -1f, b0)
            }
        } else {
            // x = m*y + b0 -> -x + m*y + b0 = 0
            var sx = 0.0; var sy = 0.0; var syy = 0.0; var sxy = 0.0
            for (p in fitPts) {
                sx += p.x; sy += p.y; syy += p.y * p.y; sxy += p.x * p.y
            }
            val k = fitPts.size.toDouble()
            val denom = k * syy - sy * sy
            if (abs(denom) < 1e-4) {
                Line2D(1f, 0f, -(sx / k).toFloat())
            } else {
                val m = ((k * sxy - sx * sy) / denom).toFloat()
                val b0 = ((sx - m * sy) / k).toFloat()
                Line2D(-1f, m, b0)
            }
        }
    }

    private fun intersectLines(l1: Line2D, l2: Line2D): PointF? {
        val det = l1.a * l2.b - l2.a * l1.b
        if (abs(det) < 1e-5f) return null
        val x = (l1.b * l2.c - l2.b * l1.c) / det
        val y = (l2.a * l1.c - l1.a * l2.c) / det
        return PointF(x, y)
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

            val bitmap = enhanceDocumentReadability(rawThumb)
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
