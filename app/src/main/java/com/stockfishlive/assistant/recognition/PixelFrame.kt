package com.stockfishlive.assistant.recognition

import com.stockfishlive.assistant.model.BoardBounds
import kotlin.math.abs

/**
 * Pure Kotlin ARGB pixel frame abstraction so computer-vision modules run identically
 * on Android MediaProjection Bitmaps and JVM unit test images without Android framework coupling.
 */
class PixelFrame(
    val width: Int,
    val height: Int,
    val argb: IntArray
) {
    init {
        require(width > 0 && height > 0) { "Invalid frame dimensions ${width}x$height" }
        require(argb.size >= width * height) { "Pixel buffer too small" }
    }

    inline fun pixelAt(x: Int, y: Int): Int {
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        return argb[cy * width + cx]
    }

    inline fun luminanceAt(x: Int, y: Int): Int {
        val c = pixelAt(x, y)
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        return (77 * r + 150 * g + 29 * b) shr 8
    }

    /**
     * Computes a compact 64-value grayscale signature across the board bounds
     * for fast consecutive-frame change detection before running full recognition.
     */
    fun computeBoardDigest(bounds: BoardBounds): IntArray {
        val digest = IntArray(64)
        val sqW = bounds.squareWidth
        val sqH = bounds.squareHeight
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val cx = (bounds.left + (col + 0.5f) * sqW).toInt()
                val cy = (bounds.top + (row + 0.5f) * sqH).toInt()
                var sum = 0
                var count = 0
                val step = (sqW * 0.18f).toInt().coerceAtLeast(2)
                for (dy in -step..step step step) {
                    for (dx in -step..step step step) {
                        sum += luminanceAt(cx + dx, cy + dy)
                        count++
                    }
                }
                digest[row * 8 + col] = if (count > 0) sum / count else 0
            }
        }
        return digest
    }

    companion object {
        fun red(argb: Int): Int = (argb ushr 16) and 0xFF
        fun green(argb: Int): Int = (argb ushr 8) and 0xFF
        fun blue(argb: Int): Int = argb and 0xFF

        fun luminance(argb: Int): Int {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            return (77 * r + 150 * g + 29 * b) shr 8
        }

        fun colorDistance(c1: Int, c2: Int): Float {
            val dr = red(c1) - red(c2)
            val dg = green(c1) - green(c2)
            val db = blue(c1) - blue(c2)
            return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toFloat())
        }

        fun meanDigestDelta(a: IntArray, b: IntArray): Float {
            if (a.size != b.size || a.isEmpty()) return Float.MAX_VALUE
            var total = 0
            for (i in a.indices) {
                total += abs(a[i] - b[i])
            }
            return total.toFloat() / a.size
        }
    }
}
