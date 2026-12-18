package com.wubi.ime.ime

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/**
 * 键盘与工具栏图标，用路径绘制（不依赖字体里的 ⇧ ⌫ ⏎ ⌄ 等符号，避免各家系统字体渲染不一）。
 * 所有图标画在以 (cx, cy) 为中心、边长 s 的方框里，线宽随 s 缩放。
 */
object Icons {
    private val path = Path()

    private fun stroke(p: Paint, s: Float, color: Int) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.085f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = color
    }

    /** Shift：空心上箭头；filled=true 时实心（单次大写）；locked=true 时实心加底横（锁定）。 */
    fun shift(c: Canvas, p: Paint, cx: Float, cy: Float, s: Float, color: Int, filled: Boolean, locked: Boolean) {
        val h = s / 2
        path.reset()
        path.moveTo(cx, cy - h * 0.85f)
        path.lineTo(cx + h * 0.8f, cy + h * 0.02f)
        path.lineTo(cx + h * 0.38f, cy + h * 0.02f)
        path.lineTo(cx + h * 0.38f, cy + h * 0.5f)
        path.lineTo(cx - h * 0.38f, cy + h * 0.5f)
        path.lineTo(cx - h * 0.38f, cy + h * 0.02f)
        path.lineTo(cx - h * 0.8f, cy + h * 0.02f)
        path.close()
        stroke(p, s, color)
        if (filled || locked) p.style = Paint.Style.FILL_AND_STROKE
        c.drawPath(path, p)
        if (locked) {
            stroke(p, s, color)
            c.drawLine(cx - h * 0.38f, cy + h * 0.82f, cx + h * 0.38f, cy + h * 0.82f, p)
        }
    }

    /** 退格：左尖的键帽轮廓 + ×。 */
    fun backspace(c: Canvas, p: Paint, cx: Float, cy: Float, s: Float, color: Int) {
        val w = s * 0.5f
        val h = s * 0.34f
        path.reset()
        path.moveTo(cx - w, cy)
        path.lineTo(cx - w * 0.45f, cy - h)
        path.lineTo(cx + w, cy - h)
        path.lineTo(cx + w, cy + h)
        path.lineTo(cx - w * 0.45f, cy + h)
        path.close()
        stroke(p, s, color)
        c.drawPath(path, p)
        val x0 = cx + w * 0.22f
        val d = h * 0.42f
        c.drawLine(x0 - d, cy - d, x0 + d, cy + d, p)
        c.drawLine(x0 - d, cy + d, x0 + d, cy - d, p)
    }

    /** 回车：↵ 折线箭头。 */
    fun enter(c: Canvas, p: Paint, cx: Float, cy: Float, s: Float, color: Int) {
        val h = s / 2
        stroke(p, s, color)
        path.reset()
        path.moveTo(cx + h * 0.7f, cy - h * 0.6f)
        path.lineTo(cx + h * 0.7f, cy + h * 0.15f)
        path.lineTo(cx - h * 0.7f, cy + h * 0.15f)
        c.drawPath(path, p)
        path.reset()
        path.moveTo(cx - h * 0.35f, cy - h * 0.2f)
        path.lineTo(cx - h * 0.72f, cy + h * 0.15f)
        path.lineTo(cx - h * 0.35f, cy + h * 0.5f)
        c.drawPath(path, p)
    }

    /** 收起：向下的 V 形箭头（chevron）。 */
    fun chevronDown(c: Canvas, p: Paint, cx: Float, cy: Float, s: Float, color: Int) {
        val h = s / 2
        stroke(p, s, color)
        path.reset()
        path.moveTo(cx - h * 0.6f, cy - h * 0.25f)
        path.lineTo(cx, cy + h * 0.35f)
        path.lineTo(cx + h * 0.6f, cy - h * 0.25f)
        c.drawPath(path, p)
    }

    /** 设置：齿轮（外圈 8 个齿 + 中心圆）。 */
    fun gear(c: Canvas, p: Paint, cx: Float, cy: Float, s: Float, color: Int) {
        val r = s * 0.27f
        stroke(p, s, color)
        c.drawCircle(cx, cy, r, p)
        c.drawCircle(cx, cy, r * 0.38f, p)
        p.strokeWidth = s * 0.12f
        p.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 8) {
            val a = Math.PI * i / 4
            val cos = Math.cos(a).toFloat()
            val sin = Math.sin(a).toFloat()
            c.drawLine(cx + cos * r * 1.12f, cy + sin * r * 1.12f, cx + cos * r * 1.5f, cy + sin * r * 1.5f, p)
        }
    }

    /** 模式：三条横线中间一条短（类似“切换/列表”），表示可轮换输入模式。 */
    fun mode(c: Canvas, p: Paint, cx: Float, cy: Float, s: Float, color: Int) {
        val w = s * 0.36f
        stroke(p, s, color)
        c.drawLine(cx - w, cy - s * 0.24f, cx + w, cy - s * 0.24f, p)
        c.drawLine(cx - w, cy, cx + w * 0.3f, cy, p)
        c.drawLine(cx - w, cy + s * 0.24f, cx + w, cy + s * 0.24f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(cx + w * 0.75f, cy, s * 0.07f, p)
    }

    /** 键盘：圆角框 + 两排小点 + 底部空格条 */
    fun keyboard(c: Canvas, p: Paint, cx: Float, cy: Float, s: Float, color: Int) {
        val w = s * 0.46f
        val h = s * 0.32f
        stroke(p, s, color)
        c.drawRoundRect(cx - w, cy - h, cx + w, cy + h, s * 0.08f, s * 0.08f, p)
        p.style = Paint.Style.FILL
        val r = s * 0.045f
        for (row in 0..1) for (col in 0..4) {
            val x = cx - w * 0.62f + col * w * 0.31f
            val y = cy - h * 0.42f + row * h * 0.42f
            c.drawCircle(x, y, r, p)
        }
        stroke(p, s, color)
        c.drawLine(cx - w * 0.4f, cy + h * 0.5f, cx + w * 0.4f, cy + h * 0.5f, p)
    }

    /** 简/繁：两个错开的方块（像“转换”）；on=true 时前面的方块实心 */
    fun script(c: Canvas, p: Paint, cx: Float, cy: Float, s: Float, color: Int, on: Boolean) {
        val a = s * 0.27f
        val r = s * 0.07f
        stroke(p, s, color)
        c.drawRoundRect(cx - a * 1.25f, cy - a * 1.25f, cx + a * 0.35f, cy + a * 0.35f, r, r, p)
        if (on) p.style = Paint.Style.FILL_AND_STROKE
        c.drawRoundRect(cx - a * 0.35f, cy - a * 0.35f, cx + a * 1.25f, cy + a * 1.25f, r, r, p)
        stroke(p, s, color)
    }

    /** 剪贴板：板子 + 顶部夹子 + 两行字 */
    fun clipboard(c: Canvas, p: Paint, cx: Float, cy: Float, s: Float, color: Int) {
        val w = s * 0.3f
        val h = s * 0.38f
        stroke(p, s, color)
        c.drawRoundRect(cx - w, cy - h * 0.82f, cx + w, cy + h, s * 0.07f, s * 0.07f, p)
        c.drawRoundRect(cx - w * 0.45f, cy - h * 1.05f, cx + w * 0.45f, cy - h * 0.62f, s * 0.04f, s * 0.04f, p)
        c.drawLine(cx - w * 0.5f, cy - h * 0.05f, cx + w * 0.5f, cy - h * 0.05f, p)
        c.drawLine(cx - w * 0.5f, cy + h * 0.42f, cx + w * 0.2f, cy + h * 0.42f, p)
    }

    /** 关闭/删除：× */
    fun close(c: Canvas, p: Paint, cx: Float, cy: Float, s: Float, color: Int) {
        val h = s * 0.22f
        stroke(p, s, color)
        c.drawLine(cx - h, cy - h, cx + h, cy + h, p)
        c.drawLine(cx - h, cy + h, cx + h, cy - h, p)
    }

    /** 置顶：图钉（圆头 + 针） */
    fun pin(c: Canvas, p: Paint, cx: Float, cy: Float, s: Float, color: Int) {
        stroke(p, s, color)
        p.style = Paint.Style.FILL
        c.drawCircle(cx, cy - s * 0.12f, s * 0.16f, p)
        stroke(p, s, color)
        c.drawLine(cx, cy, cx, cy + s * 0.3f, p)
    }
}
