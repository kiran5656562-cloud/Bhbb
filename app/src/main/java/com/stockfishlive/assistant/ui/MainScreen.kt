package com.stockfishlive.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stockfishlive.assistant.model.AssistantUiState
import com.stockfishlive.assistant.model.BoardOrientation
import com.stockfishlive.assistant.model.ChessPiece
import com.stockfishlive.assistant.model.DiagnosticLevel
import com.stockfishlive.assistant.model.EngineStatus
import com.stockfishlive.assistant.model.PieceColor
import com.stockfishlive.assistant.model.PieceType
import com.stockfishlive.assistant.model.RecognitionStatus
import com.stockfishlive.assistant.recognition.BoardCoordinateMapper
import com.stockfishlive.assistant.ui.theme.AmberActive
import com.stockfishlive.assistant.ui.theme.BgObsidian
import com.stockfishlive.assistant.ui.theme.BorderSubtle
import com.stockfishlive.assistant.ui.theme.EmeraldReady
import com.stockfishlive.assistant.ui.theme.RedError
import com.stockfishlive.assistant.ui.theme.SkyMove
import com.stockfishlive.assistant.ui.theme.SurfaceCard
import com.stockfishlive.assistant.ui.theme.SurfaceElevated
import com.stockfishlive.assistant.ui.theme.TextPrimary
import com.stockfishlive.assistant.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: AssistantUiState,
    onStartRecognition: () -> Unit,
    onStopRecognition: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onToggleOverlay: () -> Unit,
    onToggleSideToMove: () -> Unit,
    onAnalyzeNow: () -> Unit,
    onRecheckEngine: () -> Unit,
    onClearDiagnostics: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current

    Scaffold(
        containerColor = BgObsidian,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Stockfish Live Assistant",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Read-only observation & local engine analysis",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = BgObsidian,
                    titleContentColor = TextPrimary
                ),
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = TextPrimary
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Primary controls: Start / Stop / Overlay
            SectionCard(title = "Observation Controls") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onStartRecognition,
                        enabled = !state.isCapturing,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldReady,
                            contentColor = Color(0xFF032318)
                        )
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Start Recognition", fontWeight = FontWeight.SemiBold)
                    }

                    OutlinedButton(
                        onClick = onStopRecognition,
                        enabled = state.isCapturing,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = RedError)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Stop Recognition", fontWeight = FontWeight.SemiBold)
                    }
                }

                Spacer(Modifier.height(8.dp))

                OutlinedButton(
                    onClick = if (state.hasOverlayPermission) onToggleOverlay else onRequestOverlayPermission,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when {
                            !state.hasOverlayPermission -> "Grant Floating Overlay Permission"
                            state.isOverlayVisible -> "Hide Floating Window"
                            else -> "Show Floating Window"
                        }
                    )
                }
            }

            // Permissions & Stockfish Engine Status
            SectionCard(title = "System & Engine Status") {
                StatusRow(
                    label = "Screen-capture permission",
                    value = if (state.hasCapturePermission) "Granted" else "Not granted",
                    accentColor = if (state.hasCapturePermission) EmeraldReady else AmberActive
                )
                StatusRow(
                    label = "Overlay permission",
                    value = if (state.hasOverlayPermission) "Granted" else "Required",
                    accentColor = if (state.hasOverlayPermission) EmeraldReady else AmberActive,
                    actionLabel = if (!state.hasOverlayPermission) "Grant" else null,
                    onAction = onRequestOverlayPermission
                )
                StatusRow(
                    label = "Stockfish engine",
                    value = state.engineStatus.displayLabel,
                    accentColor = when (state.engineStatus) {
                        EngineStatus.READY, EngineStatus.ANALYZING -> EmeraldReady
                        EngineStatus.STARTING -> AmberActive
                        EngineStatus.BINARY_MISSING -> AmberActive
                        EngineStatus.ERROR -> RedError
                        EngineStatus.UNINITIALIZED -> TextSecondary
                    },
                    actionLabel = "Recheck",
                    onAction = onRecheckEngine
                )
                Text(
                    text = state.engineDetailMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.engineStatus == EngineStatus.BINARY_MISSING) AmberActive else TextSecondary
                )
            }

            // Live Recognition & Stockfish Analysis Readout
            SectionCard(title = "Live Position & Analysis") {
                val recStatusColor = when (state.recognitionStatus) {
                    RecognitionStatus.READY -> EmeraldReady
                    RecognitionStatus.ANALYZING, RecognitionStatus.RECOGNIZING_BOARD -> AmberActive
                    RecognitionStatus.ERROR -> RedError
                    else -> TextSecondary
                }

                StatusRow(
                    label = "Recognition status",
                    value = state.recognitionStatus.displayLabel,
                    accentColor = recStatusColor
                )
                StatusRow(
                    label = "Recognition confidence",
                    value = "${(state.recognitionConfidence * 100).toInt()}%",
                    accentColor = if (state.recognitionConfidence >= 0.7f) EmeraldReady else TextPrimary
                )
                StatusRow(
                    label = "Board orientation",
                    value = state.boardOrientation.label,
                    accentColor = TextPrimary
                )
                StatusRow(
                    label = "Side to move",
                    value = if (state.sideToMove == PieceColor.WHITE) "White" else "Black",
                    accentColor = SkyMove,
                    actionLabel = if (state.currentFen.isNotEmpty()) "Switch" else null,
                    onAction = onToggleSideToMove
                )

                Spacer(Modifier.height(6.dp))

                // Current Best Move Card
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceElevated)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                        .padding(12.dp)
                ) {
                    val rec = state.recommendation
                    if (rec == null) {
                        Column {
                            Text(
                                text = "Best move: —",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = state.statusDetail,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${rec.pieceName}: ${rec.sanNotation} (${rec.arrowDisplay})",
                                    color = SkyMove,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    text = rec.evaluationText,
                                    color = if (rec.evaluationText.startsWith("-")) RedError else EmeraldReady,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Text(
                                text = "Search depth: ${rec.depth}  •  PV: ${rec.pvLine.ifBlank { rec.uciMove }}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Current FEN row
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(BgObsidian)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Current FEN", style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = state.currentFen.ifBlank { "No position recognized yet" },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row {
                        if (state.currentFen.isNotBlank()) {
                            IconButton(onClick = onAnalyzeNow, modifier = Modifier.size(32.dp)) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = "Re-analyse FEN",
                                    tint = EmeraldReady,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { clipboardManager.setText(AnnotatedString(state.currentFen)) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = "Copy FEN",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }

                // Recognized board verification preview
                if (state.recognizedPieces.size == 64) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Recognized Board Preview",
                        style = MaterialTheme.typography.bodySmall
                    )
                    RecognizedMiniBoard(
                        pieces = state.recognizedPieces,
                        orientation = state.boardOrientation
                    )
                }
            }

            // Error & Diagnostic Panel
            SectionCard(
                title = "Diagnostics & Errors",
                trailing = {
                    if (state.diagnostics.isNotEmpty()) {
                        TextButton(onClick = onClearDiagnostics) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear", fontSize = 12.sp)
                        }
                    }
                }
            ) {
                if (state.lastErrorMessage != null) {
                    Text(
                        text = state.lastErrorMessage,
                        color = RedError,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(4.dp))
                }

                if (state.diagnostics.isEmpty()) {
                    Text(
                        text = "No diagnostic events recorded yet.",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.diagnostics.take(10).forEach { entry ->
                            val color = when (entry.level) {
                                DiagnosticLevel.ERROR -> RedError
                                DiagnosticLevel.WARNING -> AmberActive
                                DiagnosticLevel.INFO -> TextSecondary
                            }
                            Text(
                                text = "[${fmt.format(Date(entry.timestampMs))}] ${entry.source}: ${entry.message}",
                                color = color,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }

            // Non-automation safety notice
            Text(
                text = "Read-only assistant: observes screen frames locally and displays Stockfish move recommendations. Never taps, drags, or automates moves.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 16.dp)
            )
        }
    }
}

@Composable
private fun RecognizedMiniBoard(
    pieces: List<ChessPiece?>,
    orientation: BoardOrientation
) {
    Column(
        modifier = Modifier
            .fillMaxWidth(0.72f)
            .aspectRatio(1f)
            .border(1.dp, BorderSubtle, RoundedCornerShape(4.dp))
    ) {
        for (row in 0 until 8) {
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                for (col in 0 until 8) {
                    val coord = BoardCoordinateMapper.screenGridToSquare(row, col, orientation)
                    val piece = pieces[coord.boardIndex]
                    val isLight = (row + col) % 2 == 0
                    val bg = if (isLight) Color(0xFFD6DFEA) else Color(0xFF6B859E)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .background(bg),
                        contentAlignment = Alignment.Center
                    ) {
                        if (piece != null) {
                            Text(
                                text = pieceUnicodeSymbol(piece),
                                fontSize = 15.sp,
                                color = if (piece.color == PieceColor.WHITE) Color(0xFFFFFFFF) else Color(0xFF111827)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun pieceUnicodeSymbol(piece: ChessPiece): String {
    return when (piece.color) {
        PieceColor.WHITE -> when (piece.type) {
            PieceType.KING -> "♔"
            PieceType.QUEEN -> "♕"
            PieceType.ROOK -> "♖"
            PieceType.BISHOP -> "♗"
            PieceType.KNIGHT -> "♘"
            PieceType.PAWN -> "♙"
        }
        PieceColor.BLACK -> when (piece.type) {
            PieceType.KING -> "♚"
            PieceType.QUEEN -> "♛"
            PieceType.ROOK -> "♜"
            PieceType.BISHOP -> "♝"
            PieceType.KNIGHT -> "♞"
            PieceType.PAWN -> "♟"
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceCard)
            .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            trailing?.invoke()
        }
        content()
    }
}

@Composable
private fun StatusRow(
    label: String,
    value: String,
    accentColor: Color,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = value,
                color = accentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onAction) {
                    Text(actionLabel, fontSize = 12.sp, color = SkyMove)
                }
            }
        }
    }
}
