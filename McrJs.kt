package com.metallic.chiaki.session

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.RhinoException
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.io.File
import java.util.concurrent.locks.LockSupport
import org.mozilla.javascript.Context as JsContext

/** Lancada para interromper o script (botao parar, Volume+ ou fim da stream). */
class McrStopException: RuntimeException("parado")

/** Pasta de scripts do MCR. PST (dentro dos dados do app) e utilidades. */
object McrFiles
{
	fun root(c: Context): File = File(c.filesDir, "mcr_scripts").also { it.mkdirs() }

	fun safe(root: File, f: File): Boolean
	{
		val r = root.canonicalPath
		val p = f.canonicalPath
		return p == r || p.startsWith(r + File.separator)
	}

	/** Caminhos relativos de todos os .js (ignora arquivos que comecam com ponto). */
	fun listScripts(c: Context): List<String>
	{
		val r = root(c)
		val out = ArrayList<String>()
		r.walkTopDown()
			.onEnter { !it.name.startsWith(".") || it == r }
			.filter { it.isFile && it.name.endsWith(".js") && !it.name.startsWith(".") }
			.take(300)
			.forEach { out.add(it.relativeTo(r).path.replace(File.separatorChar, '/')) }
		out.sort()
		return out
	}

	fun ensureSamples(c: Context)
	{
		val r = root(c)
		val marker = File(r, ".samples")
		if(marker.exists())
			return
		File(r, "exemplos").mkdirs()
		File(r, "exemplos/apertar_x.js").writeText(
			"// Aperta X 10 vezes, com 150 ms entre os apertos.\n" +
			"for (let i = 0; i < 10 && mcr.alive(); i++) {\n" +
			"  mcr.press(\"X\", 50);\n" +
			"  mcr.sleep(150);\n" +
			"}\n")
		File(r, "exemplos/circulo.js").writeText(
			"// Gira o analogico esquerdo em circulo por 5 segundos (loop de 16 ms).\n" +
			"const t0 = mcr.now();\n" +
			"while (mcr.alive() && mcr.now() - t0 < 5000) {\n" +
			"  const a = (mcr.now() - t0) / 300;\n" +
			"  mcr.stick(\"L\", Math.cos(a) * 100, Math.sin(a) * 100);\n" +
			"  mcr.tick(16);\n" +
			"}\n" +
			"mcr.release();\n")
		marker.writeText("1")
	}

	/** Verifica a sintaxe sem rodar. Devolve null se estiver ok, ou a mensagem de erro. */
	fun check(text: String, name: String): String?
	{
		val cx = JsContext.enter()
		try
		{
			cx.optimizationLevel = -1
			cx.languageVersion = JsContext.VERSION_ES6
			cx.compileString(text, name, 1, null)
			return null
		}
		catch(e: RhinoException)
		{
			return "linha ${e.lineNumber()}: ${e.details()}"
		}
		catch(e: Exception)
		{
			return e.message ?: "erro"
		}
		finally
		{
			JsContext.exit()
		}
	}
}

/** Estado de uma execucao. Cada start() cria uma nova, assim uma execucao antiga nao mexe na nova. */
class McrRun(val file: File, val root: File)
{
	@Volatile var stop = false
	var scope: Scriptable? = null
}

/** Roda scripts JavaScript (Rhino, modo interpretado) numa thread propria. */
class McrJsRunner(context: Context, private val engine: MacroEngine)
{
	private val ctx = context.applicationContext
	private val main = Handler(Looper.getMainLooper())
	private val lines = ArrayList<String>()

	@Volatile var running = false
		private set
	@Volatile var currentName = ""
		private set
	@Volatile private var current: McrRun? = null

	fun log(s: String)
	{
		synchronized(lines)
		{
			lines.add(s)
			while(lines.size > 300)
				lines.removeAt(0)
		}
		Log.i("MCR-JS", s)
	}

	fun logText(): String = synchronized(lines) { lines.joinToString("\n") }

	fun clearLog() = synchronized(lines) { lines.clear() }

	fun toast(msg: String)
	{
		main.post { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() }
	}

