package com.stockfishlive.assistant.recognition

import com.stockfishlive.assistant.model.BoardBounds
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SquareSample(
    val row: Int,
    val col: Int,
    val isLightSquareParity: Boolean,
    val expectedBackgroundColor: Int,
    val actualRimColor: Int,
    val isHighlighted: Boolean,
    val foregroundMask: BooleanArray,
    val maskSize: Int,
    val foregroundFraction: Float,
    val interiorMeanLuminance: Float,
    val interiorP75Luminance: Int,
    val interiorP25Luminance: Int,
    val maxLuminanceDiff: Int,
    val edgeStrength: Float,
    val centerBlobSpread: Float
)

object SquareAnalyzer {

    const val MASK_DIM = 24

    fun sampleSquareRimMedianColor(
        frame: PixelFrame,
        bounds: BoardBounds,
        row: Int,
        col: Int
    ): Int {
        val x0 = bounds.left + col * bounds.squareWidth
        val y0 = bounds.top + row * bounds.squareHeight
        val sqW = bounds.squareWidth
        val sqH = bounds.squareHeight

        val samples = mutableListOf<Int>()
        // Sample middle 44% of all 4 edges at 8% inset so coordinate labels in corners and
        // centered chess pieces are completely avoided.
        val insetX = sqW * 0.08f
        val insetY = sqH * 0.08f
        for (i in 0..4) {
            val t = 0.28f + i * 0.11f
            samples += frame.pixelAt((x0 + sqW * t).roundToInt(), (y0 + insetY).roundToInt())
            samples += frame.pixelAt((x0 + sqW * t).roundToInt(), (y0 + sqH - insetY).roundToInt())
            samples += frame.pixelAt((x0 + insetX).roundToInt(), (y0 + sqH * t).roundToInt())
            samples += frame.pixelAt((x0 + sqW - insetX).roundToInt(), (y0 + sqH * t).roundToInt())
        }
        return medianRgb(samples)
    }

