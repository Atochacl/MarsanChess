package com.marsan.chess.ui

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.marsan.chess.util.LocaleHelper

/**
 * Todas las Activities extienden esta clase para que el idioma elegido
 * se aplique antes de inflar cualquier layout.
 */
open class BaseActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }
}
