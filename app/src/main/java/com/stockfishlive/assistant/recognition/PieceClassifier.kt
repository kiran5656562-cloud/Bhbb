package com.stockfishlive.assistant.recognition

import com.stockfishlive.assistant.model.ChessPiece
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.model.PieceType
import kotlin.math.abs
import kotlin.math.max

data class PiecePrediction(
    val piece: ChessPiece?,
    val confidence: Float
)

/**
 * Classifies all 12 chess piece classes (and empty / hint-dot squares) across arbitrary
 * square colors using adaptive color-luminance separation, bounding-box silhouette
 * normalization, structural geometric descriptors, and canonical templates.
 *
 * Note: This is a deterministic CV/heuristic classifier (not a trained neural network).
 */
class PieceClassifier {

    private val templates: Map<PieceType, FloatArray> = buildCanonicalTemplates()

    fun classifySquare(sample: SquareSample): PiecePrediction {
        // 1. Distinguish empty square & legal-move hint dots from real pieces
        if (sample.foregroundFraction < 0.08f) {
            return PiecePrediction(piece = null, confidence = 0.96f)
        }

        val bbox = extractBoundingBox(sample.foregroundMask, sample.maskSize)
            ?: return PiecePrediction(piece = null, confidence = 0.95f)

        val bboxWidth = bbox.maxX - bbox.minX + 1
        val bboxHeight = bbox.maxY - bbox.minY + 1

        // Legal move hint dot check: centered translucent circle lacking crisp piece height, contrast, and edges
        val maxDim = max(bboxWidth, bboxHeight)
        val isCompactCircle = maxDim <= 15 && abs(bboxWidth - bboxHeight) <= 3
        val isHintDot = (sample.foregroundFraction < 0.14f && bboxWidth <= 11 && bboxHeight <= 11) ||
            (bboxHeight <= 15 && sample.foregroundFraction < 0.30f && sample.maxLuminanceDiff < 92) ||
            (isCompactCircle && sample.maxLuminanceDiff < 82 && sample.edgeStrength < 22f)
        if (isHintDot) {
            return PiecePrediction(piece = null, confidence = 0.88f)
        }

        if (bboxHeight < 10 || bboxWidth < 6) {
            return PiecePrediction(piece = null, confidence = 0.82f)
        }

        // 2. Determine piece color (White vs Black)
        val colorResult = classifyColor(sample)

        // 3. Normalize foreground silhouette into canonical 16x16 bounding-box grid
        val norm = normalizeSilhouette(sample.foregroundMask, sample.maskSize, bbox)

        // 4. Score all 6 piece types using structural geometric descriptors + template IoU
        val features = extractShapeFeatures(
            norm = norm,
            bboxW = bboxWidth,
            bboxH = bboxHeight,
            maskDim = sample.maskSize,
            squareFillFraction = sample.foregroundFraction
        )

        val scores = PieceType.entries.associateWith { type ->
            val templateIou = computeIoU(norm, templates.getValue(type))
            val structuralScore = scoreStructuralFit(type, features)
            templateIou * 0.42f + structuralScore * 0.58f
        }

        val sorted = scores.entries.sortedByDescending { it.value }
        val bestType = sorted[0].key
        val bestScore = sorted[0].value
        val runnerUpScore = sorted[1].value
        val margin = (bestScore - runnerUpScore).coerceIn(0f, 0.4f)

        val typeConfidence = (0.48f + bestScore * 0.38f + margin * 0.85f).coerceIn(0.35f, 0.98f)
        val overallConfidence = (colorResult.second * 0.4f + typeConfidence * 0.6f).coerceIn(0f, 0.99f)

        return PiecePrediction(
            piece = ChessPiece(colorResult.first, bestType),
            confidence = overallConfidence
        )
    }

    private fun classifyColor(sample: SquareSample): Pair<PieceColor, Float> {
        val p75 = sample.interiorP75Luminance
        val mean = sample.interiorMeanLuminance

        val whitenessScore = (p75 - 145f) / 70f + (mean - 135f) / 90f
        return if (whitenessScore >= 0f) {
            val conf = (0.72f + (whitenessScore * 0.25f).coerceIn(0f, 0.27f))
            PieceColor.WHITE to conf
        } else {
            val conf = (0.72f + ((-whitenessScore) * 0.25f).coerceIn(0f, 0.27f))
            PieceColor.BLACK to conf
        }
    }

