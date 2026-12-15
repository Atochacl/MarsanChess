package com.marsan.chess.engine

import android.content.Context
import android.util.Log
import com.marsan.chess.data.model.Difficulty
import com.marsan.chess.data.model.GameEndReason
import com.marsan.chess.data.model.GameResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random

typealias IntPair = Pair<Int, Int>

data class GameState(
    val board: Board                        = Board(),
    val status: GameStatus                  = GameStatus.ONGOING,
    val currentTurn: PieceColor             = PieceColor.WHITE,
    val selectedSquare: IntPair?            = null,
    val legalMovesForSelected: List<Move>   = emptyList(),
    val lastMove: Move?                     = null,
    val playerTimeMs: Long                  = 0L,
    val cpuTimeMs: Long                     = 0L,
    val playerTimeLimitMs: Long             = 0L,
    val cpuTimeLimitMs: Long                = 0L,
    val isThinking: Boolean                 = false,
    /** Siempre desde la perspectiva de playerColor (en 2 jugadores, el Jugador 1). */
    val result: GameResult                  = GameResult.ONGOING,
    val endReason: GameEndReason            = GameEndReason.ONGOING,
    val moveHistory: List<Move>             = emptyList(),
    val boardHistory: List<Board>           = emptyList(),
    val capturedByPlayer: List<Piece>       = emptyList(),
    val capturedByCpu: List<Piece>          = emptyList(),
    val checkAttackers: List<IntPair>       = emptyList(),
    val usingStockfish: Boolean             = false,
    val pendingPromotion: PendingPromotion? = null,
    val twoPlayerMode: Boolean              = false    // true → no CPU, ambos humanos
)

data class PendingPromotion(
    val row: Int,
    val col: Int,
    val color: PieceColor,
    val baseMove: Move
)

/**
 * Lógica de una partida: turnos, relojes, deshacer, fin de partida y
 * jugadas de la CPU (Stockfish si está disponible, si no ChessEngine).
 *
 * En modo 2 jugadores "player" es el Jugador 1 y "cpu" el Jugador 2
 * (capturas y relojes se reparten igual).
 */
