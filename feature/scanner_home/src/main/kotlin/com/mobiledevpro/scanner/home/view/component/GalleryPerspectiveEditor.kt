package com.mobiledevpro.scanner.home.view.component

import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mobiledevpro.scanner.home.domain.model.DocumentQuad
import com.mobiledevpro.scanner.home.domain.model.GalleryPageDraft
import com.mobiledevpro.scanner.home.domain.model.NormalizedPoint
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun GalleryPerspectiveEditor(
    drafts: List<GalleryPageDraft>,
    activeIndex: Int,
    loadPreviewBitmap: suspend (Uri) -> Bitmap?,
    onSelectPage: (Int) -> Unit,
    onQuadChanged: (DocumentQuad) -> Unit,
    onResetAuto: () -> Unit,
    onSetFull: () -> Unit,
    onRotateClockwise: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onCancel)

    val activeDraft = drafts.getOrNull(activeIndex) ?: return
    var baseBitmap by remember(activeDraft.uri) { mutableStateOf<Bitmap?>(null) }
    var isLoadingBitmap by remember(activeDraft.uri) { mutableStateOf(true) }

    LaunchedEffect(activeDraft.uri) {
        isLoadingBitmap = true
        baseBitmap = loadPreviewBitmap(activeDraft.uri)
        isLoadingBitmap = false
    }

    val rotatedBitmap = remember(baseBitmap, activeDraft.rotationDegrees) {
        val bmp = baseBitmap ?: return@remember null
        val deg = ((activeDraft.rotationDegrees % 360) + 360) % 360
        if (deg == 0) {
            bmp
        } else {
            val matrix = Matrix().apply { postRotate(deg.toFloat()) }
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        }
    }

    val imageBitmap = remember(rotatedBitmap) {
        rotatedBitmap?.asImageBitmap()
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = Color(0xFF0B1118),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Barra superior
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onCancel) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancelar ajuste",
                        tint = Color.White
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ajustar perspectiva",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Text(
                        text = if (drafts.size > 1) {
                            "Página ${activeIndex + 1} de ${drafts.size} · Arrastra las 4 esquinas"
                        } else {
                            "Arrastra las 4 esquinas sobre los bordes de la hoja"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }

                Button(
                    onClick = onConfirm,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Crear PDF",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            // Selector de páginas si hay varias imágenes
            if (drafts.size > 1) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(drafts.size) { index ->
                        FilterChip(
                            selected = index == activeIndex,
                            onClick = { onSelectPage(index) },
                            label = { Text("Pág. ${index + 1}") }
                        )
                    }
                }
            }

            // Lienzo interactivo con las 4 esquinas arrastrables + lupa de precisión
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isLoadingBitmap || imageBitmap == null) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                } else {
                    val density = LocalDensity.current
                    val canvasWidthPx = with(density) { maxWidth.toPx() }
                    val canvasHeightPx = with(density) { maxHeight.toPx() }
                    val touchRadiusPx = with(density) { 44.dp.toPx() }
                    val handleRadiusPx = with(density) { 12.dp.toPx() }
                    val strokeWidthPx = with(density) { 2.5.dp.toPx() }
                    val gridStrokePx = with(density) { 1.dp.toPx() }

                    val imgW = imageBitmap.width.toFloat().coerceAtLeast(1f)
                    val imgH = imageBitmap.height.toFloat().coerceAtLeast(1f)
                    val scale = min(canvasWidthPx / imgW, canvasHeightPx / imgH)
                    val drawW = imgW * scale
                    val drawH = imgH * scale
                    val offsetX = (canvasWidthPx - drawW) * 0.5f
                    val offsetY = (canvasHeightPx - drawH) * 0.5f

                    var draggingCorner by remember { mutableIntStateOf(-1) }
                    val latestQuad by rememberUpdatedState(activeDraft.quad)
                    val latestOnQuadChanged by rememberUpdatedState(onQuadChanged)

                    val accentColor = MaterialTheme.colorScheme.primary

                    Box(modifier = Modifier.fillMaxSize()) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(offsetX, offsetY, drawW, drawH) {
                                    detectDragGestures(
                                        onDragStart = { startPos ->
                                            val q = latestQuad
                                            val cornersPx = q.points.map { pt ->
                                                Offset(
                                                    x = offsetX + pt.x * drawW,
                                                    y = offsetY + pt.y * drawH
                                                )
                                            }
                                            var nearestIdx = -1
                                            var nearestDist = Float.MAX_VALUE
                                            cornersPx.forEachIndexed { idx, c ->
                                                val d = hypot(
                                                    (startPos.x - c.x).toDouble(),
                                                    (startPos.y - c.y).toDouble()
                                                ).toFloat()
                                                if (d < nearestDist && d <= touchRadiusPx) {
                                                    nearestDist = d
                                                    nearestIdx = idx
                                                }
                                            }
                                            draggingCorner = nearestIdx
                                        },
                                        onDrag = { change, dragAmount ->
                                            if (draggingCorner in 0..3) {
                                                change.consume()
                                                val currentPt = latestQuad.points[draggingCorner]
                                                val nextNorm = NormalizedPoint(
                                                    x = (currentPt.x + dragAmount.x / drawW.coerceAtLeast(1f)).coerceIn(0f, 1f),
                                                    y = (currentPt.y + dragAmount.y / drawH.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                                )
                                                val candidate = latestQuad.withCorner(draggingCorner, nextNorm)
                                                if (candidate.isConvex() && candidate.area() >= 0.03f) {
                                                    latestOnQuadChanged(candidate)
                                                }
                                            }
                                        },
                                        onDragEnd = { draggingCorner = -1 },
                                        onDragCancel = { draggingCorner = -1 }
                                    )
                                }
                        ) {
                            // Imagen ajustada al contenedor
                            drawImage(
                                image = imageBitmap,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(imageBitmap.width, imageBitmap.height),
                                dstOffset = IntOffset(offsetX.roundToInt(), offsetY.roundToInt()),
                                dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt())
                            )

                            val q = activeDraft.quad
                            val tl = Offset(offsetX + q.topLeft.x * drawW, offsetY + q.topLeft.y * drawH)
                            val tr = Offset(offsetX + q.topRight.x * drawW, offsetY + q.topRight.y * drawH)
                            val br = Offset(offsetX + q.bottomRight.x * drawW, offsetY + q.bottomRight.y * drawH)
                            val bl = Offset(offsetX + q.bottomLeft.x * drawW, offsetY + q.bottomLeft.y * drawH)

                            // Sombreado fuera del cuadrilátero seleccionado
                            val overlayPath = Path().apply {
                                fillType = PathFillType.EvenOdd
                                addRect(Rect(offsetX, offsetY, offsetX + drawW, offsetY + drawH))
                                moveTo(tl.x, tl.y)
                                lineTo(tr.x, tr.y)
                                lineTo(br.x, br.y)
                                lineTo(bl.x, bl.y)
                                close()
                            }
                            drawPath(
                                path = overlayPath,
                                color = Color.Black.copy(alpha = 0.52f)
                            )

                            // Malla interna 3x3 para alinear renglones y bordes rectos
                            for (step in 1..2) {
                                val t = step / 3f
                                val topMid = Offset(tl.x + (tr.x - tl.x) * t, tl.y + (tr.y - tl.y) * t)
                                val botMid = Offset(bl.x + (br.x - bl.x) * t, bl.y + (br.y - bl.y) * t)
                                drawLine(
                                    color = Color.White.copy(alpha = 0.35f),
                                    start = topMid,
                                    end = botMid,
                                    strokeWidth = gridStrokePx
                                )

                                val leftMid = Offset(tl.x + (bl.x - tl.x) * t, tl.y + (bl.y - tl.y) * t)
                                val rightMid = Offset(tr.x + (br.x - tr.x) * t, tr.y + (br.y - tr.y) * t)
                                drawLine(
                                    color = Color.White.copy(alpha = 0.35f),
                                    start = leftMid,
                                    end = rightMid,
                                    strokeWidth = gridStrokePx
                                )
                            }

                            // Contorno del documento
                            val quadPath = Path().apply {
                                moveTo(tl.x, tl.y)
                                lineTo(tr.x, tr.y)
                                lineTo(br.x, br.y)
                                lineTo(bl.x, bl.y)
                                close()
                            }
                            drawPath(
                                path = quadPath,
                                color = accentColor,
                                style = Stroke(width = strokeWidthPx)
                            )

                            // Puntos arrastrables en las 4 esquinas
                            listOf(tl, tr, br, bl).forEachIndexed { idx, corner ->
                                val isActive = idx == draggingCorner
                                val r = if (isActive) handleRadiusPx * 1.28f else handleRadiusPx
                                drawCircle(
                                    color = accentColor.copy(alpha = 0.28f),
                                    radius = r * 1.55f,
                                    center = corner
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = r,
                                    center = corner
                                )
                                drawCircle(
                                    color = accentColor,
                                    radius = r * 0.62f,
                                    center = corner
                                )
                            }
                        }

                        // Lupa de precisión mientras se arrastra una esquina
                        if (draggingCorner in 0..3) {
                            val activePt = activeDraft.quad.points[draggingCorner]
                            val loupeAlignment = if (activePt.x < 0.5f && activePt.y < 0.35f) {
                                Alignment.TopEnd
                            } else {
                                Alignment.TopStart
                            }
                            Box(
                                modifier = Modifier
                                    .align(loupeAlignment)
                                    .padding(10.dp)
                                    .size(96.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black)
                                    .border(2.dp, accentColor, CircleShape)
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val patchRadius = (min(imageBitmap.width, imageBitmap.height) * 0.08f)
                                        .roundToInt()
                                        .coerceAtLeast(24)
                                    val centerPxX = (activePt.x * imageBitmap.width).roundToInt()
                                    val centerPxY = (activePt.y * imageBitmap.height).roundToInt()
                                    val srcLeft = (centerPxX - patchRadius).coerceIn(0, (imageBitmap.width - 1).coerceAtLeast(0))
                                    val srcTop = (centerPxY - patchRadius).coerceIn(0, (imageBitmap.height - 1).coerceAtLeast(0))
                                    val srcRight = (centerPxX + patchRadius).coerceIn(srcLeft + 1, imageBitmap.width)
                                    val srcBottom = (centerPxY + patchRadius).coerceIn(srcTop + 1, imageBitmap.height)

                                    drawImage(
                                        image = imageBitmap,
                                        srcOffset = IntOffset(srcLeft, srcTop),
                                        srcSize = IntSize(srcRight - srcLeft, srcBottom - srcTop),
                                        dstOffset = IntOffset.Zero,
                                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                                    )

                                    // Mira central en la lupa
                                    val c = Offset(size.width * 0.5f, size.height * 0.5f)
                                    val crossLen = size.width * 0.22f
                                    drawLine(
                                        color = accentColor,
                                        start = Offset(c.x - crossLen, c.y),
                                        end = Offset(c.x + crossLen, c.y),
                                        strokeWidth = 2.dp.toPx()
                                    )
                                    drawLine(
                                        color = accentColor,
                                        start = Offset(c.x, c.y - crossLen),
                                        end = Offset(c.x, c.y + crossLen),
                                        strokeWidth = 2.dp.toPx()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Barra inferior de herramientas rápidas
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF121A24))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onResetAuto,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoFixHigh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Auto", style = MaterialTheme.typography.labelLarge)
                }

                FilledTonalButton(
                    onClick = onSetFull,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CropFree,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Completa", style = MaterialTheme.typography.labelLarge)
                }

                FilledTonalButton(
                    onClick = onRotateClockwise,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RotateRight,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Rotar 90°", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
