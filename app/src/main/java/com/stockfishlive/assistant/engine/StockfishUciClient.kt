package com.stockfishlive.assistant.engine

import com.stockfishlive.assistant.chess.ChessPosition
import com.stockfishlive.assistant.chess.SanFormatter
import com.stockfishlive.assistant.model.BestMoveRecommendation
import com.stockfishlive.assistant.model.EngineStatus
import com.stockfishlive.assistant.model.PieceColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter

data class StockfishClientState(
    val status: EngineStatus = EngineStatus.UNINITIALIZED,
    val detailMessage: String = "Engine not started",
    val engineName: String? = null,
    val recommendation: BestMoveRecommendation? = null
)

/**
 * Real local Stockfish native process and UCI protocol client.
 * Communicates strictly over stdin/stdout with the genuine ARM64 binary.
 */
class StockfishUciClient(
    private val binaryManager: StockfishBinaryManager,
    private val onDiagnostic: (String, Boolean) -> Unit = { _, _ -> }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val commandMutex = Mutex()

    private val _state = MutableStateFlow(StockfishClientState())
    val state: StateFlow<StockfishClientState> = _state.asStateFlow()

    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var readerJob: Job? = null
    private var executableCandidates: List<StockfishBinaryStatus.Available> = emptyList()
    private var executableFile: File? = null

    private var uciOkDeferred: CompletableDeferred<Unit>? = null
    private var readyOkDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var acceptingSearchOutput: Boolean = false
    private var activePosition: ChessPosition? = null
    private var activeFen: String? = null
    private var configuredThreads: Int = 2
    private var configuredHashMb: Int = 64
    private var restartAttempts: Int = 0

    suspend fun initialize(threads: Int, hashMb: Int): Boolean = commandMutex.withLock {
        configuredThreads = threads.coerceIn(1, 8)
        configuredHashMb = hashMb.coerceIn(16, 512)

        if (process?.isAlive == true && _state.value.status == EngineStatus.READY) {
            applyOptionsLocked(configuredThreads, configuredHashMb)
            return true
        }

        return when (val result = binaryManager.prepareExecutableCandidates()) {
            is StockfishCandidatesResult.Missing -> {
                _state.value = StockfishClientState(
                    status = EngineStatus.BINARY_MISSING,
                    detailMessage = result.message
                )
                onDiagnostic(result.message, true)
                false
            }
            is StockfishCandidatesResult.Invalid -> {
                _state.value = StockfishClientState(
                    status = EngineStatus.ERROR,
                    detailMessage = result.message
                )
                onDiagnostic(result.message, true)
                false
            }
            is StockfishCandidatesResult.Ready -> {
                executableCandidates = result.candidates
                launchAnyCandidateLocked()
            }
        }
    }

    suspend fun updateOptions(threads: Int, hashMb: Int) = commandMutex.withLock {
        val t = threads.coerceIn(1, 8)
        val h = hashMb.coerceIn(16, 512)
        if (t == configuredThreads && h == configuredHashMb) return@withLock
        configuredThreads = t
        configuredHashMb = h
        if (process?.isAlive == true) {
            stopAndSyncLocked()
            applyOptionsLocked(t, h)
            if (_state.value.status == EngineStatus.ANALYZING) {
                _state.value = _state.value.copy(
                    status = EngineStatus.READY,
                    detailMessage = "Stockfish ready (${t}T / ${h}MB)"
                )
            }
        }
    }

    suspend fun stopSearch() = commandMutex.withLock {
        acceptingSearchOutput = false
        if (process?.isAlive == true) {
            sendLineLocked("stop")
            if (_state.value.status == EngineStatus.ANALYZING) {
                _state.value = _state.value.copy(status = EngineStatus.READY)
            }
        }
    }

    suspend fun analyzePosition(
        position: ChessPosition,
        fen: String,
        depth: Int
    ) = commandMutex.withLock {
        if (process?.isAlive != true) {
            val ok = if (executableFile != null) {
                launchProcessLocked(executableFile!!)
            } else {
                initializeWithoutLock()
            }
            if (!ok) return@withLock
        }

        // Stop any in-flight search and wait for readyok so stale info/bestmove lines drain
        // before activePosition is replaced.
        stopAndSyncLocked()

        activePosition = position
        activeFen = fen
        acceptingSearchOutput = true

        _state.value = _state.value.copy(
            status = EngineStatus.ANALYZING,
            detailMessage = "Analysing depth $depth..."
        )

        sendLineLocked("position fen $fen")
        sendLineLocked("go depth ${depth.coerceIn(4, 30)}")
    }

    suspend fun shutdown() = commandMutex.withLock {
        acceptingSearchOutput = false
        shutdownLocked()
        _state.value = StockfishClientState(
            status = EngineStatus.UNINITIALIZED,
            detailMessage = "Engine stopped"
        )
    }

    private suspend fun initializeWithoutLock(): Boolean {
        return when (val result = binaryManager.prepareExecutableCandidates()) {
            is StockfishCandidatesResult.Ready -> {
                executableCandidates = result.candidates
                launchAnyCandidateLocked()
            }
            is StockfishCandidatesResult.Missing -> {
                _state.value = StockfishClientState(EngineStatus.BINARY_MISSING, result.message)
                false
            }
            is StockfishCandidatesResult.Invalid -> {
                _state.value = StockfishClientState(EngineStatus.ERROR, result.message)
                false
            }
        }
    }

    private suspend fun launchAnyCandidateLocked(): Boolean {
        var lastErrorMsg = "Unable to launch Stockfish executable."
        for (candidate in executableCandidates) {
            onDiagnostic(candidate.sourceDescription, false)
            if (launchProcessLocked(candidate.executableFile)) {
                executableFile = candidate.executableFile
                return true
            }
            lastErrorMsg = _state.value.detailMessage
        }
        _state.value = StockfishClientState(
            status = EngineStatus.ERROR,
            detailMessage = lastErrorMsg
        )
        return false
    }

    private suspend fun launchProcessLocked(file: File): Boolean {
        acceptingSearchOutput = false
        shutdownLocked()

        _state.value = StockfishClientState(
            status = EngineStatus.STARTING,
            detailMessage = "Launching local Stockfish process..."
        )

        return try {
            val pb = ProcessBuilder(file.absolutePath).apply {
                directory(file.parentFile)
                redirectErrorStream(true)
            }
            val started = pb.start()
            process = started
            writer = BufferedWriter(OutputStreamWriter(started.outputStream))

            uciOkDeferred = CompletableDeferred()
            readyOkDeferred = CompletableDeferred()

            readerJob = scope.launch {
                readOutputLoop(started)
            }

            sendLineLocked("uci")
            val gotUciOk = withTimeoutOrNull(4000L) { uciOkDeferred?.await() } != null
            if (!gotUciOk) {
                throw IllegalStateException("Stockfish did not respond with uciok within 4s")
            }

            applyOptionsLocked(configuredThreads, configuredHashMb)
            restartAttempts = 0
            _state.value = _state.value.copy(
                status = EngineStatus.READY,
                detailMessage = "Stockfish ready (${configuredThreads}T / ${configuredHashMb}MB)"
            )
            true
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            val rawMsg = t.message.orEmpty()
            val msg = if (rawMsg.contains("Permission denied", ignoreCase = true) ||
                rawMsg.contains("error=13", ignoreCase = true)
            ) {
                "Blocked by Android SELinux W^X policy running ${file.absolutePath}. " +
                    "Package binary as app/src/main/jniLibs/arm64-v8a/libstockfish.so ($rawMsg)"
            } else {
                "Failed to start Stockfish executable (${file.name}): $rawMsg"
            }
            onDiagnostic(msg, true)
            shutdownLocked()
            _state.value = StockfishClientState(
                status = EngineStatus.ERROR,
                detailMessage = msg
            )
            false
        }
    }

    private suspend fun stopAndSyncLocked() {
        acceptingSearchOutput = false
        if (process?.isAlive != true) return
        sendLineLocked("stop")
        readyOkDeferred = CompletableDeferred()
        sendLineLocked("isready")
        withTimeoutOrNull(1500L) { readyOkDeferred?.await() }
    }

    private suspend fun applyOptionsLocked(threads: Int, hashMb: Int) {
        sendLineLocked("setoption name Threads value $threads")
        sendLineLocked("setoption name Hash value $hashMb")
        readyOkDeferred = CompletableDeferred()
        sendLineLocked("isready")
        withTimeoutOrNull(3000L) { readyOkDeferred?.await() }
    }

    private fun sendLineLocked(cmd: String) {
        try {
            val w = writer ?: return
            w.write(cmd)
            w.newLine()
            w.flush()
        } catch (t: Throwable) {
            onDiagnostic("UCI write failed ($cmd): ${t.message}", true)
        }
    }

    private suspend fun readOutputLoop(proc: Process) {
        try {
            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    handleUciLine(line)
                }
            }
            val exitCode = proc.waitFor()
            if (process === proc) {
                onDiagnostic("Stockfish exited unexpectedly (code=$exitCode)", true)
                handleUnexpectedTermination()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (process === proc) {
                onDiagnostic("Stockfish stream error: ${t.message}", true)
                handleUnexpectedTermination()
            }
        }
    }

    private fun handleUciLine(line: String) {
        when (val parsed = UciProtocolParser.parseLine(line)) {
            UciParsedLine.UciOk -> uciOkDeferred?.complete(Unit)
            UciParsedLine.ReadyOk -> readyOkDeferred?.complete(Unit)
            is UciParsedLine.EngineIdName -> {
                _state.value = _state.value.copy(engineName = parsed.name)
            }
            is UciParsedLine.Info -> {
                if (!acceptingSearchOutput) return
                val pos = activePosition ?: return
                val pvMove = parsed.pvMoves.firstOrNull() ?: return
                val formatted = SanFormatter.formatUciMove(pos, pvMove) ?: return
                val (evalText, whiteCp) = UciProtocolParser.formatEvaluation(
                    scoreCpSideToMove = parsed.scoreCpSideToMove,
                    scoreMateSideToMove = parsed.scoreMateSideToMove,
                    sideToMove = pos.sideToMove
                )
                val rec = BestMoveRecommendation(
                    pieceName = formatted.pieceName,
                    fromSquare = formatted.fromSquare,
                    toSquare = formatted.toSquare,
                    uciMove = pvMove,
                    sanNotation = formatted.sanNotation,
                    evaluationText = evalText,
                    evaluationCp = whiteCp,
                    mateIn = parsed.scoreMateSideToMove?.let {
                        if (pos.sideToMove == PieceColor.BLACK) -it else it
                    },
                    depth = parsed.depth,
                    pvLine = parsed.pvMoves.take(5).joinToString(" ")
                )
                _state.value = _state.value.copy(
                    status = EngineStatus.ANALYZING,
                    recommendation = rec,
                    detailMessage = "Depth ${parsed.depth} • $evalText"
                )
            }
            is UciParsedLine.BestMove -> {
                if (!acceptingSearchOutput) return
                acceptingSearchOutput = false
                val pos = activePosition
                val existing = _state.value.recommendation
                if (parsed.move == "(none)" || parsed.move == "0000") {
                    _state.value = _state.value.copy(
                        status = EngineStatus.READY,
                        recommendation = null,
                        detailMessage = "No legal moves (game over)"
                    )
                    return
                }
                val updatedRec = if (pos != null) {
                    val formatted = SanFormatter.formatUciMove(pos, parsed.move)
                    if (formatted != null) {
                        (existing ?: BestMoveRecommendation(
                            pieceName = formatted.pieceName,
                            fromSquare = formatted.fromSquare,
                            toSquare = formatted.toSquare,
                            uciMove = parsed.move,
                            sanNotation = formatted.sanNotation,
                            evaluationText = existing?.evaluationText ?: "0.0",
                            depth = existing?.depth ?: 0
                        )).copy(
                            pieceName = formatted.pieceName,
                            fromSquare = formatted.fromSquare,
                            toSquare = formatted.toSquare,
                            uciMove = parsed.move,
                            sanNotation = formatted.sanNotation
                        )
                    } else existing
                } else existing

                _state.value = _state.value.copy(
                    status = EngineStatus.READY,
                    recommendation = updatedRec,
                    detailMessage = "Analysis complete (depth ${updatedRec?.depth ?: 0})"
                )
            }
            is UciParsedLine.Ignored -> Unit
        }
    }

    private fun handleUnexpectedTermination() {
        acceptingSearchOutput = false
        val target = executableFile
        if (restartAttempts < MAX_RESTARTS && target != null) {
            restartAttempts++
            scope.launch {
                commandMutex.withLock {
                    launchProcessLocked(target)
                }
            }
        } else {
            _state.value = _state.value.copy(
                status = EngineStatus.ERROR,
                detailMessage = "Stockfish engine stopped unexpectedly. Check device ARM64 compatibility."
            )
        }
    }

    private fun shutdownLocked() {
        readerJob?.cancel()
        readerJob = null
        try {
            writer?.apply {
                write("quit\n")
                flush()
                close()
            }
        } catch (_: Throwable) {
        }
        writer = null
        try {
            process?.destroy()
        } catch (_: Throwable) {
        }
        process = null
    }

    companion object {
        private const val MAX_RESTARTS = 2
    }
}
