package com.metallic.chiaki.session

import android.os.Handler
import android.os.Looper
import com.metallic.chiaki.lib.ControllerState

/** MCR. PST - Fase 1: auto-clicker. Injeta um botão no estado do controle. */
class AutoClicker(private val onChange: () -> Unit)
{
	var button: UInt = ControllerState.BUTTON_CROSS
	var intervalMs: Long = 100   // tempo entre cliques (início a início)
	var pressMs: Long = 40       // tempo que o botão fica pressionado

	var enabled = false
		private set
	var mask: UInt = 0U
		private set

	private val handler = Handler(Looper.getMainLooper())

	private val pressRunnable = object : Runnable {
		override fun run() {
			if(!enabled) return
			mask = button; onChange()
			handler.postDelayed(releaseRunnable, pressMs)
			handler.postDelayed(this, maxOf(intervalMs, pressMs + 10))
		}
	}
	private val releaseRunnable = Runnable { mask = 0U; onChange() }

	fun toggle() = if(enabled) stop() else start()

	fun start() {
		if(enabled) return
		enabled = true
		handler.post(pressRunnable)
	}

	fun stop() {
		enabled = false
		handler.removeCallbacksAndMessages(null)
		mask = 0U
		onChange()
	}
}
