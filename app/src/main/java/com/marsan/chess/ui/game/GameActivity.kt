package com.marsan.chess.ui.game

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.marsan.chess.R
import com.marsan.chess.data.model.*
import com.marsan.chess.data.repository.GameRecordRepository
import com.marsan.chess.data.repository.GameRepository
import com.marsan.chess.databinding.ActivityGameBinding
import com.marsan.chess.databinding.LayoutGameEndOverlayBinding
import com.marsan.chess.engine.*
import com.marsan.chess.ui.BaseActivity
import com.marsan.chess.ui.main.AppPalette
import com.marsan.chess.ui.main.AppPalettes
import com.marsan.chess.ui.main.MainActivity
import com.marsan.chess.util.PieceAssets
import com.marsan.chess.util.PreferencesManager
import com.marsan.chess.util.SoundManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.random.Random

class GameActivity : BaseActivity() {

    private lateinit var binding: ActivityGameBinding
    private lateinit var controller: GameController
    private lateinit var repository: GameRepository
    private lateinit var prefs: PreferencesManager
    private lateinit var soundManager: SoundManager
    private lateinit var recordRepo: GameRecordRepository

    private lateinit var playerName: String
    private lateinit var difficulty: Difficulty
    private var timeLimitSeconds: Long       = 0L
    private var gameMode: GameMode           = GameMode.NORMAL
    private var resultSaved                  = false
    private var playerPieceColor: PieceColor = PieceColor.WHITE
    private lateinit var appPalette: AppPalette

    // Modo 2 jugadores: playerPieceColor es el color del Jugador 1
    private var twoPlayerMode = false

    // Reloj cosmético (centésimas) para partidas SIN límite de tiempo
    private val clockHandler      = Handler(Looper.getMainLooper())
    private var playerCentesimals = 0L
    private var cpuCentesimals    = 0L
    private var isPlayerTurnClock = true
    private var clockRunning      = false

    // Lo último que ya se procesó (sonido, animación, grabación, capturas)
    private var previousBoard: Board?   = null
    private var previousLastMove: Move? = null
    private var previousMoveCount       = 0
    private var previousCapturedByPlayer: List<Piece>? = null
    private var previousCapturedByCpu:    List<Piece>? = null

    private val clockRunnable = object : Runnable {
        override fun run() {
            if (!clockRunning) return
            if (isPlayerTurnClock) {
                playerCentesimals++
                binding.tvClockPlayer.text = formatCs(playerCentesimals)
            } else {
                cpuCentesimals++
                binding.tvClockCpu.text = formatCs(cpuCentesimals)
            }
            clockHandler.postDelayed(this, 10)
        }
    }

