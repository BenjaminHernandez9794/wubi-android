package com.wubi.ime.engine

import android.content.Context
import android.content.SharedPreferences

/** 键盘种类，序号存进设置，不要改顺序 */
enum class KeyboardKind(val label: String) { QWERTY("26键"), T9("9键拼音") }

/** 设置存储（v0.1 用 SharedPreferences；IME 服务在每次弹出键盘时读取）。 */
class Prefs(context: Context) {
    val sp: SharedPreferences = context.getSharedPreferences("wubi_settings", Context.MODE_PRIVATE)

    var mode: InputMode
        get() = InputMode.entries.getOrElse(sp.getInt(KEY_MODE, InputMode.MIXED.ordinal)) { InputMode.MIXED }
        set(v) = sp.edit().putInt(KEY_MODE, v.ordinal).apply()

    var vibrate: Boolean
        get() = sp.getBoolean(KEY_VIBRATE, true)
        set(v) = sp.edit().putBoolean(KEY_VIBRATE, v).apply()

    /** 键盘布局：26 键 / 9 键拼音（旧版存的“手写”读出来回落到 26 键） */
    var layout: KeyboardKind
        get() = KeyboardKind.entries.getOrElse(sp.getInt(KEY_LAYOUT, 0)) { KeyboardKind.QWERTY }
        set(v) = sp.edit().putInt(KEY_LAYOUT, v.ordinal).apply()

    /** 简入繁出：照常用简体编码/拼音输入，候选和上屏是繁体 */
    var traditional: Boolean
        get() = sp.getBoolean(KEY_TRADITIONAL, false)
        set(v) = sp.edit().putBoolean(KEY_TRADITIONAL, v).apply()

    /** 联想：上屏后在候选栏显示接下来可能要打的字词 */
    var prediction: Boolean
        get() = sp.getBoolean(KEY_PREDICTION, true)
        set(v) = sp.edit().putBoolean(KEY_PREDICTION, v).apply()

    /** 记录剪贴板历史（只存本机） */
    var clipboardHistory: Boolean
        get() = sp.getBoolean(KEY_CLIPBOARD, true)
        set(v) = sp.edit().putBoolean(KEY_CLIPBOARD, v).apply()

    // ---- 在线词库（白霜拼音 + 极点五笔 + OpenCC，每天后台静默检查） ----
    var dictAutoUpdate: Boolean
        get() = sp.getBoolean(KEY_DICT_AUTO, true)
        set(v) = sp.edit().putBoolean(KEY_DICT_AUTO, v).apply()

    /** 只在 Wi-Fi（不计流量的网络）下载 */
    var dictWifiOnly: Boolean
        get() = sp.getBoolean(KEY_DICT_WIFI, true)
        set(v) = sp.edit().putBoolean(KEY_DICT_WIFI, v).apply()

    /** GitHub 镜像前缀，例如 https://ghfast.top/ ；空 = 直连 */
    var dictMirror: String
        get() = sp.getString(KEY_DICT_MIRROR, "") ?: ""
        set(v) = sp.edit().putString(KEY_DICT_MIRROR, v.trim()).apply()

    /** 当前在用的在线词库目录（空 = 用内置词库） */
    val dictDir: String get() = sp.getString(KEY_DICT_DIR, "") ?: ""
    val dictVersion: String get() = sp.getString(KEY_DICT_VERSION, "") ?: ""
    val dictLabel: String get() = sp.getString(KEY_DICT_LABEL, "") ?: ""
    val dictLastCheck: Long get() = sp.getLong(KEY_DICT_CHECKED, 0L)

    fun setOnlineDict(dir: String, version: String, label: String) =
        sp.edit().putString(KEY_DICT_DIR, dir).putString(KEY_DICT_VERSION, version).putString(KEY_DICT_LABEL, label).apply()

    fun markDictChecked() = sp.edit().putLong(KEY_DICT_CHECKED, System.currentTimeMillis()).apply()

    fun engineConfig() = EngineConfig(mode = mode, traditional = traditional)

    companion object {
        const val KEY_MODE = "mode"
        const val KEY_VIBRATE = "vibrate"
        const val KEY_LAYOUT = "layout"
        const val KEY_TRADITIONAL = "traditional"
        const val KEY_CLIPBOARD = "clipboard_history"
        const val KEY_PREDICTION = "prediction"
        const val KEY_DICT_AUTO = "dict_auto_update"
        const val KEY_DICT_WIFI = "dict_wifi_only"
        const val KEY_DICT_MIRROR = "dict_mirror"
        const val KEY_DICT_DIR = "dict_dir"
        const val KEY_DICT_VERSION = "dict_version"
        const val KEY_DICT_LABEL = "dict_label"
        const val KEY_DICT_CHECKED = "dict_checked"
    }
}
