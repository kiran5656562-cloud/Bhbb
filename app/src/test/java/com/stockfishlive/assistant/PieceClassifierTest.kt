package com.stockfishlive.assistant

import com.google.common.truth.Truth.assertThat
import com.stockfishlive.assistant.model.BoardBounds
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.model.PieceType
import com.stockfishlive.assistant.recognition.PieceClassifier
import com.stockfishlive.assistant.recognition.PixelFrame
import com.stockfishlive.assistant.recognition.SquareAnalyzer
import com.stockfishlive.assistant.recognition.SquareSample
import org.junit.Test

class PieceClassifierTest {

    private val classifier = PieceClassifier()

    @Test
    fun classifiesEmptySquareAndLegalMoveHintDotAsEmpty() {
        val emptySample = SquareSample(
            row = 3,
            col = 3,
            isLightSquareParity = true,
            expectedBackgroundColor = 0xFFD0B080.toInt(),
            actualRimColor = 0xFFD0B080.toInt(),
            isHighlighted = false,
            foregroundMask = BooleanArray(SquareAnalyzer.MASK_DIM * SquareAnalyzer.MASK_DIM),
            maskSize = SquareAnalyzer.MASK_DIM,
            foregroundFraction = 0.01f,
            interiorMeanLuminance = 160f,
            interiorP75Luminance = 165,
            interiorP25Luminance = 155,
            maxLuminanceDiff = 10,
            edgeStrength = 4f,
            centerBlobSpread = 0.1f
        )
        assertThat(classifier.classifySquare(emptySample).piece).isNull()

        // Small central hint dot (translucent circle lacking piece height/contrast)
        val dotMask = BooleanArray(SquareAnalyzer.MASK_DIM * SquareAnalyzer.MASK_DIM)
        for (y in 10..13) {
            for (x in 10..13) {
                dotMask[y * SquareAnalyzer.MASK_DIM + x] = true
            }
        }
        val hintDotSample = emptySample.copy(
            foregroundMask = dotMask,
            foregroundFraction = 16f / (24f * 24f),
            maxLuminanceDiff = 45,
            edgeStrength = 9f
        )
        assertThat(classifier.classifySquare(hintDotSample).piece).isNull()

        // Larger translucent hint dot (~24.3% fill, 14x14 bbox, low contrast/edges as on wood boards)
        val largeDotMask = BooleanArray(SquareAnalyzer.MASK_DIM * SquareAnalyzer.MASK_DIM)
        for (y in 5..18) {
            for (x in 5..18) {
                val dx = x - 11.5f
                val dy = y - 11.5f
                if (dx * dx + dy * dy <= 44.5f) {
                    largeDotMask[y * SquareAnalyzer.MASK_DIM + x] = true
                }
            }
        }
        val largeDotFraction = largeDotMask.count { it }.toFloat() / largeDotMask.size
        val largeHintDotSample = emptySample.copy(
            foregroundMask = largeDotMask,
            foregroundFraction = largeDotFraction,
            maxLuminanceDiff = 67,
            edgeStrength = 16.2f
        )
        assertThat(classifier.classifySquare(largeHintDotSample).piece).isNull()
    }

    @Test
    fun classifiesSyntheticWhiteAndBlackPiecesAcrossAllSixTypes() {
        val sqSize = 80
        val boardSize = sqSize * 8
        val bounds = BoardBounds(0, 0, boardSize, boardSize, boardSize, boardSize)
        val lightBg = 0xFFDEE3E6.toInt()
        val darkBg = 0xFF8CA2AD.toInt()

        val types = PieceType.entries
        for (color in PieceColor.entries) {
            for ((idx, type) in types.withIndex()) {
                val frame = renderSyntheticSingleSquareFrame(
                    boardSize = boardSize,
                    sqSize = sqSize,
                    row = 2,
                    col = idx,
                    lightBg = lightBg,
                    darkBg = darkBg,
                    pieceColor = color,
                    pieceType = type
                )
                val sample = SquareAnalyzer.analyzeSquare(
                    frame = frame,
                    bounds = bounds,
                    row = 2,
                    col = idx,
                    lightParityColor = lightBg,
                    darkParityColor = darkBg,
                    lightParityIsEven = true
                )
                val prediction = classifier.classifySquare(sample)
                assertThat(prediction.piece).isNotNull()
                assertThat(prediction.piece?.color).isEqualTo(color)
                assertThat(prediction.piece?.type).isEqualTo(type)
                assertThat(prediction.confidence).isGreaterThan(0.55f)
            }
        }
    }

    private fun renderSyntheticSingleSquareFrame(
        boardSize: Int,
        sqSize: Int,
        row: Int,
        col: Int,
        lightBg: Int,
        darkBg: Int,
        pieceColor: PieceColor,
        pieceType: PieceType
    ): PixelFrame {
        val pixels = IntArray(boardSize * boardSize)
        for (y in 0 until boardSize) {
            val r = y / sqSize
            for (x in 0 until boardSize) {
                val c = x / sqSize
                pixels[y * boardSize + x] = if ((r + c) % 2 == 0) lightBg else darkBg
            }
        }

        val fill = if (pieceColor == PieceColor.WHITE) 0xFFF8FAFC.toInt() else 0xFF282C34.toInt()
        val outline = 0xFF14181F.toInt()
        val bitmapRows = silhouetteFor(pieceType)
        val x0 = col * sqSize
        val y0 = row * sqSize
        val padFrac = when (pieceType) {
            PieceType.PAWN -> 0.14f
            PieceType.KING -> 0.08f
            else -> 0.10f
        }
        val pad = (sqSize * padFrac).toInt()
        val drawW = sqSize - 2 * pad
        val drawH = sqSize - 2 * pad

        for (dy in 0 until drawH) {
            val gy = (dy * 16) / drawH
            for (dx in 0 until drawW) {
                val gx = (dx * 16) / drawW
                if (bitmapRows[gy][gx] == '#') {
                    val isEdge = gy == 0 || gy == 15 || gx == 0 || gx == 15 ||
                        bitmapRows[gy - 1][gx] == '.' || bitmapRows[gy + 1][gx] == '.' ||
                        bitmapRows[gy][gx - 1] == '.' || bitmapRows[gy][gx + 1] == '.'
                    val px = x0 + pad + dx
                    val py = y0 + pad + dy
                    pixels[py * boardSize + px] = if (isEdge) outline else fill
                }
            }
        }
        return PixelFrame(boardSize, boardSize, pixels)
    }

    private fun silhouetteFor(type: PieceType): List<String> = when (type) {
        PieceType.PAWN -> listOf(
            "................",
            "......####......",
            ".....######.....",
            ".....######.....",
            ".....######.....",
            "......####......",
            ".....######.....",
            "....########....",
            "....########....",
            ".....######.....",
            "....########....",
            "...##########...",
            "..############..",
            "..############..",
            ".##############.",
            "################"
        )
        PieceType.ROOK -> listOf(
            "..###..##..###..",
            "..############..",
            ".##############.",
            ".##############.",
            "...##########...",
            "...##########...",
            "...##########...",
            "...##########...",
            "...##########...",
            "...##########...",
            "...###########..",
            "..############..",
            "..############..",
            ".##############.",
            ".##############.",
            "################"
        )
        PieceType.KNIGHT -> listOf(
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
        )
        PieceType.BISHOP -> listOf(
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
            "...##########...",
            "...##########...",
            "..############..",
            "..############..",
            ".##############.",
            "################"
        )
        PieceType.QUEEN -> listOf(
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
        )
        PieceType.KING -> listOf(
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
            "..#############."
        )
    }
}
