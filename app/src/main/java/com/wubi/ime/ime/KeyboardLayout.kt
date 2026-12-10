package com.wubi.ime.ime

/** 键的功能。字符键用 [KeyCode.CHAR] + label/char。 */
enum class KeyCode { CHAR, SHIFT, BACKSPACE, SYMBOLS, LETTERS, LANG, SPACE, ENTER }

data class KeyDef(
    val code: KeyCode,
    val label: String,
    val ch: Char = '\u0000',
    /** 宽度权重，普通字母键为 1。 */
    val weight: Float = 1f,
    val fn: Boolean = false,
    /** 上滑输入的字符（键面右上角小字提示），0 表示没有 */
    val up: Char = '\u0000',
)

/** 一行按键 + 左右留白（权重单位）。 */
data class KeyRow(val keys: List<KeyDef>, val padding: Float = 0f)

object KeyboardLayouts {
    private fun letters(s: String) = s.map { KeyDef(KeyCode.CHAR, it.toString(), it, up = UP[it] ?: '\u0000') }

    /**
     * 字母键上滑字符。首行数字与百度/搜狗/Gboard 中文 26 键一致；第二、三行沿用 Gboard 中文键盘的符号位，
     * 尽量贴近实体键盘 Shift 符号的习惯。中文状态下符号经引擎转成中文标点（( → （、? → ？）。
     */
    private val UP: Map<Char, Char> = mapOf(
        'q' to '1', 'w' to '2', 'e' to '3', 'r' to '4', 't' to '5',
        'y' to '6', 'u' to '7', 'i' to '8', 'o' to '9', 'p' to '0',
        'a' to '@', 's' to '#', 'd' to '$', 'f' to '_', 'g' to '&',
        'h' to '-', 'j' to '+', 'k' to '(', 'l' to ')',
        'z' to '*', 'x' to '"', 'c' to '\'', 'v' to ':', 'b' to ';', 'n' to '!', 'm' to '?',
    )
    private fun chars(s: String) = s.map { KeyDef(KeyCode.CHAR, it.toString(), it) }

    val QWERTY: List<KeyRow> = listOf(
        KeyRow(letters("qwertyuiop")),
        KeyRow(letters("asdfghjkl"), padding = 0.5f),
        KeyRow(
            listOf(KeyDef(KeyCode.SHIFT, "", weight = 1.5f, fn = true)) + letters("zxcvbnm") +
                KeyDef(KeyCode.BACKSPACE, "", weight = 1.5f, fn = true),
        ),
        KeyRow(
            listOf(
                KeyDef(KeyCode.SYMBOLS, "?123", weight = 1.5f, fn = true),
                KeyDef(KeyCode.CHAR, ",", ',', fn = true, up = '\\'),
                KeyDef(KeyCode.SPACE, "五笔", weight = 4.1f),
                KeyDef(KeyCode.CHAR, ".", '.', fn = true, up = '^'),
                KeyDef(KeyCode.LANG, "中", weight = 1.2f, fn = true),
                KeyDef(KeyCode.ENTER, "", weight = 1.7f),
            ),
        ),
    )

    val SYMBOLS: List<KeyRow> = listOf(
        KeyRow(chars("1234567890")),
        KeyRow(chars("@#$%&-+()/")),
        KeyRow(
            listOf(KeyDef(KeyCode.CHAR, "=", '=', weight = 1.5f, fn = true)) + chars("*\"':;!?") +
                KeyDef(KeyCode.BACKSPACE, "", weight = 1.5f, fn = true),
        ),
        KeyRow(
            listOf(
                KeyDef(KeyCode.LETTERS, "ABC", weight = 1.5f, fn = true),
                KeyDef(KeyCode.CHAR, ",", ',', fn = true),
                KeyDef(KeyCode.CHAR, "_", '_', weight = 1.2f, fn = true),
                KeyDef(KeyCode.SPACE, "空格", weight = 4.1f),
                KeyDef(KeyCode.CHAR, ".", '.', fn = true),
                KeyDef(KeyCode.ENTER, "", weight = 1.7f),
            ),
        ),
    )
}
