package com.stockfishlive.assistant.recognition

import com.stockfishlive.assistant.chess.FenGenerator
import com.stockfishlive.assistant.model.BoardBounds
import com.stockfishlive.assistant.model.BoardOrientation
import com.stockfishlive.assistant.model.ChessPiece
import com.stockfishlive.assistant.model.PieceColor

data class RecognizedFrameResult(
    val bounds: BoardBounds,
    val orientation: BoardOrientation,
    val squares: List<ChessPiece?>,
    val placementFen: String,
    val overallConfidence: Float,
    val highlightedPieceColors: List<PieceColor>
)

/**
 * Full end-to-end screen frame recognizer:
 * 1. Locates the chessboard on screen regardless of theme, size, or offset.
 * 2. Analyzes all 64 squares.
 * 3. Classifies all 12 chess piece classes.
 * 4. Detects board orientation (White at bottom vs Black at bottom).
 * 5. Maps grid cells into canonical chess coordinates.
 */
class BoardRecognitionPipeline(
    private val chessboardDetector: ChessboardDetector = ChessboardDetector(),
    private val pieceClassifier: PieceClassifier = PieceClassifier(),
    private val orientationDetector: OrientationDetector = OrientationDetector()
) {

    fun recognize(frame: PixelFrame): RecognizedFrameResult? {
        val boardDetection = chessboardDetector.detectBoard(frame) ?: return null
        return recognizeWithBounds(
            frame = frame,
            bounds = boardDetection.bounds,
            boardConfidence = boardDetection.confidence,
            lightColor = boardDetection.lightSquareColor,
            darkColor = boardDetection.darkSquareColor
        )
    }

    fun recognizeWithBounds(
        frame: PixelFrame,
        bounds: BoardBounds,
        boardConfidence: Float = 0.90f,
        lightColor: Int? = null,
        darkColor: Int? = null
    ): RecognizedFrameResult {
        val resolvedLight: Int
        val resolvedDark: Int
        val lightParityIsEven: Boolean

        if (lightColor != null && darkColor != null) {
            val evenSample = SquareAnalyzer.sampleSquareRimMedianColor(frame, bounds, 0, 0)
            val dLight = PixelFrame.colorDistance(evenSample, lightColor)
            val dDark = PixelFrame.colorDistance(evenSample, darkColor)
            lightParityIsEven = dLight <= dDark
            resolvedLight = lightColor
            resolvedDark = darkColor
        } else {
            val parity0 = mutableListOf<Int>()
            val parity1 = mutableListOf<Int>()
            for (r in 0 until 8) {
                for (c in 0 until 8) {
                    val col = SquareAnalyzer.sampleSquareRimMedianColor(frame, bounds, r, c)
                    if ((r + c) % 2 == 0) parity0 += col else parity1 += col
                }
            }
            val med0 = SquareAnalyzer.medianRgb(parity0)
            val med1 = SquareAnalyzer.medianRgb(parity1)
            if (PixelFrame.luminance(med0) >= PixelFrame.luminance(med1)) {
                resolvedLight = med0
                resolvedDark = med1
                lightParityIsEven = true
            } else {
                resolvedLight = med1
                resolvedDark = med0
                lightParityIsEven = false
            }
        }

        val grid = Array(8) { arrayOfNulls<ChessPiece>(8) }
        val highlightedPieceColors = mutableListOf<PieceColor>()
        var confidenceSum = 0f

        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val sample = SquareAnalyzer.analyzeSquare(
                    frame = frame,
                    bounds = bounds,
                    row = row,
                    col = col,
                    lightParityColor = resolvedLight,
                    darkParityColor = resolvedDark,
                    lightParityIsEven = lightParityIsEven
                )
                val prediction = pieceClassifier.classifySquare(sample)
                grid[row][col] = prediction.piece
                confidenceSum += prediction.confidence
                if (sample.isHighlighted && prediction.piece != null) {
                    highlightedPieceColors += prediction.piece.color
                }
            }
        }

        val meanSquareConfidence = confidenceSum / 64f
        val overallConfidence = (boardConfidence * 0.35f + meanSquareConfidence * 0.65f).coerceIn(0f, 1f)

        val orientation = orientationDetector.detectOrientation(grid, frame, bounds)
        val flatSquares = BoardCoordinateMapper.toFlatBoardList(grid, orientation)
        val placementFen = FenGenerator.toPlacementFen(flatSquares)

        return RecognizedFrameResult(
            bounds = bounds,
            orientation = orientation,
            squares = flatSquares,
            placementFen = placementFen,
            overallConfidence = overallConfidence,
            highlightedPieceColors = highlightedPieceColors
        )
    }
}
