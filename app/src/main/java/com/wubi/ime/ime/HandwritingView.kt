package com.wubi.ime.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/**
 * 手写面板（UI 稿 v2 ②）：上面是整块书写板（右侧竖排 退格 / 重写），下面一行功能键。
 * 每写完一笔就识别一次；停笔 [finishDelay] 毫秒后这一字算写完（笔迹淡出，候选保留），
 * 这时再落笔，就先把首选上屏再开始写下一个字。
 */
class HandwritingView(context: Context) : View(context) {

    interface Listener {
        /** 笔迹变了（新增一笔或清空），需要重新识别；strokes 为空表示清空 */
        fun onStrokes(strokes: List<FloatArray>, width: Int, height: Int)
        /** 上一个字写完后又开始写：把首选上屏 */
        fun onHwNextChar()
        /** 底行和侧边的键：退格、空格、回车、符号、中英、逗号句号（CHAR） */
        fun onKey(key: KeyDef)
        fun onBackspaceRepeat()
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
    /** 停笔多久算写完一个字（毫秒） */
    var finishDelay = 600L

    private val dp = resources.displayMetrics.density
    private val gap = 6 * dp
    private val radius = 8 * dp

    private enum class Kind { BACKSPACE, REWRITE, SYMBOLS, NUMBERS, COMMA, SPACE, PERIOD, LANG, ENTER }
    private class Key(val kind: Kind, val label: String, val rect: RectF)
    private var keys: List<Key> = emptyList()
    private val boardRect = RectF()

    private val strokes = ArrayList<FloatArray>()
    private var current = ArrayList<Float>()
    private val inkPath = Path()
    /** 当前字已写完（等待下一笔或选字） */
    private var finished = false

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f }
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tmp = RectF()

    private var touchKey: Key? = null
    private var writing = false
    private var lastX = 0f
    private var lastY = 0f
    private var longFired = false
    private val uiHandler = Handler(Looper.getMainLooper())
    private val finishRunnable = Runnable {
        if (strokes.isNotEmpty()) {
            finished = true
            invalidate()
        }
    }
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

    /** 清空笔迹（选了字、上屏、换输入框时调用） */
    fun clearInk() {
        uiHandler.removeCallbacks(finishRunnable)
        strokes.clear()
        current.clear()
        finished = false
        invalidate()
    }