class GameController(
    val playerColor: PieceColor        = PieceColor.WHITE,
    private val difficulty: Difficulty = Difficulty.LEVEL_3,
    private val timeLimitSeconds: Long = 0L,
    private val scope: CoroutineScope,
    val twoPlayerMode: Boolean         = false,
    context: Context? = null           // null → sin Stockfish (2 jugadores)
) {
    private val internalEngine = ChessEngine()
    private val stockfish      = context?.let { StockfishEngine(it) }
    private var stockfishReady = false

    private val _state = MutableStateFlow(GameState())
    val state: StateFlow<GameState> = _state

    // ── Timers ───────────────────────────────────────────────────────
    private var playerTimerJob: Job? = null
    private var cpuTimerJob:    Job? = null

    // Tiempo consumido acumulado (ms) y marca de inicio del turno actual
    private var playerAccumMs = 0L
    private var cpuAccumMs    = 0L
    private var turnStartMs   = 0L

    private val limitMs: Long get() = timeLimitSeconds * 1000L
    private var fullMoveNumber = 1

    // ===================== INICIO =====================

    fun startGame() {
        val board = Board().apply { setup() }
        internalEngine.resetMoveCount()

        _state.value = GameState(
            board             = board,
            currentTurn       = PieceColor.WHITE,
            boardHistory      = listOf(board.copy()),
            playerTimeLimitMs = limitMs,
            cpuTimeLimitMs    = limitMs,
            twoPlayerMode     = twoPlayerMode
        )

        scope.launch(Dispatchers.IO) {
            stockfishReady = stockfish?.init() ?: false
            if (stockfishReady) {
                _state.value = _state.value.copy(usingStockfish = true)
                Log.d(TAG, "Stockfish ready ✓")
            }
        }

        // Blancas empiezan: en 2 jugadores siempre es un humano
        if (twoPlayerMode || playerColor == PieceColor.WHITE) startPlayerTurn()
        else startCpuTurn()
    }

    /** Color que juega el humano que tiene el turno. */
    private fun activeHumanColor(s: GameState) = if (twoPlayerMode) s.currentTurn else playerColor

    // ===================== TOQUE DEL JUGADOR =====================

    fun onSquareTapped(row: Int, col: Int) {
        val s = _state.value
        if (s.isThinking || s.result != GameResult.ONGOING) return
        if (s.pendingPromotion != null) return
        // En modo 2 jugadores ambos colores son humanos — no se bloquea por color
        if (!twoPlayerMode && s.currentTurn != playerColor) return

        val activeColor = activeHumanColor(s)
        if (s.selectedSquare != null) {
            val candidates = s.legalMovesForSelected.filter { it.toRow == row && it.toCol == col }
            if (candidates.isNotEmpty()) {
                if (candidates.any { it.promotion != null }) {
                    _state.value = s.copy(
                        selectedSquare        = null,
                        legalMovesForSelected = emptyList(),
                        pendingPromotion      = PendingPromotion(row, col, activeColor, candidates.first())
                    )
                } else {
                    applyPlayerMove(candidates.first())
                }
                return
            }
        }
        if (s.board[row, col]?.color == activeColor) {
            val legal = MoveGenerator.generateLegalMoves(s.board, activeColor)
            _state.value = s.copy(
                selectedSquare        = Pair(row, col),
                legalMovesForSelected = legal.filter { it.fromRow == row && it.fromCol == col }
            )
        } else {
            _state.value = s.copy(selectedSquare = null, legalMovesForSelected = emptyList())
        }
    }

    fun choosePromotion(pieceType: PieceType) {
        val s       = _state.value
        val pending = s.pendingPromotion ?: return
        val base    = pending.baseMove
        _state.value = s.copy(pendingPromotion = null)
        applyPlayerMove(Move(base.fromRow, base.fromCol, base.toRow, base.toCol, promotion = pieceType))
    }

    // ===================== DESHACER =====================

    /** Deshace las dos últimas medias jugadas (la propia y la respuesta). */
    fun undoMove() {
        val s = _state.value
        if (s.isThinking || s.result != GameResult.ONGOING) return
        if (s.pendingPromotion != null) return
        val history = s.boardHistory
        if (history.size < 3) return

        stopAllTimers()
        val newHistory     = history.dropLast(2)
        val restoredBoard  = newHistory.last()
        val newMoveHistory = s.moveHistory.dropLast(2)
        val (capturedPlayer, capturedCpu) = recalculateCaptured(newMoveHistory)
        if (fullMoveNumber > 1) fullMoveNumber--

        // Tras deshacer dos medias jugadas vuelve a mover el mismo bando
        val toMove    = restoredBoard.currentTurn
        val status    = MoveGenerator.getGameStatus(restoredBoard, toMove)
        val attackers = checkAttackersIfAny(restoredBoard, status, toMove)

        _state.value = s.copy(
            board = restoredBoard, status = status, currentTurn = toMove,
            selectedSquare = null, legalMovesForSelected = emptyList(),
            lastMove = newMoveHistory.lastOrNull(), moveHistory = newMoveHistory,
            boardHistory = newHistory, capturedByPlayer = capturedPlayer,
            capturedByCpu = capturedCpu, checkAttackers = attackers,
            result = GameResult.ONGOING, endReason = GameEndReason.ONGOING
        )
        startPlayerTurn()
    }

    private fun recalculateCaptured(moves: List<Move>): Pair<List<Piece>, List<Piece>> {
        val byPlayer = mutableListOf<Piece>()
        val byCpu    = mutableListOf<Piece>()
        var b = Board().apply { setup() }
        for (move in moves) {
            val moving = b[move.fromRow, move.fromCol]
            b.capturedBy(move)?.let { captured ->
                if (moving?.color == playerColor) byPlayer += captured else byCpu += captured
            }
            b = b.applyMove(move)
        }
        return byPlayer to byCpu
    }

    // ===================== MOVIMIENTO JUGADOR =====================

    private fun applyPlayerMove(move: Move) {
        playerAccumMs += stopPlayerTimer()
        val s = _state.value
        val movingColor = s.currentTurn   // en 2 jugadores puede ser WHITE o BLACK
        val nextColor   = movingColor.opponent()

        val captured = s.board.capturedBy(move)
        val newBoard = s.board.applyMove(move)

        // En vs CPU movingColor siempre es playerColor; en 2 jugadores las
        // capturas del Jugador 2 van a capturedByCpu.
        val capturedByPlayer = if (captured != null && movingColor == playerColor)
            s.capturedByPlayer + captured else s.capturedByPlayer
        val capturedByCpu = if (captured != null && movingColor != playerColor)
            s.capturedByCpu + captured else s.capturedByCpu

        val status = MoveGenerator.getGameStatus(newBoard, nextColor)
        val (result, reason) = resolveResult(status, nextColor)

        _state.value = s.copy(
            board = newBoard, status = status, currentTurn = nextColor,
            selectedSquare = null, legalMovesForSelected = emptyList(),
            lastMove = move, moveHistory = s.moveHistory + move, boardHistory = s.boardHistory + newBoard.copy(),
            capturedByPlayer = capturedByPlayer, capturedByCpu = capturedByCpu,
            checkAttackers = checkAttackersIfAny(newBoard, status, nextColor),
            result = result, endReason = reason,
            playerTimeMs = playerAccumMs, pendingPromotion = null
        )

        if (result == GameResult.ONGOING) {
            if (twoPlayerMode) startPlayerTurn() else startCpuTurn()
        }
    }

    // ===================== TURNO CPU =====================

    /** Arranca el reloj de la CPU (si hay límite) y le pide su jugada. */
    private fun startCpuTurn() {
        if (limitMs > 0L) {
            turnStartMs = System.currentTimeMillis()
            cpuTimerJob?.cancel()
            cpuTimerJob = scope.launch {
                while (true) {
                    delay(10)   // cada 10 ms → centésimas visibles en la UI
                    val totalMs = cpuAccumMs + System.currentTimeMillis() - turnStartMs
                    _state.value = _state.value.copy(cpuTimeMs = totalMs)
                    if (totalMs >= limitMs) {
                        handleTimeout(playerRanOut = false)
                        return@launch
                    }
                }
            }
        }
        scope.launch { makeCpuMove() }
    }

    private suspend fun makeCpuMove() {
        _state.value = _state.value.copy(isThinking = true, checkAttackers = emptyList())
        val cpuColor = playerColor.opponent()

        delay(120L + Random.nextLong(80L))

        val s    = _state.value
        val move = getCpuMove(s.board, cpuColor)
        cpuAccumMs += stopCpuTimer()

        // Si se acabó el tiempo mientras pensaba, la partida ya terminó
        if (_state.value.result != GameResult.ONGOING) return

        if (move == null) {
            val (result, reason) = resolveResult(MoveGenerator.getGameStatus(s.board, cpuColor), cpuColor)
            finishGame(result, reason)
            return
        }

        val captured = s.board.capturedBy(move)
        val newBoard = s.board.applyMove(move)
        fullMoveNumber++   // una jugada de la CPU por cada jugada completa

        val status = MoveGenerator.getGameStatus(newBoard, playerColor)
        val (result, reason) = resolveResult(status, playerColor)

        _state.value = s.copy(
            board = newBoard, status = status, currentTurn = playerColor,
            lastMove = move, moveHistory = s.moveHistory + move, boardHistory = s.boardHistory + newBoard.copy(),
            capturedByCpu = if (captured != null) s.capturedByCpu + captured else s.capturedByCpu,
            checkAttackers = checkAttackersIfAny(newBoard, status, playerColor),
            isThinking = false, result = result, endReason = reason,
            cpuTimeMs = cpuAccumMs
        )

        if (result == GameResult.ONGOING) startPlayerTurn()
        else finishGame(result, reason)
    }

    private suspend fun getCpuMove(board: Board, cpuColor: PieceColor): Move? {
        if (stockfishReady && stockfish != null) {
            try {
                val fen = FenConverter.toFen(board, fullMoveNumber)
                val uci = stockfish.getBestMove(fen, difficulty.level)
                if (uci != null && uci != "(none)") {
                    FenConverter.uciToMove(uci, board)?.let { return it }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Stockfish error: ${e.message}")
            }
        }
        val move = internalEngine.getBestMove(board, difficulty, cpuColor)
        return move?.let { resolveCpuPromotionIfNeeded(board, it, cpuColor) }
    }

    private fun resolveCpuPromotionIfNeeded(board: Board, move: Move, cpuColor: PieceColor): Move {
        if (move.promotion == null) return move
        val candidates = listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)
            .map { Move(move.fromRow, move.fromCol, move.toRow, move.toCol, promotion = it) }
        val sign = if (cpuColor == PieceColor.WHITE) 1 else -1
        return candidates.maxBy { sign * Evaluator.evaluate(board.applyMove(it)) }
    }

    // ===================== TURNO DEL JUGADOR =====================

    private fun startPlayerTurn() {
        if (limitMs <= 0L) return
        turnStartMs = System.currentTimeMillis()
        playerTimerJob?.cancel()
        playerTimerJob = scope.launch {
            while (true) {
                delay(10)   // centésimas
                if (_state.value.pendingPromotion != null) continue
                val totalMs = playerAccumMs + System.currentTimeMillis() - turnStartMs
                _state.value = _state.value.copy(playerTimeMs = totalMs)
                if (totalMs >= limitMs) {
                    handleTimeout(playerRanOut = true)
                    return@launch
                }
            }
        }
    }

    // ===================== FIN DE PARTIDA =====================

    private fun handleTimeout(playerRanOut: Boolean) {
        finishGame(if (playerRanOut) GameResult.LOSS else GameResult.WIN, GameEndReason.TIMEOUT)
    }

    /**
     * Resultado (perspectiva de playerColor) cuando a [colorToMove] le toca
     * mover en una posición con estado [status]: si ese color está mateado
     * pierde; ahogado o material insuficiente son tablas.
     */
    private fun resolveResult(status: GameStatus, colorToMove: PieceColor) = when (status) {
        GameStatus.CHECKMATE ->
            if (colorToMove == playerColor) GameResult.LOSS to GameEndReason.CHECKMATE
            else GameResult.WIN to GameEndReason.CHECKMATE
        GameStatus.STALEMATE -> GameResult.DRAW to GameEndReason.STALEMATE
        GameStatus.DRAW      -> GameResult.DRAW to GameEndReason.INSUFFICIENT_MATERIAL
        else                 -> GameResult.ONGOING to GameEndReason.ONGOING
    }

    private fun finishGame(result: GameResult, reason: GameEndReason) {
        stopAllTimers()
        _state.value = _state.value.copy(result = result, endReason = reason, isThinking = false)
    }

    fun resign() = finishGame(GameResult.RESIGN, GameEndReason.RESIGN)

    private fun checkAttackersIfAny(board: Board, status: GameStatus, colorInCheck: PieceColor) =
        if (status == GameStatus.CHECK || status == GameStatus.CHECKMATE)
            findCheckAttackers(board, colorInCheck) else emptyList()

    /** Casillas de las piezas que dan jaque al rey de [colorInCheck]. */
    private fun findCheckAttackers(board: Board, colorInCheck: PieceColor): List<IntPair> {
        val (kingRow, kingCol) = board.kingPos(colorInCheck)
        return MoveGenerator.generatePseudoLegalMoves(board, colorInCheck.opponent())
            .filter { it.toRow == kingRow && it.toCol == kingCol }
            .map { it.fromRow to it.fromCol }
            .distinct()
    }

    // ===================== TIMERS =====================

    private fun stopPlayerTimer(): Long {
        playerTimerJob?.cancel(); playerTimerJob = null
        return if (turnStartMs > 0L) System.currentTimeMillis() - turnStartMs else 0L
    }

    private fun stopCpuTimer(): Long {
        cpuTimerJob?.cancel(); cpuTimerJob = null
        return if (turnStartMs > 0L) System.currentTimeMillis() - turnStartMs else 0L
    }

    private fun stopAllTimers() {
        playerTimerJob?.cancel(); playerTimerJob = null
        cpuTimerJob?.cancel();    cpuTimerJob    = null
    }

    fun release() {
        stopAllTimers()
        stockfish?.quit()
    }

    private companion object {
        const val TAG = "GameController"
    }
}
