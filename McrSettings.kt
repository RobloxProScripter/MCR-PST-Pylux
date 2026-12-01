package com.metallic.chiaki.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceDataStore
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SeekBarPreference
import androidx.preference.SwitchPreferenceCompat
import com.metallic.chiaki.session.McrScript
import com.metallic.chiaki.session.McrStore

/** Liga as preferencias do MCR. PST (SharedPreferences "mcr_pst") aos widgets de configuracao. */
private class McrDataStore(c: Context): PreferenceDataStore()
{
	private val p = c.getSharedPreferences("mcr_pst", Context.MODE_PRIVATE)

	// ac_interval e ac_press sao gravados como Long pelo resto do MCR; aqui viram texto.
	override fun getString(key: String, defValue: String?): String? = when(key)
	{
		"ac_btn" -> p.getString(key, "X")
		"ac_interval" -> p.getLong(key, 100L).toString()
		"ac_press" -> p.getLong(key, 40L).toString()
		else -> p.getString(key, defValue)
	}

	override fun putString(key: String, value: String?)
	{
		when(key)
		{
			"ac_interval" -> p.edit().putLong(key, maxOf(20L, value?.toLongOrNull() ?: 100L)).apply()
			"ac_press" -> p.edit().putLong(key, maxOf(10L, value?.toLongOrNull() ?: 40L)).apply()
			else -> p.edit().putString(key, value).apply()
		}
	}

	override fun getBoolean(key: String, defValue: Boolean) = p.getBoolean(key, defValue)
	override fun putBoolean(key: String, value: Boolean) { p.edit().putBoolean(key, value).apply() }
	override fun getInt(key: String, defValue: Int) = p.getInt(key, defValue)
	override fun putInt(key: String, value: Int) { p.edit().putInt(key, value).apply() }
}

/**
 * MCR. PST dentro das configuracoes do Pylux: tudo que antes exigia recompilar
 * (auto-click, tempo das macros, atalhos, painel, scripts) e editavel aqui.
 */
class McrSettingsFragment: PreferenceFragmentCompat(), TitleFragment
{
	companion object
	{
		private const val REQ_IMPORT = 7101
		private const val REQ_EXPORT = 7102

		private const val HELP = "Comandos (um por linha, # = comentario):\n" +
			"press X [ms] [pausa]   aperta e solta\n" +
			"hold X+O ms   segura botoes\n" +
			"wait ms   espera\n" +
			"stick L|R x y ms   analogico -100..100 (y+ = baixo)\n" +
			"trigger L2|R2 % ms   gatilho 0-100\n" +
			"frame ms BOTOES lx ly rx ry l2 r2   estado completo (gravacao)\n" +
			"repeat N ... end   repete o bloco\n" +
			"Botoes: X O SQUARE TRIANGLE UP DOWN LEFT RIGHT L1 R1 L3 R3 OPTIONS SHARE PS TOUCHPAD"
	}

	private lateinit var macrosCategory: PreferenceCategory

	override fun getTitle(resources: android.content.res.Resources): String = "MCR PST"

	private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

	private fun toast(m: String) = Toast.makeText(requireContext(), m, Toast.LENGTH_SHORT).show()