    private data class BBox(val minX: Int, val minY: Int, val maxX: Int, val maxY: Int)

    private fun extractBoundingBox(mask: BooleanArray, dim: Int): BBox? {
        var minX = dim
        var minY = dim
        var maxX = -1
        var maxY = -1
        for (y in 0 until dim) {
            for (x in 0 until dim) {
                if (mask[y * dim + x]) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return if (maxX >= minX && maxY >= minY) BBox(minX, minY, maxX, maxY) else null
    }

    private fun normalizeSilhouette(mask: BooleanArray, dim: Int, bbox: BBox): FloatArray {
        val out = FloatArray(NORM_DIM * NORM_DIM)
        val bw = (bbox.maxX - bbox.minX + 1).toFloat()
        val bh = (bbox.maxY - bbox.minY + 1).toFloat()
        for (ny in 0 until NORM_DIM) {
            val sy = (bbox.minY + (ny + 0.5f) / NORM_DIM * bh).toInt().coerceIn(0, dim - 1)
            for (nx in 0 until NORM_DIM) {
                val sx = (bbox.minX + (nx + 0.5f) / NORM_DIM * bw).toInt().coerceIn(0, dim - 1)
                out[ny * NORM_DIM + nx] = if (mask[sy * dim + sx]) 1f else 0f
            }
        }
        return out
    }

    private data class ShapeFeatures(
        val widthFraction: Float,
        val heightFraction: Float,
        val aspectRatio: Float,
        val squareFillFraction: Float,
        val topRowWidth: Float,
        val topBandWidth: Float,
        val upperMidWidth: Float,
        val waistWidth: Float,
        val maxCrownPeaks: Int,
        val horizontalAsymmetry: Float,
        val upperCenterOffset: Float,
        val headShift: Float,
        val bboxFillDensity: Float,
        val hasKingCrossProfile: Boolean
    )

    private fun extractShapeFeatures(
        norm: FloatArray,
        bboxW: Int,
        bboxH: Int,
        maskDim: Int,
        squareFillFraction: Float
    ): ShapeFeatures {
        val rowWidths = FloatArray(NORM_DIM)
        var filled = 0
        var totalX = 0f
        for (y in 0 until NORM_DIM) {
            var leftMost = NORM_DIM
            var rightMost = -1
            for (x in 0 until NORM_DIM) {
                if (norm[y * NORM_DIM + x] > 0.5f) {
                    filled++
                    totalX += x
                    if (x < leftMost) leftMost = x
                    if (x > rightMost) rightMost = x
                }
            }
            rowWidths[y] = if (rightMost >= leftMost) (rightMost - leftMost + 1) / NORM_DIM.toFloat() else 0f
        }

        val comX = if (filled > 0) totalX / filled else (NORM_DIM - 1) / 2f
        val topRowWidth = rowWidths[0]
        val topBandWidth = (rowWidths[1] + rowWidths[2]) / 2f
        val upperMidWidth = (rowWidths[4] + rowWidths[5] + rowWidths[6]) / 3f
        val waistWidth = (rowWidths[8] + rowWidths[9] + rowWidths[10]) / 3f

        // Count horizontal peaks in crown rows (rows 0..6 — Queens have 3+ spikes across upper crown)
        var maxCrownPeaks = 1
        for (y in 0..6) {
            var runs = 0
            var inRun = false
            for (x in 0 until NORM_DIM) {
                val on = norm[y * NORM_DIM + x] > 0.5f
                if (on && !inRun) {
                    runs++
                    inRun = true
                } else if (!on) {
                    inRun = false
                }
            }
            if (runs > maxCrownPeaks) maxCrownPeaks = runs
        }

        // Centroid-aligned horizontal mirror asymmetry (resilient to 1-2px edge bumps)
        var asymDiff = 0f
        for (y in 0 until NORM_DIM) {
            for (x in 0 until NORM_DIM) {
                val mx = kotlin.math.round(2f * comX - x).toInt()
                val mv = if (mx in 0 until NORM_DIM) norm[y * NORM_DIM + mx] else 0f
                if (norm[y * NORM_DIM + x] != mv) asymDiff += 1f
            }
        }
        val horizontalAsymmetry = asymDiff / max(1, filled).toFloat()

        // Upper-half center-of-mass X offset from centroid
        var upperXSum = 0f
        var upperCount = 0
        for (y in 0 until NORM_DIM / 2) {
            for (x in 0 until NORM_DIM) {
                if (norm[y * NORM_DIM + x] > 0.5f) {
                    upperXSum += (x - comX)
                    upperCount++
                }
            }
        }
        val upperCenterOffset = if (upperCount > 0) abs(upperXSum / upperCount) / (NORM_DIM / 2f) else 0f

        var baseXSum = 0f
        var baseCount = 0
        for (y in 10 until NORM_DIM) {
            for (x in 0 until NORM_DIM) {
                if (norm[y * NORM_DIM + x] > 0.5f) {
                    baseXSum += x
                    baseCount++
                }
            }
        }
        var headXSum = 0f
        var headCount = 0
        for (y in 0 until 6) {
            for (x in 0 until NORM_DIM) {
                if (norm[y * NORM_DIM + x] > 0.5f) {
                    headXSum += x
                    headCount++
                }
            }
        }
        val headShift = if (headCount > 0 && baseCount > 0) {
            abs((headXSum / headCount) - (baseXSum / baseCount)) / NORM_DIM.toFloat()
        } else 0f

        // King has a narrow cross finial (rows 0..2) atop a very broad shoulder (rows 4..6)
        val hasKingCrossProfile = rowWidths[0] <= 0.38f &&
            topBandWidth <= 0.52f &&
            upperMidWidth >= 0.68f &&
            squareFillFraction >= 0.53f

        return ShapeFeatures(
            widthFraction = bboxW.toFloat() / maskDim,
            heightFraction = bboxH.toFloat() / maskDim,
            aspectRatio = bboxW.toFloat() / max(1, bboxH),
            squareFillFraction = squareFillFraction,
            topRowWidth = topRowWidth,
            topBandWidth = topBandWidth,
            upperMidWidth = upperMidWidth,
            waistWidth = waistWidth,
            maxCrownPeaks = maxCrownPeaks,
            horizontalAsymmetry = horizontalAsymmetry,
            upperCenterOffset = upperCenterOffset,
            headShift = headShift,
            bboxFillDensity = filled.toFloat() / (NORM_DIM * NORM_DIM),
            hasKingCrossProfile = hasKingCrossProfile
        )
    }

    private fun scoreStructuralFit(type: PieceType, f: ShapeFeatures): Float {
        return when (type) {
            PieceType.PAWN -> {
                var s = 0f
                if (f.squareFillFraction < 0.37f) s += 0.40f
                if (f.widthFraction <= 0.65f) s += 0.25f
                if (f.heightFraction <= 0.85f) s += 0.20f
                if (f.horizontalAsymmetry < 0.24f && f.maxCrownPeaks == 1) s += 0.15f
                s
            }
            PieceType.ROOK -> {
                var s = 0f
                if (f.topRowWidth >= 0.60f || f.topBandWidth >= 0.66f) s += 0.42f
                if (f.waistWidth in 0.46f..0.78f) s += 0.23f
                if (f.horizontalAsymmetry < 0.24f) s += 0.20f
                if (f.squareFillFraction in 0.38f..0.53f) s += 0.15f
                s
            }
            PieceType.KNIGHT -> {
                var s = 0f
                if (f.horizontalAsymmetry > 0.26f) s += 0.44f
                if (f.upperCenterOffset > 0.05f || f.headShift > 0.06f) s += 0.26f
                if (f.widthFraction >= 0.70f) s += 0.15f
                if (f.squareFillFraction >= 0.42f) s += 0.15f
                s
            }
            PieceType.BISHOP -> {
                var s = 0f
                if (f.aspectRatio <= 0.78f && f.heightFraction >= 0.82f) s += 0.35f
                if (f.topRowWidth <= 0.35f && f.topBandWidth <= 0.48f && f.upperMidWidth < 0.72f) s += 0.30f
                if (f.squareFillFraction in 0.36f..0.49f) s += 0.20f
                if (f.horizontalAsymmetry < 0.24f && f.maxCrownPeaks == 1) s += 0.15f
                s
            }
            PieceType.QUEEN -> {
                var s = 0f
                if (f.maxCrownPeaks >= 2) s += 0.40f
                if (f.maxCrownPeaks >= 3) s += 0.15f
                if (f.widthFraction >= 0.80f && f.squareFillFraction in 0.43f..0.57f) s += 0.30f
                if (f.waistWidth < 0.78f && f.horizontalAsymmetry < 0.26f) s += 0.15f
                s
            }
            PieceType.KING -> {
                var s = 0f
                if (f.hasKingCrossProfile) s += 0.40f
                if (f.squareFillFraction >= 0.54f) s += 0.35f
                if (f.waistWidth >= 0.75f && f.widthFraction >= 0.80f) s += 0.15f
                if (f.horizontalAsymmetry < 0.24f) s += 0.10f
                s
            }
        }
    }

    private fun computeIoU(a: FloatArray, b: FloatArray): Float {
        var intersection = 0f
        var union = 0f
        for (i in a.indices) {
            val av = a[i] > 0.5f
            val bv = b[i] > 0.5f
            if (av && bv) intersection += 1f
            if (av || bv) union += 1f
        }
        return if (union > 0f) intersection / union else 0f
    }

    private fun buildCanonicalTemplates(): Map<PieceType, FloatArray> {
        fun parseGrid(rows: List<String>): FloatArray {
            val arr = FloatArray(NORM_DIM * NORM_DIM)
            for (y in 0 until NORM_DIM) {
                val rowStr = rows[y]
                for (x in 0 until NORM_DIM) {
                    arr[y * NORM_DIM + x] = if (rowStr[x] == '#') 1f else 0f
                }
            }
            return arr
        }

        return mapOf(
            PieceType.PAWN to parseGrid(listOf(
                "......####......",
                ".....######.....",
                ".....######.....",
                ".....######.....",
                ".....######.....",
                ".....######.....",
                "....########....",
                "....########....",
                ".....######.....",
                ".....######.....",
                "....########....",
                "...##########...",
                "..############..",
                "..############..",
                ".##############.",
                "################"
            )),
            PieceType.ROOK to parseGrid(listOf(
                "..###..##..###..",
                "..############..",
                ".##############.",
                ".##############.",
                ".#############..",
                "...##########...",
                "...##########...",
                "...##########...",
                "...##########...",
                "...##########...",
                "...###########..",
                "...###########..",
                "..############..",
                "..############..",
                ".##############.",
                "################"
            )),
            PieceType.KNIGHT to parseGrid(listOf(
                ".....###........",
                "....######......",
                "..##########....",
                ".############...",
                ".##############.",
                "###############.",
                "################",
                "######.########.",
                "........#######.",
                ".......########.",
                "......#########.",
                ".....##########.",
                "....###########.",
                "...############.",
                "..#############.",
                "..#############."
            )),
            PieceType.BISHOP to parseGrid(listOf(
                ".......##.......",
                "......####......",
                ".....######.....",
                ".....######.....",
                ".....######.....",
                "....########....",
                "...##########...",
                "..############..",
                "..############..",
                "..############..",
                "..############..",
                "...##########...",
                "...##########...",
                "..############..",
                ".##############.",
                "################"
            )),
            PieceType.QUEEN to parseGrid(listOf(
                ".......##.......",
                "......####......",
                "..#...####...#..",
                ".##...####...##.",
                ".###..####..###.",
                "..#############.",
                "..#############.",
                "..#############.",
                "...###########..",
                "...###########..",
                "....#########...",
                "....#########...",
                "...###########..",
                "..#############.",
                "..#############.",
                "..#############."
            )),
            PieceType.KING to parseGrid(listOf(
                "......###.......",
                ".....######.....",
                ".....######.....",
                ".....######.....",
                "....########....",
                ".##############.",
                "################",
                "################",
                "################",
                ".##############.",
                "..############..",
                "...##########...",
                "...##########...",
                "..############..",
                "..############..",
                "..############.."
            ))
        )
    }

    companion object {
        private const val NORM_DIM = 16
    }
}
