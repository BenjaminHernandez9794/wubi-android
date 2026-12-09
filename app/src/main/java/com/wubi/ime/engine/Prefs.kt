package com.wubi.ime.engine

import android.content.Context
import android.content.SharedPreferences

/** 设置存储（v0.1 用 SharedPreferences；IME 服务在每次弹出键盘时读取）。 */
class Prefs(context: Context) {
    val sp: SharedPreferences = context.getSharedPreferences("wubi_settings", Context.MODE_PRIVATE)

    var mode: InputMode
        get() = InputMode.entries.getOrElse(sp.getInt(KEY_MODE, InputMode.MIXED.ordinal)) { InputMode.MIXED }
        set(v) = sp.edit().putInt(KEY_MODE, v.ordinal).apply()

    var vibrate: Boolean
        get() = sp.getBoolean(KEY_VIBRATE, true)
        set(v) = sp.edit().putBoolean(KEY_VIBRATE, v).apply()

    fun engineConfig() = EngineConfig(mode = mode)

    companion object {
        const val KEY_MODE = "mode"
        const val KEY_VIBRATE = "vibrate"
    }
}
