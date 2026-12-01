package com.metallic.chiaki.session

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * MCR. PST - painel flutuante dentro da stream.
 * Arrastavel pelo cabecalho, redimensionavel pelo canto, minimiza para uma bolinha "MCR".
 * Volume- tambem minimiza/expande.
 */
class McrOverlay(private val activity: Activity, private val input: StreamInput, private val menu: McrMenu)
{
	private val prefs = activity.getSharedPreferences("mcr_pst", Context.MODE_PRIVATE)
	private val handler = Handler(Looper.getMainLooper())

	private lateinit var panel: LinearLayout
	private lateinit var bubble: TextView
	private lateinit var bubbleBg: GradientDrawable
	private lateinit var status: TextView
	private lateinit var autoBtn: Button
	private lateinit var botBtn: Button
	private lateinit var recBtn: Button
	private lateinit var list: LinearLayout

	private var attached = false
	private var minimized = prefs.getBoolean("ov_min", false)
	private var shownNames: List<String>? = null

	private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

	private fun bg(color: Int, radius: Int, oval: Boolean): GradientDrawable
	{
		val d = GradientDrawable()
		if(oval) d.shape = GradientDrawable.OVAL else d.cornerRadius = radius.toFloat()
		d.setColor(color)
		return d
	}

	private fun btn(text: String, onClick: () -> Unit): Button
	{
		val b = Button(activity)
		b.text = text
		b.textSize = 12f
		b.isAllCaps = false
		b.minHeight = 0
		b.minimumHeight = 0
		b.minWidth = 0
		b.minimumWidth = 0
		b.maxLines = 1
		b.ellipsize = TextUtils.TruncateAt.END
		b.setPadding(dp(8), dp(6), dp(8), dp(6))
		b.setOnClickListener { onClick() }
		return b
	}

	fun attach()
	{
		if(attached || !prefs.getBoolean("ov_enabled", true))
			return
		attached = true
		buildPanel()
		buildBubble()

		val dm = activity.resources.displayMetrics
		val pw = prefs.getInt("ov_w", dp(300)).coerceAtMost(dm.widthPixels - dp(8))
		val ph = prefs.getInt("ov_h", dp(280)).coerceAtMost(dm.heightPixels - dp(32))
		val plp = FrameLayout.LayoutParams(pw, ph)
		plp.gravity = Gravity.TOP or Gravity.START
		plp.leftMargin = prefs.getInt("ov_x", dp(16))
		plp.topMargin = prefs.getInt("ov_y", dp(16))
		activity.addContentView(panel, plp)

		val blp = FrameLayout.LayoutParams(dp(48), dp(48))
		blp.gravity = Gravity.TOP or Gravity.START
		blp.leftMargin = prefs.getInt("ov_bx", dp(16))
		blp.topMargin = prefs.getInt("ov_by", dp(16))
		activity.addContentView(bubble, blp)

		applyMinimized()
		tick()
	}

	fun toggle()
	{
		if(!attached)
		{
			menu.show() // painel desligado nas configuracoes: Volume- abre o menu simples
			return
		}
		setMinimized(!minimized)
	}

	private fun setMinimized(m: Boolean)
	{
		minimized = m
		prefs.edit().putBoolean("ov_min", m).apply()
		applyMinimized()
		refresh()
	}

	private fun applyMinimized()
	{
		panel.visibility = if(minimized) View.GONE else View.VISIBLE
		bubble.visibility = if(minimized) View.VISIBLE else View.GONE
		if(minimized) bubble.bringToFront() else panel.bringToFront()
	}

