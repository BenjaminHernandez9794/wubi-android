package com.wubi.ime.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import com.wubi.ime.engine.ClipboardHistory

/**
 * 剪贴板面板：盖在键盘区上。两列卡片，点卡片粘贴到输入框；卡片右上角 × 删除；长按置顶/取消置顶。
 * 顶部：标题、「清空」（置顶的保留）、「键盘」返回。
 */
class ClipboardPanelView(context: Context) : View(context) {

    interface Listener {
        fun onClipPaste(text: String)
        fun onClipDelete(e: ClipboardHistory.Entry)
        fun onClipTogglePin(e: ClipboardHistory.Entry)
        fun onClipClear()
        fun onClipClose()
    }

    var listener: Listener? = null
    var theme: KeyboardTheme = KeyboardTheme.of(context)
        set(v) { field = v; invalidate() }
    var entries: List<ClipboardHistory.Entry> = emptyList()
        set(v) { field = v; relayout(); invalidate() }
    /** 关了“记录剪贴板历史”时面板里给个提示 */
    var recording: Boolean = true
        set(v) { field = v; invalidate() }

    private val dp = resources.displayMetrics.density
    private val headerH = 42 * dp
    private val pad = 8 * dp
    private val gap = 6 * dp
    private val cardH = 72 * dp

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15 * dp; isFakeBoldText = true }
    private val btn = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14 * dp; textAlign = Paint.Align.CENTER }
    private val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14 * dp }
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14 * dp; textAlign = Paint.Align.CENTER }

    private val clearBtn = RectF()
    private val closeBtn = RectF()
    private class Card(val entry: ClipboardHistory.Entry, val rect: RectF, val layout: StaticLayout)
    private val cards = ArrayList<Card>()
    private var contentH = 0f
    private var scrollY0 = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // 同 LayoutPickerView：只盖住键盘区，wrap_content 父布局里不撑满（否则输入法变全屏）
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else 0
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        closeBtn.set(w - 76 * dp, 0f, w.toFloat() - 4 * dp, headerH)
        clearBtn.set(closeBtn.left - 64 * dp, 0f, closeBtn.left, headerH)
        relayout()
    }

    private fun relayout() {
        cards.clear()
        if (width == 0) return
        val cw = (width - pad * 2 - gap) / 2
        val textW = (cw - 12 * dp - 22 * dp).toInt().coerceAtLeast(1)
        entries.forEachIndexed { i, e ->
            val col = i % 2
            val row = i / 2
            val x = pad + col * (cw + gap)
            val y = headerH + row * (cardH + gap)
            val text = e.text.replace(Regex("\\s+"), " ").trim().take(300)
            val sl = StaticLayout.Builder.obtain(text, 0, text.length, body, textW)
                .setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
            cards += Card(e, RectF(x, y, x + cw, y + cardH), sl)
        }
        val rows = (entries.size + 1) / 2
        contentH = rows * (cardH + gap) + pad
        clampScroll()
    }

    private fun maxScroll() = (contentH - (height - headerH)).coerceAtLeast(0f)
    private fun clampScroll() { scrollY0 = scrollY0.coerceIn(0f, maxScroll()) }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(theme.board)
        // 列表
        canvas.save()
        canvas.clipRect(0f, headerH, width.toFloat(), height.toFloat())
        canvas.translate(0f, -scrollY0)
        for (c in cards) {
            val r = c.rect
            if (r.bottom < scrollY0 + headerH || r.top > scrollY0 + height) continue
            paint.color = if (c === pressed) theme.keyPressed else theme.key
            canvas.drawRoundRect(r, 10 * dp, 10 * dp, paint)
            if (c.entry.pinned) {
                paint.color = theme.mint
                canvas.drawRoundRect(r.left, r.top + 10 * dp, r.left + 3 * dp, r.bottom - 10 * dp, 2 * dp, 2 * dp, paint)
            }
            body.color = theme.text
            canvas.save()
            canvas.translate(r.left + 12 * dp, r.top + 10 * dp)
            c.layout.draw(canvas)
            canvas.restore()
            Icons.close(canvas, iconPaint, r.right - 14 * dp, r.top + 14 * dp, 18 * dp, theme.muted)
            if (c.entry.pinned) Icons.pin(canvas, iconPaint, r.right - 14 * dp, r.bottom - 16 * dp, 16 * dp, theme.mint)
        }
        canvas.restore()
        if (cards.isEmpty()) {
            hint.color = theme.muted
            val msg = if (recording) "复制的文字会出现在这里" else "剪贴板历史已关闭（设置 → 剪贴板）"
            canvas.drawText(msg, width / 2f, headerH + (height - headerH) / 2f, hint)
            if (recording) canvas.drawText("点一下粘贴，长按置顶", width / 2f, headerH + (height - headerH) / 2f + 22 * dp, hint)
        }
        // 顶栏
        paint.color = theme.bar
        canvas.drawRect(0f, 0f, width.toFloat(), headerH, paint)
        Icons.clipboard(canvas, iconPaint, 12 * dp + 10 * dp, headerH / 2, 20 * dp, theme.mintDark)
        title.color = theme.text
        canvas.drawText("剪贴板", 40 * dp, headerH / 2 - (title.descent() + title.ascent()) / 2, title)
        val by = headerH / 2 - (btn.descent() + btn.ascent()) / 2
        btn.color = if (entries.any { !it.pinned }) theme.subText else theme.barLine
        canvas.drawText("清空", clearBtn.centerX(), by, btn)
        Icons.keyboard(canvas, iconPaint, closeBtn.left + 16 * dp, headerH / 2, 20 * dp, theme.mintDark)
        btn.color = theme.mintDark
        btn.textAlign = Paint.Align.LEFT
        canvas.drawText("键盘", closeBtn.left + 30 * dp, by, btn)
        btn.textAlign = Paint.Align.CENTER
    }

    // ---- 触摸：拖动滚动、惯性、点按、长按 ----
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val scroller = OverScroller(context)
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private var pressed: Card? = null
    private var longFired = false
    private val longPress = Runnable {
        val c = pressed ?: return@Runnable
        longFired = true
        pressed = null
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        listener?.onClipTogglePin(c.entry)
        invalidate()
    }

    private fun cardAt(x: Float, y: Float): Card? {
        if (y < headerH) return null
        val cy = y + scrollY0
        return cards.firstOrNull { it.rect.contains(x, cy) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (tracker == null) tracker = VelocityTracker.obtain()
        tracker?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                downX = e.x; downY = e.y; lastY = e.y; dragging = false; longFired = false
                pressed = cardAt(e.x, e.y)
                if (pressed != null) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && downY >= headerH && kotlin.math.abs(e.y - downY) > slop) {
                    dragging = true
                    removeCallbacks(longPress); pressed = null
                }
                if (dragging) {
                    scrollY0 = (scrollY0 - (e.y - lastY)).coerceIn(0f, maxScroll())
                    invalidate()
                }
                lastY = e.y
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (dragging) {
                    tracker?.computeCurrentVelocity(1000)
                    val vy = tracker?.yVelocity ?: 0f
                    scroller.fling(0, scrollY0.toInt(), 0, (-vy).toInt(), 0, 0, 0, maxScroll().toInt())
                    postInvalidateOnAnimation()
                } else if (!longFired) {
                    click(e.x, e.y)
                }
                pressed = null
                tracker?.recycle(); tracker = null
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress); pressed = null
                tracker?.recycle(); tracker = null
                invalidate()
            }
        }
        return true
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollY0 = scroller.currY.toFloat().coerceIn(0f, maxScroll())
            postInvalidateOnAnimation()
        }
    }

    private fun click(x: Float, y: Float) {
        val l = listener ?: return
        when {
            closeBtn.contains(x, y) -> l.onClipClose()
            clearBtn.contains(x, y) -> if (entries.any { !it.pinned }) l.onClipClear()
            else -> {
                val c = cardAt(x, y) ?: return
                val cy = y + scrollY0
                // 右上角 × 的点按区域放大到 36dp
                if (x > c.rect.right - 36 * dp && cy < c.rect.top + 32 * dp) l.onClipDelete(c.entry)
                else l.onClipPaste(c.entry.text)
            }
        }
    }
}
