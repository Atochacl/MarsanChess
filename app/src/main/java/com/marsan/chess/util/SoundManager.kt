package com.marsan.chess.util

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import com.marsan.chess.R

/**
 * Sonidos de ajedrez con SoundPool (baja latencia). Archivos en res/raw/:
 *   chess_move    → pieza se mueve a casilla vacía
 *   chess_capture → captura
 *   chess_check   → jaque
 *   chess_end     → fin de partida
 *   chess_castle  → enroque
 */
class SoundManager private constructor(context: Context) {

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(3)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private var idMove    = 0
    private var idCapture = 0
    private var idCheck   = 0
    private var idEnd     = 0
    private var idCastle  = 0
    @Volatile private var loaded = false

    init {
        try {
            idMove    = pool.load(context, R.raw.chess_move,    1)
            idCapture = pool.load(context, R.raw.chess_capture, 1)
            idCheck   = pool.load(context, R.raw.chess_check,   1)
            idEnd     = pool.load(context, R.raw.chess_end,     1)
            idCastle  = pool.load(context, R.raw.chess_castle,  1)
            pool.setOnLoadCompleteListener { _, _, status ->
                if (status == 0) loaded = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Sound files not found — audio disabled. ${e.message}")
        }
    }

    fun playMove()    = play(idMove)
    fun playCapture() = play(idCapture)
    fun playCheck()   = play(idCheck)
    fun playEnd()     = play(idEnd)
    fun playCastle()  = play(idCastle)

    private fun play(soundId: Int) {
        if (!loaded || soundId == 0) return
        pool.play(soundId, 0.8f, 0.8f, 1, 0, 1.0f)
    }

    companion object {
        private const val TAG = "SoundManager"

        @Volatile private var INSTANCE: SoundManager? = null

        fun getInstance(context: Context): SoundManager =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: SoundManager(context.applicationContext).also { INSTANCE = it }
            }
    }
}
