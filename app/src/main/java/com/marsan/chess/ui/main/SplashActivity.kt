package com.marsan.chess.ui.main

import android.content.Intent
import android.os.Bundle
import androidx.activity.addCallback
import androidx.lifecycle.lifecycleScope
import com.marsan.chess.databinding.ActivitySplashBinding
import com.marsan.chess.ui.BaseActivity
import com.marsan.chess.util.PreferencesManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pantalla de inicio. Elige una paleta al azar (distinta de la anterior)
 * para toda la sesión y luego abre el selector de idioma (primera vez)
 * o el menú principal. La pantalla completa la da el tema Splash.
 */
class SplashActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val prefs = PreferencesManager.getInstance(this)
        val count = AppPalettes.all.size
        if (count > 1) {
            val prevIdx = prefs.activePaletteIndex
            prefs.activePaletteIndex = (0 until count).filter { it != prevIdx }.random()
        }

        binding.ivSplash.alpha = 0f
        binding.ivSplash.animate().alpha(1f).setDuration(500).start()

        onBackPressedDispatcher.addCallback(this) { /* sin "atrás" durante el splash */ }

        lifecycleScope.launch {
            delay(2000)
            val next = if (prefs.selectedLanguage.isEmpty()) LanguageSelectActivity::class.java
                       else MainActivity::class.java
            startActivity(Intent(this@SplashActivity, next))
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            finish()
        }
    }
}
