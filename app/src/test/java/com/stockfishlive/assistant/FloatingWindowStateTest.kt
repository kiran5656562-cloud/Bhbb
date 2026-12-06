package com.stockfishlive.assistant

import com.google.common.truth.Truth.assertThat
import com.stockfishlive.assistant.model.AssistantUiState
import com.stockfishlive.assistant.model.BestMoveRecommendation
import com.stockfishlive.assistant.model.EngineStatus
import com.stockfishlive.assistant.model.RecognitionStatus
import com.stockfishlive.assistant.service.OverlayCoordinateBounds
import org.junit.Test

class FloatingWindowStateTest {

    @Test
    fun floatingWindowDisplaysRealRecommendationFieldsWhenReady() {
        val rec = BestMoveRecommendation(
            pieceName = "Knight",
            fromSquare = "e5",
            toSquare = "f7",
            uciMove = "e5f7",
            sanNotation = "Nf7",
            evaluationText = "+1.2",
            evaluationCp = 120,
            depth = 20,
            pvLine = "e5f7 g6f7"
        )
        val state = AssistantUiState(
            isCapturing = true,
            isOverlayVisible = true,
            recognitionStatus = RecognitionStatus.READY,
            engineStatus = EngineStatus.READY,
            recommendation = rec
        )

        assertThat(state.recognitionStatus.displayLabel).isEqualTo("Ready")
        assertThat(state.recommendation?.pieceName).isEqualTo("Knight")
        assertThat(state.recommendation?.arrowDisplay).isEqualTo("e5 → f7")
        assertThat(state.recommendation?.sanNotation).isEqualTo("Nf7")
        assertThat(state.recommendation?.evaluationText).isEqualTo("+1.2")
        assertThat(state.recommendation?.depth).isEqualTo(20)
    }

    @Test
    fun lowConfidenceStatePausesWithClearStatusLabel() {
        val state = AssistantUiState(
            isCapturing = true,
            recognitionStatus = RecognitionStatus.LOW_CONFIDENCE,
            recognitionConfidence = 0.48f,
            statusDetail = "Paused: low recognition confidence (48%)."
        )
        assertThat(state.recognitionStatus.displayLabel).isEqualTo("Paused")
        assertThat(state.recognitionConfidence).isLessThan(0.70f)
    }

    @Test
    fun overlayCoordinatesClampSafelyWithinScreenDimensions() {
        assertThat(
            OverlayCoordinateBounds.clamp(
                x = -50,
                y = -20,
                screenWidth = 1080,
                screenHeight = 2400,
                viewWidth = 400,
                viewHeight = 220
            )
        ).isEqualTo(0 to 0)

        assertThat(
            OverlayCoordinateBounds.clamp(
                x = 950,
                y = 2350,
                screenWidth = 1080,
                screenHeight = 2400,
                viewWidth = 400,
                viewHeight = 220
            )
        ).isEqualTo(680 to 2180)
    }
}