    companion object {
        private const val EXTRA_PLAYER_NAME    = "player_name"
        private const val EXTRA_DIFFICULTY     = "difficulty"
        private const val EXTRA_TIME_LIMIT_SEC = "time_limit_sec"
        private const val EXTRA_GAME_MODE      = "game_mode"
        private const val EXTRA_PALETTE_IDX    = "palette_idx"
        private const val EXTRA_TWO_PLAYER     = "two_player"
        private const val EXTRA_P1_COLOR       = "p1_color"

        // Estado guardado por si Android recrea la pantalla
        private const val STATE_MOVES          = "state_moves"
        private const val STATE_PLAYER_MS      = "state_player_ms"
        private const val STATE_CPU_MS         = "state_cpu_ms"
        private const val STATE_PIECE_COLOR    = "state_piece_color"
        private const val STATE_RESULT_SAVED   = "state_result_saved"
        private const val STATE_CS_PLAYER      = "state_cs_player"
        private const val STATE_CS_CPU         = "state_cs_cpu"

        fun start(
            context: Context,
            playerName: String,
            difficulty: Difficulty,
            timeLimitSeconds: Long = 0L,
            mode: GameMode = GameMode.NORMAL,
            paletteIdx: Int = 0
        ) {
            context.startActivity(Intent(context, GameActivity::class.java).apply {
                putExtra(EXTRA_PLAYER_NAME,    playerName)
                putExtra(EXTRA_DIFFICULTY,     difficulty.level)
                putExtra(EXTRA_TIME_LIMIT_SEC, timeLimitSeconds)
                putExtra(EXTRA_GAME_MODE,      mode.name)
                putExtra(EXTRA_PALETTE_IDX,    paletteIdx)
                putExtra(EXTRA_TWO_PLAYER,     false)
            })
        }

        fun startTwoPlayer(context: Context, paletteIdx: Int = 0, player1Color: PieceColor = PieceColor.WHITE) {
            context.startActivity(Intent(context, GameActivity::class.java).apply {
                putExtra(EXTRA_PLAYER_NAME, "")
                putExtra(EXTRA_PALETTE_IDX, paletteIdx)
                putExtra(EXTRA_TWO_PLAYER,  true)
                putExtra(EXTRA_P1_COLOR,    player1Color.name)
            })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGameBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs            = PreferencesManager.getInstance(this)
        soundManager     = SoundManager.getInstance(this)
        recordRepo       = GameRecordRepository.getInstance(this)
        repository       = GameRepository.getInstance(this)
        playerName       = intent.getStringExtra(EXTRA_PLAYER_NAME)
            ?: prefs.playerName.ifEmpty { getString(R.string.default_player_name) }
        difficulty       = Difficulty.fromLevel(intent.getIntExtra(EXTRA_DIFFICULTY, 3))
        timeLimitSeconds = intent.getLongExtra(EXTRA_TIME_LIMIT_SEC, 0L)
        gameMode         = runCatching { GameMode.valueOf(intent.getStringExtra(EXTRA_GAME_MODE) ?: "") }
            .getOrDefault(GameMode.NORMAL)
        twoPlayerMode    = intent.getBooleanExtra(EXTRA_TWO_PLAYER, false)

        val paletteIdx = intent.getIntExtra(EXTRA_PALETTE_IDX, prefs.activePaletteIndex)
            .coerceIn(0, AppPalettes.all.size - 1)
        appPalette = AppPalettes.all[paletteIdx]
        applySystemBars(binding.rootLayout, appPalette.background)

        // Partida que ya había terminado cuando Android recreó la pantalla:
        // no hay nada que retomar.
        if (savedInstanceState?.getBoolean(STATE_RESULT_SAVED, false) == true) {
            finish()
            return
        }

        playerPieceColor = if (twoPlayerMode) {
            runCatching { PieceColor.valueOf(intent.getStringExtra(EXTRA_P1_COLOR) ?: "") }
                .getOrDefault(PieceColor.WHITE)
        } else when (prefs.playerPieceColor) {
            PlayerPieceColor.WHITE  -> PieceColor.WHITE
            PlayerPieceColor.BLACK  -> PieceColor.BLACK
            PlayerPieceColor.RANDOM -> if (Random.nextBoolean()) PieceColor.WHITE else PieceColor.BLACK
        }
        // Al retomar una partida, el color sorteado debe ser el mismo de antes
        savedInstanceState?.getString(STATE_PIECE_COLOR)
            ?.let { saved -> runCatching { PieceColor.valueOf(saved) }.getOrNull() }
            ?.let { playerPieceColor = it }

        applyPaletteToUI()
        binding.boardView.palette     = BoardPalette(appPalette.boardLight, appPalette.boardDark)
        binding.boardView.playerColor = playerPieceColor

        controller = GameController(
            playerColor      = playerPieceColor,
            difficulty       = difficulty,
            timeLimitSeconds = timeLimitSeconds,
            scope            = lifecycleScope,
            twoPlayerMode    = twoPlayerMode,
            context          = if (twoPlayerMode) null else this   // sin Stockfish en 2 jugadores
        )

        if (twoPlayerMode) {
            binding.tvPlayerName.text = twoPlayerLabel(isPlayer1 = true,  playerPieceColor)
            binding.tvCpuName.text    = twoPlayerLabel(isPlayer1 = false, playerPieceColor.opponent())
        } else {
            binding.tvPlayerName.text = playerName
            binding.tvCpuName.text    = getString(R.string.game_cpu_name)
        }
        binding.boardView.onSquareTapped      = { row, col -> controller.onSquareTapped(row, col) }
        binding.boardView.onPromotionSelected = { pieceType -> controller.choosePromotion(pieceType) }
        binding.btnResign.setOnClickListener { confirmResign() }
        binding.btnUndo.setOnClickListener   { controller.undoMove() }

        // Con límite: tiempo restante; sin límite: contador desde cero
        val initialClock = if (timeLimitSeconds > 0L) formatMs(timeLimitSeconds * 1000L) else formatCs(0)
        binding.tvClockPlayer.text = initialClock
        binding.tvClockCpu.text    = initialClock

        if (prefs.recordingEnabled) {
            recordRepo.beginSession(
                playerName  = if (twoPlayerMode) "2P" else playerName,
                mode        = if (twoPlayerMode) "TWO_PLAYER" else gameMode.name,
                difficulty  = difficulty.level,
                playerColor = playerPieceColor.name,
                paletteIdx  = paletteIdx
            )
        }

        onBackPressedDispatcher.addCallback(this) {
            when {
                binding.boardView.pendingPromotion != null -> Unit   // primero elegir la coronación
                resultSaved -> goToMainMenu()                      // partida terminada: salir sin preguntar
                else -> confirmResign()
            }
        }

        val savedMoves = savedInstanceState?.getStringArrayList(STATE_MOVES)
        if (savedInstanceState != null && savedMoves != null) {
            // Retomar la partida: las jugadas ya hechas no deben volver a
            // sonar, animarse ni grabarse dos veces.
            playerCentesimals = savedInstanceState.getLong(STATE_CS_PLAYER, 0L)
            cpuCentesimals    = savedInstanceState.getLong(STATE_CS_CPU, 0L)
            controller.restoreGame(
                savedMoves,
                savedInstanceState.getLong(STATE_PLAYER_MS, 0L),
                savedInstanceState.getLong(STATE_CPU_MS, 0L)
            )
            val restored = controller.state.value
            previousMoveCount = restored.moveHistory.size
            previousLastMove  = restored.lastMove
            previousBoard     = restored.board.copy()
            // La sesión de grabación se reinició arriba: se rellena con lo jugado
            if (prefs.recordingEnabled) restored.moveHistory.forEach { recordRepo.addMove(it) }
            observeState()
        } else {
            observeState()
            controller.startGame()
        }
        observeClock()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::controller.isInitialized) return
        val clock = controller.clock.value
        outState.putStringArrayList(STATE_MOVES,
            ArrayList(controller.state.value.moveHistory.map { UciMoves.toUci(it) }))
        outState.putLong(STATE_PLAYER_MS, clock.playerMs)
        outState.putLong(STATE_CPU_MS, clock.cpuMs)
        outState.putString(STATE_PIECE_COLOR, playerPieceColor.name)
        outState.putBoolean(STATE_RESULT_SAVED, resultSaved)
        outState.putLong(STATE_CS_PLAYER, playerCentesimals)
        outState.putLong(STATE_CS_CPU, cpuCentesimals)
    }