    fun analyzeSquare(
        frame: PixelFrame,
        bounds: BoardBounds,
        row: Int,
        col: Int,
        lightParityColor: Int,
        darkParityColor: Int,
        lightParityIsEven: Boolean
    ): SquareSample {
        val isLight = ((row + col) % 2 == 0) == lightParityIsEven
        val expectedBg = if (isLight) lightParityColor else darkParityColor
        val rimColor = sampleSquareRimMedianColor(frame, bounds, row, col)
        val rimDistFromExpected = PixelFrame.colorDistance(rimColor, expectedBg)

        // Detect highlighted squares (yellow/green/blue last-move highlights) where rim differs
        // noticeably from the global parity median color.
        val isHighlighted = rimDistFromExpected > 28f
        val effectiveBg = if (isHighlighted) rimColor else expectedBg

        val x0 = bounds.left + col * bounds.squareWidth
        val y0 = bounds.top + row * bounds.squareHeight
        val sqW = bounds.squareWidth
        val sqH = bounds.squareHeight

        // Compute adaptive background noise tolerance from rim samples (handles wood grain texture)
        val noiseTol = estimateRimNoise(frame, x0, y0, sqW, sqH, effectiveBg)
        val fgThreshold = max(32f, noiseTol * 2.2f + 16f)

        val mask = BooleanArray(MASK_DIM * MASK_DIM)
        val interiorLums = mutableListOf<Int>()
        var fgCount = 0
        var edgeSum = 0f
        var edgeSamples = 0
        var distFromCenterSum = 0f
        var maxLumDiff = 0

        for (my in 0 until MASK_DIM) {
            val fy = 0.08f + (my + 0.5f) / MASK_DIM * 0.84f
            val py = (y0 + fy * sqH).roundToInt()

            for (mx in 0 until MASK_DIM) {
                val fx = 0.08f + (mx + 0.5f) / MASK_DIM * 0.84f
                val px = (x0 + fx * sqW).roundToInt()

                // Mask out outer coordinate-label corner zones on edge ranks/files
                if (isCoordinateCorner(row, col, fx, fy)) {
                    continue
                }

                val c = frame.pixelAt(px, py)
                val dist = PixelFrame.colorDistance(c, effectiveBg)
                val distGlobal = PixelFrame.colorDistance(c, expectedBg)
                val effectiveDist = if (isHighlighted) dist else min(dist, distGlobal)

                val lum = PixelFrame.luminance(c)
                val bgLum = PixelFrame.luminance(effectiveBg)
                val lumDiff = abs(lum - bgLum)
                if (lumDiff > maxLumDiff) maxLumDiff = lumDiff

                val isForeground = effectiveDist > fgThreshold || lumDiff > max(26, (noiseTol * 1.8f).toInt())
                if (isForeground) {
                    mask[my * MASK_DIM + mx] = true
                    fgCount++
                    val dx = (mx - MASK_DIM / 2f) / (MASK_DIM / 2f)
                    val dy = (my - MASK_DIM / 2f) / (MASK_DIM / 2f)
                    distFromCenterSum += kotlin.math.sqrt(dx * dx + dy * dy)
                }

                if (mx in 1 until MASK_DIM - 1 && my in 1 until MASK_DIM - 1) {
                    val gx = abs(frame.luminanceAt(px + 2, py) - frame.luminanceAt(px - 2, py))
                    val gy = abs(frame.luminanceAt(px, py + 2) - frame.luminanceAt(px, py - 2))
                    edgeSum += max(gx, gy)
                    edgeSamples++
                }
            }
        }

        val despeckled = despeckleMask(mask, MASK_DIM)
        val holeFilled = fillEnclosedInteriorHoles(despeckled, MASK_DIM)
        val filledMask = keepLargestConnectedComponent(holeFilled, MASK_DIM)

        var filledCount = 0
        for (i in filledMask.indices) {
            if (filledMask[i]) filledCount++
        }

        // Collect luminance of interior piece pixels (eroded by 1 cell to avoid dark outline bias)
        for (my in 1 until MASK_DIM - 1) {
            for (mx in 1 until MASK_DIM - 1) {
                val idx = my * MASK_DIM + mx
                if (filledMask[idx] &&
                    filledMask[idx - 1] &&
                    filledMask[idx + 1] &&
                    filledMask[idx - MASK_DIM] &&
                    filledMask[idx + MASK_DIM]
                ) {
                    val fx = 0.08f + (mx + 0.5f) / MASK_DIM * 0.84f
                    val fy = 0.08f + (my + 0.5f) / MASK_DIM * 0.84f
                    val px = (x0 + fx * sqW).roundToInt()
                    val py = (y0 + fy * sqH).roundToInt()
                    interiorLums += frame.luminanceAt(px, py)
                }
            }
        }

        // Fallback if piece is thin and erosion emptied interiorLums
        if (interiorLums.isEmpty() && filledCount > 0) {
            for (my in 0 until MASK_DIM) {
                for (mx in 0 until MASK_DIM) {
                    if (filledMask[my * MASK_DIM + mx]) {
                        val fx = 0.08f + (mx + 0.5f) / MASK_DIM * 0.84f
                        val fy = 0.08f + (my + 0.5f) / MASK_DIM * 0.84f
                        interiorLums += frame.luminanceAt(
                            (x0 + fx * sqW).roundToInt(),
                            (y0 + fy * sqH).roundToInt()
                        )
                    }
                }
            }
        }

        interiorLums.sort()
        val p25 = if (interiorLums.isNotEmpty()) interiorLums[interiorLums.size / 4] else 0
        val p75 = if (interiorLums.isNotEmpty()) interiorLums[(interiorLums.size * 3) / 4] else 0
        val meanLum = if (interiorLums.isNotEmpty()) interiorLums.average().toFloat() else 0f

        return SquareSample(
            row = row,
            col = col,
            isLightSquareParity = isLight,
            expectedBackgroundColor = effectiveBg,
            actualRimColor = rimColor,
            isHighlighted = isHighlighted,
            foregroundMask = filledMask,
            maskSize = MASK_DIM,
            foregroundFraction = filledCount.toFloat() / (MASK_DIM * MASK_DIM),
            interiorMeanLuminance = meanLum,
            interiorP75Luminance = p75,
            interiorP25Luminance = p25,
            maxLuminanceDiff = maxLumDiff,
            edgeStrength = if (edgeSamples > 0) edgeSum / edgeSamples else 0f,
            centerBlobSpread = if (fgCount > 0) distFromCenterSum / fgCount else 0f
        )
    }

