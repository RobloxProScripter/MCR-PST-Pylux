package com.metallic.chiaki.session

import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/** Menu do MCR. PST (abre com Volume- durante a stream). */
class McrMenu(private val ctx: Context, private val input: StreamInput)
{
	private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

	private fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

	private fun column(): LinearLayout
	{
		val l = LinearLayout(ctx)
		l.orientation = LinearLayout.VERTICAL
		l.setPadding(dp(20), dp(12), dp(20), dp(4))
		return l
	}

	private fun label(text: String): TextView
	{
		val t = TextView(ctx)
		t.text = text
		t.textSize = 12f
		return t
	}

	private fun field(hint: String, value: String, numeric: Boolean): EditText
	{
		val e = EditText(ctx)
		e.hint = hint
		e.setText(value)
		e.inputType = if(numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
		return e
	}

	fun show()
	{
		val ac = input.autoClicker
		val items = arrayOf(
			if(ac.enabled) "Auto-click: LIGADO (tocar para desligar)" else "Auto-click: desligado (tocar para ligar)",
			"Auto-click: botao (${McrScript.nameOf(ac.button)})",
			"Auto-click: velocidade (${ac.intervalMs} ms, aperto ${ac.pressMs} ms)",
			if(input.macros.recording) "PARAR gravacao" else "Gravar macro",
			"Macros salvas",
			"Novo script",
			"Scripts JS (JavaScript)",
			"PARAR TUDO"
		)
		AlertDialog.Builder(ctx)
			.setTitle("MCR. PST")
			.setItems(items) { _, which ->
				when(which)
				{
					0 -> { ac.toggle(); toast(if(ac.enabled) "Auto-click ON" else "Auto-click OFF") }
					1 -> chooseButton()
					2 -> speedDialog()
					3 -> if(input.macros.recording) finishRecording() else {
						input.macros.startRecording()
						toast("Gravando... jogue e depois abra o menu (Volume-) para parar")
					}
					4 -> listMacros()
					5 -> editor("", "")
					6 -> scripts()
					7 -> stopAll()
				}
			}
			.setNegativeButton("Fechar", null)
			.show()
	}

	fun stopAll()
	{
		input.macros.stop()
		input.autoClicker.stop()
		input.scripts.stop()
		toast("Tudo parado")
	}

	/** Lista os scripts .js da pasta de scripts e roda o escolhido. */
	fun scripts()
	{
		McrFiles.ensureSamples(ctx)
		val list = McrFiles.listScripts(ctx)
		val b = AlertDialog.Builder(ctx)
			.setTitle(if(input.scripts.running) "Scripts JS (rodando: ${input.scripts.currentName})" else "Scripts JS")
			.setNeutralButton("Log") { _, _ -> showLog() }
			.setNegativeButton("Parar") { _, _ -> input.scripts.stop() }
		if(list.isEmpty())
			b.setMessage("Nenhum script .js ainda. Crie em Configurações do Pylux → MCR PST → Editor de scripts.")
		else
			b.setItems(list.toTypedArray()) { _, which ->
				input.scripts.start(list[which])
				toast("Rodando ${list[which]} (Volume+ para parar)")
			}
		b.show()
	}

	fun showLog()
	{
		val tv = TextView(ctx)
		tv.text = input.scripts.logText().ifEmpty { "(log vazio)" }
		tv.typeface = Typeface.MONOSPACE
		tv.textSize = 11f
		tv.setTextIsSelectable(true)
		tv.setPadding(dp(16), dp(8), dp(16), dp(8))
		val sv = ScrollView(ctx)
		sv.addView(tv)
		AlertDialog.Builder(ctx)
			.setTitle("Log dos scripts")
			.setView(sv)
			.setPositiveButton("OK", null)
			.setNeutralButton("Limpar") { _, _ -> input.scripts.clearLog() }
			.show()
	}

	fun chooseButton()
	{
		val names = McrScript.CANON.map { it.first }.toTypedArray()
		AlertDialog.Builder(ctx)
			.setTitle("Botao do auto-click")
			.setItems(names) { _, which ->
				input.autoClicker.button = McrScript.CANON[which].second
				McrStore.saveAuto(ctx, input.autoClicker)
				toast("Botao: ${names[which]}")
			}
			.show()
	}

	fun speedDialog()
	{
		val ac = input.autoClicker
		val col = column()
		col.addView(label("Intervalo entre cliques (ms)"))
		val fi = field("100", ac.intervalMs.toString(), true)
		col.addView(fi)
		col.addView(label("Tempo do botao apertado (ms)"))
		val fp = field("40", ac.pressMs.toString(), true)
		col.addView(fp)
		AlertDialog.Builder(ctx)
			.setTitle("Velocidade")
			.setView(col)
			.setPositiveButton("Salvar") { _, _ ->
				val i = fi.text.toString().toLongOrNull() ?: 100L
				val p = fp.text.toString().toLongOrNull() ?: 40L
				ac.intervalMs = if(i < 20L) 20L else i
				ac.pressMs = if(p < 10L) 10L else p
				McrStore.saveAuto(ctx, ac)
				toast("Salvo")
			}
			.setNegativeButton("Cancelar", null)
			.show()
	}

	fun finishRecording()
	{
		val script = input.macros.stopRecording()
		if(script.isEmpty())
		{
			toast("Nada foi gravado")
			return
		}
		val col = column()
		col.addView(label("Nome da macro"))
		val name = field("minha_macro", "macro_" + (McrStore.names(ctx).size + 1), false)
		col.addView(name)
		AlertDialog.Builder(ctx)
			.setTitle("Salvar gravacao")
			.setView(col)
			.setPositiveButton("Salvar") { _, _ ->
				val n = name.text.toString().trim().ifEmpty { "macro" }
				McrStore.save(ctx, n, script)
				toast("Salvo: $n")
			}
			.setNegativeButton("Descartar", null)
			.show()
	}

	private fun listMacros()
	{
		val names = McrStore.names(ctx)
		if(names.isEmpty())
		{
			toast("Nenhuma macro salva ainda")
			return
		}
		AlertDialog.Builder(ctx)
			.setTitle("Macros salvas")
			.setItems(names.toTypedArray()) { _, which -> macroActions(names[which]) }
			.show()
	}

	fun macroActions(name: String)
	{
		val opts = arrayOf("Rodar 1 vez", "Rodar em loop (ate parar)", "Rodar N vezes", "Editar", "Apagar")
		AlertDialog.Builder(ctx)
			.setTitle(name)
			.setItems(opts) { _, which ->
				when(which)
				{
					0 -> runScript(McrStore.get(ctx, name), 1)
					1 -> runScript(McrStore.get(ctx, name), 0)
					2 -> askLoops(name)
					3 -> editor(name, McrStore.get(ctx, name))
					4 -> { McrStore.delete(ctx, name); toast("Apagada") }
				}
			}
			.show()
	}

	private fun askLoops(name: String)
	{
		val col = column()
		col.addView(label("Quantas vezes?"))
		val f = field("10", "10", true)
		col.addView(f)
		AlertDialog.Builder(ctx)
			.setTitle(name)
			.setView(col)
			.setPositiveButton("Rodar") { _, _ ->
				runScript(McrStore.get(ctx, name), f.text.toString().toIntOrNull() ?: 1)
			}
			.setNegativeButton("Cancelar", null)
			.show()
	}

	fun runScript(script: String, loops: Int)
	{
		try
		{
			val steps = McrScript.parse(script)
			if(steps.isEmpty())
			{
				toast("Script vazio")
				return
			}
			input.macros.play(steps, loops)
			toast(if(loops <= 0) "Rodando em loop (Volume+ para parar)" else "Rodando (Volume+ para parar)")
		}
		catch(e: Exception)
		{
			AlertDialog.Builder(ctx).setTitle("Erro no script").setMessage(e.message ?: "erro").setPositiveButton("OK", null).show()
		}
	}

	private val help = "Comandos (um por linha, # = comentario):\n" +
		"press X [ms] [pausa]   aperta e solta\n" +
		"hold X+O ms   segura botoes\n" +
		"wait ms   espera\n" +
		"stick L|R x y ms   analogico, -100 a 100 (y+ = baixo)\n" +
		"trigger L2|R2 % ms   gatilho 0-100\n" +
		"repeat N ... end   repete o bloco\n" +
		"Botoes: X O SQUARE TRIANGLE UP DOWN LEFT RIGHT L1 R1 L3 R3 OPTIONS SHARE PS TOUCHPAD"

	fun editor(name0: String, script0: String)
	{
		val col = column()
		col.addView(label(help))
		col.addView(label("Nome"))
		val name = field("minha_macro", name0, false)
		col.addView(name)
		col.addView(label("Script"))
		val body = EditText(ctx)
		body.setText(if(script0.isEmpty()) "# exemplo: aperta X 10 vezes\nrepeat 10\n  press X 50 200\nend\n" else script0)
		body.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
		body.typeface = Typeface.MONOSPACE
		body.textSize = 13f
		body.minLines = 6
		body.gravity = android.view.Gravity.TOP
		col.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
		col.addView(label("Loops ao rodar (0 = infinito)"))
		val loops = field("1", "1", true)
		col.addView(loops)

		val scroll = ScrollView(ctx)
		scroll.addView(col)

		fun saveNow(): String?
		{
			val n = name.text.toString().trim()
			if(n.isEmpty())
			{
				toast("Dê um nome para salvar")
				return null
			}
			McrStore.save(ctx, n, body.text.toString())
			toast("Salvo: $n")
			return n
		}

		AlertDialog.Builder(ctx)
			.setTitle(if(name0.isEmpty()) "Novo script" else "Editar $name0")
			.setView(scroll)
			.setPositiveButton("Salvar e rodar") { _, _ ->
				saveNow()
				runScript(body.text.toString(), loops.text.toString().toIntOrNull() ?: 1)
			}
			.setNeutralButton("Salvar") { _, _ -> saveNow() }
			.setNegativeButton("Cancelar", null)
			.show()
	}
}
