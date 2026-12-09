package com.wubi.ime.ime

import android.content.Context
import android.content.res.Configuration

/** 键盘配色（UI 稿 v1“清新薄荷”），深浅色跟随系统。 */
data class KeyboardTheme(
    val board: Int,
    val bar: Int,
    val barLine: Int,
    val key: Int,
    val keyShadow: Int,
    val keyPressed: Int,
    val fnKey: Int,
    val text: Int,
    val subText: Int,
    val muted: Int,
    val mint: Int,
    val mintDark: Int,
    val mintSoft: Int,
    val enterText: Int,
) {
    companion object {
        private fun c(hex: Long) = hex.toInt()

        val LIGHT = KeyboardTheme(
            board = c(0xFFE9EEF0), bar = c(0xFFF7FAFA), barLine = c(0xFFDCE4E7),
            key = c(0xFFFFFFFF), keyShadow = c(0xFFC3CDD2), keyPressed = c(0xFFDDE5E8),
            fnKey = c(0xFFD5DDE1), text = c(0xFF22313F), subText = c(0xFF5B6B7A), muted = c(0xFF9AA7B4),
            mint = c(0xFF2DB39E), mintDark = c(0xFF127D6C), mintSoft = c(0xFFE3F6F1), enterText = c(0xFFFFFFFF),
        )

        val DARK = KeyboardTheme(
            board = c(0xFF161E22), bar = c(0xFF1A2328), barLine = c(0xFF263239),
            key = c(0xFF2A363D), keyShadow = c(0xFF10161A), keyPressed = c(0xFF3A4850),
            fnKey = c(0xFF222D33), text = c(0xFFE6ECEE), subText = c(0xFF9DB0B8), muted = c(0xFF7E929B),
            mint = c(0xFF2DB39E), mintDark = c(0xFF7FE3CF), mintSoft = c(0xFF1F4740), enterText = c(0xFFFFFFFF),
        )

        fun of(context: Context): KeyboardTheme {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return if (night == Configuration.UI_MODE_NIGHT_YES) DARK else LIGHT
        }
    }
}
