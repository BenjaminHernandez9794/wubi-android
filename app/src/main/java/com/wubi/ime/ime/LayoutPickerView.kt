package com.wubi.ime.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import com.wubi.ime.engine.KeyboardKind

/** 键盘切换卡片（UI 稿 v2 ③）：盖在键盘区上，三选一，点外面关闭。 */
class LayoutPickerView(context: Context) : View(context) {

    interface Listener {
        fun onPickLayout(kind: KeyboardKind)
        fun onPickerDismiss()
    }

    var listener: Listener? = null
    var theme: KeyboardTheme = KeyboardTheme.of(context)
        set(v) { field = v; invalidate() }
    var current: KeyboardKind = KeyboardKind.QWERTY
        set(v) { field = v; invalidate() }
    /** 暂不可用的键盘（显示为灰色，点了没反应） */
    var disabled: Set<KeyboardKind> = emptySet()
        set(v) { field = v; invalidate() }

    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 13 * dp }
    private val card = RectF()
    private val cells = Array(KeyboardKind.entries.size) { RectF() }
    private val tmp = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // 只盖住键盘区：父布局是 wrap_content 时不要撑满（否则输入法窗口会变成全屏），
        // FrameLayout 第二遍会按键盘高度以 EXACTLY 重新量
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else 0
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val cw = 96 * dp
        val ch = 100 * dp
        val g = 8 * dp
        val pad = 10 * dp
        val n = cells.size
        val total = cw * n + g * (n - 1) + pad * 2
        val left = (w - total) / 2
        val top = (h - ch - pad * 2) / 2
        card.set(left, top, left + total, top + ch + pad * 2)
        for (i in 0 until n) {
            val x = left + pad + i * (cw + g)
            cells[i].set(x, top + pad, x + cw, top + pad + ch)
        }
    }

    override fun onDraw(canvas: Canvas) {
        paint.color = 0x2E22313F
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.color = theme.bar
        canvas.drawRoundRect(card, 16 * dp, 16 * dp, paint)
        for ((i, kind) in KeyboardKind.entries.withIndex()) {
            val r = cells[i]
            val on = kind == current
            val off = kind in disabled
            paint.style = Paint.Style.FILL
            paint.color = if (on) theme.mintSoft else theme.board
            canvas.drawRoundRect(r, 12 * dp, 12 * dp, paint)
            if (on) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.5f * dp
                paint.color = theme.mint
                canvas.drawRoundRect(r, 12 * dp, 12 * dp, paint)
                paint.style = Paint.Style.FILL
            }
            val c = when {
                on -> theme.mint
                off -> theme.barLine
                else -> theme.muted
            }
            drawGlyph(canvas, kind, r.centerX(), r.top + r.height() * 0.4f, c)
            text.color = when {
                on -> theme.mintDark
                off -> theme.muted
                else -> theme.subText
            }
            text.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val label = if (off) kind.label + "（不可用）" else kind.label
            text.textSize = (if (off) 11 else 13) * dp
            canvas.drawText(label, r.centerX(), r.bottom - 16 * dp, text)
        }
    }

    /** 每种键盘的小示意：26 键是 10×3 小格，9 键是 3×3 */
    private fun drawGlyph(canvas: Canvas, kind: KeyboardKind, cx: Float, cy: Float, color: Int) {
        paint.color = color
        when (kind) {
            KeyboardKind.QWERTY -> grid(canvas, cx, cy, 10, 3, 4.5f * dp, 7 * dp, 1.5f * dp)
            KeyboardKind.T9 -> grid(canvas, cx, cy, 3, 3, 12 * dp, 9 * dp, 3 * dp)
        }
    }

    private fun grid(canvas: Canvas, cx: Float, cy: Float, cols: Int, rows: Int, w: Float, h: Float, g: Float) {
        val tw = cols * w + (cols - 1) * g
        val th = rows * h + (rows - 1) * g
        for (r in 0 until rows) for (c in 0 until cols) {
            val x = cx - tw / 2 + c * (w + g)
            val y = cy - th / 2 + r * (h + g)
            tmp.set(x, y, x + w, y + h)
            canvas.drawRoundRect(tmp, 2 * dp, 2 * dp, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        val i = cells.indexOfFirst { it.contains(e.x, e.y) }
        val l = listener ?: return true
        when {
            i >= 0 -> {
                val kind = KeyboardKind.entries[i]
                if (kind !in disabled) l.onPickLayout(kind)
            }
            !card.contains(e.x, e.y) -> l.onPickerDismiss()
        }
        return true
    }
}
