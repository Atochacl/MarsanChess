package com.marsan.chess.ui.main

/**
 * Idiomas disponibles. Cada uno necesita su carpeta values-xx/ con
 * strings.xml y strings_analysis.xml (el español es values/).
 */
data class AppLanguage(
    val code: String,
    val nameInLanguage: String,
    val flagEmoji: String,
    val title: String,        // "Selecciona tu idioma" en ese idioma
    val acceptLabel: String
)

object AppLanguages {
    val all = listOf(
        AppLanguage("es", "Español", "🇨🇱", "Selecciona tu idioma", "Aceptar"),
        AppLanguage("en", "English", "🇺🇸", "Select your language", "Accept")
    )

    fun fromCode(code: String) = all.firstOrNull { it.code == code } ?: all[0]
}
