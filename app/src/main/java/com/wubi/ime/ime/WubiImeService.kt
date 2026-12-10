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
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.wubi.ime.engine.DictInstaller
import com.wubi.ime.engine.Handwriting
import com.wubi.ime.engine.InputMode
import com.wubi.ime.engine.Prefs
import com.wubi.ime.engine.WubiEngine
import com.wubi.ime.settings.SettingsActivity
import java.io.File

class WubiImeService : InputMethodService(), KeyboardView.Listener, CandidateBarView.Listener,
    T9KeyboardView.Listener, LayoutPickerView.Listener, HandwritingView.Listener {

    private var engine: WubiEngine? = null
    private lateinit var prefs: Prefs
    private var keyboard: KeyboardView? = null
    private var bar: CandidateBarView? = null
    private var t9View: T9KeyboardView? = null
    private var picker: LayoutPickerView? = null
    /** 引擎当前是否在 9 键模式 */
    private var t9On = false
    private var hwView: HandwritingView? = null
    /** 手写面板正在显示 */
    private var hwOn = false
    /** 手写候选：识别结果是简体，开了简入繁出时显示/上屏繁体，编码提示按简体查 */
    private class HwCand(val out: String, val simp: String)
    private var hwCands: List<HwCand> = emptyList()
    private var hwTried = false
    private var hwRec: Handwriting? = null
    /** 手写识别器（第一次用时打开；模型缺失返回 null） */
    private fun recognizer(): Handwriting? {
        if (!hwTried) {
            hwTried = true
            hwRec = try { Handwriting.open(assets) } catch (t: Throwable) { Log.e(TAG, "handwriting open failed", t); null }
        }
        return hwRec
    }

    private var chinese = true
    private var symbols = false
    /** 当前输入框不允许中文（密码、网址、邮箱等），强制英文且不学习 */
    private var forceAscii = false

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        try {
            val dir = DictInstaller.install(this)
            val e = WubiEngine()
            val err = e.load(dir.absolutePath)
            if (err != null) {
                Log.e(TAG, "engine load failed: $err")
                e.close()
            } else {
                e.openUserDict(File(filesDir, "user_dict.txt").absolutePath)
                e.setConfig(prefs.engineConfig())
                engine = e
            }
        } catch (t: Throwable) {
            Log.e(TAG, "engine init failed", t)
        }
    }

    override fun onDestroy() {
        hwRec?.close()
        hwRec = null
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
        val hw = HandwritingView(this).also { it.listener = this; it.theme = theme; it.visibility = View.GONE }
        hwView = hw
        bar = b
        keyboard = k
        t9View = t
        picker = p
        val board = FrameLayout(this).apply {
            addView(k, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            addView(t, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            addView(hw, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            addView(p, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(theme.board)
            // Android 15 起输入法窗口也是全面屏：给底部导航栏/手势条让出位置，
            // 否则系统的“收起键盘”按钮和手势条会压在最后一行按键上
            setOnApplyWindowInsetsListener { v, insets ->
                val bottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val t = WindowInsets.Type.navigationBars() or WindowInsets.Type.tappableElement() or
                        WindowInsets.Type.mandatorySystemGestures()
                    val nav = insets.getInsets(t).bottom
                    // 手势导航下系统报的导航栏只有手势条高度（约 24dp），但键盘弹出时系统还会在这一条里
                    // 画“收起键盘/切换输入法”两个按钮，实际占约 48dp。所以只要有导航栏，就至少让出 48dp。
                    if (nav > 0) maxOf(nav, (48 * resources.displayMetrics.density).toInt()) else 0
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

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        engine?.reset()
        engine?.resetPunctState()
        forceAscii = isAsciiField(attribute)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyConfig(info)
        val theme = KeyboardTheme.of(this)
        keyboard?.theme = theme
        bar?.theme = theme
        t9View?.theme = theme
        hwView?.theme = theme
        hwView?.vibrate = prefs.vibrate
        hwView?.enterLabel = enterLabel(info)
        hwView?.clearInk()
        hwCands = emptyList()
        picker?.theme = theme
        keyboard?.vibrate = prefs.vibrate
        t9View?.vibrate = prefs.vibrate
        picker?.visibility = View.GONE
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
        picker?.visibility = View.GONE
        hwView?.clearInk()
        hwCands = emptyList()
        engine?.reset()
        engine?.flushUserDict()
        refresh()
        super.onFinishInputView(finishingInput)
    }

    // ---- 键盘回调 ----

    override fun onKey(key: KeyDef) {
        val e = engine
        if (hwOn && hwKey(key)) { refresh(); return }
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
        engine?.let { if (it.composing) it.processKey(WubiEngine.Key.ESCAPE) }
        refresh()
    }

    override fun onMoveCursor(steps: Int) {
        val e = engine
        if (e != null && e.composing) return  // 组字时不移动光标
        val code = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(steps)) { sendDownUpKeyEvents(code) }
    }

    override fun onBackspaceRepeat() {
        if (hwOn && (hwCands.isNotEmpty() || hwView?.hasInk == true)) return  // 手写中不连删已上屏的文字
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
    }

    // ---- 候选栏回调 ----

    override fun onCandidate(index: Int) {
        if (hwOn && hwCands.isNotEmpty()) { commitHwCandidate(index); refresh(); return }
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
        hwCands = emptyList()
        hwView?.clearInk()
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
        hwView?.chinese = zh
        showBoard()
    }

    /** 按设置和当前状态决定显示 26 键还是 9 键，并同步引擎的 9 键开关 */
    private fun showBoard() {
        val useT9 = prefs.layout == com.wubi.ime.engine.KeyboardKind.T9 && isChinese() && !symbols
        val useHw = prefs.layout == com.wubi.ime.engine.KeyboardKind.HANDWRITING && isChinese() && !symbols &&
            recognizer() != null
        keyboard?.visibility = if (useT9 || useHw) View.GONE else View.VISIBLE
        t9View?.visibility = if (useT9) View.VISIBLE else View.GONE
        hwView?.visibility = if (useHw) View.VISIBLE else View.GONE
        if (!useHw && hwOn) { hwCands = emptyList(); hwView?.clearInk() }
        hwOn = useHw
        if (useT9 != t9On) {
            t9On = useT9
            engine?.setT9(useT9)
        }
    }

    // ---- 9 键回调 ----

    override fun onT9Digit(d: Char) {
        val e = engine
        val r = e?.t9Digit(d)
        if (r == null) commit(d.toString()) else commit(r)
        refresh()
    }

    override fun onT9Syllable(index: Int) {
        engine?.t9Pick(index)
        refresh()
    }

    override fun onPunct(text: String) {
        val e = engine
        if (e != null && e.composing) e.processKey(WubiEngine.Key.SPACE)?.let { commit(it) }
        commit(text)
        // 成对符号：光标放到中间
        if (text.length == 2 && text in setOf("“”", "（）", "《》", "「」")) sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
        refresh()
    }

    // ---- 手写 ----

    override fun onStrokes(strokes: List<FloatArray>, width: Int, height: Int) {
        val raw = if (strokes.isEmpty()) emptyList() else recognizer()?.recognize(strokes, width, height) ?: emptyList()
        val e = engine
        hwCands = raw.map { HwCand(e?.output(it) ?: it, it) }.distinctBy { it.out }
        refresh()
    }

    override fun onHwNextChar() {
        hwCands.firstOrNull()?.let { commit(it.out) }
        hwCands = emptyList()
        refresh()
    }

    /** 手写面板上有候选时，空格/回车/标点/退格先处理候选；返回 true 表示已处理 */
    private fun hwKey(key: KeyDef): Boolean {
        if (hwCands.isEmpty()) return false
        when (key.code) {
            KeyCode.SPACE -> { commitHwCandidate(0); return true }
            KeyCode.ENTER -> { commitHwCandidate(0); return true }
            KeyCode.BACKSPACE -> { hwCands = emptyList(); hwView?.clearInk(); return true }  // 取消这个字
            KeyCode.CHAR, KeyCode.SYMBOLS, KeyCode.LANG -> { commitHwCandidate(0); return false }  // 先上屏再照常处理
            else -> return false
        }
    }

    private fun commitHwCandidate(i: Int) {
        hwCands.getOrNull(i)?.let { commit(it.out) }
        hwCands = emptyList()
        hwView?.clearInk()
    }

    // ---- 键盘切换 ----

    override fun onLangLongPress() = showPicker()
    override fun onKeyboardClick() = showPicker()

    private fun showPicker() {
        val p = picker ?: return
        p.current = prefs.layout
        p.disabled = if (recognizer() == null) setOf(com.wubi.ime.engine.KeyboardKind.HANDWRITING) else emptySet()
        p.visibility = View.VISIBLE
    }

    override fun onPickLayout(kind: com.wubi.ime.engine.KeyboardKind) {
        val e = engine
        if (e != null && e.composing) commit(e.takeRawInput())
        prefs.layout = kind
        picker?.visibility = View.GONE
        if (!isChinese() && kind != com.wubi.ime.engine.KeyboardKind.QWERTY && !forceAscii) {
            chinese = true  // 选 9 键/手写就是要打中文
        }
        symbols = false
        keyboard?.rows = KeyboardLayouts.QWERTY
        applyLang()
        refresh()
    }

    override fun onPickerDismiss() {
        picker?.visibility = View.GONE
    }

    private fun refresh() {
        val e = engine
        val composing = e != null && e.composing
        var ctx = if (composing) e!!.context() else com.wubi.ime.engine.ComposeContext.EMPTY
        if (t9On && composing) ctx = ctx.copy(input = ctx.preedit)  // 候选栏左边显示拼音而不是数字
        if (hwOn && hwCands.isNotEmpty()) {
            val hint = prefs.engineConfig().pinyinWubiHint
            ctx = com.wubi.ime.engine.ComposeContext("", "", 0, 0, false, false, hwCands.map {
                com.wubi.ime.engine.Candidate(it.out, if (hint) e?.codeFor(it.simp).orEmpty() else "", com.wubi.ime.engine.CandidateSource.PINYIN)
            })
        }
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
