package com.wubi.ime.engine

import android.content.Context
import java.io.File

/** 首次启动或升级后把 assets/dicts 下的码表拷到 filesDir/dicts，引擎再 mmap 加载。 */
object DictInstaller {
    private val FILES = listOf("wubi86.bin", "pinyin.bin", "s2t.bin")

    fun install(context: Context): File {
        val dir = File(context.filesDir, "dicts").apply { mkdirs() }
        val stamp = File(dir, ".version")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).let {
            "${it.longVersionCode}-${it.lastUpdateTime}"
        }
        val ok = stamp.exists() && stamp.readText() == version && FILES.all { File(dir, it).exists() }
        if (!ok) {
            for (name in FILES) {
                val tmp = File(dir, "$name.tmp")
                context.assets.open("dicts/$name").use { input -> tmp.outputStream().use { input.copyTo(it) } }
                tmp.renameTo(File(dir, name))
            }
            stamp.writeText(version)
        }
        return dir
    }
}
