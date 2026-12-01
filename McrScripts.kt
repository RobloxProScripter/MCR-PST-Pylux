package com.metallic.chiaki.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.documentfile.provider.DocumentFile
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import com.metallic.chiaki.session.McrFiles
import java.io.File

/**
 * Editor de scripts JavaScript do MCR. PST, dentro das configuracoes do Pylux:
 * navega por pastas, cria/edita/renomeia/apaga arquivos e importa/exporta arquivos e pastas.
 * Os scripts rodam durante a stream (painel MCR -> Scripts JS).
 */
class McrScriptsFragment: PreferenceFragmentCompat(), TitleFragment
{
	companion object
	{
		private const val REQ_FILES = 7201
		private const val REQ_TREE_IN = 7202
		private const val REQ_TREE_OUT = 7203
		private const val MAX_EDIT_BYTES = 512 * 1024
		private const val MAX_COPY_FILES = 2000

		const val API_HELP = "Funções do objeto mcr:\n\n" +
			"mcr.press(\"X\", ms)  aperta, espera e solta\n" +
			"mcr.down(\"X+O\")  segura   |   mcr.up(\"X\")  solta\n" +
			"mcr.stick(\"L\", x, y)  analógico -100..100 (y+ = baixo)\n" +
			"mcr.trigger(\"R2\", pct)  gatilho 0..100\n" +
			"mcr.release()  solta tudo\n\n" +
			"mcr.sleep(ms)  espera (preciso)\n" +
			"mcr.tick(ms)  loop de intervalo fixo, sem acumular erro\n" +
			"mcr.now()  ms desde o início do script\n" +
			"mcr.alive()  false quando você manda parar (use em while)\n\n" +
			"mcr.pressed(\"X\")  true se você está apertando X de verdade\n" +
			"mcr.axis(\"LX\")  LX LY RX RY (-100..100), L2 R2 (0..100)\n\n" +
			"mcr.log(texto) / print(texto)  escreve no log\n" +
			"mcr.toast(texto)  aviso na tela\n" +
			"include(\"lib/util.js\")  roda outro arquivo da pasta\n" +
			"mcr.read(\"dados.txt\") / mcr.write(\"dados.txt\", texto)\n\n" +
			"Botões: X O SQUARE TRIANGLE UP DOWN LEFT RIGHT L1 R1 L3 R3 OPTIONS SHARE PS TOUCHPAD\n" +
			"(\"wait\" não existe em JS: use mcr.sleep)\n\n" +
			"Parar: Volume+ ou PARAR TUDO. O script também para quando a stream fecha."
	}

	private lateinit var root: File
	private lateinit var dir: File

	override fun getTitle(resources: android.content.res.Resources): String = "Scripts JS"

	private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

	private fun toast(m: String) = Toast.makeText(requireContext(), m, Toast.LENGTH_SHORT).show()

