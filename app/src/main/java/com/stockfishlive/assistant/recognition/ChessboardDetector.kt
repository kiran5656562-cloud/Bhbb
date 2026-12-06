package com.stockfishlive.assistant.recognition

import com.stockfishlive.assistant.model.BoardBounds
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class BoardDetectionResult(
    val bounds: BoardBounds,
    val confidence: Float,
    val lightSquareColor: Int,
    val darkSquareColor: Int
)

/**
 * Theme-agnostic, position-agnostic chessboard detector.
 * Combines 1D checkerboard lag autocorrelation across top, middle, and bottom ranks,
 * periodic grid-line gradient projection, and per-row/per-column parity validation
 * so boards cannot shift by +/- 1 rank into adjacent UI bars.
 */
class ChessboardDetector {

    fun detectBoard(frame: PixelFrame): BoardDetectionResult? {
        val w = frame.width
        val h = frame.height
        val minDim = min(w, h)
        if (minDim < 160) return null

        val candidates = findVerticalAndSizeCandidates(frame)
        var bestResult: BoardDetectionResult? = null
        var bestScore = 0f

        for (candidate in candidates) {
            val refined = refineBounds(frame, candidate.left, candidate.top, candidate.size)
            val validation = validateCheckerboard(frame, refined)
            if (validation != null && validation.confidence > bestScore) {
                bestScore = validation.confidence
                bestResult = validation
            }
        }

        return if (bestScore >= MIN_BOARD_CONFIDENCE) bestResult else null
    }

    private data class CandidateBounds(
        val left: Int,
        val top: Int,
        val size: Int,
        val rawScore: Float
    )

    private fun findVerticalAndSizeCandidates(frame: PixelFrame): List<CandidateBounds> {
        val w = frame.width
        val h = frame.height
        val minDim = min(w, h)

        val sizeFractions = floatArrayOf(1.0f, 0.96f, 0.92f, 0.88f, 0.84f, 0.78f, 0.72f)
        val yStart = (h * 0.04f).toInt()
        val yEnd = (h * 0.96f).toInt()
        val verticalEdgeProfile = computeVerticalGradientProfile(frame)
        val candidates = mutableListOf<CandidateBounds>()

        for (frac in sizeFractions) {
            val size = (minDim * frac).roundToInt()
            if (size < 160 || size > w || size > h) continue
            val sq = size / 8f
            val topStep = max(3, min(h / 240, max(3, (sq * 0.08f).roundToInt())))

            // Estimate dominant left for this size
            var bestLeftForSize = ((w - size) / 2)
            var bestLeftVotes = -1f
            val maxLeft = w - size
            val leftStep = if (maxLeft <= 8) 1 else max(4, maxLeft / 6)
            var testLeft = 0
            while (testLeft <= maxLeft) {
                var votes = 0f
                for (y in yStart until yEnd step 12) {
                    votes += alternatingRowScore(frame, testLeft, y, sq)
                }
                if (votes > bestLeftVotes) {
                    bestLeftVotes = votes
                    bestLeftForSize = testLeft
                }
                if (maxLeft == 0) break
                testLeft += leftStep
            }

            var top = yStart
            while (top + size <= h - (h * 0.02f).toInt()) {
                // Sample clean upper/lower margin strips within rank 0 and rank 7 plus middle ranks
                // so tall back-rank pieces (whose heads/bases reach ~0.12/0.88 of a square) never mask the board,
                // while 1-rank shifted boxes into adjacent UI bars are still rejected.
                val topAlt = max(
                    alternatingRowScore(frame, bestLeftForSize, (top + 0.05f * sq).roundToInt(), sq),
                    max(
                        alternatingRowScore(frame, bestLeftForSize, (top + 0.09f * sq).roundToInt(), sq),
                        alternatingRowScore(frame, bestLeftForSize, (top + 0.94f * sq).roundToInt(), sq)
                    )
                )
                val botAlt = max(
                    alternatingRowScore(frame, bestLeftForSize, (top + 7.06f * sq).roundToInt(), sq),
                    max(
                        alternatingRowScore(frame, bestLeftForSize, (top + 7.91f * sq).roundToInt(), sq),
                        alternatingRowScore(frame, bestLeftForSize, (top + 7.95f * sq).roundToInt(), sq)
                    )
                )
                val midAlt = max(
                    max(
                        alternatingRowScore(frame, bestLeftForSize, (top + 2.08f * sq).roundToInt(), sq),
                        alternatingRowScore(frame, bestLeftForSize, (top + 3.50f * sq).roundToInt(), sq)
                    ),
                    max(
                        alternatingRowScore(frame, bestLeftForSize, (top + 4.50f * sq).roundToInt(), sq),
                        alternatingRowScore(frame, bestLeftForSize, (top + 5.92f * sq).roundToInt(), sq)
                    )
                )

                if (topAlt >= 7f && botAlt >= 7f && midAlt >= 7f) {
                    var edgeEnergy = 0f
                    for (k in 0..8) {
                        val lineY = (top + k * sq).roundToInt().coerceIn(1, h - 2)
                        edgeEnergy += max(
                            verticalEdgeProfile[lineY - 1],
                            max(verticalEdgeProfile[lineY], verticalEdgeProfile[lineY + 1])
                        )
                    }
                    val parityContrast = verticalParityContrast(frame, bestLeftForSize, top, sq)
                    val combined = edgeEnergy + (topAlt + botAlt + midAlt) * 2.5f + parityContrast * 1.4f
                    candidates += CandidateBounds(bestLeftForSize, top, size, combined)
                }
                top += topStep
            }
        }

        return candidates
            .sortedByDescending { it.rawScore }
            .distinctBy { "${it.top / 16}_${it.size / 16}" }
            .take(12)
    }