	/** Chamar na thread principal. */
	fun start(rel: String)
	{
		stop()
		val root = McrFiles.root(ctx)
		val f = File(root, rel)
		if(!f.isFile || !McrFiles.safe(root, f))
		{
			toast("Script nao encontrado: $rel")
			return
		}
		engine.stop()
		val run = McrRun(f, root)
		current = run
		running = true
		currentName = rel
		val t = Thread({ execute(run, rel) }, "mcr-js")
		t.priority = Thread.MAX_PRIORITY
		t.isDaemon = true
		t.start()
	}

	/** Pede para parar e solta todos os botoes na hora. */
	fun stop()
	{
		val run = current ?: return
		run.stop = true
		engine.setExternal(McrState())
	}

	private fun isStop(e: Throwable?): Boolean
	{
		var t = e
		var n = 0
		while(t != null && n++ < 8)
		{
			if(t is McrStopException)
				return true
			t = t.cause
		}
		return false
	}

	private fun execute(run: McrRun, rel: String)
	{
		val factory = object: ContextFactory()
		{
			override fun makeContext(): JsContext
			{
				val cx = super.makeContext()
				cx.optimizationLevel = -1 // Android nao carrega bytecode gerado em runtime
				cx.languageVersion = JsContext.VERSION_ES6
				cx.instructionObserverThreshold = 20000
				cx.wrapFactory.isJavaPrimitiveWrap = false // numeros/strings voltam como JS puro
				return cx
			}

			override fun observeInstructionCount(cx: JsContext?, instructionCount: Int)
			{
				if(run.stop)
					throw McrStopException()
			}
		}
		val cx = factory.enterContext()
		try
		{
			val scope = cx.initStandardObjects()
			run.scope = scope
			val api = McrJsApi(this, run, engine)
			ScriptableObject.putProperty(scope, "mcr", JsContext.javaToJS(api, scope))
			cx.evaluateString(scope,
				"var print = function(){ var a = []; for(var i = 0; i < arguments.length; i++) a.push(String(arguments[i])); mcr.log(a.join(' ')); };" +
				"var console = { log: print };" +
				"var include = function(p){ mcr.include(p); };",
				"prelude", 1, null)
			log("> $rel")
			cx.evaluateString(scope, run.file.readText(), rel, 1, null)
			log("fim")
		}
		catch(e: Throwable)
		{
			if(run.stop || isStop(e))
				log("parado")
			else if(e is RhinoException)
				log("ERRO ${e.sourceName()}:${e.lineNumber()}  ${e.details()}")
			else
				log("ERRO ${e.message ?: e.toString()}")
		}
		finally
		{
			JsContext.exit()
			if(current === run)
			{
				running = false
				current = null
				engine.setExternal(McrState())
			}
		}
	}
}

/** O objeto "mcr" que os scripts enxergam. Metodos publicos = funcoes do JavaScript. */
class McrJsApi(private val runner: McrJsRunner, private val run: McrRun, private val engine: MacroEngine)
{
	private var buttons = 0U
	private var l2: UByte = 0U
	private var r2: UByte = 0U
	private var lx: Short = 0
	private var ly: Short = 0
	private var rx: Short = 0
	private var ry: Short = 0
	private val t0 = System.nanoTime()
	private var nextTick = 0L

	private fun push() = engine.setExternal(McrState(buttons, l2, r2, lx, ly, rx, ry))

	private fun ax(v: Double): Short = (v.coerceIn(-100.0, 100.0) * 327.0).toInt().toShort()

	private fun resolve(rel: String): File
	{
		val f = File(run.root, rel)
		if(!McrFiles.safe(run.root, f))
			throw IllegalArgumentException("caminho fora da pasta de scripts: $rel")
		return f
	}

	// ---- controle ----
	fun alive(): Boolean = !run.stop

	fun down(names: String)
	{
		buttons = buttons or McrScript.parseButtons(names)
		push()
	}

	fun up(names: String)
	{
		buttons = buttons and McrScript.parseButtons(names).inv()
		push()
	}

	fun release()
	{
		buttons = 0U; l2 = 0U; r2 = 0U; lx = 0; ly = 0; rx = 0; ry = 0
		push()
	}

