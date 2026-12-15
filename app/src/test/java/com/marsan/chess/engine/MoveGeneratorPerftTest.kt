package com.marsan.chess.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Perft: cuenta todas las posiciones alcanzables a N medias jugadas y
 * las compara con valores de referencia conocidos. Si el generador de
 * jugadas tiene cualquier error (enroque, al paso, coronación, jaques)
 * el número no coincide.
 *
 * Referencia: https://www.chessprogramming.org/Perft_Results
 */
class MoveGeneratorPerftTest {

    private fun perft(board: Board, depth: Int): Long {
        if (depth == 0) return 1
        val moves = MoveGenerator.generateLegalMoves(board, board.currentTurn)
        if (depth == 1) return moves.size.toLong()
        return moves.sumOf { perft(board.applyMove(it), depth - 1) }
    }

    private fun startBoard() = Board().apply { setup() }

    @Test fun startPosition() {
        val b = startBoard()
        assertEquals(20L, perft(b, 1))
        assertEquals(400L, perft(b, 2))
        assertEquals(8_902L, perft(b, 3))
        assertEquals(197_281L, perft(b, 4))
    }

    /** "Kiwipete": posición diseñada para estresar enroques, clavadas y al paso. */
    @Test fun kiwipete() {
        val b = FenConverter.fromFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")
        assertEquals(48L, perft(b, 1))
        assertEquals(2_039L, perft(b, 2))
        assertEquals(97_862L, perft(b, 3))
    }

    /** Posición 3: finales con al paso y jaques descubiertos. */
    @Test fun position3() {
        val b = FenConverter.fromFen("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1")
        assertEquals(14L, perft(b, 1))
        assertEquals(191L, perft(b, 2))
        assertEquals(2_812L, perft(b, 3))
        assertEquals(43_238L, perft(b, 4))
    }

    /** Posición 4: coronaciones y enroques con piezas atacadas. */
    @Test fun position4() {
        val b = FenConverter.fromFen("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1")
        assertEquals(6L, perft(b, 1))
        assertEquals(264L, perft(b, 2))
        assertEquals(9_467L, perft(b, 3))
    }

    @Test fun fenRoundTrip() {
        val fen = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"
        assertEquals(fen, FenConverter.toFen(FenConverter.fromFen(fen)))
        assertEquals("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            FenConverter.toFen(startBoard()))
    }

    @Test fun uciRoundTripIncludingKnightPromotion() {
        val b = FenConverter.fromFen("8/P6k/8/8/8/8/8/K7 w - - 0 1")
        val m = UciMoves.parseUciDirect("a7a8n", b)!!
        assertEquals(PieceType.KNIGHT, m.promotion)
        assertEquals("a7a8n", UciMoves.toUci(m))
    }
}