    // La app pasa a segundo plano (llamada, otra app, pantalla apagada):
    // los relojes se detienen y siguen al volver.
    override fun onStop() {
        super.onStop()
        if (!::controller.isInitialized) return
        controller.pause()
        clockHandler.removeCallbacks(clockRunnable)
    }

    override fun onStart() {
        super.onStart()
        if (!::controller.isInitialized) return
        controller.resume()
        if (clockRunning) {
            clockHandler.removeCallbacks(clockRunnable)
            clockHandler.post(clockRunnable)
        }
    }

    /** Reloj con límite: solo actualiza los dos textos, sin redibujar el tablero. */
    private fun observeClock() {
        if (timeLimitSeconds <= 0L) return
        val limit = timeLimitSeconds * 1000L
        lifecycleScope.launch {
            controller.clock.collect { clock ->
                binding.tvClockPlayer.text = formatMs((limit - clock.playerMs).coerceAtLeast(0))
                binding.tvClockCpu.text    = formatMs((limit - clock.cpuMs).coerceAtLeast(0))
            }
        }
    }

    /** "Jugador 1 (Blancas)" / "Jugador 2 (Negras)". */
    private fun twoPlayerLabel(isPlayer1: Boolean, color: PieceColor): String {
        val who = getString(if (isPlayer1) R.string.two_players_player1 else R.string.two_players_player2)
        val col = getString(if (color == PieceColor.WHITE) R.string.two_players_white else R.string.two_players_black)
        return "$who ($col)"
    }

