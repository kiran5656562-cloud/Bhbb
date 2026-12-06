package com.stockfishlive.assistant

import com.google.common.truth.Truth.assertThat
import com.stockfishlive.assistant.chess.ChessPosition
import com.stockfishlive.assistant.chess.FenGenerator
import com.stockfishlive.assistant.chess.LegalMoveValidator
import com.stockfishlive.assistant.chess.SanFormatter
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.model.SquareCoord
import org.junit.Test

class FenGeneratorAndValidatorTest {

    @Test
    fun roundTripStandardStartingFen() {
        val startFen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        val pos = FenGenerator.fromFen(startFen)
        assertThat(pos).isNotNull()
        assertThat(FenGenerator.toFen(pos!!)).isEqualTo(startFen)
        assertThat(FenGenerator.validatePosition(pos).isValid).isTrue()
        assertThat(LegalMoveValidator.generateLegalMoves(pos)).hasSize(20)
    }

    @Test
    fun parsesAndValidatesFlippedPuzzleFen() {
        val puzzleFen = "5R2/pp6/2p3k1/2R1p2n/8/1BP5/Pr4PP/7K b - - 0 1"
        val pos = FenGenerator.fromFen(puzzleFen)
        assertThat(pos).isNotNull()
        assertThat(FenGenerator.toFen(pos!!)).isEqualTo(puzzleFen)
        assertThat(FenGenerator.validatePosition(pos).isValid).isTrue()
        assertThat(pos.sideToMove).isEqualTo(PieceColor.BLACK)
        // White rook on f8 gives check to g6? No, f8 is rank 8 file f; g6 is rank 6 file g, so Black is not in check.
        assertThat(LegalMoveValidator.isKingInCheck(pos, PieceColor.BLACK)).isFalse()
    }

    @Test
    fun detectsIllegalPawnOnFirstRankOrMissingKing() {
        val invalidPawn = FenGenerator.fromFen("4k3/8/8/8/8/8/8/4K2P w - - 0 1")!!
        val res1 = FenGenerator.validatePosition(invalidPawn)
        assertThat(res1.isValid).isFalse()

        val missingKing = FenGenerator.fromFen("8/8/8/8/8/8/8/4K3 w - - 0 1")!!
        val res2 = FenGenerator.validatePosition(missingKing)
        assertThat(res2.isValid).isFalse()
    }

    @Test
    fun formatsSanAndAppliesCastlingAndEnPassant() {
        val castlePos = FenGenerator.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")!!
        val castleMove = LegalMoveValidator.isLegalMove(
            castlePos,
            SquareCoord.fromAlgebraic("e1")!!,
            SquareCoord.fromAlgebraic("g1")!!
        )
        assertThat(castleMove).isNotNull()
        assertThat(SanFormatter.toSan(castlePos, castleMove!!)).isEqualTo("O-O")

        val afterCastle = LegalMoveValidator.applyMove(castlePos, castleMove)!!
        assertThat(afterCastle.castlingRights.whiteKingSide).isFalse()
        assertThat(afterCastle.castlingRights.whiteQueenSide).isFalse()
        assertThat(afterCastle.castlingRights.blackKingSide).isTrue()

        // En passant test
        val start = ChessPosition.standardStarting()
        val afterE4 = LegalMoveValidator.applyUciMove(start, "e2e4")!!
        assertThat(afterE4.enPassantSquare?.algebraic).isEqualTo("e3")
    }

    @Test
    fun rejectsMalformedFenAndIllegalOpponentKingInCheck() {
        assertThat(FenGenerator.fromFen("invalid/fen")).isNull()
        assertThat(FenGenerator.fromFen("8/8/8/8/8/8/8/8 w - -")).isNotNull()

        val twoWhiteKings = FenGenerator.fromFen("4k3/8/8/8/8/8/8/3KK3 w - - 0 1")!!
        assertThat(FenGenerator.validatePosition(twoWhiteKings).isValid).isFalse()

        val blackInCheckWhileWhiteToMove = FenGenerator.fromFen("4k3/8/8/8/8/8/8/4R1K1 w - - 0 1")!!
        assertThat(FenGenerator.validatePosition(blackInCheckWhileWhiteToMove).isValid).isFalse()
    }
}
