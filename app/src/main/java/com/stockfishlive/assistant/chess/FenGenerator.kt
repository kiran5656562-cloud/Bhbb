package com.stockfishlive.assistant.chess

import com.stockfishlive.assistant.model.CastlingRights
import com.stockfishlive.assistant.model.ChessPiece
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.model.PieceType
import com.stockfishlive.assistant.model.SquareCoord

data class PositionValidationResult(
    val isValid: Boolean,
    val errors: List<String> = emptyList()
)

object FenGenerator {

    fun toPlacementFen(squares: List<ChessPiece?>): String {
        require(squares.size == 64) { "Expected 64 squares" }
        val sb = StringBuilder(64)
        for (rank in 7 downTo 0) {
            var emptyRun = 0
            for (file in 0 until 8) {
                val piece = squares[rank * 8 + file]
                if (piece == null) {
                    emptyRun++
                } else {
                    if (emptyRun > 0) {
                        sb.append(emptyRun)
                        emptyRun = 0
                    }
                    sb.append(piece.toFenChar())
                }
            }
            if (emptyRun > 0) {
                sb.append(emptyRun)
            }
            if (rank > 0) {
                sb.append('/')
            }
        }
        return sb.toString()
    }

    fun toFen(position: ChessPosition): String {
        val placement = toPlacementFen(position.squares)
        val turn = if (position.sideToMove == PieceColor.WHITE) "w" else "b"
        val castling = position.castlingRights.toFenString()
        val ep = position.enPassantSquare?.algebraic ?: "-"
        return "$placement $turn $castling $ep ${position.halfmoveClock} ${position.fullmoveNumber}"
    }

    fun fromFen(fen: String): ChessPosition? {
        val parts = fen.trim().split(Regex("\\s+"))
        if (parts.size < 4) return null

        val ranks = parts[0].split('/')
        if (ranks.size != 8) return null

        val board = MutableList<ChessPiece?>(64) { null }
        for (fenRow in 0 until 8) {
            val rankIndex = 7 - fenRow
            var fileIndex = 0
            for (ch in ranks[fenRow]) {
                if (ch in '1'..'8') {
                    fileIndex += (ch - '0')
                } else {
                    val piece = ChessPiece.fromFenChar(ch) ?: return null
                    if (fileIndex >= 8) return null
                    board[rankIndex * 8 + fileIndex] = piece
                    fileIndex++
                }
            }
            if (fileIndex != 8) return null
        }

        val sideToMove = when (parts[1]) {
            "w" -> PieceColor.WHITE
            "b" -> PieceColor.BLACK
            else -> return null
        }

        val castlingRights = CastlingRights.fromFenString(parts[2])
        val epSquare = if (parts[3] == "-") null else SquareCoord.fromAlgebraic(parts[3])
        val halfmove = parts.getOrNull(4)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val fullmove = parts.getOrNull(5)?.toIntOrNull()?.coerceAtLeast(1) ?: 1

        return ChessPosition(
            squares = board,
            sideToMove = sideToMove,
            castlingRights = castlingRights,
            enPassantSquare = epSquare,
            halfmoveClock = halfmove,
            fullmoveNumber = fullmove
        )
    }

    fun inferInitialCastlingRights(squares: List<ChessPiece?>): CastlingRights {
        if (squares.size != 64) return CastlingRights.NONE
        val whiteKingOnE1 = squares[4] == ChessPiece(PieceColor.WHITE, PieceType.KING)
        val blackKingOnE8 = squares[7 * 8 + 4] == ChessPiece(PieceColor.BLACK, PieceType.KING)

        return CastlingRights(
            whiteKingSide = whiteKingOnE1 && squares[7] == ChessPiece(PieceColor.WHITE, PieceType.ROOK),
            whiteQueenSide = whiteKingOnE1 && squares[0] == ChessPiece(PieceColor.WHITE, PieceType.ROOK),
            blackKingSide = blackKingOnE8 && squares[7 * 8 + 7] == ChessPiece(PieceColor.BLACK, PieceType.ROOK),
            blackQueenSide = blackKingOnE8 && squares[7 * 8 + 0] == ChessPiece(PieceColor.BLACK, PieceType.ROOK)
        )
    }

    fun validatePosition(position: ChessPosition): PositionValidationResult {
        val errors = mutableListOf<String>()
        var whiteKings = 0
        var blackKings = 0
        var whitePawns = 0
        var blackPawns = 0
        var whitePieces = 0
        var blackPieces = 0

        for (rank in 0 until 8) {
            for (file in 0 until 8) {
                val piece = position.pieceAt(file, rank) ?: continue
                if (piece.color == PieceColor.WHITE) whitePieces++ else blackPieces++

                when (piece.type) {
                    PieceType.KING -> {
                        if (piece.color == PieceColor.WHITE) whiteKings++ else blackKings++
                    }
                    PieceType.PAWN -> {
                        if (rank == 0 || rank == 7) {
                            errors += "Pawn cannot exist on rank ${rank + 1} (${SquareCoord(file, rank).algebraic})"
                        }
                        if (piece.color == PieceColor.WHITE) whitePawns++ else blackPawns++
                    }
                    else -> Unit
                }
            }
        }

        if (whiteKings != 1) errors += "Expected 1 white king, found $whiteKings"
        if (blackKings != 1) errors += "Expected 1 black king, found $blackKings"
        if (whitePawns > 8) errors += "Too many white pawns ($whitePawns)"
        if (blackPawns > 8) errors += "Too many black pawns ($blackPawns)"
        if (whitePieces > 16) errors += "Too many white pieces ($whitePieces)"
        if (blackPieces > 16) errors += "Too many black pieces ($blackPieces)"

        if (whiteKings == 1 && blackKings == 1) {
            val opponent = position.sideToMove.opposite()
            if (LegalMoveValidator.isKingInCheck(position, opponent)) {
                errors += "${opponent.name.lowercase()} king cannot be left in check while opponent is to move"
            }
        }

        return PositionValidationResult(errors.isEmpty(), errors)
    }
}
