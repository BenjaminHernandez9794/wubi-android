package com.wubi.ime.engine

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 剪贴板历史：只存在本机 filesDir/clipboard.json，不上传。
 * 置顶的条目排在前面，“清空”和超出上限时都不删；普通条目最多 [MAX] 条，重复复制的挪到最前。
 */
class ClipboardHistory(context: Context) {
    data class Entry(val text: String, val time: Long, val pinned: Boolean)

    private val file = File(context.filesDir, "clipboard.json")
    private val items = ArrayList<Entry>()

    init { load() }

    /** 置顶在前，其余按时间新到旧 */
    val entries: List<Entry>
        get() = items.filter { it.pinned } + items.filter { !it.pinned }

    fun add(raw: String): Boolean {
        val text = if (raw.length > MAX_LEN) raw.substring(0, MAX_LEN) else raw
        if (text.isBlank()) return false
        val old = items.indexOfFirst { it.text == text }
        if (old == 0) return false
        val pinned = old >= 0 && items[old].pinned
        if (old >= 0) items.removeAt(old)
        items.add(0, Entry(text, System.currentTimeMillis(), pinned))
        var normal = 0
        items.removeAll { !it.pinned && ++normal > MAX }
        save()
        return true
    }

    fun remove(e: Entry) { if (items.remove(e)) save() }

    fun togglePin(e: Entry) {
        val i = items.indexOf(e)
        if (i < 0) return
        items[i] = e.copy(pinned = !e.pinned)
        save()
    }

    /** 清空普通条目，置顶的留着 */
    fun clearUnpinned() { if (items.removeAll { !it.pinned }) save() }

    private fun load() {
        items.clear()
        try {
            if (!file.isFile) return
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                items += Entry(o.getString("t"), o.optLong("ts"), o.optBoolean("p"))
            }
        } catch (_: Throwable) { items.clear() }
    }

    private fun save() {
        val arr = JSONArray()
        for (e in items) arr.put(JSONObject().put("t", e.text).put("ts", e.time).put("p", e.pinned))
        val tmp = File(file.path + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }

    companion object {
        const val MAX = 50
        const val MAX_LEN = 20_000

        /** 剪贴板当前的文字；标了“敏感”（密码管理器等，Android 13+）的不读 */
        fun currentText(context: Context, cm: ClipboardManager): String? = try {
            val clip: ClipData? = cm.primaryClip
            val desc: ClipDescription? = clip?.description
            val sensitive = Build.VERSION.SDK_INT >= 33 &&
                desc?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
            if (clip == null || clip.itemCount == 0 || sensitive) null
            else clip.getItemAt(0).coerceToText(context)?.toString()
        } catch (_: Throwable) { null }
    }
}
