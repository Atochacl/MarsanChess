package com.marsan.chess.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Triple repetición y regla de las 50 jugadas. */
class DrawRulesTest {

    /** Juega [ucis] desde [start] y devuelve (posiciones, jugadas) como GameController. */
    private fun play(ucis: List<String>, start: Board = Board().apply { setup() }): Pair<List<Board>, List<Move>> {
        var b = start
        val boards = mutableListOf(b.copy())
        val moves  = mutableListOf<Move>()
        for (uci in ucis) {
            val m = requireNotNull(FenConverter.uciToMove(uci, b)) { "jugada ilegal: $uci" }
            b = b.applyMove(m)
            moves += m
            boards += b.copy()
        }
        return boards to moves
    }

    private val knightShuffle = listOf("g1f3", "g8f6", "f3g1", "f6g8")

    @Test fun `la posicion inicial repetida tres veces es tablas`() {
        // Inicial (1), tras una vuelta (2), tras dos vueltas (3)
        val (once, _)  = play(knightShuffle)
        val (twice, _) = play(knightShuffle + knightShuffle)
        assertFalse(DrawRules.isThreefoldRepetition(once))
        assertTrue(DrawRules.isThreefoldRepetition(twice))
    }

    @Test fun `perder el derecho a enrocar cambia la posicion`() {
        // El rey sale y vuelve: mismas piezas, pero sin enroque. No es la posición inicial.
        val start = FenConverter.fromFen("4k3/8/8/8/8/8/8/4K2R w K - 0 1")
        val loop  = listOf("e1f1", "e8f8", "f1e1", "f8e8")
        val (boards, _) = play(loop + loop, start)
        // Inicial (con enroque) aparece 1 vez; la de sin enroque, solo 2
        assertFalse(DrawRules.isThreefoldRepetition(boards))
        val (more, _) = play(loop + loop + loop, start)
        assertTrue(DrawRules.isThreefoldRepetition(more))
    }

    @Test fun `contador de 50 jugadas se reinicia con peon o captura`() {
        val (boards, moves) = play(listOf("e2e4", "g8f6", "g1f3", "f6e4"))   // ...Cxe4 captura
        assertEquals(0, DrawRules.halfMoveClock(boards, moves))
        val (b2, m2) = play(listOf("e2e4", "g8f6", "g1f3", "b8c6"))
        assertEquals(3, DrawRules.halfMoveClock(b2, m2))
    }

    @Test fun `cien medias jugadas sin peon ni captura son tablas`() {
        val shuffle = List(25) { knightShuffle }.flatten()   // 100 medias jugadas de caballos
        val (boards, moves) = play(shuffle)
        assertEquals(100, DrawRules.halfMoveClock(boards, moves))
        assertTrue(DrawRules.isFiftyMoveDraw(boards, moves))
        assertFalse(DrawRules.isFiftyMoveDraw(boards.dropLast(1), moves.dropLast(1)))
    }
}
