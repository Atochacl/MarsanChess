package com.marsan.chess.data.repository

import android.content.Context
import android.util.Log
import com.marsan.chess.data.db.GameRecordEntity
import com.marsan.chess.data.db.MarsanChessDatabase
import com.marsan.chess.engine.Move
import com.marsan.chess.engine.UciMoves
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray

/**
 * Grabación de partidas.
 *
 * - beginSession()    → guarda los datos de la partida en memoria (instantáneo)
 * - addMove()         → acumula jugadas en memoria (instantáneo)
 * - finishRecording() → persiste todo en la DB de una sola vez (suspend)
 *
 * Todo se guarda en memoria y se escribe al final para evitar la carrera
 * en que addMove() llegaba antes de que terminara el insert inicial.
 */
class GameRecordRepository private constructor(context: Context) {

    private val dao = MarsanChessDatabase.getInstance(context).gameRecordDao()

    /** Datos de la partida en curso; null si no hay grabación activa. */
    private class Session(
        val playerName: String,
        val mode: String,
        val difficulty: Int,
        val playerColor: String,
        val paletteIdx: Int,
        val startTime: Long = System.currentTimeMillis(),
        val moves: MutableList<String> = mutableListOf()
    )

    private val lock = Any()
    private var session: Session? = null

    fun observeAll(): Flow<List<GameRecordEntity>> = dao.getAll()

    suspend fun getById(id: Int): GameRecordEntity? = dao.getById(id)

    fun beginSession(playerName: String, mode: String, difficulty: Int, playerColor: String, paletteIdx: Int) {
        synchronized(lock) { session = Session(playerName, mode, difficulty, playerColor, paletteIdx) }
        Log.d(TAG, "Session started: mode=$mode player=$playerName")
    }

    fun addMove(move: Move) {
        synchronized(lock) { session?.moves?.add(UciMoves.toUci(move)) }
    }

    /** Deja solo las primeras [count] jugadas (tras un "Deshacer"). */
    fun truncateMoves(count: Int) {
        synchronized(lock) {
            val moves = session?.moves ?: return
            while (moves.size > count.coerceAtLeast(0)) moves.removeAt(moves.size - 1)
        }
    }

    suspend fun finishRecording(result: String) {
        val s: Session
        val moves: List<String>
        synchronized(lock) {
            s = session ?: run { Log.w(TAG, "finishRecording called but no active session"); return }
            moves = s.moves.toList()
            session = null
        }
        val endTime = System.currentTimeMillis()
        dao.insert(
            GameRecordEntity(
                startTimestamp  = s.startTime,
                endTimestamp    = endTime,
                playerName      = s.playerName,
                mode            = s.mode,
                difficulty      = s.difficulty,
                result          = result,
                playerColor     = s.playerColor,
                movesJson       = JSONArray(moves).toString(),
                totalMoves      = moves.size,
                durationSeconds = (endTime - s.startTime) / 1000,
                paletteIdx      = s.paletteIdx
            )
        )
        Log.d(TAG, "Recording saved: result=$result moves=${moves.size}")
    }

    suspend fun deleteAll()                 = dao.deleteAll()
    suspend fun deleteByIds(ids: List<Int>) = dao.deleteByIds(ids)

    companion object {
        private const val TAG = "GameRecordRepo"

        @Volatile private var INSTANCE: GameRecordRepository? = null

        fun getInstance(context: Context): GameRecordRepository =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: GameRecordRepository(context.applicationContext).also { INSTANCE = it }
            }

        /** Lee el movesJson de una grabación. */
        fun movesFromJson(json: String): List<String> = try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { arr.getString(it) }
        } catch (_: Exception) { emptyList() }
    }
}
