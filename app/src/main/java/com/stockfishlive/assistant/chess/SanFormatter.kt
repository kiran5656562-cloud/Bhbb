package com.stockfishlive.assistant.chess

import com.stockfishlive.assistant.model.PieceType
import com.stockfishlive.assistant.model.SquareCoord

object SanFormatter {

    fun toSan(position: ChessPosition, move: ChessMove): String {
        val piece = position.pieceAt(move.from) ?: return move.uci
        val next = LegalMoveValidator.applyMoveUnchecked(position, move)
        val opponent = position.sideToMove.opposite()
        val givesCheck = LegalMoveValidator.isKingInCheck(next, opponent)
        val isMate = givesCheck && LegalMoveValidator.generateLegalMoves(next).isEmpty()
        val suffix = when {
            isMate -> "#"
            givesCheck -> "+"
            else -> ""
        }

        if (move.isCastleKingSide) return "O-O$suffix"
        if (move.isCastleQueenSide) return "O-O-O$suffix"

        val isCapture = position.pieceAt(move.to) != null || move.isEnPassant

        val base = if (piece.type == PieceType.PAWN) {
            buildString {
                if (isCapture) {
                    append(move.from.fileChar)
                    append('x')
                }
                append(move.to.algebraic)
                if (move.promotion != null) {
                    append('=')
                    append(move.promotion.fenUpperChar)
                }
            }
        } else {
            val disambiguation = computeDisambiguation(position, move, piece.type)
            buildString {
                append(piece.type.sanPrefix)
                append(disambiguation)
                if (isCapture) append('x')
                append(move.to.algebraic)
            }
        }

        return "$base$suffix"
    }

    fun formatUciMove(
        position: ChessPosition,
        uciMove: String
    ): FormattedMove? {
        val cleaned = uciMove.trim().lowercase()
        if (cleaned.length < 4) return null
        val from = SquareCoord.fromAlgebraic(cleaned.substring(0, 2)) ?: return null
        val to = SquareCoord.fromAlgebraic(cleaned.substring(2, 4)) ?: return null
        val promo = cleaned.getOrNull(4)?.let { PieceType.fromFenChar(it) }
        val piece = position.pieceAt(from) ?: return null
        val legal = LegalMoveValidator.isLegalMove(position, from, to, promo)
        val san = if (legal != null) {
            toSan(position, legal)
        } else {
            val prefix = piece.type.sanPrefix
            val capture = if (position.pieceAt(to) != null) "x" else ""
            "$prefix$capture${to.algebraic}"
        }

        return FormattedMove(
            pieceName = piece.type.displayName,
            fromSquare = from.algebraic,
            toSquare = to.algebraic,
            sanNotation = san
        )
    }

    private fun computeDisambiguation(
        position: ChessPosition,
        move: ChessMove,
        pieceType: PieceType
    ): String {
        val peers = LegalMoveValidator.generateLegalMoves(position).filter { candidate ->
            candidate.to == move.to &&
                candidate.from != move.from &&
                position.pieceAt(candidate.from)?.type == pieceType
        }
        if (peers.isEmpty()) return ""
        val sameFile = peers.any { it.from.file == move.from.file }
        val sameRank = peers.any { it.from.rank == move.from.rank }
        return when {
            !sameFile -> move.from.fileChar.toString()
            !sameRank -> move.from.rankChar.toString()
            else -> move.from.algebraic
        }
    }
}

data class FormattedMove(
    val pieceName: String,
    val fromSquare: String,
    val toSquare: String,
    val sanNotation: String
)
