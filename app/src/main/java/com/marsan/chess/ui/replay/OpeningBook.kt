package com.marsan.chess.ui.replay

import androidx.annotation.StringRes
import com.marsan.chess.R

/**
 * Libro de aperturas: secuencias UCI (separadas por espacio) → nombre.
 * Sirve para nombrar la apertura de una partida y para marcar como
 * "teoría" las jugadas que siguen una línea del libro.
 */
object OpeningBook {

    private val LINES: Map<String, Int> = mapOf(
        // Peón rey (1.e4)
        "e2e4"                           to R.string.op_kings_pawn,
        "e2e4 e7e5"                      to R.string.op_open_game,
        "e2e4 e7e5 g1f3"                 to R.string.op_kings_knight,
        "e2e4 e7e5 g1f3 b8c6"            to R.string.op_italian_spanish,
        "e2e4 e7e5 g1f3 b8c6 f1c4"       to R.string.op_italian,
        "e2e4 e7e5 g1f3 b8c6 f1b5"       to R.string.op_ruy_lopez,
        "e2e4 e7e5 f2f4"                 to R.string.op_kings_gambit,
        "e2e4 e7e5 f2f4 e5f4"            to R.string.op_kings_gambit_acc,
        "e2e4 e7e5 f2f4 d8h4"            to R.string.op_kings_gambit_dec,
        "e2e4 e7e5 g1f3 g8f6"            to R.string.op_petrov,
        "e2e4 e7e5 g1f3 f7f5"            to R.string.op_latvian,
        "e2e4 c7c5"                      to R.string.op_sicilian,
        "e2e4 c7c5 g1f3 d7d6"            to R.string.op_sicilian_najdorf,
        "e2e4 c7c5 g1f3 b8c6"            to R.string.op_sicilian_classical,
        "e2e4 c7c5 g1f3 e7e6"            to R.string.op_sicilian_scheveningen,
        "e2e4 e7e6"                      to R.string.op_french,
        "e2e4 e7e6 d2d4 d7d5"            to R.string.op_french_main,
        "e2e4 e7e6 d2d4 d7d5 b1c3"       to R.string.op_french_winawer,
        "e2e4 c7c6"                      to R.string.op_caro_kann,
        "e2e4 c7c6 d2d4 d7d5"            to R.string.op_caro_kann_main,
        "e2e4 d7d5"                      to R.string.op_scandinavian,
        "e2e4 d7d5 e4d5"                 to R.string.op_scandinavian_acc,
        "e2e4 d7d6"                      to R.string.op_pirc,
        "e2e4 g7g6"                      to R.string.op_modern,
        "e2e4 d7d6 d2d4 g8f6 b1c3 g7g6"  to R.string.op_pirc_classical,
        // Peón dama (1.d4)
        "d2d4"                           to R.string.op_queens_pawn,
        "d2d4 d7d5"                      to R.string.op_queens_game,
        "d2d4 d7d5 c2c4"                 to R.string.op_queens_gambit,
        "d2d4 d7d5 c2c4 d5c4"            to R.string.op_qga,
        "d2d4 d7d5 c2c4 e7e6"            to R.string.op_qgd,
        "d2d4 d7d5 c2c4 c7c6"            to R.string.op_slav,
        "d2d4 g8f6"                      to R.string.op_indian,
        "d2d4 g8f6 c2c4 g7g6"            to R.string.op_kings_indian,
        "d2d4 g8f6 c2c4 g7g6 b1c3 f8g7"  to R.string.op_grunfeld,
        "d2d4 g8f6 c2c4 e7e6"            to R.string.op_nimzo_queens,
        "d2d4 g8f6 c2c4 e7e6 b1c3 f8b4"  to R.string.op_nimzo,
        "d2d4 g8f6 c2c4 e7e6 g1f3 b7b6"  to R.string.op_queens_indian,
        "d2d4 d7d6 c2c4 g8f6 b1c3 g7g6"  to R.string.op_kings_indian_classical,
        // Flanco / Inglesa
        "c2c4"                           to R.string.op_english,
        "c2c4 e7e5"                      to R.string.op_english_rev,
        "c2c4 c7c5"                      to R.string.op_english_sym,
        "g1f3"                           to R.string.op_reti,
        "g1f3 d7d5 c2c4"                 to R.string.op_reti_main,
        "g2g3"                           to R.string.op_benko,
        "b2b3"                           to R.string.op_larsen,
        "f2f4"                           to R.string.op_bird
    )

    /** La apertura de una partida: la línea más larga que coincide con su inicio. */
    data class Opening(@param:StringRes val nameRes: Int, val plies: Int)

    fun detect(ucis: List<String>): Opening? {
        val seq = ucis.joinToString(" ")
        return LINES.entries
            .filter { (key, _) -> seq == key || seq.startsWith("$key ") }
            .maxByOrNull { it.key.length }
            ?.let { Opening(it.value, it.key.split(" ").size) }
    }

    /**
     * ¿La jugada [moveIndex] (0 = primera) es teoría? Solo si la secuencia
     * COMPLETA hasta ella (inclusive) coincide con una línea del libro o es
     * el inicio de una.
     */
    fun isTheory(ucis: List<String>, moveIndex: Int): Boolean {
        if (moveIndex < 0) return false
        val seq = ucis.take(moveIndex + 1).joinToString(" ")
        return LINES.keys.any { key -> key == seq || key.startsWith("$seq ") }
    }
}
