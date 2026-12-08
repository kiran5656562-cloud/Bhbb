package com.stockfishlive.assistant

import com.google.common.truth.Truth.assertThat
import com.stockfishlive.assistant.chess.FenGenerator
import com.stockfishlive.assistant.chess.LegalMoveValidator
import com.stockfishlive.assistant.chess.PositionTracker
import com.stockfishlive.assistant.chess.PositionUpdate
import com.stockfishlive.assistant.model.BoardBounds
import com.stockfishlive.assistant.model.BoardOrientation
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.recognition.FrameStabilityTracker
import com.stockfishlive.assistant.recognition.PixelFrame
import com.stockfishlive.assistant.recognition.RecognizedFrameResult
import com.stockfishlive.assistant.recognition.StabilityOutcome
import org.junit.Test

class PositionTrackerTest {

    @Test
    fun tracksConsecutiveMovesAndUpdatesCastlingAndEnPassant() {
        val tracker = PositionTracker()
        val start = FenGenerator.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")!!
        val u1 = tracker.updateFromRecognizedBoard(start.squares)
        assertThat(u1).isInstanceOf(PositionUpdate.Reset::class.java)

        // Unchanged frame emits Unchanged
        val uSame = tracker.updateFromRecognizedBoard(start.squares)
        assertThat(uSame).isEqualTo(PositionUpdate.Unchanged)

        // 1. e4
        val afterE4 = LegalMoveValidator.applyUciMove(start, "e2e4")!!
        val u2 = tracker.updateFromRecognizedBoard(afterE4.squares)
        assertThat(u2).isInstanceOf(PositionUpdate.Advanced::class.java)
        val adv2 = u2 as PositionUpdate.Advanced
        assertThat(adv2.lastMoveSan).isEqualTo("e4")
        assertThat(adv2.position.sideToMove).isEqualTo(PieceColor.BLACK)
        assertThat(adv2.position.enPassantSquare?.algebraic).isEqualTo("e3")
        assertThat(adv2.position.moveHistory).containsExactly("e4")

        // 1... c5
        val afterC5 = LegalMoveValidator.applyUciMove(afterE4, "c7c5")!!
        val u3 = tracker.updateFromRecognizedBoard(afterC5.squares)
        assertThat(u3).isInstanceOf(PositionUpdate.Advanced::class.java)
        val adv3 = u3 as PositionUpdate.Advanced
        assertThat(adv3.lastMoveSan).isEqualTo("c5")
        assertThat(adv3.position.sideToMove).isEqualTo(PieceColor.WHITE)
        assertThat(adv3.position.fullmoveNumber).isEqualTo(2)
    }

    @Test
    fun frameStabilityTrackerIgnoresSingleTransientFrame() {
        val stability = FrameStabilityTracker(requiredStableFrames = 2)
        val frame = PixelFrame(320, 640, IntArray(320 * 640) { 0xFF202020.toInt() })
        val bounds = BoardBounds(0, 160, 320, 480, 320, 640)
        val start = FenGenerator.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")!!

        val recStart = RecognizedFrameResult(
            bounds = bounds,
            orientation = BoardOrientation.WHITE_AT_BOTTOM,
            squares = start.squares,
            placementFen = FenGenerator.toPlacementFen(start.squares),
            overallConfidence = 0.92f,
            highlightedPieceColors = emptyList()
        )

        // First frame -> Stabilizing (1)
        val o1 = stability.evaluate(frame, recStart, confidenceThreshold = 0.70f)
        assertThat(o1).isInstanceOf(StabilityOutcome.Stabilizing::class.java)

        // Second matching frame -> Confirmed
        val o2 = stability.evaluate(frame, recStart, confidenceThreshold = 0.70f)
        assertThat(o2).isInstanceOf(StabilityOutcome.Confirmed::class.java)

        // Single transient glitch frame (low confidence) -> LowConfidence, does NOT emit Confirmed
        val lowRec = recStart.copy(overallConfidence = 0.45f)
        val oLow = stability.evaluate(frame, lowRec, confidenceThreshold = 0.70f)
        assertThat(oLow).isInstanceOf(StabilityOutcome.LowConfidence::class.java)
    }

    @Test
    fun rejectsSmallUnmatchedBoardChangeAndKeepsLastTrustedPosition() {
        val tracker = PositionTracker()
        val start = FenGenerator.fromFen(
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        )!!
        assertThat(tracker.updateFromRecognizedBoard(start.squares))
            .isInstanceOf(PositionUpdate.Reset::class.java)

        // Simulate one wrongly classified square. It is not a legal chess move.
        val noisy = start.squares.toMutableList()
        noisy[0] = null
        val update = tracker.updateFromRecognizedBoard(noisy)

        assertThat(update).isInstanceOf(PositionUpdate.Invalid::class.java)
        assertThat(tracker.currentPosition?.squares).isEqualTo(start.squares)
    }

    @Test
    fun stillAcceptsLargeValidBoardReplacement() {
        val tracker = PositionTracker()
        val start = FenGenerator.fromFen(
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        )!!
        tracker.updateFromRecognizedBoard(start.squares)

        val puzzle = FenGenerator.fromFen(
            "4k3/8/8/8/8/8/8/4K3 w - - 0 1"
        )!!
        val update = tracker.updateFromRecognizedBoard(puzzle.squares)

        assertThat(update).isInstanceOf(PositionUpdate.Reset::class.java)
        assertThat(tracker.currentPosition?.squares).isEqualTo(puzzle.squares)
    }

    @Test
    fun coldStartDeducesSideToMoveWhenOpponentKingStartsInCheck() {
        val tracker = PositionTracker()
        // Black king on e8 is checked by White rook on e1 -> Black must be to move even with no highlights.
        val checkFen = FenGenerator.fromFen("4k3/8/8/8/8/8/8/4R1K1 b - - 0 1")!!
        val update = tracker.updateFromRecognizedBoard(checkFen.squares)

        assertThat(update).isInstanceOf(PositionUpdate.Reset::class.java)
        val pos = (update as PositionUpdate.Reset).position
        assertThat(pos.sideToMove).isEqualTo(PieceColor.BLACK)
    }
}
