package com.wubi.ime.engine

import java.io.Closeable

/**
 * 联想：上屏一个词后猜接下来的字词（native 实现见 predictor.cpp）。
 * [build] 较慢（建几十万条的索引），在后台线程调用；建好后再交给主线程用。
 */
class Predictor : Closeable {
    private var handle: Long = nativeCreate()

    /** 返回 null 表示成功 */
    fun build(pinyinBin: String, userPath: String): String? = nativeBuild(handle, pinyinBin, userPath)

    fun predict(context: String, limit: Int = 24, charset: Int = 1): List<String> =
        if (handle == 0L) emptyList() else nativePredict(handle, context, limit, charset).toList()

    fun learnPair(prev: String, next: String) { if (handle != 0L) nativeLearnPair(handle, prev, next) }

    fun save() { if (handle != 0L) nativeSave(handle) }

    override fun close() {
        if (handle != 0L) { nativeSave(handle); nativeDestroy(handle); handle = 0 }
    }

    private companion object {
        init { System.loadLibrary("wubi_jni") }
        @JvmStatic external fun nativeCreate(): Long
        @JvmStatic external fun nativeDestroy(h: Long)
        @JvmStatic external fun nativeBuild(h: Long, pinyinBin: String, userPath: String): String?
        @JvmStatic external fun nativePredict(h: Long, context: String, limit: Int, charset: Int): Array<String>
        @JvmStatic external fun nativeLearnPair(h: Long, prev: String, next: String)
        @JvmStatic external fun nativeSave(h: Long)
    }
}
