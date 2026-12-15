package com.marsan.chess.ui.prefs

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import com.marsan.chess.R
import com.marsan.chess.data.model.PlayerPieceColor
import com.marsan.chess.databinding.ActivityPrefsBinding
import com.marsan.chess.engine.Piece
import com.marsan.chess.engine.PieceColor
import com.marsan.chess.engine.PieceType
import com.marsan.chess.ui.BaseActivity
import com.marsan.chess.ui.main.AppLanguages
import com.marsan.chess.ui.main.AppPalette
import com.marsan.chess.ui.main.AppPalettes
import com.marsan.chess.ui.main.LanguageSelectActivity
import com.marsan.chess.util.PieceAssets
import com.marsan.chess.util.PreferencesManager

class PreferencesActivity : BaseActivity() {

    private lateinit var binding: ActivityPrefsBinding
    private lateinit var prefs: PreferencesManager
    private lateinit var palette: AppPalette

    companion object {
        private const val EXTRA_PALETTE_IDX = "palette_idx"
        private const val ICON_DP = 34
        private const val LICENSE_ASSET = "licenses/stockfish_gpl3.txt"
        // Código fuente exacto del binario incluido (Stockfish 16)
        private const val STOCKFISH_SOURCE_URL = "https://github.com/official-stockfish/Stockfish/tree/sf_16"

        fun start(context: Context, paletteIdx: Int = 0) {
            context.startActivity(Intent(context, PreferencesActivity::class.java).apply {
                putExtra(EXTRA_PALETTE_IDX, paletteIdx)
            })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPrefsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs   = PreferencesManager.getInstance(this)
        palette = AppPalettes.all[intent.getIntExtra(EXTRA_PALETTE_IDX, 0).coerceIn(0, AppPalettes.all.size - 1)]
        applySystemBars(binding.rootPrefs, palette.background)

        binding.rootPrefs.setBackgroundColor(palette.background)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.prefs_title)
        binding.toolbar.setBackgroundColor(palette.background)
        binding.toolbar.setTitleTextColor(palette.textPrimary)
        binding.toolbar.navigationIcon?.setTint(palette.accent)
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.cardName.setCardBackgroundColor(palette.surface)
        binding.tvCurrentName.setTextColor(palette.textPrimary)
        binding.tvNameSub.setTextColor(palette.accent)
        binding.cardLanguage.setCardBackgroundColor(palette.surface)
        binding.tvCurrentLanguage.setTextColor(palette.textPrimary)
        binding.cardAbout.setCardBackgroundColor(palette.surface)
        binding.tvAboutLabel.setTextColor(palette.textPrimary)

        setupUI()
    }

    override fun onResume() {
        super.onResume()
        updateLanguageUI()   // al volver del selector de idioma
    }

    private fun setupUI() {
        updateNameUI()
        updateColorUI()
        updateStyleUI()
        updateRecordingUI()

        binding.cardName.setOnClickListener       { showChangeNameDialog() }
        binding.btnColorWhite.setOnClickListener  { setPieceColor(PlayerPieceColor.WHITE) }
        binding.btnColorBlack.setOnClickListener  { setPieceColor(PlayerPieceColor.BLACK) }
        binding.btnColorRandom.setOnClickListener { setPieceColor(PlayerPieceColor.RANDOM) }
        binding.btnStyle1.setOnClickListener      { setPieceStyle(PieceAssets.STYLE_CLASSIC) }
        binding.btnStyle2.setOnClickListener      { setPieceStyle(PieceAssets.STYLE_UNICODE) }
        binding.btnStyle3.setOnClickListener      { setPieceStyle(PieceAssets.STYLE_LICHESS) }
        binding.cardRecording.setOnClickListener {
            prefs.recordingEnabled = !prefs.recordingEnabled
            updateRecordingUI()
        }
        binding.cardLanguage.setOnClickListener {
            startActivity(Intent(this, LanguageSelectActivity::class.java))
        }
        binding.cardAbout.setOnClickListener { showAboutDialog() }
    }