    private fun fillEnclosedInteriorHoles(mask: BooleanArray, dim: Int): BooleanArray {
        val exterior = BooleanArray(mask.size)
        val queue = ArrayDeque<Int>()

        fun enqueueIfOpen(idx: Int) {
            if (!mask[idx] && !exterior[idx]) {
                exterior[idx] = true
                queue.addLast(idx)
            }
        }

        for (i in 0 until dim) {
            enqueueIfOpen(i)
            enqueueIfOpen((dim - 1) * dim + i)
            enqueueIfOpen(i * dim)
            enqueueIfOpen(i * dim + dim - 1)
        }

        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            val cx = cur % dim
            val cy = cur / dim
            if (cx > 0) enqueueIfOpen(cur - 1)
            if (cx < dim - 1) enqueueIfOpen(cur + 1)
            if (cy > 0) enqueueIfOpen(cur - dim)
            if (cy < dim - 1) enqueueIfOpen(cur + dim)
        }

        return BooleanArray(mask.size) { idx -> mask[idx] || !exterior[idx] }
    }

    private fun keepLargestConnectedComponent(mask: BooleanArray, dim: Int): BooleanArray {
        val seen = BooleanArray(mask.size)
        var bestComponent = emptyList<Int>()
        val queue = ArrayDeque<Int>()

        for (i in mask.indices) {
            if (!mask[i] || seen[i]) continue
            val component = mutableListOf<Int>()
            seen[i] = true
            queue.addLast(i)
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                component += cur
                val cx = cur % dim
                val cy = cur / dim
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = cx + dx
                        val ny = cy + dy
                        if (nx in 0 until dim && ny in 0 until dim) {
                            val ni = ny * dim + nx
                            if (mask[ni] && !seen[ni]) {
                                seen[ni] = true
                                queue.addLast(ni)
                            }
                        }
                    }
                }
            }
            if (component.size > bestComponent.size) {
                bestComponent = component
            }
        }

        val out = BooleanArray(mask.size)
        for (idx in bestComponent) {
            out[idx] = true
        }
        return out
    }

    private fun isCoordinateCorner(row: Int, col: Int, fx: Float, fy: Float): Boolean {
        if (col == 0 && fx < 0.20f && fy < 0.28f) return true
        if (row == 7 && fx > 0.78f && fy > 0.74f) return true
        return false
    }

    private fun estimateRimNoise(
        frame: PixelFrame,
        x0: Float,
        y0: Float,
        sqW: Float,
        sqH: Float,
        bgColor: Int
    ): Float {
        var total = 0f
        var count = 0
        val insetY = sqH * 0.08f
        val insetX = sqW * 0.08f
        for (i in 0..4) {
            val t = 0.28f + i * 0.11f
            total += PixelFrame.colorDistance(
                frame.pixelAt((x0 + sqW * t).roundToInt(), (y0 + insetY).roundToInt()),
                bgColor
            )
            total += PixelFrame.colorDistance(
                frame.pixelAt((x0 + sqW * t).roundToInt(), (y0 + sqH - insetY).roundToInt()),
                bgColor
            )
            total += PixelFrame.colorDistance(
                frame.pixelAt((x0 + insetX).roundToInt(), (y0 + sqH * t).roundToInt()),
                bgColor
            )
            total += PixelFrame.colorDistance(
                frame.pixelAt((x0 + sqW - insetX).roundToInt(), (y0 + sqH * t).roundToInt()),
                bgColor
            )
            count += 4
        }
        return if (count > 0) (total / count).coerceAtMost(35f) else 10f
    }

    private fun despeckleMask(mask: BooleanArray, dim: Int): BooleanArray {
        val out = BooleanArray(mask.size)
        for (y in 0 until dim) {
            for (x in 0 until dim) {
                if (!mask[y * dim + x]) continue
                var neighbors = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx in 0 until dim && ny in 0 until dim && mask[ny * dim + nx]) {
                            neighbors++
                        }
                    }
                }
                if (neighbors >= 2) {
                    out[y * dim + x] = true
                }
            }
        }
        return out
    }

    fun medianRgb(colors: List<Int>): Int {
        if (colors.isEmpty()) return 0xFF808080.toInt()
        val rs = colors.map { PixelFrame.red(it) }.sorted()
        val gs = colors.map { PixelFrame.green(it) }.sorted()
        val bs = colors.map { PixelFrame.blue(it) }.sorted()
        val mid = colors.size / 2
        return (0xFF shl 24) or (rs[mid] shl 16) or (gs[mid] shl 8) or bs[mid]
    }
}
