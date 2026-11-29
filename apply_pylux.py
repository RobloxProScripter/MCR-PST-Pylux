# MCR. PST para Pylux. Rode na raiz do repo Pylux: python apply_pylux.py
import sys, shutil, os, re, glob
here = os.path.dirname(os.path.abspath(__file__))
app = "android/app/"
src = app + "src/main/"
kt = src + "java/com/metallic/chiaki/"

def edit(path, fn):
    s = open(path, encoding="utf-8").read()
    n = fn(s)
    if n == s:
        sys.exit("PATCH FALHOU (nada mudou): " + path)
    open(path, "w", encoding="utf-8").write(n)

def need(s, old, new):
    if old not in s:
        sys.exit("TRECHO NAO ENCONTRADO:\n" + old)
    return s.replace(old, new, 1)

# 1) Arquivos novos
for f in ("AutoClicker.kt", "McrEngine.kt", "McrMenu.kt", "McrOverlay.kt"):
    shutil.copy(os.path.join(here, f), kt + "session/" + f)

# 2) StreamInput
def p_input(s):
    if "autoClicker" in s: sys.exit("ja aplicado")
    s = need(s, "	var controllerStateChangedCallback: ((ControllerState) -> Unit)? = null\n",
"""	var controllerStateChangedCallback: ((ControllerState) -> Unit)? = null

	// MCR. PST
	val autoClicker = AutoClicker { controllerStateUpdated() }
	val macros = MacroEngine { controllerStateUpdated() }
	private var autoClickerComboLatch = false
	init { McrStore.loadAuto(context, autoClicker) }

	private fun mcrToggle()
	{
		if(macros.playing)
		{
			macros.stop()
			android.widget.Toast.makeText(context, "Macro parada", android.widget.Toast.LENGTH_SHORT).show()
		}
		else
		{
			autoClicker.toggle()
			android.widget.Toast.makeText(context, if(autoClicker.enabled) "Auto-click ON" else "Auto-click OFF", android.widget.Toast.LENGTH_SHORT).show()
		}
	}
""")
    s = need(s, "		return controllerState or touchControllerState or capturedTouchpadControllerState\n",
"""		val mcrResult = controllerState or touchControllerState or capturedTouchpadControllerState
		macros.record(mcrResult)
		mcrResult.buttons = mcrResult.buttons or autoClicker.mask
		macros.applyTo(mcrResult)
		return mcrResult
""")
    s = need(s, """		when(event.keyCode)
		{
			KeyEvent.KEYCODE_BUTTON_L2 -> {""",
"""		// MCR. PST: Volume+ liga/desliga o auto-clicker (ou para a macro)
		if(event.keyCode == KeyEvent.KEYCODE_VOLUME_UP)
		{
			if(event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) mcrToggle()
			return true
		}

		when(event.keyCode)
		{
			KeyEvent.KEYCODE_BUTTON_L2 -> {""")
    s = need(s, """				else -> this
			}
		}

		processDpadTouch()
		controllerStateUpdated()
		return true
	}
""", """				else -> this
			}
		}

		// MCR. PST: L3+R3 juntos ligam/desligam o auto-clicker (controle fisico)
		val mcrBoth = ControllerState.BUTTON_L3 or ControllerState.BUTTON_R3
		val mcrComboDown = (keyControllerState.buttons and mcrBoth) == mcrBoth
		if(mcrComboDown && !autoClickerComboLatch) mcrToggle()
		autoClickerComboLatch = mcrComboDown

		processDpadTouch()
		controllerStateUpdated()
		return true
	}
""")
    s = need(s, """	fun release()
	{
""", """	fun release()
	{
		macros.stop()
		autoClicker.stop()
""")
    return s
edit(kt + "session/StreamInput.kt", p_input)

# 2b) StreamActivity: painel flutuante; Volume- minimiza/expande
def p_act(s):
    s = need(s,
"	override fun dispatchKeyEvent(event: KeyEvent) = viewModel.input.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)\n",
"""	private val mcrMenu by lazy { com.metallic.chiaki.session.McrMenu(this, viewModel.input) }
	private val mcrOverlay by lazy { com.metallic.chiaki.session.McrOverlay(this, viewModel.input, mcrMenu) }

	override fun dispatchKeyEvent(event: KeyEvent): Boolean
	{
		// MCR. PST: Volume- minimiza/expande o painel
		if(event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
		{
			if(event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) mcrOverlay.toggle()
			return true
		}
		return viewModel.input.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)
	}
""")
    s = need(s, "		setContentView(binding.root)\n",
"""		setContentView(binding.root)
		binding.root.post { mcrOverlay.attach() }
""")
    return s
edit(kt + "stream/StreamActivity.kt", p_act)

# 3) pacote paralelo: nao conflita com o Pylux da Play Store
edit(app + "build.gradle", lambda s: need(s,
    "        release {\n            minifyEnabled true",
    "        debug {\n            applicationIdSuffix \".mcr\"\n        }\n        release {\n            minifyEnabled true"))
edit(app + "build.gradle", lambda s: re.sub(
    r'abiFilters\s+"arm64-v8a"[^\n]*', 'abiFilters "arm64-v8a"', s, count=1) if 'abiFilters "arm64-v8a",' in s else s)
edit(src + "AndroidManifest.xml", lambda s: need(s,
    'android:authorities="com.pylux.stream.fileprovider"',
    'android:authorities="${applicationId}.fileprovider"'))
edit(kt + "common/LogManager.kt", lambda s: need(s,
    'val fileProviderAuthority = "com.pylux.stream.fileprovider"',
    'val fileProviderAuthority = com.pylux.stream.BuildConfig.APPLICATION_ID + ".fileprovider"'))
for f in glob.glob(src + "res/values*/strings.xml"):
    t = open(f, encoding="utf-8").read()
    n = re.sub(r'(<string name="app_name"[^>]*>)[^<]*(</string>)', r'\1MCR PST\2', t)
    if n != t: open(f, "w", encoding="utf-8").write(n)
print("ok")
