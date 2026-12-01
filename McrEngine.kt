package com.metallic.chiaki.session

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.metallic.chiaki.lib.ControllerState

/** MCR. PST - estado injetado no controle. */
data class McrState(
	val buttons: UInt = 0U,
	val l2: UByte = 0U,
	val r2: UByte = 0U,
	val lx: Short = 0,
	val ly: Short = 0,
	val rx: Short = 0,
	val ry: Short = 0
)

class McrStep(ms: Long, val state: McrState)
{
	val ms: Long = if(ms < 1L) 1L else ms
}

object McrScript
{
	val CANON: List<Pair<String, UInt>> = listOf(
		"X" to ControllerState.BUTTON_CROSS,
		"O" to ControllerState.BUTTON_MOON,
		"SQUARE" to ControllerState.BUTTON_BOX,
		"TRIANGLE" to ControllerState.BUTTON_PYRAMID,
		"UP" to ControllerState.BUTTON_DPAD_UP,
		"DOWN" to ControllerState.BUTTON_DPAD_DOWN,
		"LEFT" to ControllerState.BUTTON_DPAD_LEFT,
		"RIGHT" to ControllerState.BUTTON_DPAD_RIGHT,
		"L1" to ControllerState.BUTTON_L1,
		"R1" to ControllerState.BUTTON_R1,
		"L3" to ControllerState.BUTTON_L3,
		"R3" to ControllerState.BUTTON_R3,
		"OPTIONS" to ControllerState.BUTTON_OPTIONS,
		"SHARE" to ControllerState.BUTTON_SHARE,
		"PS" to ControllerState.BUTTON_PS,
		"TOUCHPAD" to ControllerState.BUTTON_TOUCHPAD
	)

	private val ALIASES: Map<String, String> = mapOf(
		"CROSS" to "X", "CIRCLE" to "O", "MOON" to "O", "BOX" to "SQUARE", "PYRAMID" to "TRIANGLE"
	)

	const val MAX_STEPS = 200000

	fun maskOf(name: String): UInt?
	{
		val n = name.trim().uppercase()
		val key = ALIASES[n] ?: n
		for(p in CANON)
			if(p.first == key)
				return p.second
		return null
	}

	fun nameOf(mask: UInt): String
	{
		for(p in CANON)
			if(p.second == mask)
				return p.first
		return "X"
	}

	fun parseButtons(text: String): UInt
	{
		if(text == "-")
			return 0U
		var m = 0U
		for(part in text.split('+', ','))
		{
			if(part.isBlank())
				continue
			m = m or (maskOf(part) ?: throw IllegalArgumentException("botao desconhecido: $part"))
		}
		return m
	}

	private fun axis(v: Int): Short = (v.coerceIn(-100, 100) * 327).toShort()
	private fun trig(pct: Int): UByte = (pct.coerceIn(0, 100) * 255 / 100).toUByte()

	private fun num(t: List<String>, idx: Int, def: Long?): Long
	{
		if(idx >= t.size)
			return def ?: throw IllegalArgumentException("faltou um valor")
		return t[idx].toLong()
	}

	fun frameLine(ms: Long, s: McrState): String
	{
		var names = ""
		for(p in CANON)
			if(s.buttons and p.second != 0U)
				names += (if(names.isEmpty()) "" else "+") + p.first
		if(names.isEmpty())
			names = "-"
		return "frame $ms $names ${s.lx} ${s.ly} ${s.rx} ${s.ry} ${s.l2} ${s.r2}"
	}