    // ── ACERCA DE / LICENCIAS ─────────────────────────────────────────
    // Stockfish se distribuye bajo GPLv3: la licencia exige mostrar el
    // aviso, el texto de la licencia y dónde obtener su código fuente.

    private fun showAboutDialog() {
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }
            .getOrNull().orEmpty()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.about_title))
            .setMessage(getString(R.string.about_message, version))
            .setPositiveButton(getString(R.string.about_view_license)) { _, _ -> showLicenseDialog() }
            .setNeutralButton(getString(R.string.about_source_code)) { _, _ ->
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(STOCKFISH_SOURCE_URL))) }
            }
            .setNegativeButton(getString(R.string.about_close), null)
            .show()
    }

    private fun showLicenseDialog() {
        val text = runCatching { assets.open(LICENSE_ASSET).bufferedReader().use { it.readText() } }
            .getOrDefault(STOCKFISH_SOURCE_URL)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val tv = TextView(this).apply {
            this.text = text
            textSize  = 11f
            setTextIsSelectable(true)
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.about_license_title))
            .setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton(getString(R.string.about_close), null)
            .show()
    }

    private fun setPieceColor(color: PlayerPieceColor) { prefs.playerPieceColor = color; updateColorUI() }

    // Los iconos de los botones de color dependen del estilo de pieza
    private fun setPieceStyle(style: Int) { prefs.pieceStyle = style; updateStyleUI(); updateColorUI() }

    private fun optionBg(selected: Boolean) =
        if (selected) R.drawable.bg_color_option_selected else R.drawable.bg_color_option

    private fun tick(view: View, selected: Boolean) {
        view.visibility = if (selected) View.VISIBLE else View.INVISIBLE
    }

    // ── NOMBRE ────────────────────────────────────────────────────────

    private fun updateNameUI() {
        val name = prefs.playerName
        binding.tvCurrentName.text = name.ifEmpty { getString(R.string.prefs_name_no_name) }
        binding.tvNameSub.text     = getString(R.string.prefs_name_tap)
    }

    private fun showChangeNameDialog() {
        val editText = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            hint      = getString(R.string.name_hint)
            setText(prefs.playerName); setSelection(text.length)
            maxLines  = 1
            filters   = arrayOf(InputFilter.LengthFilter(15))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0); addView(editText)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.prefs_name_change_title))
            .setView(container)
            .setPositiveButton(getString(R.string.prefs_name_save)) { _, _ ->
                val newName = editText.text.toString().trim()
                if (newName.isNotEmpty()) { prefs.playerName = newName; updateNameUI() }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    // ── COLOR DE PIEZAS ───────────────────────────────────────────────

    private fun updateColorUI() {
        val selected = prefs.playerPieceColor
        val style    = prefs.pieceStyle

        tick(binding.tvWhiteTick,  selected == PlayerPieceColor.WHITE)
        tick(binding.tvBlackTick,  selected == PlayerPieceColor.BLACK)
        tick(binding.tvRandomTick, selected == PlayerPieceColor.RANDOM)
        binding.btnColorWhite.setBackgroundResource(optionBg(selected == PlayerPieceColor.WHITE))
        binding.btnColorBlack.setBackgroundResource(optionBg(selected == PlayerPieceColor.BLACK))
        binding.btnColorRandom.setBackgroundResource(optionBg(selected == PlayerPieceColor.RANDOM))

        binding.tvWhiteLabel.text  = getString(R.string.prefs_color_white)
        binding.tvBlackLabel.text  = getString(R.string.prefs_color_black)
        binding.tvRandomLabel.text = getString(R.string.prefs_color_random)

        // Blancas/negras: caballo y torre; al azar: peón blanco y negro
        fillIcons(binding.containerWhiteIcons, style, listOf(
            Piece(PieceType.KNIGHT, PieceColor.WHITE), Piece(PieceType.ROOK, PieceColor.WHITE)), 0xFF555555.toInt())
        fillIcons(binding.containerBlackIcons, style, listOf(
            Piece(PieceType.KNIGHT, PieceColor.BLACK), Piece(PieceType.ROOK, PieceColor.BLACK)), 0xFF111111.toInt())
        fillIcons(binding.containerRandomIcons, style, listOf(
            Piece(PieceType.PAWN, PieceColor.WHITE), Piece(PieceType.PAWN, PieceColor.BLACK)), 0xFF333333.toInt())

        binding.tvColorDesc.text = getString(when (selected) {
            PlayerPieceColor.WHITE  -> R.string.prefs_color_white_desc
            PlayerPieceColor.BLACK  -> R.string.prefs_color_black_desc
            PlayerPieceColor.RANDOM -> R.string.prefs_color_random_desc
        })
    }

    /**
     * Rellena un contenedor con las piezas dadas en el estilo indicado:
     * imágenes, o una línea de texto Unicode si el estilo es Unicode.
     */
    private fun fillIcons(container: LinearLayout, style: Int, pieces: List<Piece>,
                          unicodeColor: Int, sizeDp: Int = ICON_DP) {
        container.removeAllViews()
        val d = resources.displayMetrics.density
        if (style == PieceAssets.STYLE_UNICODE) {
            container.addView(TextView(this).apply {
                text = pieces.joinToString("") { it.symbol }
                textSize = 30f
                setTextColor(unicodeColor)
            })
            return
        }
        pieces.forEachIndexed { i, p ->
            val res = PieceAssets.drawableFor(p.type, p.color, style) ?: return@forEachIndexed
            container.addView(ImageView(this).apply {
                setImageResource(res)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams((sizeDp * d).toInt(), (sizeDp * d).toInt()).apply {
                if (i > 0) marginStart = (4 * d).toInt()
            })
        }
    }

    // ── TIPO DE PIEZAS ────────────────────────────────────────────────

    private fun updateStyleUI() {
        val style = prefs.pieceStyle
        tick(binding.tvStyle1Tick, style == PieceAssets.STYLE_CLASSIC)
        tick(binding.tvStyle2Tick, style == PieceAssets.STYLE_UNICODE)
        tick(binding.tvStyle3Tick, style == PieceAssets.STYLE_LICHESS)
        binding.btnStyle1.setBackgroundResource(optionBg(style == PieceAssets.STYLE_CLASSIC))
        binding.btnStyle2.setBackgroundResource(optionBg(style == PieceAssets.STYLE_UNICODE))
        binding.btnStyle3.setBackgroundResource(optionBg(style == PieceAssets.STYLE_LICHESS))

        // Vista previa de cada estilo: rey blanco y caballo negro
        val preview = listOf(Piece(PieceType.KING, PieceColor.WHITE), Piece(PieceType.KNIGHT, PieceColor.BLACK))
        fillIcons(binding.containerStyle1Icons, PieceAssets.STYLE_CLASSIC, preview, 0, sizeDp = 30)
        fillIcons(binding.containerStyle3Icons, PieceAssets.STYLE_LICHESS, preview, 0, sizeDp = 30)

        binding.tvStyleDesc.text = when (style) {
            PieceAssets.STYLE_CLASSIC -> getString(R.string.prefs_piece_style_1_desc)
            PieceAssets.STYLE_UNICODE -> getString(R.string.prefs_piece_style_2_desc)
            PieceAssets.STYLE_LICHESS -> getString(R.string.prefs_piece_style_3_desc)
            else -> ""
        }
    }

    // ── IDIOMA ────────────────────────────────────────────────────────

    private fun updateLanguageUI() {
        val lang = AppLanguages.fromCode(prefs.selectedLanguage)
        binding.tvCurrentLanguage.text = "${lang.flagEmoji}  ${lang.nameInLanguage}"
    }

    // ── GRABACIÓN ─────────────────────────────────────────────────────

    private fun updateRecordingUI() {
        val enabled = prefs.recordingEnabled
        binding.tvRecordingStatus.text = getString(
            if (enabled) R.string.prefs_recording_on else R.string.prefs_recording_off)
        binding.tvRecordingStatus.setTextColor(if (enabled) palette.accent else Color.parseColor("#888888"))
    }
}
