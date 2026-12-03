package com.mobiledevpro.scanner.home.domain.model

import android.net.Uri
import kotlin.math.abs

data class NormalizedPoint(
    val x: Float,
    val y: Float
) {
    fun clamped(): NormalizedPoint = NormalizedPoint(
        x = x.coerceIn(0f, 1f),
        y = y.coerceIn(0f, 1f)
    )

    fun rotate90Clockwise(): NormalizedPoint = NormalizedPoint(
        x = (1f - y).coerceIn(0f, 1f),
        y = x.coerceIn(0f, 1f)
    )
}

data class DocumentQuad(
    val topLeft: NormalizedPoint,
    val topRight: NormalizedPoint,
    val bottomRight: NormalizedPoint,
    val bottomLeft: NormalizedPoint
) {
    val points: List<NormalizedPoint>
        get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun withCorner(index: Int, point: NormalizedPoint): DocumentQuad {
        val c = point.clamped()
        return when (index) {
            0 -> copy(topLeft = c)
            1 -> copy(topRight = c)
            2 -> copy(bottomRight = c)
            3 -> copy(bottomLeft = c)
            else -> this
        }
    }

    fun isNearlyFull(tolerance: Float = 0.015f): Boolean =
        abs(topLeft.x) <= tolerance &&
            abs(topLeft.y) <= tolerance &&
            abs(topRight.x - 1f) <= tolerance &&
            abs(topRight.y) <= tolerance &&
            abs(bottomRight.x - 1f) <= tolerance &&
            abs(bottomRight.y - 1f) <= tolerance &&
            abs(bottomLeft.x) <= tolerance &&
            abs(bottomLeft.y - 1f) <= tolerance

    fun isConvex(): Boolean {
        val pts = points
        var sign = 0
        for (i in 0 until 4) {
            val p0 = pts[i]
            val p1 = pts[(i + 1) % 4]
            val p2 = pts[(i + 2) % 4]
            val dx1 = p1.x - p0.x
            val dy1 = p1.y - p0.y
            val dx2 = p2.x - p1.x
            val dy2 = p2.y - p1.y
            val cross = dx1 * dy2 - dy1 * dx2
            if (abs(cross) < 1e-5f) return false
            val currentSign = if (cross > 0f) 1 else -1
            if (sign == 0) {
                sign = currentSign
            } else if (sign != currentSign) {
                return false
            }
        }
        return true
    }

    fun area(): Float {
        val pts = points
        var sum = 0f
        for (i in 0 until 4) {
            val p0 = pts[i]
            val p1 = pts[(i + 1) % 4]
            sum += (p0.x * p1.y) - (p1.x * p0.y)
        }
        return abs(sum) * 0.5f
    }

    fun rotate90Clockwise(): DocumentQuad = DocumentQuad(
        topLeft = bottomLeft.rotate90Clockwise(),
        topRight = topLeft.rotate90Clockwise(),
        bottomRight = topRight.rotate90Clockwise(),
        bottomLeft = bottomRight.rotate90Clockwise()
    )

    companion object {
        val Full = DocumentQuad(
            topLeft = NormalizedPoint(0f, 0f),
            topRight = NormalizedPoint(1f, 0f),
            bottomRight = NormalizedPoint(1f, 1f),
            bottomLeft = NormalizedPoint(0f, 1f)
        )

        val DefaultInset = DocumentQuad(
            topLeft = NormalizedPoint(0.04f, 0.04f),
            topRight = NormalizedPoint(0.96f, 0.04f),
            bottomRight = NormalizedPoint(0.96f, 0.96f),
            bottomLeft = NormalizedPoint(0.04f, 0.96f)
        )
    }
}

data class GalleryPageDraft(
    val uri: Uri,
    val quad: DocumentQuad,
    val rotationDegrees: Int = 0
)
