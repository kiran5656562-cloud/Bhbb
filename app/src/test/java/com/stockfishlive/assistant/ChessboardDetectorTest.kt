package com.stockfishlive.assistant

import com.google.common.truth.Truth.assertThat
import com.stockfishlive.assistant.chess.FenGenerator
import com.stockfishlive.assistant.model.BoardOrientation
import com.stockfishlive.assistant.recognition.ChessboardDetector
import com.stockfishlive.assistant.recognition.FrameStabilityTracker
import com.stockfishlive.assistant.recognition.PixelFrame
import com.stockfishlive.assistant.recognition.RecognizedFrameResult
import com.stockfishlive.assistant.recognition.StabilityOutcome
import org.junit.Test

class ChessboardDetectorTest {

    private val detector = ChessboardDetector()

    @Test
    fun detectsOffsetDarkThemeBoardInsideUiChrome() {
        val frame = renderSyntheticScreenWithBoard(
            screenW = 480,
            screenH = 960,
            boardLeft = 24,
            boardTop = 220,
            boardSize = 432,
            lightColor = 0xFFEEEED2.toInt(),
            darkColor = 0xFF769656.toInt(),
            topBarColor = 0xFF141B24.toInt(),
            bottomBarColor = 0xFF1E293B.toInt()
        )

        val result = detector.detectBoard(frame)
        assertThat(result).isNotNull()
        val detected = result!!
        assertThat(detected.confidence).isAtLeast(0.62f)
        assertThat(detected.bounds.left).isAtLeast(12)
        assertThat(detected.bounds.left).isAtMost(36)
        assertThat(detected.bounds.top).isAtLeast(208)
        assertThat(detected.bounds.top).isAtMost(232)
        assertThat(detected.bounds.width).isAtLeast(416)
        assertThat(detected.bounds.width).isAtMost(448)
    }

    @Test
    fun returnsNullWhenNoChessboardIsPresent() {
        val w = 480
        val h = 960
        val pixels = IntArray(w * h) { idx ->
            val y = idx / w
            if (y < 140) 0xFF0F172A.toInt() else 0xFF1E293B.toInt()
        }
        val frame = PixelFrame(w, h, pixels)
        assertThat(detector.detectBoard(frame)).isNull()
    }

    @Test
    fun stabilityTrackerRecoversAfterObstructionClearsBackToSameBoard() {
        val tracker = FrameStabilityTracker(requiredStableFrames = 2)
        val boardFrame = renderSyntheticScreenWithBoard(
            screenW = 320,
            screenH = 640,
            boardLeft = 0,
            boardTop = 160,
            boardSize = 320,
            lightColor = 0xFFDEE3E6.toInt(),
            darkColor = 0xFF8CA2AD.toInt(),
            topBarColor = 0xFF0D1117.toInt(),
            bottomBarColor = 0xFF0D1117.toInt()
        )
        val start = FenGenerator.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")!!
        val rec = RecognizedFrameResult(
            bounds = com.stockfishlive.assistant.model.BoardBounds(0, 160, 320, 480, 320, 640),
            orientation = BoardOrientation.WHITE_AT_BOTTOM,
            squares = start.squares,
            placementFen = FenGenerator.toPlacementFen(start.squares),
            overallConfidence = 0.90f,
            highlightedPieceColors = emptyList()
        )

        // Confirm initial board
        tracker.evaluate(boardFrame, rec, 0.70f)
        assertThat(tracker.evaluate(boardFrame, rec, 0.70f)).isInstanceOf(StabilityOutcome.Confirmed::class.java)
        assertThat(tracker.canSkipStaticFrame(boardFrame, rec.bounds)).isTrue()

        // Popup obscures board -> LowConfidence must clear static digest skip
        val low = tracker.evaluate(boardFrame, rec.copy(overallConfidence = 0.40f), 0.70f)
        assertThat(low).isInstanceOf(StabilityOutcome.LowConfidence::class.java)
        assertThat(tracker.canSkipStaticFrame(boardFrame, rec.bounds)).isFalse()

        // Once 3 failures occur, returning to the same position re-confirms cleanly instead of staying paused
        tracker.evaluate(boardFrame, null, 0.70f)
        tracker.evaluate(boardFrame, null, 0.70f)
        assertThat(tracker.evaluate(boardFrame, rec, 0.70f)).isInstanceOf(StabilityOutcome.Stabilizing::class.java)
        assertThat(tracker.evaluate(boardFrame, rec, 0.70f)).isInstanceOf(StabilityOutcome.Confirmed::class.java)
    }

    private fun renderSyntheticScreenWithBoard(
        screenW: Int,
        screenH: Int,
        boardLeft: Int,
        boardTop: Int,
        boardSize: Int,
        lightColor: Int,
        darkColor: Int,
        topBarColor: Int,
        bottomBarColor: Int
    ): PixelFrame {
        val pixels = IntArray(screenW * screenH) { idx ->
            val y = idx / screenW
            if (y < boardTop) topBarColor else bottomBarColor
        }
        val sq = boardSize / 8f
        for (y in boardTop until (boardTop + boardSize).coerceAtMost(screenH)) {
            val r = ((y - boardTop) / sq).toInt().coerceIn(0, 7)
            for (x in boardLeft until (boardLeft + boardSize).coerceAtMost(screenW)) {
                val c = ((x - boardLeft) / sq).toInt().coerceIn(0, 7)
                pixels[y * screenW + x] = if ((r + c) % 2 == 0) lightColor else darkColor
            }
        }
        return PixelFrame(screenW, screenH, pixels)
    }
}
