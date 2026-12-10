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
 * 自绘全键盘：一个 View 画所有键，不建子 View，按下到回调只做一次命中测试。
 * 支持多指（新手指按下时先触发上一个手指的键，快打不丢键）和退格长按连删。
 */
class KeyboardView(context: Context) : View(context) {

    interface Listener {
        fun onKey(key: KeyDef)
        fun onBackspaceRepeat()
        /** 退格上滑：清空组字 */
        fun onClearComposing()
        /** 空格左右滑：移动光标，steps 负数向左 */
        fun onMoveCursor(steps: Int)
        /** 长按中/英：弹出键盘切换 */
        fun onLangLongPress()
    }

    companion object {
        /** 键盘区高度（4 行 26 键的高度）；9 键、手写面板用同一高度，切换时不跳动 */
        fun boardHeight(dp: Float): Int = (4 * 50 * dp + 3 * 6 * dp * 0.6f + 8 * dp * 2).toInt()
    }

    var listener: Listener? = null
    var theme: KeyboardTheme = KeyboardTheme.of(context)
        set(v) { field = v; invalidate() }
    var vibrate = true

    var rows: List<KeyRow> = KeyboardLayouts.QWERTY
        set(v) { field = v; layoutKeys(); invalidate() }

    enum class ShiftState { OFF, ONCE, LOCKED }
    var shift = ShiftState.OFF
        set(v) { field = v; invalidate() }
    var chinese = true
        set(v) { field = v; invalidate() }
    var spaceLabel = "五笔"
        set(v) { field = v; invalidate() }
    /** 回车键文字（搜索/发送…），空串画回车图标 */
    var enterLabel = ""
        set(v) { field = v; invalidate() }

    private val dp = resources.displayMetrics.density
    private val rowHeight = 50 * dp
    private val gap = 6 * dp
    private val vPad = 8 * dp
    private val radius = 7 * dp

