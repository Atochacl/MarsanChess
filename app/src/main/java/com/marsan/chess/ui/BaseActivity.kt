package com.marsan.chess.ui

import android.content.Context
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import com.marsan.chess.util.LocaleHelper
import com.marsan.chess.util.applySystemBarsPadding

/**
 * Todas las Activities extienden esta clase para que el idioma elegido
 * se aplique antes de inflar cualquier layout.
 */
open class BaseActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    /**
     * Edge-to-edge (Android 15+): deja libre el espacio de las barras del
     * sistema en [root] y ajusta sus íconos al fondo [backgroundColor].
     */
    protected fun applySystemBars(root: View, backgroundColor: Int) {
        root.applySystemBarsPadding()
        matchSystemBarIcons(root, backgroundColor)
    }

    /** Íconos oscuros en las barras del sistema si el fondo es claro, claros si es oscuro. */
    protected fun matchSystemBarIcons(root: View, backgroundColor: Int) {
        val lightBackground = ColorUtils.calculateLuminance(backgroundColor) > 0.5
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars     = lightBackground
            isAppearanceLightNavigationBars = lightBackground
        }
    }
}