	/** Aperta, espera ms e solta. */
	fun press(names: String, ms: Double)
	{
		down(names)
		sleep(ms)
		up(names)
	}

	/** which = "L" ou "R"; x e y de -100 a 100 (y+ = baixo). */
	fun stick(which: String, x: Double, y: Double)
	{
		when(which.uppercase())
		{
			"L" -> { lx = ax(x); ly = ax(y) }
			"R" -> { rx = ax(x); ry = ax(y) }
			else -> throw IllegalArgumentException("use \"L\" ou \"R\"")
		}
		push()
	}

	/** which = "L2" ou "R2"; pct de 0 a 100. */
	fun trigger(which: String, pct: Double)
	{
		val v = (pct.coerceIn(0.0, 100.0) * 255.0 / 100.0).toInt().toUByte()
		when(which.uppercase())
		{
			"L2" -> l2 = v
			"R2" -> r2 = v
			else -> throw IllegalArgumentException("use \"L2\" ou \"R2\"")
		}
		push()
	}

	// ---- tempo ----
	fun sleep(ms: Double)
	{
		sleepUntil(System.nanoTime() + (ms * 1e6).toLong())
	}

	/** Loop de intervalo fixo: cada chamada espera ate o proximo multiplo de ms (sem acumular erro). */
	fun tick(ms: Double)
	{
		val step = (ms * 1e6).toLong().coerceAtLeast(1_000_000L)
		val now = System.nanoTime()
		nextTick = if(nextTick == 0L || now - nextTick > 250_000_000L) now + step else nextTick + step
		sleepUntil(nextTick)
	}

	private fun sleepUntil(end: Long)
	{
		while(true)
		{
			if(run.stop)
				throw McrStopException()
			val rem = end - System.nanoTime()
			if(rem <= 0L)
				return
			if(rem > 2_000_000L)
				LockSupport.parkNanos(minOf(rem - 1_000_000L, 20_000_000L))
			else
				Thread.yield()
		}
	}

	/** Milissegundos desde o inicio do script. */
	fun now(): Double = (System.nanoTime() - t0) / 1e6

	// ---- entrada real (o que voce esta apertando de verdade, sem o que o script injeta) ----
	fun pressed(name: String): Boolean
	{
		val m = McrScript.maskOf(name) ?: throw IllegalArgumentException("botao desconhecido: $name")
		return (engine.lastReal.buttons and m) != 0U
	}

	/** "LX" "LY" "RX" "RY" (-100..100) ou "L2" "R2" (0..100). */
	fun axis(name: String): Double
	{
		val r = engine.lastReal
		return when(name.uppercase())
		{
			"LX" -> r.lx.toInt() * 100.0 / 327.0
			"LY" -> r.ly.toInt() * 100.0 / 327.0
			"RX" -> r.rx.toInt() * 100.0 / 327.0
			"RY" -> r.ry.toInt() * 100.0 / 327.0
			"L2" -> r.l2.toInt() * 100.0 / 255.0
			"R2" -> r.r2.toInt() * 100.0 / 255.0
			else -> throw IllegalArgumentException("eixo desconhecido: $name")
		}.coerceIn(-100.0, 100.0)
	}

	// ---- utilidades ----
	fun log(msg: String) = runner.log(msg)

	fun toast(msg: String) = runner.toast(msg)

	/** Carrega outro arquivo da pasta de scripts e roda no mesmo escopo. */
	fun include(path: String)
	{
		val f = resolve(path)
		if(!f.isFile)
			throw IllegalArgumentException("arquivo nao existe: $path")
		val cx = JsContext.getCurrentContext()
		cx.evaluateString(run.scope, f.readText(), path, 1, null)
	}

	/** Le um arquivo de texto da pasta de scripts (null se nao existir). */
	fun read(path: String): String?
	{
		val f = resolve(path)
		return if(f.isFile) f.readText() else null
	}

	/** Grava um arquivo de texto na pasta de scripts. */
	fun write(path: String, text: String)
	{
		val f = resolve(path)
		f.parentFile?.mkdirs()
		f.writeText(text)
	}
}