    // ── PALETA ────────────────────────────────────────────────────────

    private fun outlinedButtonBg() = GradientDrawable().apply {
        val d = resources.displayMetrics.density
        shape        = GradientDrawable.RECTANGLE
        cornerRadius = 10 * d
        setColor(appPalette.buttonBg)
        setStroke((1.5f * d).toInt(), appPalette.accent)
    }

    private fun applyPaletteToUI() {
        binding.rootLayout.setBackgroundColor(appPalette.background)
        binding.zoneCpu.setBackgroundColor(appPalette.background)
        binding.zonePlayer.setBackgroundColor(appPalette.background)
        binding.cardClockCpu.setCardBackgroundColor(appPalette.boardDark)
        binding.cardClockPlayer.setCardBackgroundColor(appPalette.boardDark)
        listOf(binding.tvCpuName, binding.tvClockCpu, binding.tvPlayerName, binding.tvClockPlayer)
            .forEach { it.setTextColor(appPalette.boardLight) }
        binding.btnUndo.background   = outlinedButtonBg()
        binding.btnResign.background = outlinedButtonBg()
        binding.btnUndo.setTextColor(appPalette.buttonText)
        binding.btnResign.setTextColor(appPalette.buttonText)
    }

    // ── OBSERVAR ESTADO ───────────────────────────────────────────────

    private fun observeState() {
        lifecycleScope.launch {
            controller.state.collectLatest { state ->
                val newMove   = state.lastMove
                val moveCount = state.moveHistory.size
                // Jugada nueva = el historial creció. Con "Deshacer" la última
                // jugada cambia pero el historial se achica: eso no debe
                // sonar, animarse ni quedar grabado.
                val isNewMove = newMove != null && moveCount > previousMoveCount
                // Tablero ANTERIOR a la jugada: hace falta para saber si fue
                // captura (después de mover, el destino siempre está ocupado).
                val boardBeforeMove = previousBoard

                if (isNewMove) {
                    binding.boardView.animBoard = state.board
                    binding.boardView.startMoveAnimation(newMove!!, boardBeforeMove ?: state.board)
                    if (prefs.recordingEnabled) recordRepo.addMove(newMove)
                    playMoveSound(newMove, state.status, boardBeforeMove)
                } else {
                    binding.boardView.animBoard = null
                    if (moveCount < previousMoveCount && prefs.recordingEnabled) recordRepo.truncateMoves(moveCount)
                }
                previousLastMove  = newMove
                previousMoveCount = moveCount
                previousBoard     = state.board.copy()

                val gameOver = state.result != GameResult.ONGOING
                if (gameOver && !resultSaved) soundManager.playEnd()

                binding.boardView.board            = state.board
                binding.boardView.selectedSquare   = state.selectedSquare
                binding.boardView.legalMoves       = state.legalMovesForSelected
                binding.boardView.lastMove         = state.lastMove
                binding.boardView.checkAttackers   = state.checkAttackers
                binding.boardView.kingInCheck      =
                    if (state.status == GameStatus.CHECK || state.status == GameStatus.CHECKMATE)
                        state.board.kingPos(state.currentTurn) else null
                binding.boardView.pendingPromotion = state.pendingPromotion

                // Solo se reconstruyen si cambiaron (crear vistas es caro)
                if (state.capturedByCpu != previousCapturedByCpu) {
                    renderCaptured(binding.layoutCapturedByCpu, state.capturedByCpu)
                    previousCapturedByCpu = state.capturedByCpu
                }
                if (state.capturedByPlayer != previousCapturedByPlayer) {
                    renderCaptured(binding.layoutCapturedByPlayer, state.capturedByPlayer)
                    previousCapturedByPlayer = state.capturedByPlayer
                }

                // En 2 jugadores los nombres se ponen en onCreate y no cambian
                if (!twoPlayerMode) binding.tvCpuName.text = getString(
                    if (state.usingStockfish) R.string.game_cpu_name_stockfish else R.string.game_cpu_name)

                // En 2 jugadores el reloj de abajo es el del Jugador 1
                val playerActive = state.currentTurn == playerPieceColor && !state.isThinking
                isPlayerTurnClock = playerActive

                // Con límite, el tiempo restante lo pinta observeClock();
                // sin límite corre el contador cosmético.
                if (timeLimitSeconds <= 0L && !clockRunning && !gameOver) {
                    clockRunning = true; clockHandler.post(clockRunnable)
                }
                updateClockColors(playerActive)

                val choosingPromotion = state.pendingPromotion != null
                binding.btnUndo.isEnabled = controller.canUndo(state) && !choosingPromotion
                binding.btnResign.isEnabled = !gameOver && !choosingPromotion
                binding.layoutThinking.visibility = if (state.isThinking) View.VISIBLE else View.GONE

                if (gameOver && !resultSaved) {
                    resultSaved = true; stopClock()
                    binding.boardView.onSquareTapped = null
                    binding.btnResign.isEnabled      = false
                    binding.btnUndo.isEnabled        = false
                    saveResult(state.result, state)
                    // lifecycleScope: si se cierra la pantalla antes, no se muestra
                    lifecycleScope.launch { delay(1500); showEndOverlay(state) }
                }
            }
        }
    }

