package com.stockfishlive.assistant.service

import android.content.Context
import android.provider.Settings
import com.stockfishlive.assistant.chess.FenGenerator
import com.stockfishlive.assistant.chess.PositionTracker
import com.stockfishlive.assistant.chess.PositionUpdate
import com.stockfishlive.assistant.data.SettingsRepository
import com.stockfishlive.assistant.engine.StockfishBinaryManager
import com.stockfishlive.assistant.engine.StockfishUciClient
import com.stockfishlive.assistant.model.AssistantSettings
import com.stockfishlive.assistant.model.AssistantUiState
import com.stockfishlive.assistant.model.BoardBounds
import com.stockfishlive.assistant.model.DiagnosticEntry
import com.stockfishlive.assistant.model.DiagnosticLevel
import com.stockfishlive.assistant.model.EngineStatus
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.model.RecognitionStatus
import com.stockfishlive.assistant.recognition.BoardRecognitionPipeline
import com.stockfishlive.assistant.recognition.FrameStabilityTracker
import com.stockfishlive.assistant.recognition.PixelFrame
import com.stockfishlive.assistant.recognition.StabilityOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Central application coordinator linking screen frame recognition, FEN tracking,
 * local Stockfish UCI analysis, and floating overlay / UI state.
 * Holds only application Context to prevent Activity memory leaks.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AssistantCoordinator(private val appContext: Context) {

    val settingsRepository = SettingsRepository(appContext)
    private val binaryManager = StockfishBinaryManager(appContext)
    private val stockfishClient = StockfishUciClient(binaryManager) { msg, isError ->
        appendDiagnostic(
            level = if (isError) DiagnosticLevel.ERROR else DiagnosticLevel.INFO,
            source = "Stockfish",
            message = msg
        )
    }

    private val recognitionPipeline = BoardRecognitionPipeline()
    private val stabilityTracker = FrameStabilityTracker(requiredStableFrames = 2)
    private val positionTracker = PositionTracker()

    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val visionDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val visionScope = CoroutineScope(SupervisorJob() + visionDispatcher)
    private val isProcessingFrame = AtomicBoolean(false)

    private val _uiState = MutableStateFlow(AssistantUiState())
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    @Volatile
    private var latestSettings = AssistantSettings()
    private var lastDetectedBounds: BoardBounds? = null

    init {
        mainScope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                latestSettings = settings
                stockfishClient.updateOptions(settings.engineThreads, settings.hashSizeMb)
            }
        }

        mainScope.launch {
            stockfishClient.state.collectLatest { engineState ->
                _uiState.update { current ->
                    val nextRecognitionStatus = when {
                        !current.isCapturing -> current.recognitionStatus
                        current.recognitionStatus == RecognitionStatus.PAUSED ||
                            current.recognitionStatus == RecognitionStatus.LOW_CONFIDENCE -> current.recognitionStatus
                        engineState.status == EngineStatus.ERROR -> RecognitionStatus.ERROR
                        engineState.status == EngineStatus.ANALYZING -> RecognitionStatus.ANALYZING
                        engineState.status == EngineStatus.READY && engineState.recommendation != null -> RecognitionStatus.READY
                        else -> current.recognitionStatus
                    }

                    current.copy(
                        engineStatus = engineState.status,
                        engineDetailMessage = engineState.detailMessage,
                        recommendation = engineState.recommendation,
                        recognitionStatus = nextRecognitionStatus,
                        lastErrorMessage = if (engineState.status == EngineStatus.ERROR ||
                            engineState.status == EngineStatus.BINARY_MISSING
                        ) {
                            engineState.detailMessage
                        } else {
                            current.lastErrorMessage
                        }
                    )
                }
            }
        }

        refreshPermissionStatus()
        checkEngineAvailability()
    }

    fun refreshPermissionStatus() {
        val overlayGranted = Settings.canDrawOverlays(appContext)
        _uiState.update { it.copy(hasOverlayPermission = overlayGranted) }
    }

    fun setCapturePermissionGranted(granted: Boolean) {
        _uiState.update { it.copy(hasCapturePermission = granted) }
    }

    fun checkEngineAvailability() {
        mainScope.launch(Dispatchers.IO) {
            stockfishClient.initialize(
                threads = latestSettings.engineThreads,
                hashMb = latestSettings.hashSizeMb
            )
        }
    }

    fun onCaptureStarted() {
        stabilityTracker.reset()
        positionTracker.reset()
        lastDetectedBounds = null
        _uiState.update {
            it.copy(
                isCapturing = true,
                hasCapturePermission = true,
                recognitionStatus = RecognitionStatus.RECOGNIZING_BOARD,
                statusDetail = "Detecting chessboard...",
                lastErrorMessage = null
            )
        }
        appendDiagnostic(DiagnosticLevel.INFO, "Capture", "Screen capture service started")
        checkEngineAvailability()
    }

    fun onCaptureStopped(errorMessage: String? = null) {
        stabilityTracker.reset()
        lastDetectedBounds = null
        mainScope.launch {
            stockfishClient.stopSearch()
        }
        _uiState.update {
            it.copy(
                isCapturing = false,
                recognitionStatus = if (errorMessage != null) RecognitionStatus.ERROR else RecognitionStatus.IDLE,
                statusDetail = errorMessage ?: "Waiting for screen capture.",
                lastErrorMessage = errorMessage
            )
        }
        appendDiagnostic(
            level = if (errorMessage != null) DiagnosticLevel.ERROR else DiagnosticLevel.INFO,
            source = "Capture",
            message = errorMessage ?: "Screen capture stopped"
        )
    }

    fun onOverlayVisibilityChanged(visible: Boolean) {
        _uiState.update { it.copy(isOverlayVisible = visible) }
    }

    fun toggleOverlayCollapsed() {
        _uiState.update { it.copy(isOverlayCollapsed = !it.isOverlayCollapsed) }
    }

    fun toggleOverlayCompactSize() {
        _uiState.update { it.copy(isOverlayCompact = !it.isOverlayCompact) }
    }

    fun toggleSideToMove() {
        val currentSide = _uiState.value.sideToMove
        val flipped = currentSide.opposite()
        val updated = positionTracker.overrideSideToMove(flipped) ?: return
        val fen = FenGenerator.toFen(updated)
        _uiState.update {
            it.copy(
                sideToMove = flipped,
                currentFen = fen,
                statusDetail = "Turn switched manually to ${flipped.name.lowercase()}"
            )
        }
        if (latestSettings.autoAnalyze && _uiState.value.isCapturing) {
            mainScope.launch {
                stockfishClient.analyzePosition(updated, fen, latestSettings.analysisDepth)
            }
        }
    }

    fun triggerManualAnalysis() {
        val pos = positionTracker.currentPosition ?: return
        val fen = FenGenerator.toFen(pos)
        mainScope.launch {
            stockfishClient.analyzePosition(pos, fen, latestSettings.analysisDepth)
        }
    }

    fun processCapturedFrame(frame: PixelFrame) {
        if (!_uiState.value.isCapturing) return
        // Drop frame if previous frame is still being analyzed so CPU/memory stay bounded
        if (!isProcessingFrame.compareAndSet(false, true)) return

        visionScope.launch {
            try {
                if (stabilityTracker.canSkipStaticFrame(frame, lastDetectedBounds)) {
                    return@launch
                }

                val recognized = recognitionPipeline.recognize(frame)
                if (recognized != null) {
                    lastDetectedBounds = recognized.bounds
                }

                val outcome = stabilityTracker.evaluate(
                    frame = frame,
                    recognized = recognized,
                    confidenceThreshold = latestSettings.confidenceThreshold
                )

                when (outcome) {
                    StabilityOutcome.UnchangedSkip -> Unit

                    is StabilityOutcome.Stabilizing -> {
                        _uiState.update {
                            it.copy(
                                recognitionStatus = RecognitionStatus.RECOGNIZING_BOARD,
                                recognitionConfidence = outcome.confidence,
                                statusDetail = "Waiting for stable position (${outcome.consecutiveCount}/2)..."
                            )
                        }
                    }

                    is StabilityOutcome.BoardNotFound -> {
                        if (outcome.consecutiveFailures >= 4) {
                            stockfishClient.stopSearch()
                            _uiState.update {
                                it.copy(
                                    recognitionStatus = RecognitionStatus.PAUSED,
                                    recognitionConfidence = 0f,
                                    statusDetail = "Detecting chessboard (paused — none visible)..."
                                )
                            }
                        } else {
                            _uiState.update {
                                it.copy(
                                    recognitionStatus = RecognitionStatus.RECOGNIZING_BOARD,
                                    statusDetail = "Detecting chessboard..."
                                )
                            }
                        }
                    }

                    is StabilityOutcome.LowConfidence -> {
                        stockfishClient.stopSearch()
                        val pct = (outcome.confidence * 100).toInt()
                        _uiState.update {
                            it.copy(
                                recognitionStatus = RecognitionStatus.LOW_CONFIDENCE,
                                recognitionConfidence = outcome.confidence,
                                statusDetail = "Recognition confidence too low ($pct%)."
                            )
                        }
                    }

                    is StabilityOutcome.Confirmed -> {
                        handleConfirmedBoard(outcome)
                    }
                }
            } catch (t: Throwable) {
                appendDiagnostic(DiagnosticLevel.ERROR, "Vision", "Frame processing failed: ${t.message}")
            } finally {
                isProcessingFrame.set(false)
            }
        }
    }

    private suspend fun handleConfirmedBoard(outcome: StabilityOutcome.Confirmed) {
        val result = outcome.result
        when (val update = positionTracker.updateFromRecognizedBoard(result.squares, result.highlightedPieceColors)) {
            PositionUpdate.Unchanged -> Unit

            is PositionUpdate.Invalid -> {
                stockfishClient.stopSearch()
                val errText = update.errors.joinToString("; ")
                _uiState.update {
                    it.copy(
                        recognitionStatus = RecognitionStatus.LOW_CONFIDENCE,
                        recognitionConfidence = result.overallConfidence,
                        boardOrientation = result.orientation,
                        recognizedPieces = result.squares,
                        statusDetail = "Recognition confidence too low ($errText)"
                    )
                }
                appendDiagnostic(DiagnosticLevel.WARNING, "Validator", errText)
            }

            is PositionUpdate.Advanced -> {
                val fen = FenGenerator.toFen(update.position)
                onValidPositionReady(
                    position = update.position,
                    fen = fen,
                    result = result,
                    detail = "Analysing position (${update.lastMoveSan})"
                )
            }

            is PositionUpdate.Reset -> {
                val fen = FenGenerator.toFen(update.position)
                onValidPositionReady(
                    position = update.position,
                    fen = fen,
                    result = result,
                    detail = update.reason
                )
            }
        }
    }

    private suspend fun onValidPositionReady(
        position: com.stockfishlive.assistant.chess.ChessPosition,
        fen: String,
        result: com.stockfishlive.assistant.recognition.RecognizedFrameResult,
        detail: String
    ) {
        val engStatus = _uiState.value.engineStatus
        val engineAvailable = engStatus != EngineStatus.BINARY_MISSING && engStatus != EngineStatus.ERROR
        _uiState.update {
            it.copy(
                recognitionConfidence = result.overallConfidence,
                boardOrientation = result.orientation,
                currentFen = fen,
                recognizedPieces = result.squares,
                sideToMove = position.sideToMove,
                moveHistory = position.moveHistory,
                recognitionStatus = if (latestSettings.autoAnalyze && engineAvailable) {
                    RecognitionStatus.ANALYZING
                } else {
                    RecognitionStatus.READY
                },
                statusDetail = if (engineAvailable) detail else "Engine unavailable",
                lastErrorMessage = null
            )
        }

        if (latestSettings.autoAnalyze && engineAvailable) {
            stockfishClient.analyzePosition(position, fen, latestSettings.analysisDepth)
        }
    }

    fun appendDiagnostic(level: DiagnosticLevel, source: String, message: String) {
        val entry = DiagnosticEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            source = source,
            message = message
        )
        _uiState.update { state ->
            state.copy(diagnostics = (listOf(entry) + state.diagnostics).take(40))
        }
    }

    fun clearDiagnostics() {
        _uiState.update { it.copy(diagnostics = emptyList()) }
    }

    fun shutdown() {
        mainScope.launch {
            stockfishClient.shutdown()
        }
    }
}