    private class PlacedKey(val def: KeyDef, val rect: RectF)
    private var placed: List<PlacedKey> = emptyList()

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT; textSize = 10 * dp }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val swipeUp = 22 * dp          // 上滑多少触发上档字符
    private val cursorStep = 14 * dp       // 空格每滑多少移动一格光标
    private val tmp = RectF()

    /** 一根手指的按键状态 */
    private class Touch(val pk: PlacedKey, val x0: Float, val y0: Float) {
        var swiped = false        // 已上滑到上档字符
        var cursorX = x0          // 空格滑动光标的上次结算位置
        var movedCursor = false
        var longFired = false     // 长按已触发（松手不再当点按）
    }
    private var longTouch: Touch? = null
    private val longPressRunnable = Runnable {
        val t = longTouch ?: return@Runnable
        if (t.pk.def.code == KeyCode.LANG && down.containsValue(t)) {
            t.longFired = true
            listener?.onLangLongPress()
        }
    }
    /** pointerId -> 按下的键 */
    private val down = HashMap<Int, Touch>()
    private val repeatHandler = Handler(Looper.getMainLooper())
    private var repeating: PlacedKey? = null
    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (repeating == null) return
            listener?.onBackspaceRepeat()
            repeatHandler.postDelayed(this, 50)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (rows.size * rowHeight + (rows.size - 1) * gap * 0.6f + vPad * 2).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layoutKeys()

    private fun layoutKeys() {
        if (width == 0) return
        val side = 4 * dp
        val out = ArrayList<PlacedKey>()
        // 以第一行为基准算单位键宽，其他行按比例撑满，带 padding 的行保持单位键宽居中
        val first = rows.first()
        val unit = (width - side * 2 - gap * (first.keys.size - 1)) /
            (first.keys.sumOf { it.weight.toDouble() }.toFloat() + first.padding * 2)
        var top = vPad
        for (row in rows) {
            val totalW = row.keys.sumOf { it.weight.toDouble() }.toFloat() * unit + gap * (row.keys.size - 1)
            // 每行撑满宽度：权重和不足最长行时按比例放大，字母第二行保留半键缩进
            val avail = width - side * 2 - row.padding * unit * 2
            val scale = if (row.padding > 0f) 1f else avail / totalW
            var left = side + row.padding * unit + if (row.padding > 0f) (avail - totalW) / 2 else 0f
            for (k in row.keys) {
                val w = k.weight * unit * scale
                out += PlacedKey(k, RectF(left, top, left + w, top + rowHeight))
                left += w + gap * scale
            }
            top += rowHeight + gap * 0.6f
        }
        placed = out
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(theme.board)
        val pressed = down.values.map { it.pk }.toSet()
        for (pk in placed) {
            val k = pk.def
            val r = pk.rect
            val isEnter = k.code == KeyCode.ENTER
            val isOn = pk in pressed
            val active = (k.code == KeyCode.SHIFT && shift != ShiftState.OFF)
            val bg = when {
                isEnter -> theme.mint
                isOn -> theme.keyPressed
                active -> theme.mintSoft
                k.fn -> theme.fnKey
                else -> theme.key
            }
            keyPaint.color = theme.keyShadow
            tmp.set(r.left, r.top + 1 * dp, r.right, r.bottom + 1 * dp)
            canvas.drawRoundRect(tmp, radius, radius, keyPaint)
            keyPaint.color = bg
            canvas.drawRoundRect(r, radius, radius, keyPaint)

            val iconSize = 24 * dp
            when (k.code) {
                KeyCode.SHIFT -> Icons.shift(canvas, iconPaint, r.centerX(), r.centerY(), iconSize,
                    if (active) theme.mintDark else theme.subText, shift == ShiftState.ONCE, shift == ShiftState.LOCKED)
                KeyCode.BACKSPACE -> Icons.backspace(canvas, iconPaint, r.centerX(), r.centerY(), iconSize, theme.subText)
                KeyCode.ENTER -> if (enterLabel.isEmpty()) {
                    Icons.enter(canvas, iconPaint, r.centerX(), r.centerY(), iconSize, theme.enterText)
                } else drawLabel(canvas, k, r, enterLabel, theme.enterText)
                else -> {
                    val swiped = down.values.any { it.pk === pk && it.swiped }
                    val label = if (swiped) displayUp(k.up) else labelFor(k)
                    val color = when {
                        swiped -> theme.mintDark
                        active || (k.code == KeyCode.LANG && chinese) -> theme.mintDark
                        k.fn || k.code == KeyCode.SPACE -> theme.subText
                        else -> theme.text
                    }
                    drawLabel(canvas, k, r, label, color)
                    if (k.up != '\u0000' && !swiped) {
                        hintPaint.color = theme.muted
                        canvas.drawText(displayUp(k.up), r.right - 4 * dp, r.top + 12 * dp, hintPaint)
                    }
                }
            }
        }
    }

    private fun drawLabel(canvas: Canvas, k: KeyDef, r: RectF, label: String, color: Int) {
        val big = k.code == KeyCode.CHAR && label.length == 1 && !k.fn
        textPaint.textSize = (if (big) 21 else 15) * dp
        textPaint.typeface = if (k.code == KeyCode.LANG) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        textPaint.color = color
        val y = r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
        canvas.drawText(label, r.centerX(), y, textPaint)
    }

    /** 上档字符在键面上的显示：中文状态显示转换后的中文标点 */
    private fun displayUp(c: Char): String {
        if (!chinese) return c.toString()
        return when (c) {
            '\\' -> "、"; '^' -> "…"; '(' -> "（"; ')' -> "）"; '!' -> "！"; '?' -> "？"
            ':' -> "："; ';' -> "；"; '"' -> "“"; '\'' -> "‘"; '$' -> "￥"; '_' -> "—"
            else -> c.toString()
        }
    }

    private fun labelFor(k: KeyDef): String = when (k.code) {
        KeyCode.CHAR -> if (k.ch in 'a'..'z' && shift != ShiftState.OFF) k.label.uppercase() else k.label
        KeyCode.LANG -> if (chinese) "中" else "英"
        KeyCode.SPACE -> spaceLabel
        else -> k.label
    }

    private fun hit(x: Float, y: Float): PlacedKey? {
        placed.firstOrNull { it.rect.contains(x, y) }?.let { return it }
        // 键缝里的触点归最近的键
        return placed.minByOrNull {
            val dx = (it.rect.centerX() - x) / it.rect.width()
            val dy = (it.rect.centerY() - y) / it.rect.height()
            dx * dx + dy * dy
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // 多指快打：新手指落下时，先把其他还按着的普通键触发掉（退格、正在滑动的键除外）
                for ((id, t) in down.entries.toList()) {
                    if (t.pk.def.code != KeyCode.BACKSPACE && !t.swiped && !t.movedCursor && !t.longFired) { fire(t); down.remove(id) }
                }
                val i = e.actionIndex
                val pk = hit(e.getX(i), e.getY(i)) ?: return true
                val touch = Touch(pk, e.getX(i), e.getY(i))
                down[e.getPointerId(i)] = touch
                if (pk.def.code == KeyCode.LANG) {
                    longTouch = touch
                    repeatHandler.postDelayed(longPressRunnable, 450)
                }
                if (vibrate) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (pk.def.code == KeyCode.BACKSPACE) {
                    listener?.onKey(pk.def)
                    repeating = pk
                    repeatHandler.postDelayed(repeatRunnable, 400)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val t = down[e.getPointerId(i)] ?: continue
                    onMove(t, e.getX(i), e.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val id = e.getPointerId(e.actionIndex)
                val t = down.remove(id)
                if (t != null) {
                    when {
                        t.pk.def.code == KeyCode.BACKSPACE -> stopRepeat()
                        t.movedCursor || t.longFired -> Unit
                        else -> fire(t)
                    }
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                down.clear(); stopRepeat(); repeatHandler.removeCallbacks(longPressRunnable); invalidate()
            }
        }
        return true
    }

    private fun onMove(t: Touch, x: Float, y: Float) {
        val k = t.pk.def
        val dy = t.y0 - y
        when {
            k.code == KeyCode.BACKSPACE -> if (dy > swipeUp && repeating != null) {
                // 退格上滑：停止连删并清空组字
                stopRepeat()
                listener?.onClearComposing()
            }
            k.code == KeyCode.SPACE -> {
                val steps = ((x - t.cursorX) / cursorStep).toInt()
                if (steps != 0) {
                    t.movedCursor = true
                    t.cursorX += steps * cursorStep
                    listener?.onMoveCursor(steps)
                }
            }
            k.up != '\u0000' -> {
                val sw = dy > swipeUp
                if (sw != t.swiped) {
                    t.swiped = sw
                    if (sw && vibrate) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    invalidate()
                }
            }
        }
    }

    private fun stopRepeat() {
        repeating = null
        repeatHandler.removeCallbacks(repeatRunnable)
    }

    private fun fire(t: Touch) {
        val k = t.pk.def
        listener?.onKey(if (t.swiped) KeyDef(KeyCode.CHAR, k.up.toString(), k.up) else k)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopRepeat()
    }
}
