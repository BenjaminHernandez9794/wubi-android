package com.wubi.ime.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/**
 * 9 键拼音键盘（UI 稿 v2 ①）。
 *
 * ```
 * ┌────┬──────┬──────┬──────┬──────┐
 * │左列│ 1分词│ 2ABC │ 3DEF │ 退格 │
 * │音节│ 4GHI │ 5JKL │ 6MNO │ 重输 │
 * │/标点│7PQRS│ 8TUV │9WXYZ │      │
 * ├────┴┬─────┴──────┴──┬───┤ 回车 │
 * │ 符号 │ 123 │  空格   │中 │      │
 * └──────┴─────┴─────────┴───┴──────┘
 * ```
 * 数字键上滑输入数字、空格上滑 0；退格长按连删、上滑清空；左列可上下拖动。
 */
class T9KeyboardView(context: Context) : View(context) {

    interface Listener {
        fun onT9Digit(d: Char)
        /** 退格、空格、回车、符号、中英等，以及上滑出来的数字（CHAR） */
        fun onKey(key: KeyDef)
        fun onBackspaceRepeat()
        fun onClearComposing()
        fun onT9Syllable(index: Int)
        fun onPunct(text: String)
        fun onLangLongPress()
    }

    var listener: Listener? = null
    var theme: KeyboardTheme = KeyboardTheme.of(context)
        set(v) { field = v; invalidate() }
    var vibrate = true
    var chinese = true
        set(v) { field = v; invalidate() }
    var enterLabel = ""
        set(v) { field = v; invalidate() }
    /** 组字时的音节栏；空表示不在组字，左列显示标点 */
    var syllables: List<String> = emptyList()
        set(v) { if (v != field) { field = v; listScroll = 0f }; invalidate() }
    var composing = false
        set(v) { field = v; invalidate() }

    private val dp = resources.displayMetrics.density
    private val gap = 6 * dp
    private val radius = 8 * dp
    private val swipeUp = 22 * dp

