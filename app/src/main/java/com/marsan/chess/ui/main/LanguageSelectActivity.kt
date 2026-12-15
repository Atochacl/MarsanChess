package com.marsan.chess.ui.main

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.marsan.chess.ui.BaseActivity
import com.marsan.chess.util.PreferencesManager

/** Selector de idioma: la primera vez que se abre la app y desde Preferencias. */
class LanguageSelectActivity : BaseActivity() {

    private lateinit var prefs: PreferencesManager
    private lateinit var palette: AppPalette
    private lateinit var tvTitle: TextView
    private lateinit var btnAccept: Button
    private var selectedLang: AppLanguage = AppLanguages.all[0]
    private val cellViews = mutableMapOf<String, LinearLayout>()
    private val d by lazy { resources.displayMetrics.density }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs   = PreferencesManager.getInstance(this)
        palette = AppPalettes.all[prefs.activePaletteIndex.coerceIn(0, AppPalettes.all.size - 1)]
        if (prefs.selectedLanguage.isNotEmpty()) selectedLang = AppLanguages.fromCode(prefs.selectedLanguage)
        setContentView(buildUI())
    }

    private fun buildUI(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(palette.background) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            val p = (32 * d).toInt(); setPadding(p, p, p, p)
        }
        tvTitle = TextView(this).apply {
            text = selectedLang.title; textSize = 22f; gravity = Gravity.CENTER
            setTextColor(palette.textPrimary)
        }
        content.addView(tvTitle, matchWidth().apply { bottomMargin = (40 * d).toInt() })

        val flagRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        AppLanguages.all.forEach { lang ->
            val cell = buildCell(lang)
            cellViews[lang.code] = cell
            flagRow.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            })
        }
        content.addView(flagRow, matchWidth().apply { bottomMargin = (40 * d).toInt() })

        btnAccept = Button(this).apply {
            text = selectedLang.acceptLabel; textSize = 17f; setTextColor(palette.surface)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = 14 * d; setColor(palette.accent)
            }
            setPadding(0, (16 * d).toInt(), 0, (16 * d).toInt())
            setOnClickListener { confirmSelection() }
        }
        content.addView(btnAccept, matchWidth())
        root.addView(content, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        return root
    }

    private fun matchWidth() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    private fun buildCell(lang: AppLanguage) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        val p = (20 * d).toInt(); setPadding(p, p, p, p)
        isClickable = true; isFocusable = true
        setOnClickListener { selectLanguage(lang) }
        addView(TextView(context).apply { text = lang.flagEmoji; textSize = 52f; gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = (10 * d).toInt() })
        addView(TextView(context).apply { text = lang.nameInLanguage; textSize = 16f; gravity = Gravity.CENTER })
        styleCell(this, lang.code == selectedLang.code)
    }

    /** Fondo y color de texto de una celda según esté seleccionada o no. */
    private fun styleCell(cell: LinearLayout, selected: Boolean) {
        val acc = palette.accent
        cell.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = 16 * d
            if (selected) { setColor(acc); setStroke((3 * d).toInt(), acc) }
            else {
                setColor(Color.argb(40, Color.red(acc), Color.green(acc), Color.blue(acc)))
                setStroke((1.5f * d).toInt(), palette.border)
            }
        }
        (cell.getChildAt(1) as? TextView)?.setTextColor(if (selected) palette.surface else palette.textPrimary)
    }

    private fun selectLanguage(lang: AppLanguage) {
        cellViews[selectedLang.code]?.let { styleCell(it, false) }
        selectedLang = lang
        cellViews[lang.code]?.let { styleCell(it, true) }
        tvTitle.text   = lang.title
        btnAccept.text = lang.acceptLabel
    }

    private fun confirmSelection() {
        prefs.selectedLanguage = selectedLang.code
        // Se reinicia la pila: todas las pantallas se recrean con el idioma nuevo (BaseActivity)
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }
}
