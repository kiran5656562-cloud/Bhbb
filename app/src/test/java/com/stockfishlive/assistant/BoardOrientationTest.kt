package com.stockfishlive.assistant

import com.google.common.truth.Truth.assertThat
import com.stockfishlive.assistant.model.BoardOrientation
import com.stockfishlive.assistant.model.ChessPiece
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.model.PieceType
import com.stockfishlive.assistant.recognition.OrientationDetector
import org.junit.Test

class BoardOrientationTest {

    private val detector = OrientationDetector()

    @Test
    fun detectsWhiteAtBottomInStartingPosition() {
        val grid = Array(8) { arrayOfNulls<ChessPiece>(8) }
        for (c in 0 until 8) {
            grid[0][c] = ChessPiece(PieceColor.BLACK, PieceType.ROOK)
            grid[1][c] = ChessPiece(PieceColor.BLACK, PieceType.PAWN)
            grid[6][c] = ChessPiece(PieceColor.WHITE, PieceType.PAWN)
            grid[7][c] = ChessPiece(PieceColor.WHITE, PieceType.ROOK)
        }
        assertThat(detector.detectOrientation(grid)).isEqualTo(BoardOrientation.WHITE_AT_BOTTOM)
    }

    @Test
    fun detectsBlackAtBottomInFlippedEndgamePuzzle() {
        // Matches Screenshot 2 (5R2/pp6/2p3k1/2R1p2n/8/1BP5/Pr4PP/7K) viewed from Black's perspective
        val grid = Array(8) { arrayOfNulls<ChessPiece>(8) }
        grid[0][0] = ChessPiece(PieceColor.WHITE, PieceType.KING)   // h1
        grid[1][0] = ChessPiece(PieceColor.WHITE, PieceType.PAWN)   // h2
        grid[1][1] = ChessPiece(PieceColor.WHITE, PieceType.PAWN)   // g2
        grid[1][6] = ChessPiece(PieceColor.BLACK, PieceType.ROOK)   // b2
        grid[1][7] = ChessPiece(PieceColor.WHITE, PieceType.PAWN)   // a2
        grid[2][5] = ChessPiece(PieceColor.WHITE, PieceType.PAWN)   // c3
        grid[2][6] = ChessPiece(PieceColor.WHITE, PieceType.BISHOP) // b3
        grid[4][0] = ChessPiece(PieceColor.BLACK, PieceType.KNIGHT) // h5
        grid[4][3] = ChessPiece(PieceColor.BLACK, PieceType.PAWN)   // e5
        grid[4][5] = ChessPiece(PieceColor.WHITE, PieceType.ROOK)   // c5
        grid[5][1] = ChessPiece(PieceColor.BLACK, PieceType.KING)   // g6
        grid[5][5] = ChessPiece(PieceColor.BLACK, PieceType.PAWN)   // c6
        grid[6][6] = ChessPiece(PieceColor.BLACK, PieceType.PAWN)   // b7
        grid[6][7] = ChessPiece(PieceColor.BLACK, PieceType.PAWN)   // a7
        grid[7][2] = ChessPiece(PieceColor.WHITE, PieceType.ROOK)   // f8

        assertThat(detector.detectOrientation(grid)).isEqualTo(BoardOrientation.BLACK_AT_BOTTOM)
    }
}