    val hasInk: Boolean get() = strokes.isNotEmpty()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), KeyboardView.boardHeight(dp))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val side = 4 * dp
        val vPad = 8 * dp
        val bottomH = 50 * dp
        val by = h - vPad - bottomH
        val sideW = 58 * dp
        boardRect.set(side, vPad, w - side - sideW - gap, by - gap)
        val out = ArrayList<Key>()
        val sx = w - side - sideW
        val sh = (boardRect.height() - gap) / 2
        out += Key(Kind.BACKSPACE, "", RectF(sx, vPad, sx + sideW, vPad + sh))
        out += Key(Kind.REWRITE, "重写", RectF(sx, vPad + sh + gap, sx + sideW, boardRect.bottom))
        val spec = listOf(
            Kind.SYMBOLS to 1.1f, Kind.NUMBERS to 1.1f, Kind.COMMA to 0.8f, Kind.SPACE to 2.6f,
            Kind.PERIOD to 0.8f, Kind.LANG to 1f, Kind.ENTER to 1.5f,
        )
        val unit = (w - side * 2 - gap * (spec.size - 1)) / spec.sumOf { it.second.toDouble() }.toFloat()
        var x = side
        for ((k, wt) in spec) {
            val label = when (k) {
                Kind.SYMBOLS -> "符号"; Kind.NUMBERS -> "123"; Kind.COMMA -> "，"; Kind.PERIOD -> "。"
                Kind.SPACE -> "空格"; else -> ""
            }
            out += Key(k, label, RectF(x, by, x + unit * wt, by + bottomH))
            x += unit * wt + gap
        }
        keys = out
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(theme.board)
        // 书写板：白底淡网格
        keyPaint.color = theme.key
        canvas.drawRoundRect(boardRect, 12 * dp, 12 * dp, keyPaint)
        gridPaint.color = theme.board
        val step = 36 * dp
        var gx = boardRect.left + step
        while (gx < boardRect.right) { canvas.drawLine(gx, boardRect.top, gx, boardRect.bottom, gridPaint); gx += step }
        var gy = boardRect.top + step
        while (gy < boardRect.bottom) { canvas.drawLine(boardRect.left, gy, boardRect.right, gy, gridPaint); gy += step }
        if (strokes.isEmpty() && current.isEmpty()) {
            textPaint.textSize = 13 * dp
            textPaint.typeface = Typeface.DEFAULT
            textPaint.color = theme.muted
            canvas.drawText("在这里写字 · 候选后面是五笔编码", boardRect.centerX(), boardRect.centerY(), textPaint)
        }
        // 笔迹；写完的字颜色变淡
        inkPaint.strokeWidth = 5 * dp
        inkPaint.color = if (finished) (theme.mint and 0x00FFFFFF) or 0x55000000 else theme.mint
        canvas.save()
        canvas.clipRect(boardRect)
        for (s in strokes) drawStroke(canvas, s.toList())
        if (current.isNotEmpty()) drawStroke(canvas, current)
        canvas.restore()

        for (k in keys) {
            val r = k.rect
            val pressed = k === touchKey
            val bg = when (k.kind) {
                Kind.ENTER -> theme.mint
                Kind.SPACE, Kind.COMMA, Kind.PERIOD -> if (pressed) theme.keyPressed else theme.key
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
                Kind.LANG -> label(canvas, if (chinese) "中" else "英", r, 17f, if (chinese) theme.mintDark else theme.subText, true)
                Kind.COMMA, Kind.PERIOD -> label(canvas, k.label, r, 18f, theme.text, false)
                else -> label(canvas, k.label, r, 14f, theme.subText, false)
            }
        }
    }

    private fun drawStroke(canvas: Canvas, pts: List<Float>) {
        if (pts.size < 2) return
        inkPath.reset()
        inkPath.moveTo(boardRect.left + pts[0], boardRect.top + pts[1])
        if (pts.size == 2) inkPath.lineTo(boardRect.left + pts[0] + 0.1f, boardRect.top + pts[1])
        var i = 2
        while (i + 1 < pts.size) {
            inkPath.lineTo(boardRect.left + pts[i], boardRect.top + pts[i + 1])
            i += 2
        }
        canvas.drawPath(inkPath, inkPaint)
    }

    private fun label(canvas: Canvas, s: String, r: RectF, size: Float, color: Int, bold: Boolean) {
        textPaint.textSize = size * dp
        textPaint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        textPaint.color = color
        canvas.drawText(s, r.centerX(), r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x
        val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longFired = false
                if (boardRect.contains(x, y)) {
                    uiHandler.removeCallbacks(finishRunnable)
                    if (finished) {
                        // 上一个字已写完：首选上屏，开始新字
                        listener?.onHwNextChar()
                        strokes.clear()
                        finished = false
                    }
                    writing = true
                    current = arrayListOf(x - boardRect.left, y - boardRect.top)
                    lastX = x; lastY = y
                } else {
                    val k = keys.firstOrNull { it.rect.contains(x, y) } ?: return true
                    touchKey = k
                    if (vibrate) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (k.kind == Kind.BACKSPACE) {
                        fireBackspace()
                        uiHandler.postDelayed(repeatRunnable, 400)
                    }
                    if (k.kind == Kind.LANG) uiHandler.postDelayed(longPressRunnable, 450)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (writing) {
                // 每次移动都记，但太近的点丢掉（≥1.5dp），减少识别输入
                for (h in 0 until e.historySize) addPoint(e.getHistoricalX(h), e.getHistoricalY(h))
                addPoint(x, y)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                if (writing) {
                    writing = false
                    addPoint(x, y)
                    strokes += current.toFloatArray()
                    current = ArrayList()
                    listener?.onStrokes(strokes, boardRect.width().toInt(), boardRect.height().toInt())
                    uiHandler.postDelayed(finishRunnable, finishDelay)
                } else {
                    val k = touchKey
                    touchKey = null
                    uiHandler.removeCallbacks(repeatRunnable)
                    uiHandler.removeCallbacks(longPressRunnable)
                    if (k != null && !longFired) fire(k)
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                writing = false
                current = ArrayList()
                touchKey = null
                uiHandler.removeCallbacks(repeatRunnable)
                uiHandler.removeCallbacks(longPressRunnable)
                invalidate()
            }
        }
        return true
    }

    private fun addPoint(x: Float, y: Float) {
        val cx = (x - boardRect.left).coerceIn(0f, boardRect.width())
        val cy = (y - boardRect.top).coerceIn(0f, boardRect.height())
        val n = current.size
        if (n >= 2) {
            val dx = cx - current[n - 2]
            val dy = cy - current[n - 1]
            if (dx * dx + dy * dy < (1.5f * dp) * (1.5f * dp)) return
        }
        current.add(cx)
        current.add(cy)
    }

    /** 退格：有笔迹先删最后一笔，没有笔迹再交给输入框 */
    private fun fireBackspace() {
        if (strokes.isNotEmpty() && !finished) {
            strokes.removeAt(strokes.size - 1)
            listener?.onStrokes(strokes, boardRect.width().toInt(), boardRect.height().toInt())
            invalidate()
        } else {
            listener?.onKey(KeyDef(KeyCode.BACKSPACE, ""))
        }
    }

    private fun fire(k: Key) {
        val l = listener ?: return
        when (k.kind) {
            Kind.BACKSPACE -> Unit  // 按下时已处理
            Kind.REWRITE -> { clearInk(); l.onStrokes(emptyList(), 0, 0) }
            Kind.SYMBOLS, Kind.NUMBERS -> l.onKey(KeyDef(KeyCode.SYMBOLS, k.label))
            Kind.COMMA -> l.onKey(KeyDef(KeyCode.CHAR, ",", ','))
            Kind.PERIOD -> l.onKey(KeyDef(KeyCode.CHAR, ".", '.'))
            Kind.SPACE -> l.onKey(KeyDef(KeyCode.SPACE, ""))
            Kind.LANG -> l.onKey(KeyDef(KeyCode.LANG, ""))
            Kind.ENTER -> l.onKey(KeyDef(KeyCode.ENTER, ""))
        }
    }
}