    private fun playMoveSound(move: Move, status: GameStatus, boardBefore: Board?) = when {
        move.isCastling -> soundManager.playCastle()
        status == GameStatus.CHECK || status == GameStatus.CHECKMATE -> soundManager.playCheck()
        boardBefore?.capturedBy(move) != null -> soundManager.playCapture()
        else -> soundManager.playMove()
    }

    // ── OVERLAY FIN DE PARTIDA ────────────────────────────────────────

    private fun showEndOverlay(state: GameState) {
        val ob = LayoutGameEndOverlayBinding.inflate(layoutInflater)
        val d  = resources.displayMetrics.density

        if (twoPlayerMode) {
            val isDraw = state.result == GameResult.DRAW
            ob.tvEndIcon.text = if (isDraw) "🤝" else "🏆"
            ob.tvEndTitle.text = if (isDraw) getString(R.string.two_players_draw) else {
                // El resultado está desde la perspectiva del Jugador 1
                val p1Won = state.result == GameResult.WIN
                twoPlayerLabel(isPlayer1 = p1Won, if (p1Won) playerPieceColor else playerPieceColor.opponent())
            }
            ob.tvEndReason.text = buildReasonText2P(state)
        } else {
            ob.tvEndIcon.text = when (state.result) {
                GameResult.WIN  -> "🏆"; GameResult.LOSS   -> "😞"
                GameResult.DRAW -> "🤝"; GameResult.RESIGN -> "🏳"; else -> "♟"
            }
            ob.tvEndTitle.text = when (state.result) {
                GameResult.WIN    -> getString(R.string.result_win)
                GameResult.LOSS   -> getString(R.string.result_loss)
                GameResult.DRAW   -> getString(R.string.result_draw)
                GameResult.RESIGN -> getString(R.string.end_resign)
                else -> ""
            }
            ob.tvEndReason.text = buildReasonText(state)
        }

        ob.btnEndPlayAgain.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = 12 * d; setColor(appPalette.accent)
        }
        ob.btnEndPlayAgain.setTextColor(appPalette.surface)
        ob.btnEndMainMenu.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = 12 * d
            setColor(appPalette.buttonBg); setStroke((1.5f * d).toInt(), appPalette.accent)
        }
        ob.btnEndMainMenu.setTextColor(appPalette.buttonText)
        ob.tvEndClose.setTextColor(appPalette.accent)

        ob.btnEndPlayAgain.setOnClickListener {
            if (twoPlayerMode) {
                val newColor = if (Random.nextBoolean()) PieceColor.WHITE else PieceColor.BLACK
                startTwoPlayer(this, prefs.activePaletteIndex, newColor)
            } else {
                start(this, playerName, difficulty, timeLimitSeconds, gameMode, prefs.activePaletteIndex)
            }
            finish()
        }
        ob.btnEndMainMenu.setOnClickListener { goToMainMenu() }
        ob.tvEndClose.setOnClickListener {
            binding.overlayContainer.animate()
                .translationY(binding.overlayContainer.height.toFloat()).alpha(0f).setDuration(250)
                .withEndAction { binding.overlayContainer.visibility = View.GONE; showExitButton() }.start()
        }

        binding.overlayContainer.removeAllViews(); binding.overlayContainer.addView(ob.root)
        binding.overlayContainer.visibility = View.VISIBLE
        binding.overlayContainer.alpha = 0f; binding.overlayContainer.translationY = 120f
        binding.overlayContainer.animate().translationY(0f).alpha(1f).setDuration(350).start()
        binding.zonePlayer.visibility = View.GONE
    }

    /** Tras cerrar el overlay: oculta Deshacer y convierte Abandonar en Salir (ancho completo). */
    private fun showExitButton() {
        binding.btnUndo.visibility = View.GONE
        binding.btnResign.apply {
            text       = getString(R.string.game_exit_button)
            visibility = View.VISIBLE
            isEnabled  = true
            background = outlinedButtonBg()
            setTextColor(appPalette.buttonText)
            setOnClickListener { goToMainMenu() }
        }
        (binding.btnResign.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.weight      = 2f
            lp.marginStart = 0
            binding.btnResign.layoutParams = lp
        }
        binding.zonePlayer.visibility = View.VISIBLE
    }

    private fun buildReasonText(state: GameState) = when (state.endReason) {
        GameEndReason.CHECKMATE -> getString(
            if (state.result == GameResult.WIN) R.string.end_checkmate_win else R.string.end_checkmate_loss)
        GameEndReason.STALEMATE             -> getString(R.string.end_stalemate)
        GameEndReason.INSUFFICIENT_MATERIAL -> getString(R.string.end_insufficient)
        GameEndReason.REPETITION            -> getString(R.string.end_repetition)
        GameEndReason.FIFTY_MOVES           -> getString(R.string.end_fifty_moves)
        GameEndReason.TIMEOUT -> getString(
            if (state.result == GameResult.WIN) R.string.end_timeout_win else R.string.end_timeout_loss)
        GameEndReason.RESIGN  -> getString(R.string.end_resign)
        GameEndReason.ONGOING -> ""
    }

    /** Razón de fin para 2 jugadores — sin referencia a la CPU. */
    private fun buildReasonText2P(state: GameState) = when (state.endReason) {
        GameEndReason.CHECKMATE             -> getString(R.string.end_reason_checkmate)
        GameEndReason.STALEMATE             -> getString(R.string.end_reason_stalemate)
        GameEndReason.INSUFFICIENT_MATERIAL -> getString(R.string.end_reason_insufficient)
        GameEndReason.REPETITION            -> getString(R.string.end_reason_repetition)
        GameEndReason.FIFTY_MOVES           -> getString(R.string.end_reason_fifty_moves)
        GameEndReason.TIMEOUT               -> getString(R.string.end_reason_timeout)
        GameEndReason.RESIGN                -> getString(R.string.end_reason_resign)
        GameEndReason.ONGOING               -> ""
    }

    // ── GUARDAR / ABANDONAR ──────────────────────────────────────────

    /** Graba la partida (todos los modos) y la suma al historial (solo vs CPU). */
    private fun saveResult(result: GameResult, state: GameState, then: (() -> Unit)? = null) {
        lifecycleScope.launch(Dispatchers.IO) {
            if (prefs.recordingEnabled) recordRepo.finishRecording(result.name)
            if (!twoPlayerMode) {
                // Con reloj el tiempo real está en el estado; sin reloj, en el contador cosmético
                val timed = timeLimitSeconds > 0L
                repository.saveGameResult(GameSession(
                    playerName        = playerName,
                    mode              = gameMode,
                    difficulty        = difficulty,
                    result            = result,
                    playerTimeSeconds = if (timed) state.playerTimeMs / 1000 else playerCentesimals / 100,
                    cpuTimeSeconds    = if (timed) state.cpuTimeMs / 1000 else cpuCentesimals / 100,
                    pointsEarned      = if (result == GameResult.WIN) difficulty.points else 0
                ))
            }
            if (then != null) launch(Dispatchers.Main) { then() }
        }
    }

    private fun confirmResign() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.game_resign))
            .setMessage(getString(R.string.game_resign_confirm))
            .setPositiveButton(getString(R.string.game_resign_yes)) { _, _ ->
                stopClock()
                if (resultSaved) { goToMainMenu(); return@setPositiveButton }
                resultSaved = true
                controller.resign()
                saveResult(GameResult.RESIGN, controller.state.value) { goToMainMenu() }
            }
            .setNegativeButton(getString(R.string.game_resign_no), null).show()
    }

    private fun goToMainMenu() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        })
        finish()
    }

    // ── RELOJ ─────────────────────────────────────────────────────────

    private fun stopClock() { clockRunning = false; clockHandler.removeCallbacks(clockRunnable) }

    /** mm:ss.cc a partir de milisegundos */
    private fun formatMs(ms: Long) = formatCs(ms / 10)

    /** mm:ss.cc a partir de centésimas */
    private fun formatCs(cs: Long): String {
        val s = cs / 100
        return "%02d:%02d.%02d".format(s / 60, s % 60, cs % 100)
    }

    private fun updateClockColors(playerActive: Boolean) {
        val dark  = appPalette.boardDark
        val light = appPalette.boardLight

        binding.cardClockPlayer.setCardBackgroundColor(if (playerActive) dark else light)
        binding.tvPlayerName.setTextColor(if (playerActive) light else dark)
        binding.tvClockPlayer.setTextColor(if (playerActive) light else dark)

        binding.cardClockCpu.setCardBackgroundColor(if (!playerActive) dark else light)
        binding.tvCpuName.setTextColor(if (!playerActive) light else dark)
        binding.tvClockCpu.setTextColor(if (!playerActive) light else dark)

        // Indicador de turno (▶) — visible solo en el reloj activo
        binding.tvTurnIndicatorPlayer.visibility = if (playerActive) View.VISIBLE else View.GONE
        binding.tvTurnIndicatorCpu.visibility    = if (!playerActive) View.VISIBLE else View.GONE
        binding.tvTurnIndicatorPlayer.setTextColor(light)
        binding.tvTurnIndicatorCpu.setTextColor(light)
    }

    private fun renderCaptured(container: LinearLayout, pieces: List<Piece>) {
        container.removeAllViews()
        val d      = resources.displayMetrics.density
        val size   = (22 * d).toInt()
        val margin = (2 * d).toInt()
        val style  = prefs.pieceStyle

        pieces.sortedByDescending { it.value }.forEach { piece ->
            val lp = LinearLayout.LayoutParams(size, size).apply { setMargins(0, 0, margin, 0) }
            val res = PieceAssets.drawableFor(piece.type, piece.color, style)
            val view = if (res != null) {
                ImageView(this).apply { setImageResource(res); scaleType = ImageView.ScaleType.FIT_CENTER }
            } else {
                val isWhite = piece.color == PieceColor.WHITE
                TextView(this).apply {
                    text     = piece.symbol
                    textSize = 13f
                    setTextColor(if (isWhite) 0xFFFFFFFF.toInt() else 0xFF111111.toInt())
                    setShadowLayer(if (isWhite) 1.5f else 0f, 0f, 0f, 0xFF000000.toInt())
                    gravity  = Gravity.CENTER
                    includeFontPadding = false
                }
            }
            container.addView(view, lp)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopClock()
        if (::controller.isInitialized) controller.release()
    }
}
