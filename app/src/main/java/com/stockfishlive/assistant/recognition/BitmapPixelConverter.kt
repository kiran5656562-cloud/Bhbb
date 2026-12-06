package com.stockfishlive.assistant.recognition

import android.graphics.Bitmap
import android.media.Image
import java.nio.ByteBuffer

object BitmapPixelConverter {

    fun fromBitmap(bitmap: Bitmap): PixelFrame {
        val safeBitmap = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        val w = safeBitmap.width
        val h = safeBitmap.height
        val pixels = IntArray(w * h)
        safeBitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        if (safeBitmap !== bitmap) {
            safeBitmap.recycle()
        }
        return PixelFrame(w, h, pixels)
    }

    /**
     * Converts an ImageReader RGBA_8888 Image into an ARGB PixelFrame by copying row-by-row
     * from the ByteBuffer, safely handling hardware rowStride alignment without risking
     * BufferUnderflowException on the final row.
     */
    fun fromRgbaImage(image: Image, maxWidth: Int = 720): PixelFrame {
        val plane = image.planes[0]
        val buffer: ByteBuffer = plane.buffer.duplicate().apply { rewind() }
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val srcW = image.width
        val srcH = image.height

        val targetW = srcW.coerceAtMost(maxWidth).coerceAtLeast(1)
        val scale = targetW.toFloat() / srcW.coerceAtLeast(1)
        val targetH = (srcH * scale).toInt().coerceAtLeast(1)

        val outPixels = IntArray(targetW * targetH)
        val activeRowBytes = ((srcW - 1) * pixelStride + 4).coerceAtLeast(4)
        val rowBytes = ByteArray(activeRowBytes)

        if (targetW == srcW && targetH == srcH) {
            for (y in 0 until srcH) {
                val rowOffset = y * rowStride
                if (rowOffset + rowBytes.size > buffer.limit()) break
                buffer.position(rowOffset)
                buffer.get(rowBytes, 0, rowBytes.size)
                val outRow = y * targetW
                for (x in 0 until srcW) {
                    val bi = x * pixelStride
                    val r = rowBytes[bi].toInt() and 0xFF
                    val g = rowBytes[bi + 1].toInt() and 0xFF
                    val b = rowBytes[bi + 2].toInt() and 0xFF
                    val a = rowBytes[bi + 3].toInt() and 0xFF
                    outPixels[outRow + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        } else {
            for (ty in 0 until targetH) {
                val sy = ((ty.toFloat() / targetH) * srcH).toInt().coerceIn(0, srcH - 1)
                val rowOffset = sy * rowStride
                if (rowOffset + rowBytes.size > buffer.limit()) break
                buffer.position(rowOffset)
                buffer.get(rowBytes, 0, rowBytes.size)
                val outRow = ty * targetW
                for (tx in 0 until targetW) {
                    val sx = ((tx.toFloat() / targetW) * srcW).toInt().coerceIn(0, srcW - 1)
                    val bi = sx * pixelStride
                    val r = rowBytes[bi].toInt() and 0xFF
                    val g = rowBytes[bi + 1].toInt() and 0xFF
                    val b = rowBytes[bi + 2].toInt() and 0xFF
                    val a = rowBytes[bi + 3].toInt() and 0xFF
                    outPixels[outRow + tx] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }

        return PixelFrame(targetW, targetH, outPixels)
    }
}