    private fun alternatingRowScore(frame: PixelFrame, left: Int, y: Int, sq: Float): Float {
        if (y < 0 || y >= frame.height) return 0f
        val means = FloatArray(8)
        for (c in 0 until 8) {
            val sx = (left + (c + 0.5f) * sq).roundToInt()
            val halfSpan = (sq * 0.22f).roundToInt().coerceAtLeast(2)
            var sum = 0
            var count = 0
            for (dx in -halfSpan..halfSpan step max(2, halfSpan / 2)) {
                sum += frame.luminanceAt(sx + dx, y)
                count++
            }
            means[c] = sum.toFloat() / count
        }

        var adjDiffSum = 0f
        var sameDiffSum = 0f
        for (c in 0 until 7) {
            adjDiffSum += abs(means[c] - means[c + 1])
        }
        for (c in 0 until 6) {
            sameDiffSum += abs(means[c] - means[c + 2])
        }
        val avgAdj = adjDiffSum / 7f
        val avgSame = sameDiffSum / 6f
        return (avgAdj - avgSame * 0.85f).coerceAtLeast(0f)
    }

    private fun verticalParityContrast(frame: PixelFrame, left: Int, top: Int, sq: Float): Float {
        var evenSum = 0f
        var oddSum = 0f
        var evenCount = 0
        var oddCount = 0
        for (r in 0 until 8) {
            val cy = (top + (r + 0.08f) * sq).roundToInt()
            for (c in 0 until 8) {
                val cx = (left + (c + 0.5f) * sq).roundToInt()
                val lum = frame.luminanceAt(cx, cy).toFloat()
                if ((r + c) % 2 == 0) {
                    evenSum += lum
                    evenCount++
                } else {
                    oddSum += lum
                    oddCount++
                }
            }
        }
        val evenMean = evenSum / max(1, evenCount)
        val oddMean = oddSum / max(1, oddCount)
        return abs(evenMean - oddMean)
    }

    private fun computeVerticalGradientProfile(frame: PixelFrame): FloatArray {
        val w = frame.width
        val h = frame.height
        val profile = FloatArray(h)
        val xStart = (w * 0.12f).toInt()
        val xEnd = (w * 0.88f).toInt()
        val step = max(2, (xEnd - xStart) / 64)
        for (y in 1 until h - 1) {
            var sum = 0
            var count = 0
            var x = xStart
            while (x < xEnd) {
                sum += abs(frame.luminanceAt(x, y + 1) - frame.luminanceAt(x, y - 1))
                count++
                x += step
            }
            profile[y] = if (count > 0) sum.toFloat() / count else 0f
        }
        return profile
    }

