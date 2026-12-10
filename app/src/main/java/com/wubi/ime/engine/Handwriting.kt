package com.wubi.ime.engine

import android.content.res.AssetManager

/**
 * 离线手写识别（Zinnia + Tegaki 简体中文模型）。模型放在 assets/hw/ 且不压缩，
 * 打开时直接映射 APK 里的数据，不额外占磁盘。只在 IME 主线程使用。
 */
class Handwriting private constructor(private var handle: Long) : AutoCloseable {

    /**
     * strokes：每笔是 [x0, y0, x1, y1, ...]；width/height 是书写区大小（像素）。
     * 返回按可信度排序的候选汉字。
     */
    fun recognize(strokes: List<FloatArray>, width: Int, height: Int, n: Int = 10): List<String> {
        if (handle == 0L || strokes.isEmpty()) return emptyList()
        val total = strokes.sumOf { it.size + 2 }
        val flat = FloatArray(total)
        var i = 0
        for (s in strokes) {
            s.copyInto(flat, i)
            i += s.size
            flat[i++] = -1f
            flat[i++] = -1f
        }
        return nativeRecognize(handle, flat, width, height, n).toList()
    }

    override fun close() {
        if (handle != 0L) {
            nativeClose(handle)
            handle = 0L
        }
    }

    companion object {
        const val MODEL = "hw/handwriting-zh_CN.model"

        init { System.loadLibrary("wubi_jni") }

        /** 打开模型，失败（模型缺失或损坏）返回 null */
        fun open(assets: AssetManager): Handwriting? {
            val h = nativeOpen(assets, MODEL)
            return if (h == 0L) null else Handwriting(h)
        }

        @JvmStatic private external fun nativeOpen(assets: AssetManager, path: String): Long
        @JvmStatic private external fun nativeClose(h: Long)
        @JvmStatic private external fun nativeRecognize(h: Long, pts: FloatArray, w: Int, hgt: Int, n: Int): Array<String>
    }
}
