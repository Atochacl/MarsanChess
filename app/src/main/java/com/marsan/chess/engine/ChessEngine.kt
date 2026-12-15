package com.marsan.chess.engine

import com.marsan.chess.data.model.Difficulty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * Motor interno (minimax + poda alfa-beta + quiescencia).
 * Solo se usa como RESPALDO cuando Stockfish no está disponible.
 */
class ChessEngine {

    companion object {
        private const val INF = 1_000_000

        // Tiempo máximo por jugada (ms) en los niveles con iterative deepening
        private const val TIME_LEVEL_3 = 1_200L
        private const val TIME_LEVEL_4 = 2_500L
        private const val TIME_LEVEL_5 = 4_000L

        // Desde esta jugada el nivel Maestro comete algún descuido ocasional
        private const val MASTER_FATIGUE_THRESHOLD = 30
    }

    private var moveCount = 0

    // ===================== API PRINCIPAL =====================

    suspend fun getBestMove(board: Board, difficulty: Difficulty, color: PieceColor): Move? =
        withContext(Dispatchers.Default) {
            moveCount++
            val legalMoves = MoveGenerator.generateLegalMoves(board, color)
            if (legalMoves.isEmpty()) return@withContext null

            val depth = difficulty.depth
            when (difficulty) {
                Difficulty.LEVEL_1 -> legalMoves.random()
                Difficulty.LEVEL_2 -> getLevel2Move(board, legalMoves, color)
                Difficulty.LEVEL_3 -> iterativeDeepening(board, legalMoves, color, depth, TIME_LEVEL_3)
                Difficulty.LEVEL_4 -> iterativeDeepening(board, legalMoves, color, depth, TIME_LEVEL_4)
                Difficulty.LEVEL_5 -> getMasterMove(board, legalMoves, color, depth)
            }
        }

    fun resetMoveCount() { moveCount = 0 }

    // ===================== NIVELES =====================

    private fun getLevel2Move(board: Board, moves: List<Move>, color: PieceColor): Move {
        val r = Random.nextFloat()
        return when {
            r < 0.40f -> moves.random()
            r < 0.65f -> moves.filter { board[it.toRow, it.toCol] != null }
                .maxByOrNull { board[it.toRow, it.toCol]?.value ?: 0 } ?: moves.random()
            else -> search(board, moves, color, 1, Long.MAX_VALUE) ?: moves.first()
        }
    }

    private fun getMasterMove(board: Board, moves: List<Move>, color: PieceColor, depth: Int): Move {
        val fatigue = moveCount > MASTER_FATIGUE_THRESHOLD
        return if (fatigue && Random.nextFloat() < 0.08f)
            Evaluator.sortMoves(board, moves).take(3).random()
        else iterativeDeepening(board, moves, color, depth, TIME_LEVEL_5)
    }

    // ===================== BÚSQUEDA =====================

    /**
     * Iterative deepening: busca a profundidad 1, 2, ... hasta [maxDepth]
     * sin pasarse de [timeLimitMs]. Si se acaba el tiempo a mitad de una
     * profundidad, se queda con el mejor resultado obtenido hasta ahí.
     */
    private fun iterativeDeepening(
        board: Board, moves: List<Move>, color: PieceColor,
        maxDepth: Int, timeLimitMs: Long
    ): Move {
        val deadline = System.currentTimeMillis() + timeLimitMs
        var bestMove = Evaluator.sortMoves(board, moves).first()
        for (d in 1..maxDepth) {
            if (System.currentTimeMillis() >= deadline) break
            search(board, moves, color, d, deadline)?.let { bestMove = it }
        }
        return bestMove
    }

    /** Raíz del minimax: devuelve la mejor jugada (o null si no alcanzó a evaluar ninguna). */
    private fun search(
        board: Board, moves: List<Move>, color: PieceColor, depth: Int, deadline: Long
    ): Move? {
        val maximize = color == PieceColor.WHITE
        var bestMove: Move? = null
        var bestScore = if (maximize) -INF else INF
        var alpha = -INF; var beta = INF

        for (move in Evaluator.sortMoves(board, moves)) {
            if (System.currentTimeMillis() >= deadline) break
            val score = alphaBeta(board.applyMove(move), depth - 1, alpha, beta, !maximize, deadline)
            if (maximize) {
                if (score > bestScore) { bestScore = score; bestMove = move }
                alpha = maxOf(alpha, score)
            } else {
                if (score < bestScore) { bestScore = score; bestMove = move }
                beta = minOf(beta, score)
            }
            if (beta <= alpha) break
        }
        return bestMove
    }

    private fun alphaBeta(
        board: Board, depth: Int, alpha: Int, beta: Int, maximize: Boolean, deadline: Long
    ): Int {
        if (System.currentTimeMillis() >= deadline) return Evaluator.evaluate(board)
        if (depth == 0) return quiescence(board, alpha, beta, maximize, deadline)

        val color = if (maximize) PieceColor.WHITE else PieceColor.BLACK
        val moves = MoveGenerator.generateLegalMoves(board, color)
        if (moves.isEmpty()) {
            // Mate: cuanto antes, mejor (o peor) la puntuación
            return if (MoveGenerator.isInCheck(board, color))
                if (maximize) -INF + (10 - depth) else INF - (10 - depth)
            else 0
        }

        var a = alpha; var b = beta
        var best = if (maximize) -INF else INF
        for (move in Evaluator.sortMoves(board, moves)) {
            if (System.currentTimeMillis() >= deadline) break
            val score = alphaBeta(board.applyMove(move), depth - 1, a, b, !maximize, deadline)
            if (maximize) { best = maxOf(best, score); a = maxOf(a, score) }
            else          { best = minOf(best, score); b = minOf(b, score) }
            if (b <= a) break
        }
        return best
    }

    /** Sigue solo las capturas para no cortar la búsqueda a mitad de un intercambio. */
    private fun quiescence(
        board: Board, alpha: Int, beta: Int, maximize: Boolean, deadline: Long
    ): Int {
        val standPat = Evaluator.evaluate(board)
        var a = alpha; var b = beta
        if (maximize) {
            if (standPat >= b) return standPat
            a = maxOf(a, standPat)
        } else {
            if (standPat <= a) return standPat
            b = minOf(b, standPat)
        }
        val color = if (maximize) PieceColor.WHITE else PieceColor.BLACK
        val captures = MoveGenerator.generateLegalMoves(board, color)
            .filter { board[it.toRow, it.toCol] != null || it.isEnPassant }
        var best = standPat
        for (move in Evaluator.sortMoves(board, captures)) {
            if (System.currentTimeMillis() >= deadline) break
            val score = quiescence(board.applyMove(move), a, b, !maximize, deadline)
            if (maximize) { best = maxOf(best, score); a = maxOf(a, score) }
            else          { best = minOf(best, score); b = minOf(b, score) }
            if (b <= a) break
        }
        return best
    }
}
