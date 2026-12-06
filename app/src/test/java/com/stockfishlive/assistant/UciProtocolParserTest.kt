package com.stockfishlive.assistant

import com.google.common.truth.Truth.assertThat
import com.stockfishlive.assistant.engine.UciParsedLine
import com.stockfishlive.assistant.engine.UciProtocolParser
import com.stockfishlive.assistant.model.PieceColor
import org.junit.Test

class UciProtocolParserTest {

    @Test
    fun parsesUciHandshakeAndBestMove() {
        assertThat(UciProtocolParser.parseLine("uciok")).isEqualTo(UciParsedLine.UciOk)
        assertThat(UciProtocolParser.parseLine("readyok")).isEqualTo(UciParsedLine.ReadyOk)

        val idLine = UciProtocolParser.parseLine("id name Stockfish 17")
        assertThat(idLine).isEqualTo(UciParsedLine.EngineIdName("Stockfish 17"))

        val best = UciProtocolParser.parseLine("bestmove e5f7 ponder g6f7")
        assertThat(best).isEqualTo(UciParsedLine.BestMove("e5f7", "g6f7"))
    }

    @Test
    fun parsesInfoLineWithCpAndMateScores() {
        val cpLine = "info depth 20 seldepth 28 multipv 1 score cp 124 nodes 451230 nps 1200000 time 376 pv e5f7 g6f7 d1h5"
        val parsed = UciProtocolParser.parseLine(cpLine) as UciParsedLine.Info
        assertThat(parsed.depth).isEqualTo(20)
        assertThat(parsed.selectiveDepth).isEqualTo(28)
        assertThat(parsed.scoreCpSideToMove).isEqualTo(124)
        assertThat(parsed.pvMoves).containsExactly("e5f7", "g6f7", "d1h5").inOrder()

        val (evalWhite, whiteCp) = UciProtocolParser.formatEvaluation(
            scoreCpSideToMove = parsed.scoreCpSideToMove,
            scoreMateSideToMove = null,
            sideToMove = PieceColor.WHITE
        )
        assertThat(evalWhite).isEqualTo("+1.2")
        assertThat(whiteCp).isEqualTo(124)

        // When Black is to move and Stockfish says +124 cp for Black, White-relative eval is -1.2
        val (evalBlackTurn, blackTurnWhiteCp) = UciProtocolParser.formatEvaluation(
            scoreCpSideToMove = parsed.scoreCpSideToMove,
            scoreMateSideToMove = null,
            sideToMove = PieceColor.BLACK
        )
        assertThat(evalBlackTurn).isEqualTo("-1.2")
        assertThat(blackTurnWhiteCp).isEqualTo(-124)
    }

    @Test
    fun formatsMateEvaluationsCorrectly() {
        val (whiteMate, _) = UciProtocolParser.formatEvaluation(
            scoreCpSideToMove = null,
            scoreMateSideToMove = 3,
            sideToMove = PieceColor.WHITE
        )
        assertThat(whiteMate).isEqualTo("+#3")

        val (blackMate, _) = UciProtocolParser.formatEvaluation(
            scoreCpSideToMove = null,
            scoreMateSideToMove = 2,
            sideToMove = PieceColor.BLACK
        )
        assertThat(blackMate).isEqualTo("-#2")
    }
}
