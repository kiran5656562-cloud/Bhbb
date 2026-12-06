package com.stockfishlive.assistant

import com.google.common.truth.Truth.assertThat
import com.stockfishlive.assistant.model.BoardOrientation
import com.stockfishlive.assistant.model.ChessPiece
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.model.PieceType
import com.stockfishlive.assistant.model.SquareCoord
import com.stockfishlive.assistant.recognition.BoardCoordinateMapper
import org.junit.Test

class BoardCoordinateMapperTest {

    @Test
    fun whiteAtBottomMapsCornersCorrectly() {
        assertThat(BoardCoordinateMapper.screenGridToSquare(0, 0, BoardOrientation.WHITE_AT_BOTTOM).algebraic)
            .isEqualTo("a8")
        assertThat(BoardCoordinateMapper.screenGridToSquare(0, 7, BoardOrientation.WHITE_AT_BOTTOM).algebraic)
            .isEqualTo("h8")
        assertThat(BoardCoordinateMapper.screenGridToSquare(7, 0, BoardOrientation.WHITE_AT_BOTTOM).algebraic)
            .isEqualTo("a1")
        assertThat(BoardCoordinateMapper.screenGridToSquare(7, 7, BoardOrientation.WHITE_AT_BOTTOM).algebraic)
            .isEqualTo("h1")
    }

    @Test
    fun blackAtBottomMapsFlippedCornersCorrectly() {
        assertThat(BoardCoordinateMapper.screenGridToSquare(0, 0, BoardOrientation.BLACK_AT_BOTTOM).algebraic)
            .isEqualTo("h1")
        assertThat(BoardCoordinateMapper.screenGridToSquare(0, 7, BoardOrientation.BLACK_AT_BOTTOM).algebraic)
            .isEqualTo("a1")
        assertThat(BoardCoordinateMapper.screenGridToSquare(7, 0, BoardOrientation.BLACK_AT_BOTTOM).algebraic)
            .isEqualTo("h8")
        assertThat(BoardCoordinateMapper.screenGridToSquare(7, 7, BoardOrientation.BLACK_AT_BOTTOM).algebraic)
            .isEqualTo("a8")
    }

    @Test
    fun roundTripSquareMappingIsExactForBothOrientations() {
        for (orientation in listOf(BoardOrientation.WHITE_AT_BOTTOM, BoardOrientation.BLACK_AT_BOTTOM)) {
            for (rank in 0..7) {
                for (file in 0..7) {
                    val coord = SquareCoord(file, rank)
                    val (row, col) = BoardCoordinateMapper.squareToScreenGrid(coord, orientation)
                    val back = BoardCoordinateMapper.screenGridToSquare(row, col, orientation)
                    assertThat(back).isEqualTo(coord)
                }
            }
        }
    }

    @Test
    fun toFlatBoardListPlacesFlippedPiecesIntoCanonicalIndices() {
        val grid = Array(8) { arrayOfNulls<ChessPiece>(8) }
        val whiteKing = ChessPiece(PieceColor.WHITE, PieceType.KING)
        val whiteRook = ChessPiece(PieceColor.WHITE, PieceType.ROOK)
        // Screenshot 2 layout: Black at bottom => h1 is at (row=0, col=0), f8 is at (row=7, col=2)
        grid[0][0] = whiteKing
        grid[7][2] = whiteRook

        val flat = BoardCoordinateMapper.toFlatBoardList(grid, BoardOrientation.BLACK_AT_BOTTOM)
        assertThat(flat[SquareCoord.fromAlgebraic("h1")!!.boardIndex]).isEqualTo(whiteKing)
        assertThat(flat[SquareCoord.fromAlgebraic("f8")!!.boardIndex]).isEqualTo(whiteRook)
    }
}
