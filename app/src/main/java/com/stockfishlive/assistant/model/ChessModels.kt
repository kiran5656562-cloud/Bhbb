package com.stockfishlive.assistant.model

enum class PieceColor {
    WHITE,
    BLACK;

    fun opposite(): PieceColor = if (this == WHITE) BLACK else WHITE
}

enum class PieceType(
    val fenUpperChar: Char,
    val displayName: String,
    val sanPrefix: String
) {
    PAWN('P', "Pawn", ""),
    KNIGHT('N', "Knight", "N"),
    BISHOP('B', "Bishop", "B"),
    ROOK('R', "Rook", "R"),
    QUEEN('Q', "Queen", "Q"),
    KING('K', "King", "K");

    companion object {
        fun fromFenChar(c: Char): PieceType? = when (c.uppercaseChar()) {
            'P' -> PAWN
            'N' -> KNIGHT
            'B' -> BISHOP
            'R' -> ROOK
            'Q' -> QUEEN
            'K' -> KING
            else -> null
        }
    }
}

data class ChessPiece(
    val color: PieceColor,
    val type: PieceType
) {
    fun toFenChar(): Char = if (color == PieceColor.WHITE) {
        type.fenUpperChar
    } else {
        type.fenUpperChar.lowercaseChar()
    }

    companion object {
        fun fromFenChar(c: Char): ChessPiece? {
            val type = PieceType.fromFenChar(c) ?: return null
            val color = if (c.isUpperCase()) PieceColor.WHITE else PieceColor.BLACK
            return ChessPiece(color, type)
        }
    }
}

/**
 * Chessboard coordinate where file 0..7 = a..h and rank 0..7 = 1..8.
 */
data class SquareCoord(
    val file: Int,
    val rank: Int
) {
    init {
        require(file in 0..7) { "File must be in 0..7, got $file" }
        require(rank in 0..7) { "Rank must be in 0..7, got $rank" }
    }

    val fileChar: Char get() = ('a' + file)
    val rankChar: Char get() = ('1' + rank)
    val algebraic: String get() = "$fileChar$rankChar"
    val boardIndex: Int get() = rank * 8 + file

    companion object {
        fun fromAlgebraic(notation: String): SquareCoord? {
            if (notation.length != 2) return null
            val f = notation[0].lowercaseChar() - 'a'
            val r = notation[1] - '1'
            if (f !in 0..7 || r !in 0..7) return null
            return SquareCoord(f, r)
        }

        fun fromIndex(index: Int): SquareCoord {
            require(index in 0..63)
            return SquareCoord(index % 8, index / 8)
        }
    }
}

data class CastlingRights(
    val whiteKingSide: Boolean = true,
    val whiteQueenSide: Boolean = true,
    val blackKingSide: Boolean = true,
    val blackQueenSide: Boolean = true
) {
    fun toFenString(): String = buildString {
        if (whiteKingSide) append('K')
        if (whiteQueenSide) append('Q')
        if (blackKingSide) append('k')
        if (blackQueenSide) append('q')
        if (isEmpty()) append('-')
    }

    companion object {
        val NONE = CastlingRights(false, false, false, false)

        fun fromFenString(str: String): CastlingRights {
            if (str == "-" || str.isBlank()) return NONE
            return CastlingRights(
                whiteKingSide = 'K' in str,
                whiteQueenSide = 'Q' in str,
                blackKingSide = 'k' in str,
                blackQueenSide = 'q' in str
            )
        }
    }
}

enum class BoardOrientation(val label: String) {
    WHITE_AT_BOTTOM("White at bottom (a1 bottom-left)"),
    BLACK_AT_BOTTOM("Black at bottom (h1 top-left)"),
    UNKNOWN("Unknown")
}

data class BoardBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val frameWidth: Int,
    val frameHeight: Int
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val squareWidth: Float get() = width / 8f
    val squareHeight: Float get() = height / 8f
}

enum class RecognitionStatus(val displayLabel: String) {
    IDLE("Idle"),
    RECOGNIZING_BOARD("Recognising board"),
    ANALYZING("Analysing"),
    READY("Ready"),
    PAUSED("Paused"),
    LOW_CONFIDENCE("Paused"),
    ERROR("Error")
}

enum class EngineStatus(val displayLabel: String) {
    UNINITIALIZED("Not initialized"),
    BINARY_MISSING("Stockfish binary missing"),
    STARTING("Starting engine"),
    READY("Ready"),
    ANALYZING("Analysing"),
    ERROR("Engine error")
}

data class BestMoveRecommendation(
    val pieceName: String,
    val fromSquare: String,
    val toSquare: String,
    val uciMove: String,
    val sanNotation: String,
    val evaluationText: String,
    val evaluationCp: Int? = null,
    val mateIn: Int? = null,
    val depth: Int = 0,
    val pvLine: String = ""
) {
    val arrowDisplay: String get() = "$fromSquare → $toSquare"
}

data class AssistantSettings(
    val overlayX: Int = 24,
    val overlayY: Int = 140,
    val analysisDepth: Int = 18,
    val engineThreads: Int = 2,
    val hashSizeMb: Int = 64,
    val confidenceThreshold: Float = 0.70f,
    val autoAnalyze: Boolean = true,
    val captureIntervalMs: Long = 500L
)

data class DiagnosticEntry(
    val timestampMs: Long,
    val level: DiagnosticLevel,
    val source: String,
    val message: String
)

enum class DiagnosticLevel {
    INFO,
    WARNING,
    ERROR
}

data class AssistantUiState(
    val isCapturing: Boolean = false,
    val isOverlayVisible: Boolean = false,
    val isOverlayCollapsed: Boolean = false,
    val isOverlayCompact: Boolean = true,
    val hasCapturePermission: Boolean = false,
    val hasOverlayPermission: Boolean = false,
    val recognitionStatus: RecognitionStatus = RecognitionStatus.IDLE,
    val engineStatus: EngineStatus = EngineStatus.UNINITIALIZED,
    val engineDetailMessage: String = "Checking Stockfish binary...",
    val recognitionConfidence: Float = 0f,
    val boardOrientation: BoardOrientation = BoardOrientation.UNKNOWN,
    val currentFen: String = "",
    val recognizedPieces: List<ChessPiece?> = emptyList(),
    val sideToMove: PieceColor = PieceColor.WHITE,
    val recommendation: BestMoveRecommendation? = null,
    val lastErrorMessage: String? = null,
    val statusDetail: String = "Grant permissions and press Start Recognition.",
    val moveHistory: List<String> = emptyList(),
    val diagnostics: List<DiagnosticEntry> = emptyList()
)
