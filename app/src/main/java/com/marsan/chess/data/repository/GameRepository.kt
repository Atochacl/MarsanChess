package com.marsan.chess.data.repository

import android.content.Context
import com.marsan.chess.data.db.GameHistoryEntity
import com.marsan.chess.data.db.MarsanChessDatabase
import com.marsan.chess.data.db.PlayerEntity
import com.marsan.chess.data.model.GameResult
import com.marsan.chess.data.model.GameSession
import kotlinx.coroutines.flow.Flow

/** Estadísticas del jugador e historial de partidas. */
class GameRepository private constructor(context: Context) {

    private val db         = MarsanChessDatabase.getInstance(context)
    private val playerDao  = db.playerDao()
    private val historyDao = db.gameHistoryDao()

    fun observePlayer(name: String): Flow<PlayerEntity?> = playerDao.observePlayer(name)

    /** RESIGN cuenta como partida jugada (gamesPlayed+1) y como abandonada (gamesResigned+1). */
    suspend fun saveGameResult(session: GameSession) {
        val r = session.result
        if (playerDao.getPlayer(session.playerName) == null) {
            playerDao.insertOrUpdate(PlayerEntity(name = session.playerName))
        }
        playerDao.updateStats(
            name     = session.playerName,
            points   = session.pointsEarned,
            won      = if (r == GameResult.WIN)    1 else 0,
            lost     = if (r == GameResult.LOSS)   1 else 0,
            draw     = if (r == GameResult.DRAW)   1 else 0,
            resigned = if (r == GameResult.RESIGN) 1 else 0
        )
        historyDao.insert(
            GameHistoryEntity(
                playerName        = session.playerName,
                mode              = session.mode.name,
                difficulty        = session.difficulty.level,
                arcadeRivalId     = null,
                result            = r.name,
                pointsEarned      = session.pointsEarned,
                playerTimeSeconds = session.playerTimeSeconds,
                cpuTimeSeconds    = session.cpuTimeSeconds
            )
        )
    }

    suspend fun clearHistory(playerName: String) {
        historyDao.deleteHistoryForPlayer(playerName)
        playerDao.resetStats(playerName)
    }

    companion object {
        @Volatile private var INSTANCE: GameRepository? = null

        fun getInstance(context: Context): GameRepository =
            INSTANCE ?: synchronized(this) {
                // applicationContext: el singleton vive más que cualquier Activity
                INSTANCE ?: GameRepository(context.applicationContext).also { INSTANCE = it }
            }
    }
}
