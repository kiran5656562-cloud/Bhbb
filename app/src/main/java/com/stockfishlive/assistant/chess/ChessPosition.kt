package com.stockfishlive.assistant.chess

import com.stockfishlive.assistant.model.CastlingRights
import com.stockfishlive.assistant.model.ChessPiece
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.model.SquareCoord

data class ChessPosition(
    val squares: List<ChessPiece?>,
    val sideToMove: PieceColor = PieceColor.WHITE,
    val castlingRights: CastlingRights = CastlingRights(),
    val enPassantSquare: SquareCoord? = null,
    val halfmoveClock: Int = 0,
    val fullmoveNumber: Int = 1,
    val moveHistory: List<String> = emptyList()
) {
    init {
        require(squares.size == 64) { "ChessPosition requires exactly 64 squares" }
    }

    fun pieceAt(file: Int, rank: Int): ChessPiece? {
        if (file !in 0..7 || rank !in 0..7) return null
        return squares[rank * 8 + file]
    }

    fun pieceAt(coord: SquareCoord): ChessPiece? = squares[coord.boardIndex]

    fun hasSamePlacement(otherSquares: List<ChessPiece?>): Boolean {
        if (otherSquares.size != 64) return false
        for (i in 0 until 64) {
            if (squares[i] != otherSquares[i]) return false
        }
        return true
    }

    companion object {
        fun empty(sideToMove: PieceColor = PieceColor.WHITE): ChessPosition =
            ChessPosition(
                squares = List(64) { null },
                sideToMove = sideToMove,
                castlingRights = CastlingRights.NONE
            )

        fun standardStarting(): ChessPosition =
            FenGenerator.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")
                ?: error("Invalid starting FEN")
    }
}
