package com.marsan.chess.util

import androidx.annotation.DrawableRes
import com.marsan.chess.R
import com.marsan.chess.engine.PieceColor
import com.marsan.chess.engine.PieceType

/**
 * Estilos de piezas (preferencia pieceStyle) y sus imágenes.
 * Un solo lugar para esto: tablero, capturas, replay y preferencias.
 */
object PieceAssets {

    const val STYLE_CLASSIC = 1   // drawable piece_*
    const val STYLE_UNICODE = 2   // símbolos ♔♕♖ dibujados como texto
    const val STYLE_LICHESS = 3   // drawable piece3_* (por defecto)

    private val CLASSIC = mapOf(
        PieceColor.WHITE to mapOf(
            PieceType.KING to R.drawable.piece_w_king, PieceType.QUEEN to R.drawable.piece_w_queen,
            PieceType.ROOK to R.drawable.piece_w_rook, PieceType.BISHOP to R.drawable.piece_w_bishop,
            PieceType.KNIGHT to R.drawable.piece_w_knight, PieceType.PAWN to R.drawable.piece_w_pawn
        ),
        PieceColor.BLACK to mapOf(
            PieceType.KING to R.drawable.piece_b_king, PieceType.QUEEN to R.drawable.piece_b_queen,
            PieceType.ROOK to R.drawable.piece_b_rook, PieceType.BISHOP to R.drawable.piece_b_bishop,
            PieceType.KNIGHT to R.drawable.piece_b_knight, PieceType.PAWN to R.drawable.piece_b_pawn
        )
    )

    private val LICHESS = mapOf(
        PieceColor.WHITE to mapOf(
            PieceType.KING to R.drawable.piece3_w_king, PieceType.QUEEN to R.drawable.piece3_w_queen,
            PieceType.ROOK to R.drawable.piece3_w_rook, PieceType.BISHOP to R.drawable.piece3_w_bishop,
            PieceType.KNIGHT to R.drawable.piece3_w_knight, PieceType.PAWN to R.drawable.piece3_w_pawn
        ),
        PieceColor.BLACK to mapOf(
            PieceType.KING to R.drawable.piece3_b_king, PieceType.QUEEN to R.drawable.piece3_b_queen,
            PieceType.ROOK to R.drawable.piece3_b_rook, PieceType.BISHOP to R.drawable.piece3_b_bishop,
            PieceType.KNIGHT to R.drawable.piece3_b_knight, PieceType.PAWN to R.drawable.piece3_b_pawn
        )
    )

    /** Imagen de la pieza en el estilo dado, o null si el estilo es Unicode. */
    @DrawableRes
    fun drawableFor(type: PieceType, color: PieceColor, style: Int): Int? = when (style) {
        STYLE_UNICODE -> null
        STYLE_LICHESS -> LICHESS.getValue(color).getValue(type)
        else          -> CLASSIC.getValue(color).getValue(type)
    }
}