	override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?)
	{
		val ctx = requireContext()
		preferenceManager.preferenceDataStore = McrDataStore(ctx)
		val screen = preferenceManager.createPreferenceScreen(ctx)
		preferenceScreen = screen

		fun category(title: String): PreferenceCategory
		{
			val c = PreferenceCategory(ctx)
			c.title = title
			screen.addPreference(c)
			return c
		}

		fun number(cat: PreferenceCategory, key: String, title: String, unit: String)
		{
			val p = EditTextPreference(ctx)
			p.key = key
			p.title = title
			p.dialogTitle = title
			p.setOnBindEditTextListener { it.inputType = InputType.TYPE_CLASS_NUMBER }
			p.summaryProvider = Preference.SummaryProvider<EditTextPreference> { "${it.text} $unit" }
			cat.addPreference(p)
		}

		fun switch(cat: PreferenceCategory, key: String, title: String, summary: String, def: Boolean)
		{
			val p = SwitchPreferenceCompat(ctx)
			p.key = key
			p.title = title
			p.summary = summary
			p.setDefaultValue(def)
			cat.addPreference(p)
		}

		// --- Scripts JavaScript ---
		val js = category("Scripts JavaScript")
		val jsEntry = Preference(ctx)
		jsEntry.title = "Editor de scripts"
		jsEntry.summary = "Crie e edite código JavaScript, importe arquivos e pastas. Roda na hora, sem compilar."
		jsEntry.fragment = "com.metallic.chiaki.settings.McrScriptsFragment"
		js.addPreference(jsEntry)

		// --- Auto-click ---
		val auto = category("Auto-click")
		val btn = ListPreference(ctx)
		btn.key = "ac_btn"
		btn.title = "Botao"
		btn.dialogTitle = "Botao do auto-click"
		btn.entries = McrScript.CANON.map { it.first }.toTypedArray()
		btn.entryValues = McrScript.CANON.map { it.first }.toTypedArray()
		btn.summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
		auto.addPreference(btn)
		number(auto, "ac_interval", "Intervalo entre cliques", "ms")
		number(auto, "ac_press", "Tempo do botao apertado", "ms")

		// --- Tempo das macros ---
		val timing = category("Tempo das macros")
		switch(timing, "mcr_precise", "Timing preciso",
			"Agenda cada passo num instante absoluto, sem acumular atraso. Desligue para comparar com o modo antigo.", true)
		val scale = SeekBarPreference(ctx)
		scale.key = "mcr_scale"
		scale.title = "Velocidade de reproducao (%)"
		scale.summary = "100 = tempo gravado. Se o replay sai sempre lento ou rapido demais, ajuste aqui."
		scale.min = 50
		scale.max = 150
		scale.seekBarIncrement = 1
		scale.showSeekBarValue = true
		scale.setDefaultValue(100)
		timing.addPreference(scale)

		// --- Atalhos ---
		val keys = category("Atalhos durante a stream")
		switch(keys, "mcr_vol_up", "Volume + liga/desliga", "Liga o auto-click ou para a macro em execucao.", true)
		switch(keys, "mcr_vol_down", "Volume - abre o painel", "Minimiza/expande o painel MCR (ou abre o menu se o painel estiver desligado).", true)
		switch(keys, "mcr_combo", "L3 + R3 liga/desliga", "No controle fisico.", true)

		// --- Painel ---
		val panel = category("Painel flutuante")
		switch(panel, "ov_enabled", "Mostrar painel na stream", "Vale a partir da proxima stream.", true)
		val reset = Preference(ctx)
		reset.title = "Restaurar posicao e tamanho"
		reset.summary = "Use se o painel sumir ou ficar fora da tela."
		reset.setOnPreferenceClickListener {
			ctx.getSharedPreferences("mcr_pst", Context.MODE_PRIVATE).edit()
				.remove("ov_x").remove("ov_y").remove("ov_w").remove("ov_h")
				.remove("ov_bx").remove("ov_by").remove("ov_min").apply()
			toast("Painel restaurado")
			true
		}
		panel.addPreference(reset)

		// --- Macros ---
		macrosCategory = category("Macros")
		rebuildMacros()
	}

	override fun onResume()
	{
		super.onResume()
		if(::macrosCategory.isInitialized)
			rebuildMacros()
	}

	private fun rebuildMacros()
	{
		val ctx = requireContext()
		macrosCategory.removeAll()

		val add = Preference(ctx)
		add.title = "+ Nova macro"
		add.summary = "Escreva um script do zero"
		add.setOnPreferenceClickListener { editMacro(null); true }
		macrosCategory.addPreference(add)

		for(name in McrStore.names(ctx))
		{
			val p = Preference(ctx)
			p.title = name
			p.summary = try { "${McrScript.parse(McrStore.get(ctx, name)).size} passos" } catch(e: Exception) { "erro: ${e.message}" }
			p.setOnPreferenceClickListener { editMacro(name); true }
			macrosCategory.addPreference(p)
		}

		val imp = Preference(ctx)
		imp.title = "Importar macros de um arquivo"
		imp.summary = "Arquivo de texto com blocos '### nome' seguidos do script"
		imp.setOnPreferenceClickListener {
			startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
				addCategory(Intent.CATEGORY_OPENABLE)
				type = "*/*"
			}, REQ_IMPORT)
			true
		}
		macrosCategory.addPreference(imp)

		val exp = Preference(ctx)
		exp.title = "Exportar todas as macros"
		exp.summary = "Salva um .txt que voce pode editar no PC e importar de volta"
		exp.setOnPreferenceClickListener {
			if(McrStore.names(ctx).isEmpty())
				toast("Nenhuma macro para exportar")
			else
				startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
					addCategory(Intent.CATEGORY_OPENABLE)
					type = "text/plain"
					putExtra(Intent.EXTRA_TITLE, "mcr_macros.txt")
				}, REQ_EXPORT)
			true
		}
		macrosCategory.addPreference(exp)
	}

	private fun editMacro(name0: String?)
	{
		val ctx = requireContext()
		val col = LinearLayout(ctx)
		col.orientation = LinearLayout.VERTICAL
		col.setPadding(dp(20), dp(12), dp(20), dp(4))

		val help = TextView(ctx)
		help.text = HELP
		help.textSize = 11f
		col.addView(help)

		val nameField = EditText(ctx)
		nameField.hint = "Nome da macro"
		nameField.setText(name0 ?: "")
		nameField.inputType = InputType.TYPE_CLASS_TEXT
		col.addView(nameField)

		val body = EditText(ctx)
		body.setText(if(name0 == null) "# exemplo: aperta X 10 vezes\nrepeat 10\n  press X 50 200\nend\n" else McrStore.get(ctx, name0))
		body.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
		body.typeface = Typeface.MONOSPACE
		body.textSize = 13f
		body.minLines = 8
		body.gravity = Gravity.TOP
		col.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

		val scroll = ScrollView(ctx)
		scroll.addView(col)

		val b = AlertDialog.Builder(ctx)
			.setTitle(if(name0 == null) "Nova macro" else "Editar $name0")
			.setView(scroll)
			.setPositiveButton("Salvar") { _, _ ->
				val n = nameField.text.toString().trim()
				if(n.isEmpty())
				{
					toast("De um nome para salvar")
				}
				else
				{
					val text = body.text.toString()
					if(name0 != null && name0 != n)
						McrStore.delete(ctx, name0)
					McrStore.save(ctx, n, text)
					try
					{
						McrScript.parse(text)
						toast("Salvo: $n")
					}
					catch(e: Exception)
					{
						toast("Salvo, mas com erro: ${e.message}")
					}
					rebuildMacros()
				}
			}
			.setNegativeButton("Cancelar", null)
		if(name0 != null)
			b.setNeutralButton("Apagar") { _, _ ->
				AlertDialog.Builder(ctx)
					.setTitle("Apagar $name0?")
					.setPositiveButton("Apagar") { _, _ -> McrStore.delete(ctx, name0); rebuildMacros() }
					.setNegativeButton("Cancelar", null)
					.show()
			}
		b.show()
	}

	override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?)
	{
		super.onActivityResult(requestCode, resultCode, data)
		val uri = data?.data
		if(resultCode != Activity.RESULT_OK || uri == null)
			return
		val ctx = requireContext()
		try
		{
			when(requestCode)
			{
				REQ_IMPORT -> {
					val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
					val n = McrStore.importAll(ctx, text)
					toast(if(n > 0) "$n macro(s) importada(s)" else "Nada encontrado (use blocos '### nome')")
					rebuildMacros()
				}
				REQ_EXPORT -> {
					ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(McrStore.exportAll(ctx)) }
					toast("Macros exportadas")
				}
			}
		}
		catch(e: Exception)
		{
			toast("Erro: ${e.message}")
		}
	}
}
