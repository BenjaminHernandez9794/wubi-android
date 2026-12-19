package com.wubi.ime.ime

import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.WindowInsets
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.content.SharedPreferences
import com.wubi.ime.engine.DictInstaller
import com.wubi.ime.engine.DictUpdater
import com.wubi.ime.engine.ClipboardHistory
import com.wubi.ime.engine.Predictor
import android.content.ClipboardManager
import com.wubi.ime.engine.InputMode
import com.wubi.ime.engine.Prefs
import com.wubi.ime.engine.WubiEngine
import com.wubi.ime.settings.SettingsActivity
import java.io.File

class WubiImeService : InputMethodService(), KeyboardView.Listener, CandidateBarView.Listener,
    T9KeyboardView.Listener, LayoutPickerView.Listener, ClipboardPanelView.Listener {

    private var engine: WubiEngine? = null
    private lateinit var prefs: Prefs
    private var keyboard: KeyboardView? = null
    private var bar: CandidateBarView? = null
    private var t9View: T9KeyboardView? = null
    private var picker: LayoutPickerView? = null
    private var clipPanel: ClipboardPanelView? = null

    // ---- 联想 ----
    private var predictor: Predictor? = null
    private var loadedDictDir: File? = null
    private var predictorBuilding = false
    /** 当前显示的联想词（空 = 不显示） */
    private var predictions: List<String> = emptyList()
    /** 连续上屏的上一段（学习用户习惯、拼上文）；退格、回车、移光标、换输入框后清掉 */
    private var lastCommit: String? = null
    private var predictContext = ""
    /** 上屏后光标停在哪；光标再移到别处就收起联想。-1 = 还没收到位置，-2 = 无 */
    private var predictAnchor = -2
    private var clipHistory: ClipboardHistory? = null
    private var clipManager: ClipboardManager? = null
    /** 系统剪贴板变化就记一条（本输入法是默认输入法时 Android 10+ 才允许读） */
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClipboard() }
    /** 引擎当前是否在 9 键模式 */
    private var t9On = false

    private var chinese = true
    private var symbols = false
    /** 当前输入框不允许中文（密码、网址、邮箱等），强制英文且不学习 */
    private var forceAscii = false

    /** 在线词库已换了新目录，等不组字时重新加载 */
    private var dictReloadPending = false
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.KEY_DICT_DIR) { dictReloadPending = true; maybeReloadDict() }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        prefs.sp.registerOnSharedPreferenceChangeListener(prefListener)
        try {
            val e = WubiEngine()
            // 先用在线词库（白霜拼音等），加载不了再用 APK 内置词库
            val online = DictUpdater.currentOnlineDir(this)
            var dir: File? = online
            var err: String? = if (online != null) e.load(online.absolutePath) else "no online dict"
            if (err != null) {
                if (online != null) Log.w(TAG, "online dict load failed: $err")
                dir = DictInstaller.install(this)
                err = e.load(dir.absolutePath)
            }
            if (err != null) {
                Log.e(TAG, "engine load failed: $err")
                e.close()
            } else {
                e.openUserDict(File(filesDir, "user_dict.txt").absolutePath)
                e.setConfig(prefs.engineConfig())
                engine = e
                loadedDictDir = dir
                buildPredictor()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "engine init failed", t)
        }
        try {
            clipHistory = ClipboardHistory(this)
            clipManager = getSystemService(ClipboardManager::class.java)?.also { it.addPrimaryClipChangedListener(clipListener) }
        } catch (t: Throwable) { Log.w(TAG, "clipboard init failed", t) }
        try { DictUpdater.schedule(this) } catch (t: Throwable) { Log.w(TAG, "schedule dict update failed", t) }
    }

    /** 词库热替换：不在组字时换上新目录；Engine::Load 先验证再替换，失败保留原词库 */
    private fun maybeReloadDict() {
        val e = engine ?: return
        if (!dictReloadPending || e.composing) return
        val dir = DictUpdater.currentOnlineDir(this) ?: return
        dictReloadPending = false
        e.load(dir.absolutePath)?.let { Log.w(TAG, "online dict reload failed: $it") }
            ?: run {
                applyConfig(currentInputEditorInfo)
                Log.i(TAG, "online dict reloaded: ${dir.name}")
                loadedDictDir = dir
                buildPredictor()
            }
    }

    override fun onDestroy() {
        prefs.sp.unregisterOnSharedPreferenceChangeListener(prefListener)
        clipManager?.removePrimaryClipChangedListener(clipListener)
        predictor?.close()
        predictor = null
        engine?.close()
        engine = null
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val theme = KeyboardTheme.of(this)
        val b = CandidateBarView(this).also { it.listener = this; it.theme = theme }
        val k = KeyboardView(this).also { it.listener = this; it.theme = theme }
        val t = T9KeyboardView(this).also { it.listener = this; it.theme = theme; it.visibility = View.GONE }
        val p = LayoutPickerView(this).also { it.listener = this; it.theme = theme; it.visibility = View.GONE }
        val cp = ClipboardPanelView(this).also { it.listener = this; it.theme = theme; it.visibility = View.GONE }
        clipPanel = cp
        bar = b
        keyboard = k
        t9View = t
        picker = p
        val board = FrameLayout(this).apply {
            addView(k, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            addView(t, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            addView(p, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(cp, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(theme.board)
            // Android 15 起输入法窗口也是全面屏：给底部导航栏/手势条让出位置，
            // 否则系统的“收起键盘”按钮和手势条会压在最后一行按键上
            setOnApplyWindowInsetsListener { v, insets ->
                val bottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    var t = WindowInsets.Type.navigationBars() or WindowInsets.Type.tappableElement() or
                        WindowInsets.Type.mandatorySystemGestures()
                    // Android 15 起系统的“收起键盘/切换输入法”按钮条算 captionBar
                    if (Build.VERSION.SDK_INT >= 35) t = t or WindowInsets.Type.captionBar()
                    val nav = insets.getInsets(t).bottom
                    val navBarHidden = Build.VERSION.SDK_INT >= 35 && hideImeNavBar &&
                        !insets.isVisible(WindowInsets.Type.captionBar())
                    // 手势导航下系统报的导航栏只有手势条高度（约 24dp），但键盘弹出时系统还会在这一条里
                    // 画“收起键盘/切换输入法”两个按钮，实际占约 48dp。所以只要有导航栏，就至少让出 48dp；
                    // 按钮条已隐藏时只留手势条的高度。
                    if (nav > 0 && !navBarHidden) maxOf(nav, (48 * resources.displayMetrics.density).toInt()) else nav
                } else {
                    @Suppress("DEPRECATION") insets.systemWindowInsetBottom
                }
                v.setPadding(0, 0, 0, bottom)
                insets
            }
            addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(board, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }

    /** 系统导航栏里的输入法按钮条（收起键盘 + 切换输入法）是否已请求隐藏 */
    private var hideImeNavBar = false

    /**
     * 只启用了本输入法时，“切换输入法”不会出现、“收起键盘”和工具栏的「收起」重复，
     * 所以请求系统隐藏这条按钮条，省出底部留白（Android 15+ 才支持；部分厂商系统可能不理会）。
     * 启用了多个输入法时保留，方便切换。
     */
    private fun updateImeNavBar() {
        if (Build.VERSION.SDK_INT < 35) return
        val only = try {
            getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.size == 1
        } catch (t: Throwable) { false }
        val decor = window?.window?.decorView ?: return
        val c = decor.windowInsetsController ?: return
        hideImeNavBar = only
        if (only) c.hide(WindowInsets.Type.captionBar()) else c.show(WindowInsets.Type.captionBar())
        decor.requestApplyInsets()
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        engine?.reset()
        engine?.resetPunctState()
        forceAscii = isAsciiField(attribute)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        maybeReloadDict()
        updateImeNavBar()
        applyConfig(info)
        val theme = KeyboardTheme.of(this)
        keyboard?.theme = theme
        bar?.theme = theme
        t9View?.theme = theme
        picker?.theme = theme
        clipPanel?.theme = theme
        bar?.settingsBadge = prefs.updateAvailable.let { it.isNotEmpty() && it != com.wubi.ime.BuildConfig.VERSION_NAME }
        keyboard?.vibrate = prefs.vibrate
        t9View?.vibrate = prefs.vibrate
        picker?.visibility = View.GONE
        clipPanel?.visibility = View.GONE
        captureClipboard()  // 输入法没在跑时复制的内容，弹出键盘时补记
        clearPrediction(breakChain = true)
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        symbols = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME
        keyboard?.rows = if (symbols) KeyboardLayouts.SYMBOLS else KeyboardLayouts.QWERTY
        keyboard?.shift = KeyboardView.ShiftState.OFF
        keyboard?.enterLabel = enterLabel(info)
        t9View?.enterLabel = enterLabel(info)
        t9On = false  // setConfig 已 Reset；showBoard 按需重新打开
        applyLang()
        refresh()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        clearPrediction(breakChain = true)
        predictor?.save()
        picker?.visibility = View.GONE
        clipPanel?.visibility = View.GONE
        engine?.reset()
        engine?.flushUserDict()
        refresh()
        super.onFinishInputView(finishingInput)
    }

    // ---- 键盘回调 ----

    override fun onKey(key: KeyDef) {
        val e = engine
        clearPrediction(breakChain = key.code == KeyCode.BACKSPACE || key.code == KeyCode.ENTER || key.code == KeyCode.LANG)
        when (key.code) {
            KeyCode.CHAR -> typeChar(applyShift(key.ch))
            KeyCode.SPACE -> {
                if (e != null && isChinese()) {
                    val r = e.processKey(WubiEngine.Key.SPACE)
                    if (r == null) commit(" ") else commit(r)
                } else commit(" ")
            }
            KeyCode.ENTER -> {
                val r = if (e != null && isChinese() && e.composing) e.processKey(WubiEngine.Key.ENTER) else null
                if (r != null) commit(r) else sendEnter()
            }
            KeyCode.BACKSPACE -> backspace()
            KeyCode.SHIFT -> keyboard?.let {
                it.shift = when (it.shift) {
                    KeyboardView.ShiftState.OFF -> KeyboardView.ShiftState.ONCE
                    KeyboardView.ShiftState.ONCE -> KeyboardView.ShiftState.LOCKED
                    KeyboardView.ShiftState.LOCKED -> KeyboardView.ShiftState.OFF
                }
            }
            KeyCode.SYMBOLS -> {
                if (e != null && e.composing) e.processKey(WubiEngine.Key.SPACE)?.let { commit(it) }
                symbols = true
                keyboard?.rows = KeyboardLayouts.SYMBOLS
                showBoard()
            }
            KeyCode.LETTERS -> { symbols = false; keyboard?.rows = KeyboardLayouts.QWERTY; showBoard() }
            KeyCode.LANG -> {
                if (forceAscii) return
                // 切英文时把未上屏的编码原样上屏（与 Windows 版 Shift 一致）
                if (chinese && e != null && e.composing) commit(e.takeRawInput())
                chinese = !chinese
                applyLang()
            }
        }
        refresh()
    }

    override fun onClearComposing() {
        clearPrediction(breakChain = true)
        engine?.let { if (it.composing) it.processKey(WubiEngine.Key.ESCAPE) }
        refresh()
    }

    override fun onMoveCursor(steps: Int) {
        clearPrediction(breakChain = true)
        val e = engine
        if (e != null && e.composing) return  // 组字时不移动光标
        val code = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(steps)) { sendDownUpKeyEvents(code) }
    }

    override fun onBackspaceRepeat() {
        clearPrediction(breakChain = true)
        backspace()
        refresh()
    }

    private fun typeChar(c: Char) {
        val e = engine
        if (e == null || !isChinese()) { commit(c.toString()); return }
        // 软键盘符号层的数字：组字时先上屏首选，避免被当成选词序号
        if (c in '0'..'9' && e.composing) e.processKey(WubiEngine.Key.SPACE)?.let { commit(it) }
        val r = e.processChar(c)
        if (r == null) {
            commit(c.toString())
            e.notePassthrough(c)
        } else if (r.isNotEmpty()) commit(r)
    }

    private fun applyShift(c: Char): Char {
        val k = keyboard ?: return c
        if (c !in 'a'..'z' || k.shift == KeyboardView.ShiftState.OFF) return c
        if (k.shift == KeyboardView.ShiftState.ONCE) k.shift = KeyboardView.ShiftState.OFF
        // 中文状态下大写字母直接上屏，不进组字
        engine?.let { if (it.composing && isChinese()) it.processKey(WubiEngine.Key.SPACE)?.let { s -> commit(s) } }
        return c.uppercaseChar()
    }

    private fun backspace() {
        val e = engine
        if (e != null && e.composing) {
            e.processKey(WubiEngine.Key.BACKSPACE)?.let { if (it.isNotEmpty()) commit(it) }
            return
        }
        val ic = currentInputConnection ?: return
        val sel = ic.getSelectedText(0)
        if (!sel.isNullOrEmpty()) ic.commitText("", 1)
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun sendEnter() {
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val multiLine = ((info?.inputType ?: 0) and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        if (!noEnterAction && !multiLine && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            currentInputConnection?.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    private fun commit(text: String) {
        if (text.isEmpty()) return
        currentInputConnection?.commitText(text, 1)
        afterCommit(text)
    }

    // ---- 联想 ----

    /** 在后台线程建联想索引（拼音词库几十万条），建好再交给主线程 */
    private fun buildPredictor() {
        val bin = File(loadedDictDir ?: return, "pinyin.bin")
        if (!bin.isFile) return
        predictor?.save()  // 新的会重新读用户习惯文件
        val userPath = File(filesDir, "predict_user.txt").absolutePath
        val main = android.os.Handler(mainLooper)
        Thread({
            val p = try { Predictor() } catch (t: Throwable) { Log.w(TAG, "predictor init failed", t); return@Thread }
            val err = p.build(bin.absolutePath, userPath)
            main.post {
                if (err != null) { Log.w(TAG, "predictor build failed: $err"); p.close(); return@post }
                predictor?.close()
                predictor = p
            }
        }, "wubi-predictor").start()
    }

    private fun predictionAllowed(): Boolean =
        prefs.prediction && isChinese() && !isPasswordField(currentInputEditorInfo)

    /** 每次上屏后：记下用户的连续输入，算新的联想词 */
    private fun afterCommit(text: String) {
        val p = predictor
        val prev = lastCommit
        val chained = prev != null
        if (p != null && chained && isChinese() && prefs.prediction) p.learnPair(prev!!, text)
        lastCommit = text
        predictContext = (if (chained) predictContext + text else text).takeLast(8)
        predictions = if (p != null && predictionAllowed()) {
            val e = engine
            p.predict(predictContext).let { list -> if (e != null && prefs.traditional) list.map { e.output(it) }.distinct() else list }
        } else emptyList()
        predictAnchor = if (predictions.isEmpty()) -2 else -1
    }

    /** 收起联想；breakChain = 打断“连续输入”（退格、回车、移光标等） */
    private fun clearPrediction(breakChain: Boolean = false) {
        predictions = emptyList()
        predictAnchor = -2
        if (breakChain) { lastCommit = null; predictContext = "" }
    }

    override fun onPrediction(index: Int) {
        val t = predictions.getOrNull(index) ?: return
        commit(t)
        refresh()
    }

    override fun onPredictionClose() {
        clearPrediction()
        refresh()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
                                   candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        when {
            predictAnchor == -1 -> predictAnchor = newSelEnd
            predictAnchor >= 0 && (newSelStart != predictAnchor || newSelEnd != predictAnchor) -> {
                // 用户点到了别处：联想不再对得上
                clearPrediction(breakChain = true)
                refresh()
            }
        }
    }

    // ---- 候选栏回调 ----

    override fun onCandidate(index: Int) {
        engine?.selectOnPage(index)?.let { commit(it) }
        refresh()
    }

    override fun onPage(next: Boolean) {
        engine?.processKey(if (next) WubiEngine.Key.PAGE_DOWN else WubiEngine.Key.PAGE_UP)
        refresh()
    }

    override fun onModeClick() {
        prefs.mode = when (prefs.mode) {
            InputMode.MIXED -> InputMode.WUBI
            InputMode.WUBI -> InputMode.PINYIN
            InputMode.PINYIN -> InputMode.MIXED
        }
        applyConfig(currentInputEditorInfo)
        t9On = false
        applyLang()
        refresh()
    }

    /** 简入繁出开关（工具栏「简体/繁体」），设置页里也有同一个开关 */
    override fun onTraditionalClick() {
        if (engine?.traditionalAvailable != true) return
        prefs.traditional = !prefs.traditional
        applyConfig(currentInputEditorInfo)
        t9On = false
        applyLang()
        refresh()
    }

    /** 把设置写进引擎（会 Reset 组字状态）；密码等字段不造词不调频 */
    private fun applyConfig(info: EditorInfo?) {
        engine?.setConfig(prefs.engineConfig().let {
            if (info != null && noLearning(info)) it.copy(learnWords = false, adaptivePinyin = false, adaptiveWubi = false) else it
        })
        bar?.traditional = if (engine?.traditionalAvailable == true) prefs.traditional else null
    }

    override fun onSettingsClick() {
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onHideClick() = requestHideSelf(0)

    // ---- 实体键盘（v0.1：字母、空格、回车、退格交给引擎；完整规则在 v0.3）----

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val e = engine
        if (predictions.isNotEmpty()) { clearPrediction(); refresh() }
        if (e == null || !isChinese() || event.isCtrlPressed || event.isAltPressed) return super.onKeyDown(keyCode, event)
        // 接了实体键盘还在 9 键：打字母时切回 26 键逻辑（引擎关掉 9 键）
        if (t9On && charOf(event)?.let { it in 'a'..'z' } == true) {
            if (e.composing) commit(e.takeRawInput())
            t9On = false
            e.setT9(false)
            keyboard?.visibility = View.VISIBLE
            t9View?.visibility = View.GONE
        }
        val r: String? = when (keyCode) {
            KeyEvent.KEYCODE_SPACE -> if (e.composing) e.processKey(WubiEngine.Key.SPACE) else null
            KeyEvent.KEYCODE_ENTER -> if (e.composing) e.processKey(WubiEngine.Key.ENTER) else null
            KeyEvent.KEYCODE_DEL -> if (e.composing) e.processKey(WubiEngine.Key.BACKSPACE) else null
            KeyEvent.KEYCODE_ESCAPE -> if (e.composing) e.processKey(WubiEngine.Key.ESCAPE) else null
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_EQUALS ->
                if (e.composing) e.processKey(WubiEngine.Key.PAGE_DOWN) else charOf(event)?.let { e.processChar(it) }
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_MINUS ->
                if (e.composing) e.processKey(WubiEngine.Key.PAGE_UP) else charOf(event)?.let { e.processChar(it) }
            else -> charOf(event)?.let { e.processChar(it) }
        }
        if (r == null) return super.onKeyDown(keyCode, event)
        commit(r)
        refresh()
        return true
    }

    private fun charOf(event: KeyEvent): Char? {
        val u = event.unicodeChar
        return if (u in 0x21..0x7E) u.toChar() else null
    }

    // ---- 状态 ----

    private fun isChinese() = chinese && !forceAscii

    private fun applyLang() {
        val zh = isChinese()
        engine?.setAsciiMode(!zh)
        keyboard?.chinese = zh
        val mode = modeName(prefs.mode)
        keyboard?.spaceLabel = if (zh) mode else "English"
        bar?.modeLabel = mode
        t9View?.chinese = zh
        showBoard()
    }

    /** 按设置和当前状态决定显示 26 键还是 9 键，并同步引擎的 9 键开关 */
    private fun showBoard() {
        val useT9 = prefs.layout == com.wubi.ime.engine.KeyboardKind.T9 && isChinese() && !symbols
        keyboard?.visibility = if (useT9) View.GONE else View.VISIBLE
        t9View?.visibility = if (useT9) View.VISIBLE else View.GONE
        if (useT9 != t9On) {
            t9On = useT9
            engine?.setT9(useT9)
        }
    }

    // ---- 9 键回调 ----

    override fun onT9Digit(d: Char) {
        clearPrediction()
        val e = engine
        val r = e?.t9Digit(d)
        if (r == null) commit(d.toString()) else commit(r)
        refresh()
    }

    override fun onT9Syllable(index: Int) {
        clearPrediction()
        engine?.t9Pick(index)
        refresh()
    }

    override fun onPunct(text: String) {
        clearPrediction()
        val e = engine
        if (e != null && e.composing) e.processKey(WubiEngine.Key.SPACE)?.let { commit(it) }
        commit(text)
        // 成对符号：光标放到中间
        if (text.length == 2 && text in setOf("“”", "（）", "《》", "「」")) sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
        refresh()
    }

    // ---- 键盘切换 ----

    override fun onLangLongPress() = showPicker()
    override fun onKeyboardClick() = showPicker()

    private fun showPicker() {
        val p = picker ?: return
        p.current = prefs.layout
        p.visibility = View.VISIBLE
    }

    override fun onPickLayout(kind: com.wubi.ime.engine.KeyboardKind) {
        val e = engine
        if (e != null && e.composing) commit(e.takeRawInput())
        prefs.layout = kind
        picker?.visibility = View.GONE
        if (!isChinese() && kind != com.wubi.ime.engine.KeyboardKind.QWERTY && !forceAscii) {
            chinese = true  // 选 9 键就是要打中文
        }
        symbols = false
        keyboard?.rows = KeyboardLayouts.QWERTY
        applyLang()
        refresh()
    }

    override fun onPickerDismiss() {
        picker?.visibility = View.GONE
    }

    // ---- 剪贴板历史 ----

    private fun captureClipboard() {
        if (!prefs.clipboardHistory) return
        val h = clipHistory ?: return
        val cm = clipManager ?: return
        // 密码框里复制的不记
        if (isPasswordField(currentInputEditorInfo)) return
        val text = ClipboardHistory.currentText(this, cm) ?: return
        if (h.add(text) && clipPanel?.visibility == View.VISIBLE) clipPanel?.entries = h.entries
    }

    override fun onClipboardClick() {
        val cp = clipPanel ?: return
        picker?.visibility = View.GONE
        captureClipboard()
        cp.recording = prefs.clipboardHistory
        cp.entries = clipHistory?.entries ?: emptyList()
        cp.visibility = View.VISIBLE
    }

    override fun onClipPaste(text: String) {
        val e = engine
        if (e != null && e.composing) commit(e.takeRawInput())
        currentInputConnection?.commitText(text, 1)
        clearPrediction(breakChain = true)
        clipPanel?.visibility = View.GONE
        refresh()
    }

    override fun onClipDelete(e: ClipboardHistory.Entry) {
        clipHistory?.remove(e)
        clipPanel?.entries = clipHistory?.entries ?: emptyList()
    }

    override fun onClipTogglePin(e: ClipboardHistory.Entry) {
        clipHistory?.togglePin(e)
        clipPanel?.entries = clipHistory?.entries ?: emptyList()
    }

    override fun onClipClear() {
        clipHistory?.clearUnpinned()
        clipPanel?.entries = clipHistory?.entries ?: emptyList()
    }

    override fun onClipClose() {
        clipPanel?.visibility = View.GONE
    }

    private fun refresh() {
        val e = engine
        val composing = e != null && e.composing
        var ctx = if (composing) e!!.context() else com.wubi.ime.engine.ComposeContext.EMPTY
        if (t9On && composing) ctx = ctx.copy(input = ctx.preedit)  // 候选栏左边显示拼音而不是数字
        val predicting = !composing && predictions.isNotEmpty()
        if (predicting) {
            ctx = com.wubi.ime.engine.ComposeContext("", "", 0, -1, false, false,
                predictions.map { com.wubi.ime.engine.Candidate(it, "", com.wubi.ime.engine.CandidateSource.PINYIN) })
        }
        bar?.predicting = predicting
        bar?.ctx = ctx
        t9View?.let {
            it.composing = t9On && composing
            it.syllables = if (t9On && composing) e!!.t9Syllables() else emptyList()
        }
    }

    private fun modeName(m: InputMode) = when (m) {
        InputMode.MIXED -> "五笔拼音"
        InputMode.WUBI -> "纯五笔"
        InputMode.PINYIN -> "拼音"
    }

    private fun enterLabel(info: EditorInfo): String {
        if ((info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return ""
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> "搜索"
            EditorInfo.IME_ACTION_SEND -> "发送"
            EditorInfo.IME_ACTION_GO -> "前往"
            EditorInfo.IME_ACTION_NEXT -> "下一项"
            EditorInfo.IME_ACTION_DONE -> "完成"
            else -> ""
        }
    }

    private fun isPasswordField(info: EditorInfo?): Boolean {
        info ?: return false
        if (info.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_NUMBER)
            return info.inputType and InputType.TYPE_MASK_VARIATION == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        val v = info.inputType and InputType.TYPE_MASK_VARIATION
        return v == InputType.TYPE_TEXT_VARIATION_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
    }

    private fun isAsciiField(info: EditorInfo): Boolean {
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        if (cls != InputType.TYPE_CLASS_TEXT) return cls != InputType.TYPE_NULL
        val v = info.inputType and InputType.TYPE_MASK_VARIATION
        return v == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            v == InputType.TYPE_TEXT_VARIATION_URI ||
            v == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            v == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
    }

    private fun noLearning(info: EditorInfo): Boolean {
        if ((info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return true
        val v = info.inputType and InputType.TYPE_MASK_VARIATION
        return (info.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT &&
            (v == InputType.TYPE_TEXT_VARIATION_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
    }

    private companion object { const val TAG = "WubiIme" }
}