    private enum class Kind { DIGIT, BACKSPACE, RESET, ENTER, SYMBOLS, NUMBERS, SPACE, LANG }
    private class Key(val kind: Kind, val digit: Char, val label: String, val rect: RectF)
    private var keys: List<Key> = emptyList()
    private val listRect = RectF()
    private var itemH = 0f
    private var listScroll = 0f

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT; textSize = 10 * dp }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tmp = RectF()

    private val punct = listOf("，", "。", "？", "！", "…", "～", "、", "：", "；", "“”", "（）", "@")
    private val letters = mapOf(
        '1' to "分词", '2' to "ABC", '3' to "DEF", '4' to "GHI", '5' to "JKL",
        '6' to "MNO", '7' to "PQRS", '8' to "TUV", '9' to "WXYZ",
    )

    // 触摸状态（单指为主；第二根手指落下时先结算第一根）
    private var touchKey: Key? = null
    private var inList = false
    private var x0 = 0f
    private var y0 = 0f
    private var lastY = 0f
    private var swiped = false
    private var scrolled = false
    private var longFired = false
    private val uiHandler = Handler(Looper.getMainLooper())
    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (touchKey?.kind != Kind.BACKSPACE) return
            listener?.onBackspaceRepeat()
            uiHandler.postDelayed(this, 50)
        }
    }
    private val longPressRunnable = Runnable {
        if (touchKey?.kind == Kind.LANG) {
            longFired = true
            listener?.onLangLongPress()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), KeyboardView.boardHeight(dp))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layoutKeys()

    private fun layoutKeys() {
        if (width == 0) return
        val side = 4 * dp
        val vPad = 8 * dp
        val bottomH = 50 * dp
        val W = width - side * 2
        val leftW = W * 0.16f
        val rightW = W * 0.18f
        val midW = W - leftW - rightW - gap * 2
        val cellW = (midW - gap * 2) / 3
        val gridTop = vPad
        val gridBottom = height - vPad - bottomH - gap
        val cellH = (gridBottom - gridTop - gap * 2) / 3
        val out = ArrayList<Key>()
        val midLeft = side + leftW + gap
        for (r in 0..2) for (c in 0..2) {
            val d = ('1' + r * 3 + c)
            val x = midLeft + c * (cellW + gap)
            val y = gridTop + r * (cellH + gap)
            out += Key(Kind.DIGIT, d, letters[d] ?: "", RectF(x, y, x + cellW, y + cellH))
        }
        val rx = width - side - rightW
        out += Key(Kind.BACKSPACE, '0', "", RectF(rx, gridTop, rx + rightW, gridTop + cellH))
        out += Key(Kind.RESET, '0', "重输", RectF(rx, gridTop + cellH + gap, rx + rightW, gridTop + cellH * 2 + gap))
        out += Key(Kind.ENTER, '0', "", RectF(rx, gridTop + (cellH + gap) * 2, rx + rightW, height - vPad))
        // 底行：符号 · 123 · 空格 · 中/英
        val by = height - vPad - bottomH
        val bw = rx - gap - side
        val unit = (bw - gap * 3) / 6f
        var x = side
        fun add(kind: Kind, label: String, weight: Float) {
            val w = unit * weight
            out += Key(kind, '0', label, RectF(x, by, x + w, by + bottomH))
            x += w + gap
        }
        add(Kind.SYMBOLS, "符号", 1.1f)
        add(Kind.NUMBERS, "123", 1.1f)
        add(Kind.SPACE, "空格", 2.7f)
        add(Kind.LANG, "中", 1.1f)
        keys = out
        listRect.set(side, gridTop, side + leftW, gridBottom)
        itemH = (listRect.height() - gap * 3) / 4.5f
    }

    private fun listItems(): List<String> = if (composing) syllables else punct

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(theme.board)
        // 左列
        canvas.save()
        canvas.clipRect(listRect)
        val items = listItems()
        for ((i, s) in items.withIndex()) {
            val top = listRect.top + i * (itemH + gap) - listScroll
            if (top > listRect.bottom || top + itemH < listRect.top) continue
            tmp.set(listRect.left, top, listRect.right, top + itemH)
            val on = composing && i == 0
            keyPaint.color = when {
                on -> theme.mintSoft
                composing -> theme.key
                else -> theme.fnKey
            }
            canvas.drawRoundRect(tmp, radius, radius, keyPaint)
            textPaint.textSize = (if (composing) 14 else 16) * dp
            textPaint.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            textPaint.color = if (on) theme.mintDark else if (composing) theme.text else theme.subText
            canvas.drawText(s, tmp.centerX(), tmp.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        }
        canvas.restore()

        for (k in keys) {
            val r = k.rect
            val pressed = k === touchKey && !inList
            val bg = when (k.kind) {
                Kind.ENTER -> theme.mint
                Kind.DIGIT, Kind.SPACE -> if (pressed) theme.keyPressed else theme.key
                else -> if (pressed) theme.keyPressed else theme.fnKey
            }
            keyPaint.color = theme.keyShadow
            tmp.set(r.left, r.top + 1 * dp, r.right, r.bottom + 1 * dp)
            canvas.drawRoundRect(tmp, radius, radius, keyPaint)
            keyPaint.color = bg
            canvas.drawRoundRect(r, radius, radius, keyPaint)
            val icon = 24 * dp
            when (k.kind) {
                Kind.BACKSPACE -> Icons.backspace(canvas, iconPaint, r.centerX(), r.centerY(), icon, theme.subText)
                Kind.ENTER -> if (enterLabel.isEmpty()) Icons.enter(canvas, iconPaint, r.centerX(), r.centerY(), icon, theme.enterText)
                    else label(canvas, enterLabel, r, 15f, theme.enterText, false)
                Kind.DIGIT -> {
                    if (pressed && swiped) {
                        label(canvas, k.digit.toString(), r, 24f, theme.mintDark, true)
                    } else {
                        val text = if (k.digit == '1' && !composing) "，。" else if (k.digit == '1') "分词 '" else k.label
                        label(canvas, text, r, if (k.digit == '1') 15f else 17f, theme.text, false)
                        hintPaint.color = theme.muted
                        canvas.drawText(k.digit.toString(), r.right - 6 * dp, r.top + 13 * dp, hintPaint)
                    }
                }
                Kind.SPACE -> {
                    if (pressed && swiped) label(canvas, "0", r, 22f, theme.mintDark, true)
                    else {
                        label(canvas, "空格", r, 14f, theme.subText, false)
                        hintPaint.color = theme.muted
                        canvas.drawText("0", r.right - 8 * dp, r.top + 13 * dp, hintPaint)
                    }
                }
                Kind.LANG -> label(canvas, if (chinese) "中" else "英", r, 17f, if (chinese) theme.mintDark else theme.subText, true)
                else -> label(canvas, k.label, r, 14f, theme.subText, false)
            }
        }
    }

    private fun label(canvas: Canvas, s: String, r: RectF, size: Float, color: Int, bold: Boolean) {
        textPaint.textSize = size * dp
        textPaint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        textPaint.color = color
        canvas.drawText(s, r.centerX(), r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
    }

    private fun hit(x: Float, y: Float): Key? {
        keys.firstOrNull { it.rect.contains(x, y) }?.let { return it }
        return keys.minByOrNull {
            val dx = (it.rect.centerX() - x) / it.rect.width()
            val dy = (it.rect.centerY() - y) / it.rect.height()
            dx * dx + dy * dy
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (touchKey != null || inList) finishTouch(true)
                val i = e.actionIndex
                val x = e.getX(i)
                val y = e.getY(i)
                x0 = x; y0 = y; lastY = y
                swiped = false; scrolled = false; longFired = false
                if (listRect.contains(x, y)) {
                    inList = true
                } else {
                    val k = hit(x, y) ?: return true
                    touchKey = k
                    if (k.kind == Kind.BACKSPACE) {
                        listener?.onKey(KeyDef(KeyCode.BACKSPACE, ""))
                        uiHandler.postDelayed(repeatRunnable, 400)
                    }
                    if (k.kind == Kind.LANG) uiHandler.postDelayed(longPressRunnable, 450)
                }
                if (vibrate) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val y = e.getY(0)
                if (inList) {
                    if (!scrolled && kotlin.math.abs(y - y0) > 8 * dp) scrolled = true
                    if (scrolled) {
                        val max = maxOf(0f, listItems().size * (itemH + gap) - gap - listRect.height())
                        listScroll = (listScroll - (y - lastY)).coerceIn(0f, max)
                        invalidate()
                    }
                    lastY = y
                } else {
                    val k = touchKey ?: return true
                    val up = y0 - y > swipeUp
                    when (k.kind) {
                        Kind.BACKSPACE -> if (up) {
                            uiHandler.removeCallbacks(repeatRunnable)
                            if (!swiped) { swiped = true; listener?.onClearComposing() }
                        }
                        Kind.DIGIT, Kind.SPACE -> if (up != swiped) { swiped = up; invalidate() }
                        else -> Unit
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> finishTouch(false, e.getX(e.actionIndex), e.getY(e.actionIndex))
            MotionEvent.ACTION_CANCEL -> { uiHandler.removeCallbacksAndMessages(null); touchKey = null; inList = false; invalidate() }
        }
        return true
    }

    private fun finishTouch(cancelled: Boolean, x: Float = x0, y: Float = y0) {
        uiHandler.removeCallbacks(repeatRunnable)
        uiHandler.removeCallbacks(longPressRunnable)
        val l = listener
        if (inList) {
            inList = false
            if (!scrolled && l != null) {
                val idx = ((y0 - listRect.top + listScroll) / (itemH + gap)).toInt()
                val items = listItems()
                if (idx in items.indices) {
                    if (composing) l.onT9Syllable(idx) else l.onPunct(items[idx])
                }
            }
            invalidate()
            return
        }
        val k = touchKey ?: return
        touchKey = null
        invalidate()
        if (l == null || longFired) return
        when (k.kind) {
            Kind.DIGIT -> if (swiped) l.onKey(KeyDef(KeyCode.CHAR, k.digit.toString(), k.digit)) else l.onT9Digit(k.digit)
            Kind.SPACE -> if (swiped) l.onKey(KeyDef(KeyCode.CHAR, "0", '0')) else l.onKey(KeyDef(KeyCode.SPACE, ""))
            Kind.BACKSPACE -> Unit
            Kind.RESET -> l.onClearComposing()
            Kind.ENTER -> l.onKey(KeyDef(KeyCode.ENTER, ""))
            Kind.SYMBOLS, Kind.NUMBERS -> l.onKey(KeyDef(KeyCode.SYMBOLS, k.label))
            Kind.LANG -> l.onKey(KeyDef(KeyCode.LANG, ""))
        }
    }
}
