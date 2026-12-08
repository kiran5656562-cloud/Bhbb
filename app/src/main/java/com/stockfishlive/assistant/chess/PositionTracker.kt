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
            return acquireFreshPosition(
                squares = squares,
                highlightedPieceColors = highlightedPieceColors,
                reason = "Initial board position acquired"
            )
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

        // A normal chess move (including castling, en-passant, and promotion)
        // changes at most four squares. If such a small change cannot be explained
        // by a legal move, it is much more likely to be a recognition error than
        // a genuinely new board. Keep the last trusted position and do not send
        // this frame to Stockfish.
        val changedSquares = existing.squares.indices.count { index ->
            existing.squares[index] != squares[index]
        }
        if (changedSquares <= MAX_SQUARE_CHANGES_FOR_BOARD_RESET) {
            return PositionUpdate.Invalid(
                listOf(
                    "Unverified board change: $changedSquares square(s) differ, " +
                        "but no legal move matches. Keeping the last confirmed position."
                )
            )
        }

        // A larger layout change is likely a new puzzle/game or a board jump.
        // Re-acquire it, but only if the normal position validator accepts it.
        return acquireFreshPosition(
            squares = squares,
            highlightedPieceColors = highlightedPieceColors,
            reason = "New board layout detected; position re-initialized"
        )
    }

    private fun acquireFreshPosition(
        squares: List<ChessPiece?>,
        highlightedPieceColors: List<PieceColor>,
        reason: String
    ): PositionUpdate {
        val initialSide = inferInitialSideToMove(squares, highlightedPieceColors)
        val castling = FenGenerator.inferInitialCastlingRights(squares)
        val fresh = ChessPosition(
            squares = squares,
            sideToMove = initialSide,
            castlingRights = castling
        )
        val validation = FenGenerator.validatePosition(fresh)
        if (validation.isValid) {
            currentPosition = fresh
            return PositionUpdate.Reset(fresh, reason)
        }

        // If the inferred turn fails only because the opposite side's king is currently in check,
        // the side whose king is in check must be to move.
        val flipped = fresh.copy(sideToMove = initialSide.opposite())
        val flippedValidation = FenGenerator.validatePosition(flipped)
        if (flippedValidation.isValid) {
            currentPosition = flipped
            return PositionUpdate.Reset(flipped, reason)
        }

        return PositionUpdate.Invalid(validation.errors)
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

    companion object {
        // Covers every single legal move's maximum changed-square count.
        private const val MAX_SQUARE_CHANGES_FOR_BOARD_RESET = 4
    }
}
