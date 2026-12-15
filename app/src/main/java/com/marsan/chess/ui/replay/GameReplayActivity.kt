package com.marsan.chess.ui.replay

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.lifecycleScope
import com.marsan.chess.R
import com.marsan.chess.data.repository.GameRecordRepository
import com.marsan.chess.engine.*
import com.marsan.chess.ui.BaseActivity
import com.marsan.chess.ui.game.BoardPalette
import com.marsan.chess.ui.game.BoardView
import com.marsan.chess.ui.main.AppPalette
import com.marsan.chess.ui.main.AppPalettes
import com.marsan.chess.util.PieceAssets
import com.marsan.chess.util.PreferencesManager
import com.marsan.chess.util.applySystemBarsPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GameReplayActivity : BaseActivity() {

    companion object {
        private const val EXTRA_RECORD_ID = "record_id"
        private const val EXTRA_PALETTE   = "palette_idx"
        private const val AUTO_DELAY_MS   = 1400L

        fun start(context: Context, recordId: Int, paletteIdx: Int = 0) {
            context.startActivity(Intent(context, GameReplayActivity::class.java).apply {
                putExtra(EXTRA_RECORD_ID, recordId)
                putExtra(EXTRA_PALETTE,   paletteIdx)
            })
        }
    }

    // ── Estado ────────────────────────────────────────────────────────
    private var moves:  List<Move>  = emptyList()
    private var moveUcis: List<String> = emptyList()   // moves en UCI (para el libro de aperturas)
    private var boards: List<Board> = emptyList()
    private var currentStep = 0
    private var isAutoPlaying = false
    private val autoHandler  = Handler(Looper.getMainLooper())
    private val autoRunnable = object : Runnable {
        override fun run() {
            if (currentStep < moves.size) {
                goForward(); autoHandler.postDelayed(this, AUTO_DELAY_MS)
            } else stopAuto()
        }
    }

    private var stockfish: StockfishEngine? = null

    /** Resultado completo de análisis de una jugada, para no re-analizar al navegar. */
    private data class MoveAnalysisResult(
        val quality:     Int,
        val label:       String,   // "Error", "Mejor jugada"...
        val chipColor:   Int,
        val pieceType:   PieceType,
        val pieceColor:  PieceColor,
        val moveText:    String,   // "12... Cxe5"
        val subText:     String,   // "Negras · Jugada 12 · Captura · Jaque"
        val statsText:   String,   // "Evaluación -0.5   ·   Mejor: Ad2"
        val explanation: String
    )

    /** Análisis completos por paso (índice = currentStep). */
    private val analysisCache = mutableMapOf<Int, MoveAnalysisResult>()

    /** La sesión de análisis (ucinewgame) se inicia una sola vez por partida. */
    private var analysisSessionStarted = false

    /**
     * Apertura de la partida: la línea más larga del libro que coincide
     * con sus primeras jugadas. Se nombra UNA sola vez, en la primera
     * jugada analizada dentro de esa línea.
     */
    private var openingNameRes: Int? = null
    private var openingPlies = 0
    private var openingShown = false

    /** Textos del análisis desde strings.xml (ES / EN según el idioma). */
    private val analysisText = object : AnalysisText {
        private val ids = HashMap<String, Int>()
        private fun id(key: String, type: String): Int =
            ids.getOrPut("$type/$key") { resources.getIdentifier(key, type, packageName) }
        override fun s(key: String, vararg args: Any): String {
            val res = id(key, "string")
            if (res == 0) return key
            return if (args.isEmpty()) getString(res) else getString(res, *args)
        }
        override fun pool(key: String): List<String> {
            val res = id(key, "array")
            return if (res == 0) emptyList() else resources.getStringArray(res).toList()
        }
    }

    private lateinit var palette: AppPalette
    private var paletteIdx = 0

    // ── Views ─────────────────────────────────────────────────────────
    private lateinit var boardView:      BoardView
    private lateinit var tvMoveLabel:    TextView
    private lateinit var tvMoveUci:      TextView
    private lateinit var btnBack:        androidx.appcompat.widget.AppCompatButton
    private lateinit var btnForward:     androidx.appcompat.widget.AppCompatButton
    private lateinit var btnAuto:        androidx.appcompat.widget.AppCompatButton
    private lateinit var btnAnalyze:     androidx.appcompat.widget.AppCompatButton
    private lateinit var pieceIconBox:   FrameLayout
    private lateinit var tvMoveBig:      TextView
    private lateinit var tvMoveSub:      TextView
    private lateinit var tvQualityChip:  TextView
    private lateinit var tvStats:        TextView
    private lateinit var tvAnalysis:     TextView
    private lateinit var layoutAnalysis: LinearLayout

    // ── Lifecycle ─────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val recordId = intent.getIntExtra(EXTRA_RECORD_ID, -1)
        paletteIdx   = intent.getIntExtra(EXTRA_PALETTE, 0).coerceIn(0, AppPalettes.all.size - 1)
        palette      = AppPalettes.all[paletteIdx]

        buildLayout()
        if (recordId < 0) { finish(); return }

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { loadRecord(recordId) }
            if (result == null || result.boards.isEmpty()) {
                // Partida sin movimientos grabados - mostrar posición inicial
                moves  = emptyList()
                boards = listOf(Board().apply { setup() })
                tvMoveLabel.text = getString(R.string.replay_no_moves)
            } else {
                moves  = result.moves
                boards = result.boards
            }
            moveUcis = moves.map { UciMoves.toUci(it) }
            detectGameOpening()
            // El tablero se muestra desde el lado del jugador, como en la
            // partida. En 2 Jugadores no hay un "jugador": blancas abajo.
            boardView.playerColor = result?.viewColor ?: PieceColor.WHITE
            updateDisplay()
            updateButtons()

            val engine = withContext(Dispatchers.IO) {
                StockfishEngine(this@GameReplayActivity).also { it.init() }
            }
            if (isDestroyed || isFinishing) {
                // La pantalla se cerró mientras arrancaba el motor
                Thread { engine.quit() }.start()
            } else {
                stockfish = engine
            }
        }
    }

    // ── Carga en IO ───────────────────────────────────────────────────

    private class LoadedGame(val moves: List<Move>, val boards: List<Board>, val viewColor: PieceColor)

    private suspend fun loadRecord(recordId: Int): LoadedGame? {
        return try {
            val record = GameRecordRepository.getInstance(this).getById(recordId) ?: return null
            val viewColor = if (record.mode != "TWO_PLAYER" && record.playerColor == PieceColor.BLACK.name)
                PieceColor.BLACK else PieceColor.WHITE
            val uciList = GameRecordRepository.movesFromJson(record.movesJson)
            android.util.Log.d("GameReplay", "UCI moves to parse: ${uciList.size} → $uciList")

            val initial   = Board().apply { setup() }
            val boardList = mutableListOf<Board>(initial.copy())
            val moveList  = mutableListOf<Move>()
            var current   = initial.copy()

            for (uci in uciList) {
                // Parsear UCI directamente sin validar contra lista legal
                // Esto evita que movimientos por castling/en-passant se salteen
                val move = UciMoves.parseUciDirect(uci, current)
                if (move == null) {
                    android.util.Log.w("GameReplay", "Could not parse UCI: '$uci'")
                    continue
                }
                moveList.add(move)
                current = current.applyMove(move)
                boardList.add(current.copy())
            }

            android.util.Log.d("GameReplay", "Parsed ${moveList.size}/${uciList.size} moves, ${boardList.size} boards")
            LoadedGame(moveList, boardList, viewColor)
        } catch (e: Exception) {
            android.util.Log.e("GameReplay", "loadRecord failed: ${e.message}", e)
            null
        }
    }

    // ── Layout ────────────────────────────────────────────────────────

    private fun buildLayout() {
        val d    = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }

        root.applySystemBarsPadding()   // edge-to-edge (Android 15)

        val toolbar = Toolbar(this).apply {
            title = getString(R.string.replay_title)
            setTitleTextColor(palette.textPrimary)
            setBackgroundColor(palette.background)
        }
        root.addView(toolbar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.navigationIcon?.setTint(palette.accent)

        tvMoveLabel = TextView(this).apply {
            textSize = 13f; gravity = Gravity.CENTER
            setTextColor(palette.textSecondary)
            setPadding(0, (8*d).toInt(), 0, (2*d).toInt())
            text = getString(R.string.replay_move_initial)
        }
        root.addView(tvMoveLabel)

        tvMoveUci = TextView(this).apply {
            textSize = 16f; gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setTextColor(palette.accent)
            setPadding(0, 0, 0, (4*d).toInt())
            text = ""
        }
        root.addView(tvMoveUci)

        boardView = BoardView(this).apply {
            palette = BoardPalette(
                lightColor = this@GameReplayActivity.palette.boardLight,
                darkColor  = this@GameReplayActivity.palette.boardDark
            )
        }
        root.addView(boardView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0).apply { weight = 1f })

        // Panel análisis: tarjeta con el estilo del tema activo.
        // El color se DERIVA de la paleta (fondo teñido con el acento),
        // así combina en los 21 temas sin depender de palette.surface,
        // que en varios temas es blanco puro.
        layoutAnalysis = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            background = GradientDrawable().apply {
                shape        = GradientDrawable.RECTANGLE
                cornerRadius = 12 * d
                setColor(blendColors(palette.background, palette.accent, 0.10f))
                setStroke((1.5f * d).toInt(), palette.accent)
            }
            setPadding((12*d).toInt(), (10*d).toInt(), (12*d).toInt(), (10*d).toInt())
        }
        root.addView(layoutAnalysis, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins((8*d).toInt(), (4*d).toInt(), (8*d).toInt(), (4*d).toInt()) })

        // ── Encabezado Opción A: pieza + movimiento + chip de calidad ──
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity     = Gravity.CENTER_VERTICAL
        }
        pieceIconBox = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(blendColors(palette.background, palette.accent, 0.18f))
            }
        }
        headerRow.addView(pieceIconBox, LinearLayout.LayoutParams(
            (40*d).toInt(), (40*d).toInt()).apply { rightMargin = (10*d).toInt() })

        val headerTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tvMoveBig = TextView(this).apply {
            textSize = 16f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.textPrimary)
        }
        tvMoveSub = TextView(this).apply {
            textSize = 12f; setTextColor(palette.textSecondary)
        }
        headerTexts.addView(tvMoveBig)
        headerTexts.addView(tvMoveSub)
        headerRow.addView(headerTexts, LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT).apply { weight = 1f })

        tvQualityChip = TextView(this).apply {
            textSize = 13f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding((10*d).toInt(), (5*d).toInt(), (10*d).toInt(), (5*d).toInt())
        }
        headerRow.addView(tvQualityChip)
        layoutAnalysis.addView(headerRow)

        // Línea de datos: evaluación y mejor jugada
        tvStats = TextView(this).apply {
            textSize = 13f; setTextColor(palette.textSecondary)
            setPadding(0, (8*d).toInt(), 0, (6*d).toInt())
        }
        layoutAnalysis.addView(tvStats)
        tvAnalysis = TextView(this).apply {
            textSize = 13f; setTextColor(palette.textPrimary); setLineSpacing(0f, 1.4f)
        }
        // El comentario va dentro de un ScrollView con altura MÁXIMA:
        // si el texto es corto ocupa lo justo, y si es largo se desplaza
        // con el dedo en vez de empujar los botones fuera de la pantalla.
        val analysisScroll = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val capped = MeasureSpec.makeMeasureSpec(
                    (170 * d).toInt(), MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, capped)
            }
        }.apply {
            isVerticalScrollBarEnabled = true
            addView(tvAnalysis, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        layoutAnalysis.addView(analysisScroll)

        // Botones fila 1
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding((8*d).toInt(), (8*d).toInt(), (8*d).toInt(), (10*d).toInt())
        }
        btnBack    = makeBtn("◀",           d, square = true)
        btnAuto    = makeBtn(getString(R.string.replay_btn_auto),    d, square = false)
        btnForward = makeBtn("▶",           d, square = true)
        btnAnalyze = makeBtn(getString(R.string.replay_btn_analyze), d, square = false)
        listOf(btnBack, btnAuto, btnForward, btnAnalyze).forEach { row1.addView(it) }
        root.addView(row1)

        btnBack.setOnClickListener    { stopAuto(); goBack() }
        btnForward.setOnClickListener { stopAuto(); goForward() }
        btnAuto.setOnClickListener    { if (isAutoPlaying) stopAuto() else startAuto() }
        btnAnalyze.setOnClickListener { analyzeCurrentPosition() }

        setContentView(root)
    }

    private fun makeBtn(label: String, d: Float, square: Boolean = false) =
        androidx.appcompat.widget.AppCompatButton(this).apply {
            text     = label
            textSize = if (square) 20f else 12f   // flechas más grandes
            setTextColor(palette.buttonText)
            backgroundTintList = null; stateListAnimator = null
            background = GradientDrawable().apply {
                shape        = GradientDrawable.RECTANGLE
                cornerRadius = 10 * d
                setColor(palette.buttonBg)
                setStroke((1.5f * d).toInt(), palette.accent)
            }
            val sizePx = (44 * d).toInt()
            if (square) {
                // Botones cuadrados para ◀ y ▶
                val ph = (8 * d).toInt()
                setPadding(ph, 0, ph, 0)
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                    setMargins((4*d).toInt(), 0, (4*d).toInt(), 0)
                }
            } else {
                // Botones rectangulares para Auto y Analizar
                setPadding((14*d).toInt(), (8*d).toInt(), (14*d).toInt(), (8*d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, sizePx
                ).apply { setMargins((4*d).toInt(), 0, (4*d).toInt(), 0) }
            }
        }

    // ── Navegación ────────────────────────────────────────────────────

    private fun goForward() {
        if (currentStep >= moves.size) return
        // Animación de deslizamiento: la jugada que entra es moves[currentStep]
        // y el tablero previo a ella es boards[currentStep]
        val move   = moves.getOrNull(currentStep)
        val before = boards.getOrNull(currentStep)
        currentStep++; updateDisplay(); updateButtons()
        if (move != null && before != null) {
            boardView.animBoard = before
            boardView.startMoveAnimation(move, before)
        }
    }

    private fun goBack() {
        if (currentStep <= 0) return
        currentStep--; updateDisplay(); updateButtons()
    }

    private fun startAuto() {
        if (currentStep >= moves.size) return
        isAutoPlaying = true; btnAuto.text = getString(R.string.replay_btn_pause)
        autoHandler.post(autoRunnable)
    }

    private fun stopAuto() {
        isAutoPlaying = false; btnAuto.text = getString(R.string.replay_btn_auto)
        autoHandler.removeCallbacks(autoRunnable)
    }

    private fun updateDisplay() {
        val board = boards.getOrNull(currentStep) ?: return
        boardView.board          = board
        boardView.lastMove       = if (currentStep > 0) moves.getOrNull(currentStep - 1) else null
        boardView.selectedSquare = null
        boardView.legalMoves     = emptyList()
        boardView.checkAttackers = emptyList()
        boardView.kingInCheck    = null

        val total = moves.size
        if (currentStep == 0) {
            tvMoveLabel.text = getString(R.string.replay_move_initial)
            tvMoveUci.text   = ""
        } else {
            val move     = moves[currentStep - 1]
            val moveNum  = ((currentStep - 1) / 2) + 1
            val isWhite  = (currentStep % 2 == 1)
            val colorStr = getString(if (isWhite) R.string.color_white else R.string.color_black)
            tvMoveLabel.text = getString(R.string.replay_move_label,
                currentStep, total, moveNum, colorStr)
            tvMoveUci.text   = UciMoves.toUci(move)
        }
        val cached = analysisCache[currentStep]
        if (cached != null) {
            renderAnalysis(cached)
        } else {
            // Sin análisis para este paso: ocultamos el panel para no
            // mostrar el comentario de otra jugada por accidente.
            layoutAnalysis.visibility = View.GONE
        }
    }

    private fun updateButtons() {
        btnBack.isEnabled    = currentStep > 0
        btnForward.isEnabled = currentStep < moves.size
        btnAuto.isEnabled    = moves.isNotEmpty() && currentStep < moves.size
        btnAnalyze.isEnabled = boards.size > 1 || moves.isNotEmpty()
    }

    // ── Análisis ──────────────────────────────────────────────────────

    /** Apertura de la partida (ver OpeningBook): se nombra una sola vez. */
    private fun detectGameOpening() {
        val opening = OpeningBook.detect(moveUcis)
        openingNameRes = opening?.nameRes
        openingPlies   = opening?.plies ?: 0
    }

    private fun analyzeCurrentPosition() {
        val sf = stockfish
        if (sf == null || !sf.isAvailable()) {
            showPanelMessage(getString(R.string.replay_no_stockfish))
            return
        }

        // Si estamos en la posición inicial no hay jugada que analizar
        if (currentStep == 0) {
            showPanelMessage(getString(R.string.replay_initial_pos))
            return
        }

        // Un análisis por paso: si ya existe en caché, solo lo mostramos.
        analysisCache[currentStep]?.let { renderAnalysis(it); return }

        // La jugada que se analiza es moves[currentStep-1]
        // El tablero ANTES de esa jugada es boards[currentStep-1]
        // El color que la jugó es boards[currentStep-1].currentTurn
        val boardBefore = boards.getOrNull(currentStep - 1) ?: return
        val playedMove  = moves.getOrNull(currentStep - 1) ?: return
        val movedColor  = boardBefore.currentTurn   // quien ACABA DE mover
        val previous    = if (currentStep >= 2)
            boards.getOrNull(currentStep - 2)?.let { b -> moves.getOrNull(currentStep - 2)?.let { m -> b to m } }
        else null

        showPanelMessage(getString(R.string.replay_analyzing))
        btnAnalyze.isEnabled = false

        val stepAtRequest = currentStep   // por si el usuario navega mientras analiza
        val moveNum       = ((stepAtRequest - 1) / 2) + 1
        val isBook        = OpeningBook.isTheory(moveUcis, stepAtRequest - 1)

        lifecycleScope.launch {
            try {
                val review = withContext(Dispatchers.IO) {
                    if (!analysisSessionStarted) {
                        sf.startAnalysisSession()
                        analysisSessionStarted = true
                    }
                    // Mejor jugada y jugada hecha, desde la MISMA posición
                    // y a la MISMA profundidad (ver MoveReviewer.analyze)
                    MoveReviewer.analyze(sf, boardBefore, playedMove, moveNum, isBook, previous)
                }
                if (isDestroyed || isFinishing) return@launch
                if (review == null) {
                    showPanelMessage(getString(R.string.replay_analysis_error, "Stockfish"))
                    return@launch
                }

                val openingName = openingNameRes
                    ?.takeIf { !openingShown && stepAtRequest <= openingPlies }
                    ?.let { openingShown = true; getString(it) }

                val comment = MoveCommentBuilder(analysisText).build(review, openingName, stepAtRequest)

                val colorName = getString(
                    if (movedColor == PieceColor.WHITE) R.string.color_white else R.string.color_black)
                val subText = buildString {
                    append(colorName)
                    if (comment.kinds.isNotEmpty()) append(" · ").append(comment.kinds)
                }

                val result = MoveAnalysisResult(
                    quality     = review.accuracy,
                    label       = comment.label,
                    chipColor   = classColorFor(review),
                    pieceType   = review.movedType,
                    pieceColor  = movedColor,
                    moveText    = comment.header,
                    subText     = subText,
                    statsText   = comment.stats,
                    explanation = comment.body
                )
                analysisCache[stepAtRequest] = result

                // Solo actualizamos la UI si el usuario sigue en el mismo paso
                if (currentStep == stepAtRequest) {
                    renderAnalysis(result)
                }
            } catch (e: Exception) {
                showPanelMessage(getString(R.string.replay_analysis_error, e.message ?: ""))
            } finally {
                btnAnalyze.isEnabled = true
            }
        }
    }

    // ── Render del panel (Opción A) ──────────────────────────────────

    /** Muestra un mensaje simple en el panel (analizando, error, etc.). */
    private fun showPanelMessage(msg: String) {
        layoutAnalysis.visibility  = View.VISIBLE
        pieceIconBox.removeAllViews()
        tvMoveBig.text             = ""
        tvMoveSub.text             = ""
        tvQualityChip.text         = ""
        tvQualityChip.background   = null
        tvStats.text               = ""
        tvAnalysis.text            = msg
    }

    private fun renderAnalysis(r: MoveAnalysisResult) {
        layoutAnalysis.visibility = View.VISIBLE
        val d = resources.displayMetrics.density

        // Pieza: misma imagen/estilo que el tablero del juego
        pieceIconBox.removeAllViews()
        pieceIconBox.addView(makePieceView(r.pieceType, r.pieceColor),
            FrameLayout.LayoutParams((30*d).toInt(), (30*d).toInt(), Gravity.CENTER))

        tvMoveBig.text = r.moveText
        tvMoveSub.text = r.subText

        tvQualityChip.text = "${r.quality}% ${r.label}"
        tvQualityChip.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(r.chipColor)
        }

        tvStats.text    = r.statsText
        tvAnalysis.text = r.explanation
    }

    /**
     * La pieza del encabezado, con EXACTAMENTE el mismo estilo que el
     * tablero (imagen según preferencias, o símbolo Unicode).
     */
    private fun makePieceView(type: PieceType, color: PieceColor): View {
        val res = PieceAssets.drawableFor(type, color, PreferencesManager.getInstance(this).pieceStyle)
        if (res != null) {
            return ImageView(this).apply {
                setImageResource(res)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        }
        return TextView(this).apply {
            text     = Piece(type, color).symbol
            textSize = 20f
            gravity  = Gravity.CENTER
            setTextColor(palette.textPrimary)
        }
    }

    /**
     * Color del sello de calidad. Colores fijos semánticos (verde/azul/
     * ámbar/rojo) con texto blanco: legibles sobre cualquiera de los
     * 21 temas de la app.
     */
    private fun classColorFor(r: MoveReview) = when (r.moveClass) {
        MoveClass.BOOK       -> Color.parseColor("#8D6E63")   // café
        MoveClass.FORCED,
        MoveClass.BEST,
        MoveClass.EXCELLENT  -> Color.parseColor("#2E7D32")   // verde
        MoveClass.GOOD       -> Color.parseColor("#1565C0")   // azul
        MoveClass.INACCURACY -> Color.parseColor("#EF6C00")   // ámbar
        MoveClass.MISTAKE    -> Color.parseColor("#C62828")   // rojo
        MoveClass.BLUNDER    -> Color.parseColor("#7B1414")   // rojo oscuro
    }

    // ── Helpers ───────────────────────────────────────────────────────

    /**
     * Mezcla dos colores de la paleta. ratio 0.0 = solo base,
     * 1.0 = solo tint. Se usa para derivar tonos intermedios que
     * combinen con cualquier tema sin definirlos uno a uno.
     */
    private fun blendColors(base: Int, tint: Int, ratio: Float): Int =
        ColorUtils.blendARGB(base, tint, ratio)

    override fun onDestroy() {
        super.onDestroy()
        stopAuto()
        // lifecycleScope ya está cancelado aquí: una corrutina lanzada en
        // él podía no llegar a ejecutarse y dejar el proceso de Stockfish
        // vivo. Se cierra en un hilo propio.
        val sf = stockfish
        stockfish = null
        if (sf != null) Thread { sf.quit() }.start()
    }
}
