package com.wubi.ime.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.wubi.ime.engine.ComposeContext

/**
 * 候选栏（自绘）：
 * - 组字时：左侧编码小标签，后面是当前页候选（右侧灰字为五笔编码/逐码提示），可横向拖动，右端 ‹ › 翻页
 * - 空闲时：工具栏（模式切换、设置、收起键盘）
 */
class CandidateBarView(context: Context) : View(context) {

    interface Listener {
        fun onCandidate(index: Int)
        fun onPage(next: Boolean)
        fun onModeClick()
        fun onSettingsClick()
        fun onKeyboardClick()
        fun onTraditionalClick()
        fun onHideClick()
        fun onClipboardClick()
        fun onPrediction(index: Int)
        fun onPredictionClose()
    }

    var listener: Listener? = null
    var theme: KeyboardTheme = KeyboardTheme.of(context)
        set(v) { field = v; invalidate() }

    var ctx: ComposeContext = ComposeContext.EMPTY
        set(v) { field = v; scrollX0 = 0f; layoutCandidates(); invalidate() }
    /** 联想：ctx 里放的是联想词（不是组字候选），右端是 × 关闭，点词走 onPrediction */
    var predicting: Boolean = false
        set(v) { field = v; invalidate() }
    /** 有应用新版本：工具栏“设置”上画小红点 */
    var settingsBadge: Boolean = false
        set(v) { field = v; invalidate() }
    var modeLabel: String = "混输"
        set(v) { field = v; invalidate() }

    /** 简入繁出开关状态；null 表示繁体词典不可用，工具栏不显示这个按钮 */
    var traditional: Boolean? = false
        set(v) { field = v; requestLayout(); onSizeChanged(width, height, width, height); invalidate() }

    private val dp = resources.displayMetrics.density
    private val barHeight = (46 * dp).toInt()
    private val arrowW = 36 * dp

