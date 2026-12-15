package com.marsan.chess.data.db

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

// ┌──────────────────────────────────────────────────────────────────┐
// │ ESQUEMA (versión 3)                                              │
// │ La base usa fallbackToDestructiveMigration: CUALQUIER cambio en  │
// │ una @Entity (campos, tipos, tablas) sin una Migration explícita  │
// │ BORRA todos los datos de los usuarios al actualizar la app.      │
// │ Por eso arcade_progress y tutorial_progress se conservan aunque  │
// │ hoy no se usen.                                                  │
// └──────────────────────────────────────────────────────────────────┘

// ===================== ENTIDADES =====================

@Entity(tableName = "players")
data class PlayerEntity(
    @PrimaryKey val name: String,
    val totalPoints: Int = 0,
    val gamesPlayed: Int = 0,
    val gamesWon: Int = 0,
    val gamesLost: Int = 0,
    val gamesDraw: Int = 0,
    val gamesResigned: Int = 0,
    val lastPlayed: Long = System.currentTimeMillis()
)

@Entity(tableName = "game_history")
data class GameHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val playerName: String,
    val mode: String,
    val difficulty: Int,
    val arcadeRivalId: Int?,
    val result: String,
    val pointsEarned: Int,
    val playerTimeSeconds: Long,
    val cpuTimeSeconds: Long,
    val timestamp: Long = System.currentTimeMillis()
)

/** Sin uso por ahora (modo Arcade futuro). Se mantiene por el esquema. */
@Entity(tableName = "arcade_progress")
data class ArcadeProgressEntity(
    @PrimaryKey val rivalId: Int,
    val isUnlocked: Boolean = false,
    val isBeaten: Boolean = false,
    val attempts: Int = 0,
    val lastAttempt: Long? = null
)

/** Sin uso por ahora (tutorial futuro). Se mantiene por el esquema. */
@Entity(tableName = "tutorial_progress")
data class TutorialProgressEntity(
    @PrimaryKey val lessonId: Int,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null
)

/**
 * Una partida grabada completa.
 *
 * movesJson: JSON array de jugadas UCI, p. ej. ["e2e4","e7e5","g1f3"]
 * mode:        "NORMAL" | "TIMED" | "TWO_PLAYER"
 * result:      GameResult.name ("WIN" | "LOSS" | "DRAW" | "RESIGN" | "ONGOING")
 * playerColor: "WHITE" | "BLACK" (en 2 jugadores, el color del Jugador 1)
 */
@Entity(tableName = "game_records")
data class GameRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val startTimestamp: Long = System.currentTimeMillis(),
    val endTimestamp: Long = 0L,
    val playerName: String = "",
    val mode: String = "NORMAL",
    val difficulty: Int = 3,
    val result: String = "ONGOING",
    val playerColor: String = "WHITE",
    val movesJson: String = "[]",
    val totalMoves: Int = 0,
    val durationSeconds: Long = 0L,
    val paletteIdx: Int = 0
)

// ===================== DAOs =====================

@Dao
interface PlayerDao {
    @Query("SELECT * FROM players WHERE name = :name LIMIT 1")
    suspend fun getPlayer(name: String): PlayerEntity?

    @Query("SELECT * FROM players WHERE name = :name LIMIT 1")
    fun observePlayer(name: String): Flow<PlayerEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(player: PlayerEntity)

    @Query("""
        UPDATE players SET
        totalPoints  = totalPoints  + :points,
        gamesPlayed  = gamesPlayed  + 1,
        gamesWon     = gamesWon     + :won,
        gamesLost    = gamesLost    + :lost,
        gamesDraw    = gamesDraw    + :draw,
        gamesResigned= gamesResigned+ :resigned,
        lastPlayed   = :timestamp
        WHERE name   = :name
    """)
    suspend fun updateStats(
        name: String,
        points: Int,
        won: Int,
        lost: Int,
        draw: Int,
        resigned: Int,
        timestamp: Long = System.currentTimeMillis()
    )

    @Query("""
        UPDATE players SET
        totalPoints   = 0,
        gamesPlayed   = 0,
        gamesWon      = 0,
        gamesLost     = 0,
        gamesDraw     = 0,
        gamesResigned = 0
        WHERE name    = :name
    """)
    suspend fun resetStats(name: String)
}

@Dao
interface GameHistoryDao {
    @Insert
    suspend fun insert(game: GameHistoryEntity)

    @Query("DELETE FROM game_history WHERE playerName = :name")
    suspend fun deleteHistoryForPlayer(name: String)
}

@Dao
interface GameRecordDao {
    @Insert
    suspend fun insert(record: GameRecordEntity): Long

    /** Todas las partidas, de la más reciente a la más antigua */
    @Query("SELECT * FROM game_records ORDER BY startTimestamp DESC")
    fun getAll(): Flow<List<GameRecordEntity>>

    @Query("SELECT * FROM game_records WHERE id = :id")
    suspend fun getById(id: Int): GameRecordEntity?

    @Query("DELETE FROM game_records")
    suspend fun deleteAll()

    @Query("DELETE FROM game_records WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Int>)
}

// ===================== BASE DE DATOS =====================

@Database(
    entities = [
        PlayerEntity::class,
        GameHistoryEntity::class,
        ArcadeProgressEntity::class,
        TutorialProgressEntity::class,
        GameRecordEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class MarsanChessDatabase : RoomDatabase() {
    abstract fun playerDao(): PlayerDao
    abstract fun gameHistoryDao(): GameHistoryDao
    abstract fun gameRecordDao(): GameRecordDao

    companion object {
        @Volatile private var INSTANCE: MarsanChessDatabase? = null

        fun getInstance(context: Context): MarsanChessDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MarsanChessDatabase::class.java,
                    "marsan_chess_db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