	override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?)
	{
		val ctx = requireContext()
		McrFiles.ensureSamples(ctx)
		root = McrFiles.root(ctx).canonicalFile
		dir = savedInstanceState?.getString("dir")?.let { File(it) }
			?.takeIf { it.isDirectory && McrFiles.safe(root, it) } ?: root
		preferenceScreen = preferenceManager.createPreferenceScreen(ctx)
		rebuild()
	}

	override fun onSaveInstanceState(outState: Bundle)
	{
		super.onSaveInstanceState(outState)
		outState.putString("dir", dir.path)
	}

	private fun rel(f: File): String = if(f == root) "/" else "/" + f.relativeTo(root).path.replace(File.separatorChar, '/')

	private fun item(cat: PreferenceCategory, title: String, summary: String?, onClick: (() -> Unit)?)
	{
		val p = Preference(requireContext())
		p.title = title
		if(summary != null)
			p.summary = summary
		p.isIconSpaceReserved = false
		p.isSelectable = onClick != null
		if(onClick != null)
			p.setOnPreferenceClickListener { onClick(); true }
		cat.addPreference(p)
	}

	private fun rebuild()
	{
		val screen = preferenceScreen
		screen.removeAll()
		val ctx = requireContext()

		val head = PreferenceCategory(ctx)
		head.title = "Pasta: " + rel(dir)
		head.isIconSpaceReserved = false
		screen.addPreference(head)
		item(head, "Referência da API", "Funções disponíveis nos scripts") {
			AlertDialog.Builder(ctx).setTitle("API de scripts").setMessage(API_HELP).setPositiveButton("OK", null).show()
		}
		item(head, "+ Novo arquivo", null) { newFile() }
		item(head, "+ Nova pasta", null) { newFolder() }
		item(head, "Importar arquivos…", "Copia arquivos do celular para esta pasta") {
			startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
				addCategory(Intent.CATEGORY_OPENABLE)
				type = "*/*"
				putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
			}, REQ_FILES)
		}
		item(head, "Importar pasta…", "Copia uma pasta inteira (com subpastas) para esta pasta") {
			startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_TREE_IN)
		}
		item(head, "Exportar esta pasta…", "Copia o conteúdo para uma pasta do celular (para editar no PC)") {
			startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_TREE_OUT)
		}
		if(dir != root)
		{
			item(head, "Renomear esta pasta", null) { rename(dir, true) }
			item(head, "Apagar esta pasta", null) { confirmDelete(dir, true) }
		}

		val files = PreferenceCategory(ctx)
		files.title = "Conteúdo"
		files.isIconSpaceReserved = false
		screen.addPreference(files)
		if(dir != root)
			item(files, "⬆ ..", "Voltar para a pasta acima") { dir = dir.parentFile ?: root; rebuild() }

		val children = (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
		val dirs = children.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
		val regular = children.filter { it.isFile }.sortedBy { it.name.lowercase() }
		for(d in dirs)
			item(files, "📁 " + d.name, null) { dir = d; rebuild() }
		for(f in regular)
			item(files, f.name, formatSize(f.length())) { fileActions(f) }
		if(dirs.isEmpty() && regular.isEmpty())
			item(files, "(pasta vazia)", null, null)
	}

	private fun formatSize(n: Long): String = if(n < 1024) "$n B" else "${n / 1024} KB"

	private fun fileActions(f: File)
	{
		AlertDialog.Builder(requireContext())
			.setTitle(f.name)
			.setItems(arrayOf("Editar", "Renomear", "Apagar")) { _, which ->
				when(which)
				{
					0 -> editFile(f)
					1 -> rename(f, false)
					2 -> confirmDelete(f, false)
				}
			}
			.show()
	}

	private fun askName(title: String, initial: String, onOk: (String) -> Unit)
	{
		val ctx = requireContext()
		val col = LinearLayout(ctx)
		col.orientation = LinearLayout.VERTICAL
		col.setPadding(dp(20), dp(12), dp(20), dp(4))
		val e = EditText(ctx)
		e.setText(initial)
		e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
		col.addView(e)
		AlertDialog.Builder(ctx)
			.setTitle(title)
			.setView(col)
			.setPositiveButton("OK") { _, _ ->
				val n = e.text.toString().trim()
				if(n.isEmpty() || n.contains('/') || n.contains('\\') || n.startsWith("."))
					toast("Nome inválido")
				else
					onOk(n)
			}
			.setNegativeButton("Cancelar", null)
			.show()
	}

	private fun newFile()
	{
		askName("Novo arquivo", "meu_script.js") { n0 ->
			val n = if(n0.contains('.')) n0 else "$n0.js"
			val f = File(dir, n)
			if(f.exists())
				toast("Já existe: $n")
			else
			{
				f.writeText("// $n\n")
				rebuild()
				editFile(f)
			}
		}
	}

	private fun newFolder()
	{
		askName("Nova pasta", "") { n ->
			val f = File(dir, n)
			if(f.exists())
				toast("Já existe: $n")
			else
			{
				f.mkdirs()
				rebuild()
			}
		}
	}

	private fun rename(f: File, isDir: Boolean)
	{
		askName("Renomear", f.name) { n ->
			val target = File(f.parentFile, n)
			if(target.exists())
				toast("Já existe: $n")
			else if(!McrFiles.safe(root, target) || !f.renameTo(target))
				toast("Não foi possível renomear")
			else
			{
				if(isDir)
					dir = target
				rebuild()
			}
		}
	}

	private fun confirmDelete(f: File, isDir: Boolean)
	{
		AlertDialog.Builder(requireContext())
			.setTitle("Apagar ${f.name}?")
			.setMessage(if(isDir) "A pasta e tudo dentro dela serão apagados." else "Não dá para desfazer.")
			.setPositiveButton("Apagar") { _, _ ->
				if(McrFiles.safe(root, f) && f != root)
					f.deleteRecursively()
				if(isDir)
					dir = f.parentFile ?: root
				rebuild()
			}
			.setNegativeButton("Cancelar", null)
			.show()
	}

	private fun editFile(f: File)
	{
		val ctx = requireContext()
		if(f.length() > MAX_EDIT_BYTES)
		{
			toast("Arquivo grande demais para editar aqui (máx. 512 KB)")
			return
		}
		val text = try { f.readText() } catch(e: Exception) { toast("Não foi possível abrir: ${e.message}"); return }

		val col = LinearLayout(ctx)
		col.orientation = LinearLayout.VERTICAL
		col.setPadding(dp(12), dp(8), dp(12), dp(4))
		val body = EditText(ctx)
		body.setText(text)
		body.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
			InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
		body.typeface = Typeface.MONOSPACE
		body.textSize = 12f
		body.minLines = 16
		body.gravity = Gravity.TOP or Gravity.START
		body.setHorizontallyScrolling(true)
		col.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
		val scroll = ScrollView(ctx)
		scroll.addView(col)

		fun save(): Boolean
		{
			return try { f.writeText(body.text.toString()); true }
			catch(e: Exception) { toast("Erro ao salvar: ${e.message}"); false }
		}

		AlertDialog.Builder(ctx)
			.setTitle(f.name)
			.setView(scroll)
			.setPositiveButton("Salvar") { _, _ -> if(save()) { toast("Salvo"); rebuild() } }
			.setNeutralButton("Salvar e verificar") { _, _ ->
				if(save())
				{
					rebuild()
					val err = if(f.name.endsWith(".js")) McrFiles.check(body.text.toString(), f.name) else null
					AlertDialog.Builder(ctx)
						.setTitle(if(err == null) "Sintaxe OK" else "Erro de sintaxe")
						.setMessage(err ?: "Nenhum erro encontrado. Rode pelo painel MCR durante a stream.")
						.setPositiveButton("OK", null)
						.show()
				}
			}
			.setNegativeButton("Cancelar", null)
			.show()
	}

	// ---------- importar / exportar ----------

	override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?)
	{
		super.onActivityResult(requestCode, resultCode, data)
		if(resultCode != Activity.RESULT_OK || data == null)
			return
		val ctx = requireContext()
		try
		{
			when(requestCode)
			{
				REQ_FILES -> {
					val uris = ArrayList<Uri>()
					val clip = data.clipData
					if(clip != null)
						for(i in 0 until clip.itemCount)
							uris.add(clip.getItemAt(i).uri)
					else
						data.data?.let { uris.add(it) }
					var n = 0
					for(u in uris)
					{
						val name = displayName(ctx, u) ?: continue
						copyUriTo(ctx, u, File(dir, safeName(name)))
						n++
					}
					toast("$n arquivo(s) importado(s)")
				}
				REQ_TREE_IN -> {
					val tree = DocumentFile.fromTreeUri(ctx, data.data ?: return) ?: return
					val target = File(dir, safeName(tree.name ?: "importado"))
					val count = intArrayOf(0)
					copyTreeIn(ctx, tree, target, count)
					toast("${count[0]} arquivo(s) importado(s)")
				}
				REQ_TREE_OUT -> {
					val tree = DocumentFile.fromTreeUri(ctx, data.data ?: return) ?: return
					val name = if(dir == root) "mcr_scripts" else dir.name
					val out = tree.findFile(name)?.takeIf { it.isDirectory } ?: tree.createDirectory(name) ?: return
					val count = intArrayOf(0)
					copyTreeOut(ctx, dir, out, count)
					toast("${count[0]} arquivo(s) exportado(s) para \"$name\"")
				}
			}
		}
		catch(e: Exception)
		{
			toast("Erro: ${e.message}")
		}
		rebuild()
	}

	private fun safeName(n: String) = n.replace('/', '_').replace('\\', '_').trimStart('.').ifEmpty { "arquivo" }

	private fun displayName(ctx: Context, u: Uri): String?
	{
		ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
			if(c.moveToFirst())
				return c.getString(0)
		}
		return null
	}

	private fun copyUriTo(ctx: Context, u: Uri, dest: File)
	{
		if(!McrFiles.safe(root, dest))
			return
		ctx.contentResolver.openInputStream(u)?.use { input ->
			dest.parentFile?.mkdirs()
			dest.outputStream().use { input.copyTo(it) }
		}
	}

	private fun copyTreeIn(ctx: Context, src: DocumentFile, dest: File, count: IntArray)
	{
		dest.mkdirs()
		for(c in src.listFiles())
		{
			if(count[0] >= MAX_COPY_FILES)
				return
			val name = safeName(c.name ?: continue)
			if(c.isDirectory)
				copyTreeIn(ctx, c, File(dest, name), count)
			else
			{
				copyUriTo(ctx, c.uri, File(dest, name))
				count[0]++
			}
		}
	}

	private fun copyTreeOut(ctx: Context, src: File, dest: DocumentFile, count: IntArray)
	{
		for(f in src.listFiles() ?: return)
		{
			if(count[0] >= MAX_COPY_FILES)
				return
			if(f.name.startsWith("."))
				continue
			if(f.isDirectory)
			{
				val sub = dest.findFile(f.name)?.takeIf { it.isDirectory } ?: dest.createDirectory(f.name) ?: continue
				copyTreeOut(ctx, f, sub, count)
			}
			else
			{
				val existing = dest.findFile(f.name)
				val target = existing ?: dest.createFile("application/octet-stream", f.name) ?: continue
				ctx.contentResolver.openOutputStream(target.uri, "wt")?.use { out -> f.inputStream().use { it.copyTo(out) } }
				count[0]++
			}
		}
	}
}