	fun parse(text: String): List<McrStep>
	{
		val out = ArrayList<McrStep>()
		val stack = ArrayList<Pair<Int, Int>>() // (repeticoes, inicio)
		val lines = text.lines()
		for(i in lines.indices)
		{
			val line = lines[i].substringBefore('#').trim()
			if(line.isEmpty())
				continue
			val t = line.split(Regex("\\s+"))
			val cmd = t[0].lowercase()
			try
			{
				when(cmd)
				{
					"press" -> {
						val b = parseButtons(t[1])
						out.add(McrStep(num(t, 2, 50L), McrState(buttons = b)))
						out.add(McrStep(num(t, 3, 50L), McrState()))
					}
					"hold" -> out.add(McrStep(num(t, 2, null), McrState(buttons = parseButtons(t[1]))))
					"wait" -> out.add(McrStep(num(t, 1, null), McrState()))
					"stick" -> {
						val x = axis(t[2].toInt())
						val y = axis(t[3].toInt())
						val ms = num(t, 4, null)
						when(t[1].uppercase())
						{
							"L" -> out.add(McrStep(ms, McrState(lx = x, ly = y)))
							"R" -> out.add(McrStep(ms, McrState(rx = x, ry = y)))
							else -> throw IllegalArgumentException("use L ou R")
						}
					}
					"trigger" -> {
						val v = trig(t[2].toInt())
						val ms = num(t, 3, null)
						when(t[1].uppercase())
						{
							"L2" -> out.add(McrStep(ms, McrState(l2 = v)))
							"R2" -> out.add(McrStep(ms, McrState(r2 = v)))
							else -> throw IllegalArgumentException("use L2 ou R2")
						}
					}
					"frame" -> out.add(McrStep(
						num(t, 1, null),
						McrState(
							buttons = parseButtons(t[2]),
							lx = t[3].toInt().toShort(), ly = t[4].toInt().toShort(),
							rx = t[5].toInt().toShort(), ry = t[6].toInt().toShort(),
							l2 = t[7].toInt().toUByte(), r2 = t[8].toInt().toUByte())))
					"repeat" -> {
						val n = t[1].toInt()
						if(n < 1)
							throw IllegalArgumentException("repeat precisa de 1 ou mais")
						stack.add(Pair(n, out.size))
					}
					"end" -> {
						if(stack.isEmpty())
							throw IllegalArgumentException("end sem repeat")
						val top = stack.removeAt(stack.size - 1)
						val seg = ArrayList(out.subList(top.second, out.size))
						for(k in 1 until top.first)
						{
							out.addAll(seg)
							if(out.size > MAX_STEPS)
								throw IllegalArgumentException("script grande demais")
						}
					}
					else -> throw IllegalArgumentException("comando desconhecido: $cmd")
				}
			}
			catch(e: Exception)
			{
				throw IllegalArgumentException("linha ${i + 1}: ${e.message ?: "erro"}")
			}
		}
		if(stack.isNotEmpty())
			throw IllegalArgumentException("repeat sem end")
		if(out.size > MAX_STEPS)
			throw IllegalArgumentException("script grande demais")
		return out
	}
}

/** Reproduz e grava macros. Tudo roda na thread principal. */
class MacroEngine(private val onChange: () -> Unit)
{
	private val handler = Handler(Looper.getMainLooper())

	@Volatile
	var overlay = McrState()
		private set
	/** Ultimo estado REAL do controle (sem a injecao). Lido pelos scripts JS. */
	@Volatile
	var lastReal = McrState()
		private set
	var playing = false
		private set
	var recording = false
		private set
	var onFinished: (() -> Unit)? = null

	/** true = agenda cada passo num instante absoluto (sem acumular atraso). */
	var precise = true
	/** multiplica a duracao dos passos (1.0 = tempo original). */
	var timeScale = 1.0f

	private var due = 0L
	private var steps: List<McrStep> = emptyList()
	private var idx = 0
	private var loopsLeft = 0
	private var forever = false

	private val rec = ArrayList<Pair<Long, McrState>>()
	private var lastRec: McrState? = null

	private val stepRunnable = Runnable { nextStep() }

	/** loops <= 0 repete para sempre. */
	fun play(list: List<McrStep>, loops: Int)
	{
		if(list.isEmpty() || recording)
			return
		cancel()
		steps = list
		idx = 0
		forever = loops <= 0
		loopsLeft = loops
		playing = true
		due = SystemClock.uptimeMillis()
		nextStep()
	}

	private fun nextStep()
	{
		if(!playing)
			return
		if(idx >= steps.size)
		{
			if(!forever)
			{
				loopsLeft--
				if(loopsLeft <= 0)
				{
					stop()
					return
				}
			}
			idx = 0
		}
		val s = steps[idx]
		idx++
		overlay = s.state
		onChange()
		val dur = (s.ms * timeScale).toLong().coerceAtLeast(1L)
		if(precise)
		{
			val now = SystemClock.uptimeMillis()
			if(now - due > 250L)
				due = now // travou muito (ex.: tela congelou): reancora em vez de correr atras
			due += dur
			handler.postAtTime(stepRunnable, due)
		}
		else
			handler.postDelayed(stepRunnable, dur)
	}

	private fun cancel()
	{
		playing = false
		handler.removeCallbacks(stepRunnable)
		overlay = McrState()
	}

	fun stop()
	{
		val was = playing
		cancel()
		if(was)
		{
			onChange()
			onFinished?.invoke()
		}
	}

	fun startRecording()
	{
		stop()
		rec.clear()
		lastRec = null
		recording = true
	}

	/** Usado pelos scripts JS (qualquer thread): define o estado injetado e avisa o controle. */
	fun setExternal(s: McrState)
	{
		overlay = s
		handler.post { onChange() }
	}

