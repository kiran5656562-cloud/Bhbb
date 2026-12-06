package com.stockfishlive.assistant.chess

import com.stockfishlive.assistant.model.CastlingRights
import com.stockfishlive.assistant.model.ChessPiece
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.model.PieceType
import com.stockfishlive.assistant.model.SquareCoord
import kotlin.math.abs

data class ChessMove(
    val from: SquareCoord,
    val to: SquareCoord,
    val promotion: PieceType? = null,
    val isCastleKingSide: Boolean = false,
    val isCastleQueenSide: Boolean = false,
    val isEnPassant: Boolean = false
) {
    val uci: String
        get() = buildString {
            append(from.algebraic)
            append(to.algebraic)
            if (promotion != null) {
                append(promotion.fenUpperChar.lowercaseChar())
            }
        }
}

object LegalMoveValidator {

    fun generateLegalMoves(position: ChessPosition): List<ChessMove> {
        val pseudoLegal = generatePseudoLegalMoves(position)
        val movingSide = position.sideToMove
        return pseudoLegal.filter { move ->
            val next = applyMoveUnchecked(position, move)
            !isKingInCheck(next, movingSide)
        }
    }

    fun isLegalMove(position: ChessPosition, from: SquareCoord, to: SquareCoord, promotion: PieceType? = null): ChessMove? {
        return generateLegalMoves(position).firstOrNull {
            it.from == from && it.to == to && it.promotion == promotion
        }
    }

    fun findMatchingLegalMove(
        previous: ChessPosition,
        nextPlacement: List<ChessPiece?>
    ): ChessMove? {
        if (nextPlacement.size != 64) return null
        val legalMoves = generateLegalMoves(previous)
        return legalMoves.firstOrNull { move ->
            val candidate = applyMoveUnchecked(previous, move)
            candidate.hasSamePlacement(nextPlacement)
        }
    }

    fun applyMove(position: ChessPosition, move: ChessMove): ChessPosition? {
        val legal = generateLegalMoves(position).firstOrNull {
            it.from == move.from && it.to == move.to && it.promotion == move.promotion
        } ?: return null
        val san = SanFormatter.toSan(position, legal)
        val next = applyMoveUnchecked(position, legal)
        return next.copy(moveHistory = position.moveHistory + san)
    }

    fun applyUciMove(position: ChessPosition, uci: String): ChessPosition? {
        val cleaned = uci.trim().lowercase()
        if (cleaned.length < 4) return null
        val from = SquareCoord.fromAlgebraic(cleaned.substring(0, 2)) ?: return null
        val to = SquareCoord.fromAlgebraic(cleaned.substring(2, 4)) ?: return null
        val promo = cleaned.getOrNull(4)?.let { PieceType.fromFenChar(it) }
        val legal = isLegalMove(position, from, to, promo) ?: return null
        return applyMove(position, legal)
    }

    fun isKingInCheck(position: ChessPosition, kingColor: PieceColor): Boolean {
        val kingIndex = position.squares.indexOfFirst {
            it?.color == kingColor && it.type == PieceType.KING
        }
        if (kingIndex < 0) return false
        val kingSquare = SquareCoord.fromIndex(kingIndex)
        return isSquareAttacked(position, kingSquare, byColor = kingColor.opposite())
    }