    private val bgPaint = Paint()
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val candPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 19 * dp }
    private val commentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11 * dp; typeface = Typeface.MONOSPACE
    }
    private val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13 * dp; typeface = Typeface.MONOSPACE
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val toolPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15 * dp; textAlign = Paint.Align.CENTER }

    private class Slot(val index: Int, var left: Float, var right: Float)
    private val slots = ArrayList<Slot>()
    private var contentStart = 0f
    private var contentWidth = 0f
    private var scrollX0 = 0f

    private val tools = arrayOf(RectF(), RectF(), RectF(), RectF(), RectF(), RectF())
    /** 工具栏各格对应的按钮：0 模式 1 简繁 2 键盘 3 设置 4 收起（只有图标） 5 剪贴板 */
    private var toolIds = intArrayOf(0, 1, 2, 5, 3, 4)
    private val tmp = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), barHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layoutCandidates()
        // 模式按钮文字长，多给一点宽度
        toolIds = if (traditional == null) intArrayOf(0, 2, 5, 3, 4) else intArrayOf(0, 1, 2, 5, 3, 4)
        val all = floatArrayOf(1.25f, 0.95f, 0.95f, 0.95f, 0.55f, 1.15f)
        val weights = toolIds.map { all[it] }
        val unit = w / weights.sum()
        var x = 0f
        for (i in toolIds.indices) { tools[i].set(x, 0f, x + weights[i] * unit, h.toFloat()); x += weights[i] * unit }
    }

    private fun layoutCandidates() {
        slots.clear()
        val code = ctx.input
        contentStart = 10 * dp + if (code.isNotEmpty()) codePaint.measureText(code) + 14 * dp + 6 * dp else 0f
        var x = 0f
        ctx.candidates.forEachIndexed { i, c ->
            val w = candPaint.measureText(c.text) +
                (if (c.comment.isNotEmpty()) commentPaint.measureText(c.comment) + 3 * dp else 0f) + 18 * dp
            slots += Slot(i, x, x + w)
            x += w + 2 * dp
        }
        contentWidth = x
    }

    private fun candAreaRight(): Float = width - when {
        predicting -> arrowW * 1.2f
        ctx.hasPrev || ctx.hasNext -> arrowW * 2
        else -> 0f
    }

    override fun onDraw(canvas: Canvas) {
        bgPaint.color = theme.bar
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        bgPaint.color = theme.barLine
        canvas.drawRect(0f, height - 1 * dp, width.toFloat(), height.toFloat(), bgPaint)
        if (ctx.composing) drawCandidates(canvas) else drawTools(canvas)
    }

    private fun drawCandidates(canvas: Canvas) {
        val cy = height / 2f
        val code = ctx.input
        if (code.isNotEmpty()) {
            val w = codePaint.measureText(code) + 14 * dp
            tmp.set(10 * dp, cy - 11 * dp, 10 * dp + w, cy + 11 * dp)
            chipPaint.color = theme.mintSoft
            canvas.drawRoundRect(tmp, 7 * dp, 7 * dp, chipPaint)
            codePaint.color = theme.mintDark
            canvas.drawText(code, tmp.left + 7 * dp, cy - (codePaint.descent() + codePaint.ascent()) / 2, codePaint)
        }
        val right = candAreaRight()
        canvas.save()
        canvas.clipRect(contentStart, 0f, right, height.toFloat())
        val base = cy - (candPaint.descent() + candPaint.ascent()) / 2
        for (s in slots) {
            val l = contentStart + s.left - scrollX0
            val r = contentStart + s.right - scrollX0
            if (r < contentStart || l > right) continue
            val c = ctx.candidates[s.index]
            val on = s.index == ctx.highlighted
            if (on) {
                chipPaint.color = theme.mintSoft
                tmp.set(l, cy - 16 * dp, r, cy + 16 * dp)
                canvas.drawRoundRect(tmp, 9 * dp, 9 * dp, chipPaint)
            }
            candPaint.color = if (on) theme.mintDark else theme.text
            candPaint.isFakeBoldText = on
            canvas.drawText(c.text, l + 9 * dp, base, candPaint)
            if (c.comment.isNotEmpty()) {
                commentPaint.color = theme.muted
                canvas.drawText(c.comment, l + 9 * dp + candPaint.measureText(c.text) + 3 * dp, base, commentPaint)
            }
        }
        canvas.restore()
        if (predicting) {
            bgPaint.color = theme.barLine
            canvas.drawRect(right, 10 * dp, right + 1 * dp, height - 10 * dp, bgPaint)
            Icons.close(canvas, iconPaint, (right + width) / 2f, cy, 22 * dp, theme.subText)
        } else if (ctx.hasPrev || ctx.hasNext) {
            bgPaint.color = theme.barLine
            canvas.drawRect(right, 10 * dp, right + 1 * dp, height - 10 * dp, bgPaint)
            val s = 20 * dp
            // 左右翻页：把向下的 chevron 旋转 ±90°
            canvas.save()
            canvas.rotate(90f, right + arrowW / 2, cy)
            Icons.chevronDown(canvas, iconPaint, right + arrowW / 2, cy, s, if (ctx.hasPrev) theme.subText else theme.barLine)
            canvas.restore()
            canvas.save()
            canvas.rotate(-90f, right + arrowW * 1.5f, cy)
            Icons.chevronDown(canvas, iconPaint, right + arrowW * 1.5f, cy, s, if (ctx.hasNext) theme.subText else theme.barLine)
            canvas.restore()
        }
    }

    /** 工具栏：图标 + 文字，整组在各自格子里居中 */
    private fun drawTools(canvas: Canvas) {
        val trad = traditional == true
        val labels = arrayOf(modeLabel, if (trad) "繁体" else "简体", "键盘", "设置", "", "剪贴板")
        toolPaint.textSize = 14 * dp
        toolPaint.textAlign = Paint.Align.LEFT
        val icon = 20 * dp
        val space = 6 * dp
        for ((i, id) in toolIds.withIndex()) {
            val r = tools[i]
            val color = if (id == 0 || (id == 1 && trad)) theme.mintDark else theme.subText
            val tw = toolPaint.measureText(labels[id])
            val x0 = if (labels[id].isEmpty()) r.centerX() - icon / 2 else r.centerX() - (icon + space + tw) / 2
            val cy = r.centerY()
            when (id) {
                0 -> Icons.mode(canvas, iconPaint, x0 + icon / 2, cy, icon, color)
                1 -> Icons.script(canvas, iconPaint, x0 + icon / 2, cy, icon, color, trad)
                2 -> Icons.keyboard(canvas, iconPaint, x0 + icon / 2, cy, icon, color)
                3 -> {
                    Icons.gear(canvas, iconPaint, x0 + icon / 2, cy, icon, color)
                    if (settingsBadge) {
                        iconPaint.style = Paint.Style.FILL
                        iconPaint.color = 0xFFE5484D.toInt()
                        canvas.drawCircle(x0 + icon - 1 * dp, cy - icon / 2 + 2 * dp, 3.5f * dp, iconPaint)
                    }
                }
                4 -> Icons.chevronDown(canvas, iconPaint, x0 + icon / 2, cy, icon, color)
                5 -> Icons.clipboard(canvas, iconPaint, x0 + icon / 2, cy, icon, color)
            }
            toolPaint.color = color
            canvas.drawText(labels[id], x0 + icon + space, cy - (toolPaint.descent() + toolPaint.ascent()) / 2, toolPaint)
        }
        toolPaint.textAlign = Paint.Align.CENTER
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var lastX = 0f
    private var dragging = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; lastX = e.x; dragging = false }
            MotionEvent.ACTION_MOVE -> {
                if (ctx.composing && !dragging && kotlin.math.abs(e.x - downX) > touchSlop) dragging = true
                if (dragging) {
                    val maxScroll = (contentWidth - (candAreaRight() - contentStart)).coerceAtLeast(0f)
                    scrollX0 = (scrollX0 - (e.x - lastX)).coerceIn(0f, maxScroll)
                    invalidate()
                }
                lastX = e.x
            }
            MotionEvent.ACTION_UP -> if (!dragging) click(e.x)
        }
        return true
    }

    private fun click(x: Float) {
        val l = listener ?: return
        if (!ctx.composing) {
            val i = (0 until toolIds.size).firstOrNull { x >= tools[it].left && x < tools[it].right } ?: return
            when (toolIds[i]) {
                0 -> l.onModeClick()
                1 -> l.onTraditionalClick()
                2 -> l.onKeyboardClick()
                3 -> l.onSettingsClick()
                4 -> l.onHideClick()
                5 -> l.onClipboardClick()
            }
            return
        }
        val right = candAreaRight()
        if (predicting) {
            if (x >= right) { l.onPredictionClose(); return }
            val px = x - contentStart + scrollX0
            slots.firstOrNull { px >= it.left && px <= it.right }?.let { l.onPrediction(it.index) }
            return
        }
        if (x >= right) {
            val next = x >= right + arrowW
            if ((next && ctx.hasNext) || (!next && ctx.hasPrev)) l.onPage(next)
            return
        }
        val cx = x - contentStart + scrollX0
        slots.firstOrNull { cx >= it.left && cx <= it.right }?.let { l.onCandidate(it.index) }
    }
}
