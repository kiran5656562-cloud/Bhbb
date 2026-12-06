package com.stockfishlive.assistant.engine

import com.stockfishlive.assistant.model.PieceColor
import java.util.Locale
import kotlin.math.abs

sealed interface UciParsedLine {
    data object UciOk : UciParsedLine
    data object ReadyOk : UciParsedLine
    data class EngineIdName(val name: String) : UciParsedLine
    data class Info(
        val depth: Int,
        val selectiveDepth: Int?,
        val scoreCpSideToMove: Int?,
        val scoreMateSideToMove: Int?,
        val nodes: Long?,
        val nps: Long?,
        val pvMoves: List<String>
    ) : UciParsedLine
    data class BestMove(
        val move: String,
        val ponder: String?
    ) : UciParsedLine
    data class InfoString(val text: String) : UciParsedLine
    data class Ignored(val raw: String) : UciParsedLine
}

object UciProtocolParser {

    fun parseLine(line: String): UciParsedLine {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return UciParsedLine.Ignored(line)

        if (trimmed == "uciok") return UciParsedLine.UciOk
        if (trimmed == "readyok") return UciParsedLine.ReadyOk
        if (trimmed.startsWith("id name ")) {
            return UciParsedLine.EngineIdName(trimmed.removePrefix("id name ").trim())
        }
        if (trimmed.startsWith("info string ")) {
            return UciParsedLine.InfoString(trimmed.removePrefix("info string ").trim())
        }

        if (trimmed.startsWith("bestmove ")) {
            val tokens = trimmed.split(Regex("\\s+"))
            val best = tokens.getOrNull(1) ?: return UciParsedLine.Ignored(line)
            val ponderIdx = tokens.indexOf("ponder")
            val ponder = if (ponderIdx >= 0) tokens.getOrNull(ponderIdx + 1) else null
            return UciParsedLine.BestMove(best, ponder)
        }

        if (trimmed.startsWith("info ")) {
            return parseInfoLine(trimmed)
        }

        return UciParsedLine.Ignored(line)
    }

    private fun parseInfoLine(trimmed: String): UciParsedLine {
        val tokens = trimmed.split(Regex("\\s+"))
        var depth: Int? = null
        var selDepth: Int? = null
        var scoreCp: Int? = null
        var scoreMate: Int? = null
        var nodes: Long? = null
        var nps: Long? = null
        var pvMoves: List<String> = emptyList()
        var isUpperOrLowerBound = false

        var i = 1
        while (i < tokens.size) {
            when (tokens[i]) {
                "depth" -> {
                    depth = tokens.getOrNull(i + 1)?.toIntOrNull()
                    i += 2
                }
                "seldepth" -> {
                    selDepth = tokens.getOrNull(i + 1)?.toIntOrNull()
                    i += 2
                }
                "nodes" -> {
                    nodes = tokens.getOrNull(i + 1)?.toLongOrNull()
                    i += 2
                }
                "nps" -> {
                    nps = tokens.getOrNull(i + 1)?.toLongOrNull()
                    i += 2
                }
                "score" -> {
                    val kind = tokens.getOrNull(i + 1)
                    val value = tokens.getOrNull(i + 2)?.toIntOrNull()
                    if (kind == "cp") scoreCp = value
                    if (kind == "mate") scoreMate = value
                    val boundCheck = tokens.getOrNull(i + 3)
                    if (boundCheck == "upperbound" || boundCheck == "lowerbound") {
                        isUpperOrLowerBound = true
                    }
                    i += 3
                }
                "pv" -> {
                    pvMoves = tokens.subList(i + 1, tokens.size)
                    break
                }
                else -> i++
            }
        }

        // Ignore shallow bound-only lines without PV/depth
        if (depth == null || (scoreCp == null && scoreMate == null) || pvMoves.isEmpty()) {
            return UciParsedLine.Ignored(trimmed)
        }
        if (isUpperOrLowerBound && depth < 4) {
            return UciParsedLine.Ignored(trimmed)
        }

        return UciParsedLine.Info(
            depth = depth,
            selectiveDepth = selDepth,
            scoreCpSideToMove = scoreCp,
            scoreMateSideToMove = scoreMate,
            nodes = nodes,
            nps = nps,
            pvMoves = pvMoves
        )
    }

    /**
     * Converts Stockfish's side-to-move centipawn or mate score into White-relative notation
     * (e.g. "+1.2", "-0.6", "#3", "-#2") so evaluations remain consistent across turns.
     */
    fun formatEvaluation(
        scoreCpSideToMove: Int?,
        scoreMateSideToMove: Int?,
        sideToMove: PieceColor
    ): Pair<String, Int?> {
        val signMultiplier = if (sideToMove == PieceColor.BLACK) -1 else 1
        if (scoreMateSideToMove != null) {
            val whiteMate = scoreMateSideToMove * signMultiplier
            val text = if (whiteMate > 0) "+#$whiteMate" else "-#${abs(whiteMate)}"
            return text to null
        }
        if (scoreCpSideToMove != null) {
            val whiteCp = scoreCpSideToMove * signMultiplier
            val pawns = whiteCp / 100.0
            val formatted = when {
                whiteCp > 0 -> String.format(Locale.US, "+%.1f", pawns)
                whiteCp < 0 -> String.format(Locale.US, "%.1f", pawns)
                else -> "0.0"
            }
            return formatted to whiteCp
        }
        return "0.0" to 0
    }
}
