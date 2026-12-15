package com.marsan.chess.util

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

object LocaleHelper {

    const val DEFAULT_LANGUAGE = "es"

    /** Contexto con el idioma elegido por el usuario (ver BaseActivity). */
    fun wrap(context: Context): Context {
        val code = PreferencesManager.getInstance(context).selectedLanguage.ifEmpty { DEFAULT_LANGUAGE }
        val locale = Locale.forLanguageTag(code)
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }
}
