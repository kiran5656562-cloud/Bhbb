package com.stockfishlive.assistant.chess

import com.stockfishlive.assistant.model.ChessPiece
import com.stockfishlive.assistant.model.PieceColor

sealed interface PositionUpdate {
    data object Unchanged : PositionUpdate
    data class Advanced(val position: ChessPosition, val lastMoveSan: String) : PositionUpdate
    data class Reset(val position: ChessPosition, val reason: String) : PositionUpdate
    data class Invalid(val errors: List<String>) : PositionUpdate
}

/**
 * Tracks board positions across confirmed recognition frames, preserving castling rights,
 * en passant targets, side-to-move, and move history on legal 1-move transitions.
 */
class PositionTracker {

    var currentPosition: ChessPosition? = null
        private set

    fun reset() {
        currentPosition = null
    }

    fun updateFromRecognizedBoard(
        squares: List<ChessPiece?>,
        highlightedPieceColors: List<PieceColor> = emptyList()
    ): PositionUpdate {
        require(squares.size == 64) { "Expected 64 squares" }

        val existing = currentPosition
        if (existing == null) {
            val initialSide = inferInitialSideToMove(squares, highlightedPieceColors)
            val fresh = ChessPosition(
                squares = squares,
                sideToMove = initialSide,
                castlingRights = FenGenerator.inferInitialCastlingRights(squares)
            )
            val validation = FenGenerator.validatePosition(fresh)
            return if (validation.isValid) {
                currentPosition = fresh
                PositionUpdate.Reset(fresh, "Initial board position acquired")
            } else {
                PositionUpdate.Invalid(validation.errors)
            }
        }

        if (existing.hasSamePlacement(squares)) {
            return PositionUpdate.Unchanged
        }

        // Try legal transition for current side to move
        LegalMoveValidator.findMatchingLegalMove(existing, squares)?.let { legalMove ->
            val updated = LegalMoveValidator.applyMove(existing, legalMove)
            if (updated != null) {
                currentPosition = updated
                return PositionUpdate.Advanced(updated, updated.moveHistory.lastOrNull() ?: legalMove.uci)
            }
        }

        // If the first position had an ambiguous turn (e.g. a midgame snapshot with no move history),
        // also check whether a legal move from the opposite side explains the transition.
        if (existing.moveHistory.isEmpty()) {
            val flippedTurn = existing.copy(sideToMove = existing.sideToMove.opposite())
            LegalMoveValidator.findMatchingLegalMove(flippedTurn, squares)?.let { legalMove ->
                val updated = LegalMoveValidator.applyMove(flippedTurn, legalMove)
                if (updated != null) {
                    currentPosition = updated
                    return PositionUpdate.Advanced(updated, updated.moveHistory.lastOrNull() ?: legalMove.uci)
                }
            }
        }

        // Otherwise treat as a new position / puzzle / board jump
        val inferredSide = inferInitialSideToMove(squares, highlightedPieceColors)
        val fresh = ChessPosition(
            squares = squares,
            sideToMove = inferredSide,
            castlingRights = FenGenerator.inferInitialCastlingRights(squares)
        )
        val validation = FenGenerator.validatePosition(fresh)
        return if (validation.isValid) {
            currentPosition = fresh
            PositionUpdate.Reset(fresh, "Board layout changed; re-initialized position")
        } else {
            PositionUpdate.Invalid(validation.errors)
        }
    }

    fun overrideSideToMove(side: PieceColor): ChessPosition? {
        val current = currentPosition ?: return null
        val updated = current.copy(sideToMove = side, enPassantSquare = null)
        currentPosition = updated
        return updated
    }

    private fun inferInitialSideToMove(
        squares: List<ChessPiece?>,
        highlightedPieceColors: List<PieceColor>
    ): PieceColor {
        // Standard starting position is always White to move
        val startingFen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"
        if (FenGenerator.toPlacementFen(squares) == startingFen) {
            return PieceColor.WHITE
        }
        // If a highlighted destination square currently holds a piece of one color,
        // that side likely just moved, so it is the opponent's turn.
        val distinctColors = highlightedPieceColors.distinct()
        if (distinctColors.size == 1) {
            return distinctColors.first().opposite()
        }
        return PieceColor.WHITE
    }
}