	private fun buildPanel()
	{
		val p = LinearLayout(activity)
		p.orientation = LinearLayout.VERTICAL
		p.background = bg(Color.argb(235, 24, 26, 38), dp(12), false)
		p.elevation = dp(24).toFloat()
		p.setPadding(dp(8), dp(6), dp(8), dp(6))
		panel = p

		// cabecalho (arrasta o painel)
		val header = LinearLayout(activity)
		header.orientation = LinearLayout.HORIZONTAL
		header.gravity = Gravity.CENTER_VERTICAL
		val title = TextView(activity)
		title.text = "MCR PST"
		title.setTextColor(Color.WHITE)
		title.setTypeface(null, Typeface.BOLD)
		header.addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
		status = TextView(activity)
		status.textSize = 11f
		status.setTextColor(Color.LTGRAY)
		status.setPadding(dp(8), 0, 0, 0)
		header.addView(status, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
		val minBtn = TextView(activity)
		minBtn.text = "—"
		minBtn.textSize = 22f
		minBtn.setTextColor(Color.WHITE)
		minBtn.gravity = Gravity.CENTER
		minBtn.setPadding(dp(12), 0, dp(12), 0)
		minBtn.setOnClickListener { setMinimized(true) }
		header.addView(minBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)))
		p.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
		makeDraggable(header, p, "ov_x", "ov_y", null)

		// corpo
		val sv = ScrollView(activity)
		val body = LinearLayout(activity)
		body.orientation = LinearLayout.VERTICAL

		autoBtn = btn("Auto-click") {
			input.autoClicker.toggle()
			Toast.makeText(activity, if(input.autoClicker.enabled) "Auto-click ON" else "Auto-click OFF", Toast.LENGTH_SHORT).show()
			refresh()
		}
		body.addView(autoBtn)

