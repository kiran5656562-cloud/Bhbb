package com.stockfishlive.assistant.recognition

import com.stockfishlive.assistant.model.BoardBounds
import com.stockfishlive.assistant.model.BoardOrientation
import com.stockfishlive.assistant.model.ChessPiece
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.model.PieceType
import com.stockfishlive.assistant.model.SquareCoord

/**
 * Determines whether the observed board is oriented with White at the bottom
 * (a1 bottom-left) or Black at the bottom (h1 top-left), using both piece distribution
 * and optional border coordinate glyph clues without hardcoding any fixed orientation.
 */
class OrientationDetector {

    fun detectOrientation(
        rowColGrid: Array<Array<ChessPiece?>>,
        frame: PixelFrame? = null,
        bounds: BoardBounds? = null
    ): BoardOrientation {
        var whiteScoreForBottom = 0f

        // Signal 1: Vertical center-of-mass of White vs Black pieces (pawns weighted strongly)
        var whiteRowSum = 0f
        var whiteWeight = 0f
        var blackRowSum = 0f
        var blackWeight = 0f

        for (r in 0 until 8) {
            for (c in 0 until 8) {
                val p = rowColGrid[r][c] ?: continue
                val w = if (p.type == PieceType.PAWN) 1.6f else 1.0f
                if (p.color == PieceColor.WHITE) {
                    whiteRowSum += r * w
                    whiteWeight += w
                } else {
                    blackRowSum += r * w
                    blackWeight += w
                }
            }
        }

        if (whiteWeight > 0f && blackWeight > 0f) {
            val whiteMeanRow = whiteRowSum / whiteWeight
            val blackMeanRow = blackRowSum / blackWeight
            val rowDiff = whiteMeanRow - blackMeanRow
            // Positive rowDiff => White is lower on screen (higher row index) => WHITE_AT_BOTTOM
            // Negative rowDiff => White is higher on screen (lower row index) => BLACK_AT_BOTTOM
            whiteScoreForBottom += rowDiff * 1.4f
        }

        // Signal 2: Back-rank home piece presence
        for (c in 0 until 8) {
            val topPiece = rowColGrid[0][c]
            val bottomPiece = rowColGrid[7][c]
            if (topPiece?.color == PieceColor.BLACK) whiteScoreForBottom += 0.4f
            if (topPiece?.color == PieceColor.WHITE) whiteScoreForBottom -= 0.4f
            if (bottomPiece?.color == PieceColor.WHITE) whiteScoreForBottom += 0.4f
            if (bottomPiece?.color == PieceColor.BLACK) whiteScoreForBottom -= 0.4f
        }

        // Signal 3: Coordinate label comparison between top-left (0,0) and bottom-left (7,0)
        // Digit '8' has roughly twice the symmetric loop density of '1';
        // Check if corner glyph exists and compare top-left vs bottom-left pixel width/symmetry.
        if (frame != null && bounds != null) {
            val coordSignal = estimateRankLabelOrientation(frame, bounds)
            whiteScoreForBottom += coordSignal * 2.0f
        }

        return if (whiteScoreForBottom >= 0f) {
            BoardOrientation.WHITE_AT_BOTTOM
        } else {
            BoardOrientation.BLACK_AT_BOTTOM
        }
    }

    /**
     * Checks top-left corner of (row=0, col=0) vs (row=7, col=0) for rank labels ('8' vs '1').
     * Digit '8' is significantly wider and has more ink than digit '1'.
     * Returns +1f if row 0 looks like '8' (WHITE_AT_BOTTOM), -1f if row 7 looks like '8' (BLACK_AT_BOTTOM), 0f if no labels.
     */
    private fun estimateRankLabelOrientation(frame: PixelFrame, bounds: BoardBounds): Float {
        val topInk = measureCornerInkDensity(frame, bounds, row = 0, col = 0)
        val bottomInk = measureCornerInkDensity(frame, bounds, row = 7, col = 0)
        if (topInk < 0.03f && bottomInk < 0.03f) return 0f
        val diff = topInk - bottomInk
        return when {
            diff > 0.04f -> 1f
            diff < -0.04f -> -1f
            else -> 0f
        }
    }

    private fun measureCornerInkDensity(
        frame: PixelFrame,
        bounds: BoardBounds,
        row: Int,
        col: Int
    ): Float {
        val x0 = bounds.left + col * bounds.squareWidth
        val y0 = bounds.top + row * bounds.squareHeight
        val sqW = bounds.squareWidth
        val sqH = bounds.squareHeight

        val bgLum = PixelFrame.luminance(SquareAnalyzer.sampleSquareRimMedianColor(frame, bounds, row, col))
        var ink = 0
        var total = 0
        for (sy in 0 until 10) {
            val py = (y0 + sqH * (0.04f + sy * 0.020f)).toInt()
            for (sx in 0 until 8) {
                val px = (x0 + sqW * (0.03f + sx * 0.018f)).toInt()
                val lum = frame.luminanceAt(px, py)
                if (kotlin.math.abs(lum - bgLum) > 28) {
                    ink++
                }
                total++
            }
        }
        return if (total > 0) ink.toFloat() / total else 0f
    }
}

object BoardCoordinateMapper {

    fun screenGridToSquare(
        row: Int,
        col: Int,
        orientation: BoardOrientation
    ): SquareCoord {
        require(row in 0..7 && col in 0..7)
        return when (orientation) {
            BoardOrientation.BLACK_AT_BOTTOM -> SquareCoord(file = 7 - col, rank = row)
            BoardOrientation.WHITE_AT_BOTTOM,
            BoardOrientation.UNKNOWN -> SquareCoord(file = col, rank = 7 - row)
        }
    }

    fun squareToScreenGrid(
        coord: SquareCoord,
        orientation: BoardOrientation
    ): Pair<Int, Int> {
        return when (orientation) {
            BoardOrientation.BLACK_AT_BOTTOM -> coord.rank to (7 - coord.file)
            BoardOrientation.WHITE_AT_BOTTOM,
            BoardOrientation.UNKNOWN -> (7 - coord.rank) to coord.file
        }
    }

    fun toFlatBoardList(
        rowColGrid: Array<Array<ChessPiece?>>,
        orientation: BoardOrientation
    ): List<ChessPiece?> {
        val flat = MutableList<ChessPiece?>(64) { null }
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val sq = screenGridToSquare(row, col, orientation)
                flat[sq.boardIndex] = rowColGrid[row][col]
            }
        }
        return flat
    }
}