    private fun refineBounds(frame: PixelFrame, initLeft: Int, initTop: Int, initSize: Int): BoardBounds {
        val w = frame.width
        val h = frame.height

        var bestTop = initTop
        var bestTopScore = -1f
        val sq = initSize / 8f

        for (dt in -8..8) {
            val t = (initTop + dt).coerceIn(0, h - initSize)
            var edgeSum = 0f
            for (k in 1..7) {
                val ly = (t + k * sq).roundToInt().coerceIn(1, h - 2)
                for (c in 0 until 8) {
                    val lx = (initLeft + (c + 0.5f) * sq).roundToInt().coerceIn(0, w - 1)
                    edgeSum += abs(frame.luminanceAt(lx, ly + 1) - frame.luminanceAt(lx, ly - 1))
                }
            }
            if (edgeSum > bestTopScore) {
                bestTopScore = edgeSum
                bestTop = t
            }
        }

        var bestLeft = initLeft
        var bestLeftScore = -1f
        for (dl in -8..8) {
            val l = (initLeft + dl).coerceIn(0, w - initSize)
            var edgeSum = 0f
            for (k in 1..7) {
                val lx = (l + k * sq).roundToInt().coerceIn(1, w - 2)
                for (r in 0 until 8) {
                    val ly = (bestTop + (r + 0.5f) * sq).roundToInt().coerceIn(0, h - 1)
                    edgeSum += abs(frame.luminanceAt(lx + 1, ly) - frame.luminanceAt(lx - 1, ly))
                }
            }
            if (edgeSum > bestLeftScore) {
                bestLeftScore = edgeSum
                bestLeft = l
            }
        }

        return BoardBounds(
            left = bestLeft,
            top = bestTop,
            right = (bestLeft + initSize).coerceAtMost(w),
            bottom = (bestTop + initSize).coerceAtMost(h),
            frameWidth = w,
            frameHeight = h
        )
    }

    private fun validateCheckerboard(frame: PixelFrame, bounds: BoardBounds): BoardDetectionResult? {
        if (bounds.width < 120 || bounds.height < 120) return null
        val sqW = bounds.squareWidth
        val sqH = bounds.squareHeight

        val parity0Colors = mutableListOf<Int>()
        val parity1Colors = mutableListOf<Int>()
        val squareColors = IntArray(64)

        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val color = SquareAnalyzer.sampleSquareRimMedianColor(frame, bounds, row, col)
                squareColors[row * 8 + col] = color
                if ((row + col) % 2 == 0) parity0Colors += color else parity1Colors += color
            }
        }

        val med0 = SquareAnalyzer.medianRgb(parity0Colors)
        val med1 = SquareAnalyzer.medianRgb(parity1Colors)

        val lum0 = PixelFrame.luminance(med0)
        val lum1 = PixelFrame.luminance(med1)
        val lightColor = if (lum0 >= lum1) med0 else med1
        val darkColor = if (lum0 >= lum1) med1 else med0

        val separation = PixelFrame.colorDistance(lightColor, darkColor)
        if (separation < 20f) return null

        var consistentSquares = 0
        val rowConsistent = IntArray(8)
        val colConsistent = IntArray(8)

        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val c = squareColors[row * 8 + col]
                val expected = if ((row + col) % 2 == 0) med0 else med1
                val opposite = if ((row + col) % 2 == 0) med1 else med0
                val dExp = PixelFrame.colorDistance(c, expected)
                val dOpp = PixelFrame.colorDistance(c, opposite)
                if (dExp < dOpp && dExp < separation * 0.72f) {
                    consistentSquares++
                    rowConsistent[row]++
                    colConsistent[col]++
                }
            }
        }

        // Every row and column must individually exhibit checkerboard consistency so a 1-rank
        // shift into an adjacent UI banner is always rejected.
        if (consistentSquares < 52) return null
        if (rowConsistent.any { it < 5 } || colConsistent.any { it < 5 }) return null

        var gridTransitions = 0
        for (r in 0 until 7) {
            val yAbove = (bounds.top + (r + 0.90f) * sqH).roundToInt()
            val yBelow = (bounds.top + (r + 1.10f) * sqH).roundToInt()
            for (c in 0 until 8) {
                val xMid = (bounds.left + (c + 0.5f) * sqW).roundToInt()
                val diff = abs(frame.luminanceAt(xMid, yAbove) - frame.luminanceAt(xMid, yBelow))
                if (diff >= 12) gridTransitions++
            }
        }

        val consistencyScore = consistentSquares / 64f
        val separationScore = (separation / 75f).coerceIn(0f, 1f)
        val transitionScore = (gridTransitions / 56f).coerceIn(0f, 1f)
        val confidence = (consistencyScore * 0.50f + separationScore * 0.25f + transitionScore * 0.25f)
            .coerceIn(0f, 1f)

        return BoardDetectionResult(
            bounds = bounds,
            confidence = confidence,
            lightSquareColor = lightColor,
            darkSquareColor = darkColor
        )
    }

    companion object {
        private const val MIN_BOARD_CONFIDENCE = 0.62f
    }
}
