package com.marsan.chess.ui.game

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.marsan.chess.engine.*
import com.marsan.chess.util.PieceAssets
import com.marsan.chess.util.PreferencesManager
import kotlin.math.PI
import kotlin.math.sin

data class BoardPalette(val lightColor: Int, val darkColor: Int)

/**
 * Tablero dibujado a mano: casillas, coordenadas, piezas (PNG o Unicode),
 * pistas de jugadas legales, jaque con latido, animación de jugada y
 * selector de coronación.
 *
 * Coordenadas: (row, col) del motor; row 0 = fila 8. Si el jugador lleva
 * negras el tablero se dibuja girado (isFlipped).
 */
class BoardView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {

    companion object {
        private val DEFAULT_PALETTE = BoardPalette(Color.parseColor("#DCE8F0"), Color.parseColor("#6A96B0"))
        private val COLOR_CHECK     = Color.parseColor("#CC2020")
        private val COLOR_INK       = Color.parseColor("#111111")   // piezas negras / contorno Unicode
        private val COLOR_PROMO_INK = Color.parseColor("#222222")
        private val COLOR_BORDER    = Color.parseColor("#CCCCCC")
        private val HINT_ON_DARK    = Color.argb(200, 255, 255, 255)
        private val HINT_ON_LIGHT   = Color.argb(200, 30, 30, 30)
        private val RING_ON_DARK    = Color.argb(220, 255, 255, 255)
        private val RING_ON_LIGHT   = Color.argb(220, 30, 30, 30)
        private const val ANIM_DURATION_MS = 260L
        private val PROMO_ORDER = listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)
        private val FILES = listOf("a", "b", "c", "d", "e", "f", "g", "h")
        private val RANKS = listOf("8", "7", "6", "5", "4", "3", "2", "1")
    }

    // ── Estado público (cada cambio redibuja) ────────────────────────
    var palette: BoardPalette = DEFAULT_PALETTE
        set(value) { field = value; invalidate() }
    var board: Board? = null
        set(value) { field = value; invalidate() }
    var selectedSquare: Pair<Int, Int>? = null
        set(value) { field = value; invalidate() }
    var legalMoves: List<Move> = emptyList()
        set(value) { field = value; invalidate() }
    var lastMove: Move? = null
        set(value) { field = value; invalidate() }
    var kingInCheck: Pair<Int, Int>? = null
        set(value) { field = value; invalidate() }
    var checkAttackers: List<Pair<Int, Int>> = emptyList()
        set(value) { field = value; invalidate() }
    var playerColor: PieceColor = PieceColor.WHITE
        set(value) { field = value; isFlipped = (value == PieceColor.BLACK); invalidate() }
    var pendingPromotion: PendingPromotion? = null
        set(value) { field = value; invalidate() }
    /** Tablero a dibujar mientras dura la animación de una jugada. */
    var animBoard: Board? = null

    var onSquareTapped: ((Int, Int) -> Unit)? = null
    var onPromotionSelected: ((PieceType) -> Unit)? = null

    private var isFlipped = false
    private val prefs by lazy { PreferencesManager.getInstance(context) }
    private var pieceStyle = PieceAssets.STYLE_LICHESS

    // ── Pinturas ─────────────────────────────────────────────────────
    private val paintCell    = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paintPiece   = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val paintDot     = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val paintRing    = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val paintLabel   = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val paintBorder  = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = COLOR_BORDER; strokeWidth = 1f
    }
    private val paintUnicode = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val paintShadow  = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val paintPromoBg     = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val paintPromoBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val paintPromoShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(60, 0, 0, 0)
        maskFilter = BlurMaskFilter(8f, BlurMaskFilter.Blur.NORMAL)
    }
    private val tmpRect = RectF()

    // ── Medidas ──────────────────────────────────────────────────────
    private var cellSize  = 0f
    private var boardSize = 0f
    private var labelPad  = 0f

    // ── Animación ────────────────────────────────────────────────────
    private var animating = false
    private var animPiece: Piece? = null
    private var animFromX = 0f; private var animFromY = 0f
    private var animToX   = 0f; private var animToY   = 0f
    private var animProgress = 0f; private var animStartTime = 0L
    private var animSkipRow = -1; private var animSkipCol = -1
    // Pieza capturada que se desvanece durante la animación
    private var capturedPiece: Piece? = null
    private var capturedRow = -1; private var capturedCol = -1

    // ── Selector de coronación ───────────────────────────────────────
    private val promoRects = mutableMapOf<PieceType, RectF>()

    private val bitmapCache = mutableMapOf<String, Bitmap>()

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    // ===================== MEDIDAS =====================

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(size, size)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (cellSize != w / 8f) clearBitmaps()
        boardSize = minOf(w.toFloat(), h.toFloat())
        cellSize  = boardSize / 8f
        labelPad  = cellSize * 0.36f
        paintLabel.textSize   = cellSize * 0.34f
        paintRing.strokeWidth = cellSize * 0.07f
        paintPromoBorder.strokeWidth = cellSize * 0.04f
        paintUnicode.textSize = cellSize * 0.70f
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        clearBitmaps()
    }

    private fun clearBitmaps() {
        bitmapCache.values.forEach { it.recycle() }
        bitmapCache.clear()
    }

    /** Fila/columna de pantalla ↔ del motor (es simétrico). */
    private fun flip(i: Int) = if (isFlipped) 7 - i else i

    // ===================== DIBUJO =====================

    override fun onDraw(canvas: Canvas) {
        pieceStyle = prefs.pieceStyle   // se lee en cada frame para reflejar cambios en preferencias
        canvas.drawColor(palette.lightColor)
        val b = animBoard ?: board ?: return
        drawCells(canvas, b)
        drawLabels(canvas)
        if (animating) {
            drawPieces(canvas, b, animSkipRow, animSkipCol)
            drawAnimPiece(canvas)
            animProgress = ((System.currentTimeMillis() - animStartTime).toFloat() / ANIM_DURATION_MS)
                .coerceIn(0f, 1f)
            if (animProgress >= 1f) {
                animating = false; animSkipRow = -1; animSkipCol = -1
                animBoard = null; animPiece = null; capturedPiece = null
            }
            postInvalidateOnAnimation()
        } else {
            drawPieces(canvas, b, -1, -1)
        }
        canvas.drawRect(0f, 0f, boardSize, boardSize, paintBorder)
        pendingPromotion?.let { drawPromotionPicker(canvas, it) }
    }

    private fun drawCells(canvas: Canvas, board: Board) {
        val lm = lastMove
        // Pulso de jaque: factor 0..1 que oscila ~1 vez por segundo. La
        // casilla del rey "late" entre rojo suave y rojo intenso; los
        // atacantes quedan en un rojo fijo más tenue.
        val pulse = if (kingInCheck != null)
            (sin(System.currentTimeMillis() / 160.0) * 0.5 + 0.5).toFloat() else 0f

        for (row in 0..7) for (col in 0..7) {
            val dr = flip(row); val dc = flip(col)
            val x  = col * cellSize; val y = row * cellSize
            val square     = dr to dc
            val isLight    = (dr + dc) % 2 == 0
            val isLast     = lm != null && ((lm.fromRow == dr && lm.fromCol == dc) || (lm.toRow == dr && lm.toCol == dc))
            val base       = if (isLight) palette.lightColor else palette.darkColor

            paintCell.color = when {
                square == kingInCheck      -> blend(base, COLOR_CHECK, 0.45f + 0.40f * pulse)
                square in checkAttackers   -> blend(base, COLOR_CHECK, 0.40f)
                square == selectedSquare   -> blend(palette.darkColor, Color.WHITE, 0.3f)
                isLast -> if (isLight) blend(palette.lightColor, palette.darkColor, 0.25f)
                          else blend(palette.darkColor, palette.lightColor, 0.2f)
                else -> base
            }
            canvas.drawRect(x, y, x + cellSize, y + cellSize, paintCell)

            if (legalMoves.any { it.toRow == dr && it.toCol == dc }) {
                val cx = x + cellSize / 2f; val cy = y + cellSize / 2f
                if (board[dr, dc] != null) {
                    paintRing.color = if (isLight) RING_ON_LIGHT else RING_ON_DARK
                    canvas.drawCircle(cx, cy, cellSize * 0.44f, paintRing)
                } else {
                    paintDot.color = if (isLight) HINT_ON_LIGHT else HINT_ON_DARK
                    canvas.drawCircle(cx, cy, cellSize * 0.16f, paintDot)
                }
            }
        }

        // Mantener el latido vivo mientras haya jaque en pantalla
        if (kingInCheck != null && !animating) postInvalidateOnAnimation()
    }

    private fun blend(c1: Int, c2: Int, t: Float): Int = Color.rgb(
        (Color.red(c1)   + (Color.red(c2)   - Color.red(c1))   * t).toInt(),
        (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t).toInt(),
        (Color.blue(c1)  + (Color.blue(c2)  - Color.blue(c1))  * t).toInt()
    )

    /** Letras abajo y números a la izquierda, en el color contrario a su casilla. */
    private fun drawLabels(canvas: Canvas) {
        val dark  = Color.argb(230, Color.red(palette.darkColor), Color.green(palette.darkColor), Color.blue(palette.darkColor))
        val light = Color.argb(230, Color.red(palette.lightColor), Color.green(palette.lightColor), Color.blue(palette.lightColor))

        for (i in 0..7) {
            // Letra de la columna i sobre la casilla de pantalla (7, i)
            paintLabel.color     = if ((7 + i) % 2 == 0) dark else light
            paintLabel.textAlign = Paint.Align.RIGHT
            canvas.drawText(FILES[flip(i)],
                i * cellSize + cellSize * 0.95f, 8 * cellSize - cellSize * 0.04f, paintLabel)

            // Número de la fila i sobre la casilla de pantalla (i, 0)
            paintLabel.color     = if (i % 2 == 0) dark else light
            paintLabel.textAlign = Paint.Align.LEFT
            canvas.drawText(RANKS[flip(i)], cellSize * 0.05f, i * cellSize + labelPad, paintLabel)
        }
    }

    private fun drawPieces(canvas: Canvas, board: Board, skipRow: Int, skipCol: Int) {
        for (row in 0..7) for (col in 0..7) {
            val dr = flip(row); val dc = flip(col)
            if (dr == skipRow && dc == skipCol) continue
            val piece = board[dr, dc] ?: continue
            drawPiece(canvas, piece, col * cellSize, row * cellSize)
        }
    }

    /** Dibuja una pieza en la casilla cuya esquina superior izquierda es (x, y). */
    private fun drawPiece(canvas: Canvas, piece: Piece, x: Float, y: Float, alpha: Int = 255) {
        if (pieceStyle == PieceAssets.STYLE_UNICODE) {
            drawUnicode(canvas, piece, x + cellSize / 2f, y + cellSize / 2f, alpha)
        } else {
            val bmp = pieceBitmap(piece.type, piece.color, (cellSize * 0.86f).toInt()) ?: return
            val offset = (cellSize - bmp.width) / 2f
            paintPiece.alpha = alpha
            canvas.drawBitmap(bmp, x + offset, y + offset, paintPiece)
            paintPiece.alpha = 255
        }
    }

    /**
     * Pieza Unicode centrada en (cx, cy). Las blancas llevan contorno
     * oscuro para verse sobre casillas claras. Con transparencia (pieza
     * capturada desvaneciéndose) se dibuja solo el relleno.
     */
    private fun drawUnicode(canvas: Canvas, piece: Piece, cx: Float, cy: Float, alpha: Int = 255) {
        val baseline = cy - (paintUnicode.descent() + paintUnicode.ascent()) / 2f
        val isWhite  = piece.color == PieceColor.WHITE
        if (isWhite && alpha == 255) {
            paintUnicode.style       = Paint.Style.STROKE
            paintUnicode.strokeWidth = cellSize * 0.06f
            paintUnicode.color       = COLOR_INK
            canvas.drawText(piece.symbol, cx, baseline, paintUnicode)
        }
        paintUnicode.style       = Paint.Style.FILL
        paintUnicode.strokeWidth = 0f
        paintUnicode.color       = if (isWhite) Color.WHITE else COLOR_INK
        paintUnicode.alpha       = alpha
        canvas.drawText(piece.symbol, cx, baseline, paintUnicode)
        paintUnicode.alpha       = 255
    }

    private fun pieceBitmap(type: PieceType, color: PieceColor, sizePx: Int): Bitmap? {
        val size = sizePx.coerceAtLeast(1)
        val key  = "${pieceStyle}_${color}_${type}_$size"
        bitmapCache[key]?.let { return it }
        val resId = PieceAssets.drawableFor(type, color, pieceStyle) ?: return null
        val orig  = BitmapFactory.decodeResource(resources, resId) ?: return null
        val scaled = Bitmap.createScaledBitmap(orig, size, size, true)
        if (scaled !== orig) orig.recycle()
        bitmapCache[key] = scaled
        return scaled
    }

    // ===================== ANIMACIÓN =====================

    fun startMoveAnimation(move: Move, boardBefore: Board) {
        val piece  = boardBefore[move.fromRow, move.fromCol] ?: return
        val bmp    = if (pieceStyle != PieceAssets.STYLE_UNICODE)
            pieceBitmap(piece.type, piece.color, (cellSize * 0.86f).toInt()) else null
        val offset = if (bmp != null) (cellSize - bmp.width) / 2f else 0f

        // La pieza capturada se desvanece durante el vuelo (al paso: el peón de al lado)
        capturedPiece = boardBefore.capturedBy(move)
        capturedRow   = if (move.isEnPassant) move.fromRow else move.toRow
        capturedCol   = move.toCol

        animPiece   = piece; animSkipRow = move.toRow; animSkipCol = move.toCol
        animFromX   = flip(move.fromCol) * cellSize + offset; animFromY = flip(move.fromRow) * cellSize + offset
        animToX     = flip(move.toCol)   * cellSize + offset; animToY   = flip(move.toRow)   * cellSize + offset
        animProgress = 0f; animStartTime = System.currentTimeMillis(); animating = true
        invalidate()
    }

    private fun easeInOut(t: Float) = if (t < 0.5f) 2f * t * t else -1f + (4f - 2f * t) * t

    private fun drawAnimPiece(canvas: Canvas) {
        val piece = animPiece ?: return
        val t = easeInOut(animProgress)
        val x = animFromX + (animToX - animFromX) * t
        val y = animFromY + (animToY - animFromY) * t

        // "Vuelo": la pieza se eleva al partir y aterriza al llegar. lift va
        // 0 → 1 → 0 y controla la escala de la pieza y su sombra.
        val lift  = sin(PI * t).toFloat()
        val scale = 1f + 0.12f * lift

        capturedPiece?.let { cap ->
            val alpha = ((1f - animProgress) * 255).toInt().coerceIn(0, 254)
            drawPiece(canvas, cap, flip(capturedCol) * cellSize, flip(capturedRow) * cellSize, alpha)
        }

        // Sombra elíptica bajo la pieza: crece con la elevación
        val cx = x + cellSize / 2f
        val shadowW = cellSize * (0.34f + 0.16f * lift)
        val shadowH = cellSize * (0.10f + 0.05f * lift)
        val shadowY = y + cellSize * 0.88f
        paintShadow.color = Color.argb((70 * lift).toInt() + 20, 0, 0, 0)
        tmpRect.set(cx - shadowW, shadowY - shadowH, cx + shadowW, shadowY + shadowH)
        canvas.drawOval(tmpRect, paintShadow)

        canvas.save()
        canvas.scale(scale, scale, cx, y + cellSize / 2f)
        if (pieceStyle == PieceAssets.STYLE_UNICODE) {
            drawUnicode(canvas, piece, cx, y + cellSize / 2f)
        } else {
            pieceBitmap(piece.type, piece.color, (cellSize * 0.86f).toInt())
                ?.let { canvas.drawBitmap(it, x, y, paintPiece) }
        }
        canvas.restore()
    }

    // ===================== SELECTOR DE CORONACIÓN =====================

    private fun drawPromotionPicker(canvas: Canvas, pending: PendingPromotion) {
        promoRects.clear()
        val cellX = flip(pending.col) * cellSize; val cellY = flip(pending.row) * cellSize
        val panelWidth  = cellSize * 0.92f
        val itemHeight  = cellSize * 0.92f
        val panelHeight = itemHeight * 4
        val panelLeft   = (cellX + cellSize / 2f - panelWidth / 2f).coerceIn(4f, boardSize - panelWidth - 4f)
        val opensDown   = boardSize - (cellY + cellSize) >= panelHeight || cellY < boardSize / 2f
        val panelTop    = if (opensDown) cellY.coerceAtMost(boardSize - panelHeight - 4f)
                          else (cellY + cellSize - panelHeight).coerceAtLeast(4f)
        val panel  = RectF(panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight)
        val corner = cellSize * 0.16f

        tmpRect.set(panel.left, panel.top + 3f, panel.right, panel.bottom + 3f)
        canvas.drawRoundRect(tmpRect, corner, corner, paintPromoShadow)
        canvas.drawRoundRect(panel, corner, corner, paintPromoBg)
        paintPromoBorder.color = palette.darkColor
        canvas.drawRoundRect(panel, corner, corner, paintPromoBorder)

        PROMO_ORDER.forEachIndexed { index, type ->
            val itemTop  = panel.top + itemHeight * index
            val itemRect = RectF(panel.left, itemTop, panel.right, itemTop + itemHeight)
            promoRects[type] = itemRect
            if (index > 0) {
                paintPromoBorder.strokeWidth = 1f
                canvas.drawLine(itemRect.left + 8f, itemRect.top, itemRect.right - 8f, itemRect.top, paintPromoBorder)
                paintPromoBorder.strokeWidth = cellSize * 0.04f
            }
            if (pieceStyle == PieceAssets.STYLE_UNICODE) {
                paintUnicode.style    = Paint.Style.FILL
                paintUnicode.textSize = itemHeight * 0.60f
                paintUnicode.color    = if (pending.color == PieceColor.WHITE) COLOR_PROMO_INK else COLOR_INK
                val cy = itemRect.centerY() - (paintUnicode.descent() + paintUnicode.ascent()) / 2f
                canvas.drawText(Piece(type, pending.color).symbol, itemRect.centerX(), cy, paintUnicode)
                paintUnicode.textSize = cellSize * 0.70f
            } else {
                pieceBitmap(type, pending.color, (itemHeight * 0.7f).toInt())?.let { bmp ->
                    canvas.drawBitmap(bmp, itemRect.centerX() - bmp.width / 2f,
                        itemRect.centerY() - bmp.height / 2f, paintPiece)
                }
            }
        }
    }

    // ===================== TOQUES =====================

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_UP) return true
        if (pendingPromotion != null) {
            promoRects.entries.firstOrNull { it.value.contains(event.x, event.y) }
                ?.let { onPromotionSelected?.invoke(it.key) }
            return true
        }
        if (animating) return true
        val col = (event.x / cellSize).toInt(); val row = (event.y / cellSize).toInt()
        if (col !in 0..7 || row !in 0..7) return true
        onSquareTapped?.invoke(flip(row), flip(col))
        return true
    }
}
