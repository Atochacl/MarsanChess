package com.marsan.chess.util

import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

fun View.slideInFromBottom() {
    translationY = 60f
    alpha = 0f
    animate()
        .translationY(0f)
        .alpha(1f)
        .setDuration(250)
        .setInterpolator(DecelerateInterpolator())
        .start()
}

/**
 * EDGE-TO-EDGE (Android 15 / targetSdk 35): el sistema dibuja la app
 * DETRÁS de las barras de estado y navegación. Esto aplica como padding
 * el tamaño real de las barras (gestos, 3 botones, notch...) para que
 * ningún control quede tapado.
 */
fun View.applySystemBarsPadding() {
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        WindowInsetsCompat.CONSUMED
    }
}