		val cfg = LinearLayout(activity)
		cfg.orientation = LinearLayout.HORIZONTAL
		botBtn = btn("Botao") { menu.chooseButton() }
		cfg.addView(botBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
		cfg.addView(btn("Velocidade") { menu.speedDialog() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
		body.addView(cfg)

		recBtn = btn("Gravar") {
			if(input.macros.recording)
				menu.finishRecording()
			else
			{
				input.macros.startRecording()
				Toast.makeText(activity, "Gravando... jogue e toque em Parar gravacao", Toast.LENGTH_SHORT).show()
			}
			refresh()
		}
		body.addView(recBtn)
		body.addView(btn("+ Novo script") { menu.editor("", "") })

		val js = LinearLayout(activity)
		js.orientation = LinearLayout.HORIZONTAL
		js.addView(btn("Scripts JS") { menu.scripts() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
		js.addView(btn("Log") { menu.showLog() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
		body.addView(js)

		val lbl = TextView(activity)
		lbl.text = "Macros salvas"
		lbl.textSize = 11f
		lbl.setTextColor(Color.LTGRAY)
		lbl.setPadding(dp(4), dp(8), 0, dp(2))
		body.addView(lbl)

		list = LinearLayout(activity)
		list.orientation = LinearLayout.VERTICAL
		body.addView(list)

		sv.addView(body)
		p.addView(sv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

		// rodape: parar tudo + alca de redimensionar
		val footer = LinearLayout(activity)
		footer.orientation = LinearLayout.HORIZONTAL
		footer.gravity = Gravity.CENTER_VERTICAL
		val stop = btn("■ PARAR TUDO") { menu.stopAll(); refresh() }
		stop.setBackgroundColor(Color.rgb(176, 32, 32))
		stop.setTextColor(Color.WHITE)
		footer.addView(stop, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
		val grip = TextView(activity)
		grip.text = "◢"
		grip.textSize = 22f
		grip.setTextColor(Color.LTGRAY)
		grip.gravity = Gravity.CENTER
		footer.addView(grip, LinearLayout.LayoutParams(dp(40), dp(36)))
		p.addView(footer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
		makeResizable(grip, p)
	}

	private fun buildBubble()
	{
		val b = TextView(activity)
		b.text = "MCR"
		b.textSize = 11f
		b.setTypeface(null, Typeface.BOLD)
		b.setTextColor(Color.WHITE)
		b.gravity = Gravity.CENTER
		bubbleBg = bg(Color.rgb(90, 100, 130), 0, true)
		b.background = bubbleBg
		b.elevation = dp(24).toFloat()
		bubble = b
		makeDraggable(b, b, "ov_bx", "ov_by") { setMinimized(false) }
	}

	private fun makeDraggable(handle: View, target: View, keyX: String, keyY: String, onTap: (() -> Unit)?)
	{
		var downX = 0f
		var downY = 0f
		var startL = 0
		var startT = 0
		var moved = false
		handle.setOnTouchListener { _, e ->
			val lp = target.layoutParams as FrameLayout.LayoutParams
			val parent = target.parent as View
			when(e.actionMasked)
			{
				MotionEvent.ACTION_DOWN -> {
					downX = e.rawX
					downY = e.rawY
					startL = lp.leftMargin
					startT = lp.topMargin
					moved = false
				}
				MotionEvent.ACTION_MOVE -> {
					val dx = (e.rawX - downX).toInt()
					val dy = (e.rawY - downY).toInt()
					if(Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4))
						moved = true
					if(moved)
					{
						lp.leftMargin = (startL + dx).coerceIn(0, maxOf(0, parent.width - target.width))
						lp.topMargin = (startT + dy).coerceIn(0, maxOf(0, parent.height - target.height))
						target.layoutParams = lp
					}
				}
				MotionEvent.ACTION_UP -> {
					if(!moved)
						onTap?.invoke()
					prefs.edit().putInt(keyX, lp.leftMargin).putInt(keyY, lp.topMargin).apply()
				}
			}
			true
		}
	}

	private fun makeResizable(handle: View, target: View)
	{
		var downX = 0f
		var downY = 0f
		var startW = 0
		var startH = 0
		handle.setOnTouchListener { _, e ->
			val lp = target.layoutParams as FrameLayout.LayoutParams
			val parent = target.parent as View
			when(e.actionMasked)
			{
				MotionEvent.ACTION_DOWN -> {
					downX = e.rawX
					downY = e.rawY
					startW = lp.width
					startH = lp.height
				}
				MotionEvent.ACTION_MOVE -> {
					lp.width = (startW + (e.rawX - downX).toInt()).coerceIn(dp(220), maxOf(dp(220), parent.width - lp.leftMargin))
					lp.height = (startH + (e.rawY - downY).toInt()).coerceIn(dp(150), maxOf(dp(150), parent.height - lp.topMargin))
					target.layoutParams = lp
				}
				MotionEvent.ACTION_UP -> {
					prefs.edit().putInt("ov_w", lp.width).putInt("ov_h", lp.height).apply()
				}
			}
			true
		}
	}

	private fun rebuildMacros(names: List<String>)
	{
		list.removeAllViews()
		if(names.isEmpty())
		{
			val t = TextView(activity)
			t.text = "(nenhuma ainda)"
			t.textSize = 11f
			t.setTextColor(Color.GRAY)
			t.setPadding(dp(4), 0, 0, 0)
			list.addView(t)
			return
		}
		for(name in names)
		{
			val row = LinearLayout(activity)
			row.orientation = LinearLayout.HORIZONTAL
			row.addView(btn(name) { menu.macroActions(name) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
			row.addView(btn("▶") { menu.runScript(McrStore.get(activity, name), 1) })
			row.addView(btn("∞") { menu.runScript(McrStore.get(activity, name), 0) })
			list.addView(row)
		}
	}

	private fun refresh()
	{
		val ac = input.autoClicker
		val m = input.macros
		status.text = when
		{
			m.recording -> "● gravando"
			m.playing -> "▶ macro rodando"
			input.scripts.running -> "▶ script " + input.scripts.currentName
			ac.enabled -> "auto-click ON"
			else -> "pronto"
		}
		val color = when
		{
			m.recording -> Color.RED
			m.playing || ac.enabled || input.scripts.running -> Color.rgb(46, 204, 113)
			else -> Color.rgb(90, 100, 130)
		}
		bubbleBg.setColor(color)
		if(minimized)
			return
		autoBtn.text = if(ac.enabled) "Auto-click: LIGADO (tocar p/ desligar)" else "Auto-click: desligado (tocar p/ ligar)"
		botBtn.text = "Botão: " + McrScript.nameOf(ac.button)
		recBtn.text = if(m.recording) "■ Parar gravação" else "● Gravar macro"
		val names = McrStore.names(activity)
		if(names != shownNames)
		{
			shownNames = names
			rebuildMacros(names)
		}
	}

	private fun tick()
	{
		if(activity.isDestroyed || activity.isFinishing)
			return
		refresh()
		handler.postDelayed({ tick() }, 400)
	}
}
