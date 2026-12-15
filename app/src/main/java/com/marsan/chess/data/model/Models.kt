package com.marsan.chess.data.model

// ── DIFICULTAD ────────────────────────────────────────────────────────
// Los nombres visibles están en strings.xml (difficulty_N_label / _elo).
//   points: puntos que se ganan al vencer en este nivel
//   depth:  profundidad máxima del motor interno (respaldo sin Stockfish)

enum class Difficulty(val level: Int, val points: Int, val depth: Int) {
    LEVEL_1(1, 1, 1),
    LEVEL_2(2, 2, 2),
    LEVEL_3(3, 3, 3),
    LEVEL_4(4, 5, 4),
    LEVEL_5(5, 8, 5);

    companion object {
        fun fromLevel(level: Int) = entries.firstOrNull { it.level == level } ?: LEVEL_3
    }
}

// ── MODO DE JUEGO ─────────────────────────────────────────────────────
// Se guarda por nombre en la base de datos: no renombrar los valores.

enum class GameMode { NORMAL, TIMED }

// ── RESULTADO (siempre desde la perspectiva del jugador) ──────────────
// Se guarda por nombre en la base de datos: no renombrar los valores.

enum class GameResult { WIN, LOSS, DRAW, RESIGN, ONGOING }

enum class GameEndReason {
    CHECKMATE,
    STALEMATE,
    INSUFFICIENT_MATERIAL,
    REPETITION,       // triple repetición
    FIFTY_MOVES,      // regla de las 50 jugadas
    TIMEOUT,
    RESIGN,
    ONGOING
}

// ── COLOR DE PIEZAS ELEGIDO EN PREFERENCIAS ───────────────────────────

enum class PlayerPieceColor { WHITE, BLACK, RANDOM }

// ── RESULTADO DE UNA PARTIDA A GUARDAR EN EL HISTORIAL ────────────────

data class GameSession(
    val playerName: String,
    val mode: GameMode,
    val difficulty: Difficulty,
    val result: GameResult,
    val playerTimeSeconds: Long = 0L,
    val cpuTimeSeconds: Long    = 0L,
    val pointsEarned: Int       = 0
)