    fun isSquareAttacked(position: ChessPosition, target: SquareCoord, byColor: PieceColor): Boolean {
        // Pawn attacks
        val pawnSourceRank = if (byColor == PieceColor.WHITE) target.rank - 1 else target.rank + 1
        if (pawnSourceRank in 0..7) {
            for (df in intArrayOf(-1, 1)) {
                val f = target.file + df
                if (f in 0..7) {
                    val p = position.pieceAt(f, pawnSourceRank)
                    if (p?.color == byColor && p.type == PieceType.PAWN) return true
                }
            }
        }

        // Knight attacks
        val knightOffsets = arrayOf(
            -2 to -1, -2 to 1, -1 to -2, -1 to 2,
            1 to -2, 1 to 2, 2 to -1, 2 to 1
        )
        for ((df, dr) in knightOffsets) {
            val f = target.file + df
            val r = target.rank + dr
            if (f in 0..7 && r in 0..7) {
                val p = position.pieceAt(f, r)
                if (p?.color == byColor && p.type == PieceType.KNIGHT) return true
            }
        }

        // King attacks
        for (df in -1..1) {
            for (dr in -1..1) {
                if (df == 0 && dr == 0) continue
                val f = target.file + df
                val r = target.rank + dr
                if (f in 0..7 && r in 0..7) {
                    val p = position.pieceAt(f, r)
                    if (p?.color == byColor && p.type == PieceType.KING) return true
                }
            }
        }

        // Rook / Queen orthogonal rays
        val orthogonal = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
        for ((df, dr) in orthogonal) {
            var f = target.file + df
            var r = target.rank + dr
            while (f in 0..7 && r in 0..7) {
                val p = position.pieceAt(f, r)
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.ROOK || p.type == PieceType.QUEEN)) {
                        return true
                    }
                    break
                }
                f += df
                r += dr
            }
        }

        // Bishop / Queen diagonal rays
        val diagonal = arrayOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)
        for ((df, dr) in diagonal) {
            var f = target.file + df
            var r = target.rank + dr
            while (f in 0..7 && r in 0..7) {
                val p = position.pieceAt(f, r)
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.BISHOP || p.type == PieceType.QUEEN)) {
                        return true
                    }
                    break
                }
                f += df
                r += dr
            }
        }

        return false
    }

    private fun generatePseudoLegalMoves(position: ChessPosition): List<ChessMove> {
        val moves = mutableListOf<ChessMove>()
        val side = position.sideToMove

        for (rank in 0 until 8) {
            for (file in 0 until 8) {
                val piece = position.pieceAt(file, rank) ?: continue
                if (piece.color != side) continue
                val from = SquareCoord(file, rank)

                when (piece.type) {
                    PieceType.PAWN -> addPawnMoves(position, from, side, moves)
                    PieceType.KNIGHT -> addKnightMoves(position, from, side, moves)
                    PieceType.BISHOP -> addSlidingMoves(position, from, side, DIAGONALS, moves)
                    PieceType.ROOK -> addSlidingMoves(position, from, side, ORTHOGONALS, moves)
                    PieceType.QUEEN -> {
                        addSlidingMoves(position, from, side, ORTHOGONALS, moves)
                        addSlidingMoves(position, from, side, DIAGONALS, moves)
                    }
                    PieceType.KING -> addKingMoves(position, from, side, moves)
                }
            }
        }
        return moves
    }

    private fun addPawnMoves(
        position: ChessPosition,
        from: SquareCoord,
        side: PieceColor,
        out: MutableList<ChessMove>
    ) {
        val dir = if (side == PieceColor.WHITE) 1 else -1
        val startRank = if (side == PieceColor.WHITE) 1 else 6
        val promoRank = if (side == PieceColor.WHITE) 7 else 0

        val oneStepRank = from.rank + dir
        if (oneStepRank in 0..7 && position.pieceAt(from.file, oneStepRank) == null) {
            val to = SquareCoord(from.file, oneStepRank)
            if (oneStepRank == promoRank) {
                for (promo in PROMOTION_TYPES) {
                    out += ChessMove(from, to, promotion = promo)
                }
            } else {
                out += ChessMove(from, to)
                val twoStepRank = from.rank + 2 * dir
                if (from.rank == startRank && position.pieceAt(from.file, twoStepRank) == null) {
                    out += ChessMove(from, SquareCoord(from.file, twoStepRank))
                }
            }
        }

        for (df in intArrayOf(-1, 1)) {
            val targetFile = from.file + df
            if (targetFile !in 0..7 || oneStepRank !in 0..7) continue
            val to = SquareCoord(targetFile, oneStepRank)
            val occupant = position.pieceAt(to)
            if (occupant != null && occupant.color != side) {
                if (oneStepRank == promoRank) {
                    for (promo in PROMOTION_TYPES) {
                        out += ChessMove(from, to, promotion = promo)
                    }
                } else {
                    out += ChessMove(from, to)
                }
            } else if (position.enPassantSquare == to) {
                out += ChessMove(from, to, isEnPassant = true)
            }
        }
    }

    private fun addKnightMoves(
        position: ChessPosition,
        from: SquareCoord,
        side: PieceColor,
        out: MutableList<ChessMove>
    ) {
        val offsets = arrayOf(
            -2 to -1, -2 to 1, -1 to -2, -1 to 2,
            1 to -2, 1 to 2, 2 to -1, 2 to 1
        )
        for ((df, dr) in offsets) {
            val f = from.file + df
            val r = from.rank + dr
            if (f !in 0..7 || r !in 0..7) continue
            val target = position.pieceAt(f, r)
            if (target == null || target.color != side) {
                out += ChessMove(from, SquareCoord(f, r))
            }
        }
    }

    private fun addSlidingMoves(
        position: ChessPosition,
        from: SquareCoord,
        side: PieceColor,
        directions: Array<Pair<Int, Int>>,
        out: MutableList<ChessMove>
    ) {
        for ((df, dr) in directions) {
            var f = from.file + df
            var r = from.rank + dr
            while (f in 0..7 && r in 0..7) {
                val target = position.pieceAt(f, r)
                if (target == null) {
                    out += ChessMove(from, SquareCoord(f, r))
                } else {
                    if (target.color != side) {
                        out += ChessMove(from, SquareCoord(f, r))
                    }
                    break
                }
                f += df
                r += dr
            }
        }
    }

    private fun addKingMoves(
        position: ChessPosition,
        from: SquareCoord,
        side: PieceColor,
        out: MutableList<ChessMove>
    ) {
        for (df in -1..1) {
            for (dr in -1..1) {
                if (df == 0 && dr == 0) continue
                val f = from.file + df
                val r = from.rank + dr
                if (f !in 0..7 || r !in 0..7) continue
                val target = position.pieceAt(f, r)
                if (target == null || target.color != side) {
                    out += ChessMove(from, SquareCoord(f, r))
                }
            }
        }

        val homeRank = if (side == PieceColor.WHITE) 0 else 7
        if (from.file == 4 && from.rank == homeRank && !isKingInCheck(position, side)) {
            val opp = side.opposite()
            val canKingSide = if (side == PieceColor.WHITE) {
                position.castlingRights.whiteKingSide
            } else {
                position.castlingRights.blackKingSide
            }
            if (canKingSide &&
                position.pieceAt(5, homeRank) == null &&
                position.pieceAt(6, homeRank) == null &&
                position.pieceAt(7, homeRank) == ChessPiece(side, PieceType.ROOK) &&
                !isSquareAttacked(position, SquareCoord(5, homeRank), opp) &&
                !isSquareAttacked(position, SquareCoord(6, homeRank), opp)
            ) {
                out += ChessMove(from, SquareCoord(6, homeRank), isCastleKingSide = true)
            }

            val canQueenSide = if (side == PieceColor.WHITE) {
                position.castlingRights.whiteQueenSide
            } else {
                position.castlingRights.blackQueenSide
            }
            if (canQueenSide &&
                position.pieceAt(3, homeRank) == null &&
                position.pieceAt(2, homeRank) == null &&
                position.pieceAt(1, homeRank) == null &&
                position.pieceAt(0, homeRank) == ChessPiece(side, PieceType.ROOK) &&
                !isSquareAttacked(position, SquareCoord(3, homeRank), opp) &&
                !isSquareAttacked(position, SquareCoord(2, homeRank), opp)
            ) {
                out += ChessMove(from, SquareCoord(2, homeRank), isCastleQueenSide = true)
            }
        }
    }

    internal fun applyMoveUnchecked(position: ChessPosition, move: ChessMove): ChessPosition {
        val board = position.squares.toMutableList()
        val movingPiece = board[move.from.boardIndex] ?: return position
        val capturedPiece = board[move.to.boardIndex]

        board[move.from.boardIndex] = null
        val placedPiece = if (move.promotion != null) {
            ChessPiece(movingPiece.color, move.promotion)
        } else {
            movingPiece
        }
        board[move.to.boardIndex] = placedPiece

        if (move.isEnPassant) {
            val capturedPawnIndex = SquareCoord(move.to.file, move.from.rank).boardIndex
            board[capturedPawnIndex] = null
        }

        if (move.isCastleKingSide) {
            val r = move.from.rank
            board[SquareCoord(5, r).boardIndex] = board[SquareCoord(7, r).boardIndex]
            board[SquareCoord(7, r).boardIndex] = null
        } else if (move.isCastleQueenSide) {
            val r = move.from.rank
            board[SquareCoord(3, r).boardIndex] = board[SquareCoord(0, r).boardIndex]
            board[SquareCoord(0, r).boardIndex] = null
        }

        val nextCastling = updateCastlingRights(position.castlingRights, movingPiece, move.from, move.to)
        val nextEp = if (movingPiece.type == PieceType.PAWN && abs(move.to.rank - move.from.rank) == 2) {
            SquareCoord(move.from.file, (move.from.rank + move.to.rank) / 2)
        } else {
            null
        }

        val isResetClock = movingPiece.type == PieceType.PAWN || capturedPiece != null || move.isEnPassant
        val nextHalfmove = if (isResetClock) 0 else position.halfmoveClock + 1
        val nextFullmove = if (position.sideToMove == PieceColor.BLACK) {
            position.fullmoveNumber + 1
        } else {
            position.fullmoveNumber
        }

        return position.copy(
            squares = board,
            sideToMove = position.sideToMove.opposite(),
            castlingRights = nextCastling,
            enPassantSquare = nextEp,
            halfmoveClock = nextHalfmove,
            fullmoveNumber = nextFullmove
        )
    }

    private fun updateCastlingRights(
        current: CastlingRights,
        movingPiece: ChessPiece,
        from: SquareCoord,
        to: SquareCoord
    ): CastlingRights {
        var wk = current.whiteKingSide
        var wq = current.whiteQueenSide
        var bk = current.blackKingSide
        var bq = current.blackQueenSide

        if (movingPiece.type == PieceType.KING) {
            if (movingPiece.color == PieceColor.WHITE) {
                wk = false; wq = false
            } else {
                bk = false; bq = false
            }
        }
        if (from == SquareCoord(7, 0) || to == SquareCoord(7, 0)) wk = false
        if (from == SquareCoord(0, 0) || to == SquareCoord(0, 0)) wq = false
        if (from == SquareCoord(7, 7) || to == SquareCoord(7, 7)) bk = false
        if (from == SquareCoord(0, 7) || to == SquareCoord(0, 7)) bq = false

        return CastlingRights(wk, wq, bk, bq)
    }

    private val ORTHOGONALS = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    private val DIAGONALS = arrayOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)
    private val PROMOTION_TYPES = listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)
}
