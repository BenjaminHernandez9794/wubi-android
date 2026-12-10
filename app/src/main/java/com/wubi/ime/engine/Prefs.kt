package com.wubi.ime.engine

import android.content.Context
import android.content.SharedPreferences

/** 键盘种类，序号存进设置，不要改顺序 */
enum class KeyboardKind(val label: String) { QWERTY("26键"), T9("9键拼音"), HANDWRITING("手写") }

/** 设置存储（v0.1 用 SharedPreferences；IME 服务在每次弹出键盘时读取）。 */
class Prefs(context: Context) {
    val sp: SharedPreferences = context.getSharedPreferences("wubi_settings", Context.MODE_PRIVATE)

    var mode: InputMode
        get() = InputMode.entries.getOrElse(sp.getInt(KEY_MODE, InputMode.MIXED.ordinal)) { InputMode.MIXED }
        set(v) = sp.edit().putInt(KEY_MODE, v.ordinal).apply()

    var vibrate: Boolean
        get() = sp.getBoolean(KEY_VIBRATE, true)
        set(v) = sp.edit().putBoolean(KEY_VIBRATE, v).apply()

    /** 键盘布局：26 键 / 9 键拼音 / 手写 */
    var layout: KeyboardKind
        get() = KeyboardKind.entries.getOrElse(sp.getInt(KEY_LAYOUT, 0)) { KeyboardKind.QWERTY }
        set(v) = sp.edit().putInt(KEY_LAYOUT, v.ordinal).apply()

    /** 简入繁出：照常用简体编码/拼音输入，候选和上屏是繁体 */
    var traditional: Boolean
        get() = sp.getBoolean(KEY_TRADITIONAL, false)
        set(v) = sp.edit().putBoolean(KEY_TRADITIONAL, v).apply()

    fun engineConfig() = EngineConfig(mode = mode, traditional = traditional)

    companion object {
        const val KEY_MODE = "mode"
        const val KEY_VIBRATE = "vibrate"
        const val KEY_LAYOUT = "layout"
        const val KEY_TRADITIONAL = "traditional"
    }
}