	/** Chamado com o estado REAL do controle (tela + fisico), antes da injecao. */
	fun record(base: ControllerState)
	{
		val s = McrState(base.buttons, base.l2State, base.r2State, base.leftX, base.leftY, base.rightX, base.rightY)
		lastReal = s
		if(!recording)
			return
		if(s == lastRec)
			return
		if(rec.isEmpty() && s == McrState())
			return // ignora a espera antes do primeiro toque
		lastRec = s
		rec.add(Pair(SystemClock.elapsedRealtime(), s))
	}

	/** Para a gravacao e devolve o script (vazio se nada foi gravado). */
	fun stopRecording(): String
	{
		recording = false
		if(rec.isEmpty())
			return ""
		val sb = StringBuilder("# gravado\n")
		for(i in rec.indices)
		{
			val p = rec[i]
			val ms = if(i + 1 < rec.size) rec[i + 1].first - p.first else 200L
			sb.append(McrScript.frameLine(ms, p.second)).append('\n')
		}
		rec.clear()
		lastRec = null
		return sb.toString()
	}

	fun applyTo(r: ControllerState)
	{
		val m = overlay
		r.buttons = r.buttons or m.buttons
		if(m.l2 > r.l2State) r.l2State = m.l2
		if(m.r2 > r.r2State) r.r2State = m.r2
		if(m.lx.toInt() != 0 || m.ly.toInt() != 0)
		{
			r.leftX = m.lx
			r.leftY = m.ly
		}
		if(m.rx.toInt() != 0 || m.ry.toInt() != 0)
		{
			r.rightX = m.rx
			r.rightY = m.ry
		}
	}
}

/** Guarda configuracoes e macros no SharedPreferences. */
object McrStore
{
	private fun prefs(c: Context) = c.getSharedPreferences("mcr_pst", Context.MODE_PRIVATE)

	fun loadAuto(c: Context, a: AutoClicker)
	{
		val p = prefs(c)
		a.button = McrScript.maskOf(p.getString("ac_btn", "X") ?: "X") ?: ControllerState.BUTTON_CROSS
		a.intervalMs = p.getLong("ac_interval", 100L)
		a.pressMs = p.getLong("ac_press", 40L)
	}

	fun saveAuto(c: Context, a: AutoClicker)
	{
		prefs(c).edit()
			.putString("ac_btn", McrScript.nameOf(a.button))
			.putLong("ac_interval", a.intervalMs)
			.putLong("ac_press", a.pressMs)
			.apply()
	}

	/** Le as opcoes de timing da tela de configuracoes do Pylux. */
	fun loadEngine(c: Context, m: MacroEngine)
	{
		val p = prefs(c)
		m.precise = p.getBoolean("mcr_precise", true)
		m.timeScale = p.getInt("mcr_scale", 100).coerceIn(10, 500) / 100f
	}

	fun flag(c: Context, key: String, def: Boolean = true): Boolean = prefs(c).getBoolean(key, def)

	/** Todas as macros num texto so: linhas "### nome" separam os scripts. */
	fun exportAll(c: Context): String
	{
		val sb = StringBuilder()
		for(n in names(c))
			sb.append("### ").append(n).append('\n').append(get(c, n).trimEnd()).append("\n\n")
		return sb.toString()
	}

	/** Importa texto no formato de exportAll. Devolve quantas macros entraram. */
	fun importAll(c: Context, text: String): Int
	{
		var count = 0
		var name: String? = null
		val body = StringBuilder()
		fun flush()
		{
			val n = name
			if(n != null && n.isNotEmpty())
			{
				save(c, n, body.toString().trimEnd() + "\n")
				count++
			}
			body.setLength(0)
		}
		for(line in text.lines())
		{
			if(line.startsWith("### "))
			{
				flush()
				name = line.substring(4).trim()
			}
			else
				body.append(line).append('\n')
		}
		flush()
		return count
	}

	fun names(c: Context): List<String> =
		(prefs(c).getStringSet("names", emptySet()) ?: emptySet()).toList().sorted()

	fun get(c: Context, name: String): String = prefs(c).getString("m_$name", "") ?: ""

	fun save(c: Context, name: String, script: String)
	{
		val set = HashSet<String>(prefs(c).getStringSet("names", emptySet()) ?: emptySet())
		set.add(name)
		prefs(c).edit().putStringSet("names", set).putString("m_$name", script).apply()
	}

	fun delete(c: Context, name: String)
	{
		val set = HashSet<String>(prefs(c).getStringSet("names", emptySet()) ?: emptySet())
		set.remove(name)
		prefs(c).edit().putStringSet("names", set).remove("m_$name").apply()
	}
}
