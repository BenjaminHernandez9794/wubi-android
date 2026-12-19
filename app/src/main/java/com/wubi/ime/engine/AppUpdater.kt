package com.wubi.ime.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 应用在线更新：CI 每次发版把 update.json 传到本仓库的预发布 “update”（固定地址），
 * 这里读它，比当前 versionCode 新就提示；下载 APK → 校验大小和 SHA-256 → 调系统安装器。
 * 走设置里的 GitHub 加速镜像和网络代理（与在线词库共用）。
 */
object AppUpdater {
    const val MANIFEST_URL = "https://github.com/BenjaminHernandez9794/wubi-android/releases/download/update/update.json"
    private const val APK_PREFIX = "https://github.com/BenjaminHernandez9794/wubi-android/releases/download/"
    private const val MAX_APK = 64L shl 20
    private const val TAG = "AppUpdater"

    data class Info(val versionCode: Long, val versionName: String, val url: String,
                    val size: Long, val sha256: String, val notes: String)

    fun currentVersion(context: Context): Pair<Long, String> {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
        return code to (pi.versionName ?: "")
    }

    /** 后台线程调用。返回比当前新的版本，没有返回 null；会记到 Prefs（工具栏“设置”上的小红点用） */
    fun check(context: Context): Info? {
        val prefs = Prefs(context)
        val info = parse(String(Net.fetch(Net.config(prefs), MANIFEST_URL, 1 shl 20), Charsets.UTF_8))
        val (cur, _) = currentVersion(context)
        val newer = info.takeIf { it.versionCode > cur }
        prefs.updateAvailable = newer?.versionName ?: ""
        Log.i(TAG, "latest ${info.versionName} (${info.versionCode}), current $cur")
        return newer
    }

    private fun parse(text: String): Info {
        val o = JSONObject(text)
        if (o.optInt("format", 1) != 1) throw IOException("更新清单格式不支持")
        val url = o.getString("url")
        if (!url.startsWith(APK_PREFIX) || !url.endsWith(".apk")) throw IOException("更新地址不对")
        val sha = o.getString("sha256").lowercase()
        if (!sha.matches(Regex("[0-9a-f]{64}"))) throw IOException("更新校验值不对")
        val size = o.getLong("size")
        if (size !in 1..MAX_APK) throw IOException("更新大小不对")
        return Info(o.getLong("versionCode"), o.getString("versionName"), url, size, sha, o.optString("notes"))
    }

    /** 下载 APK 到 cache/updates/，校验通过返回文件。后台线程调用 */
    fun download(context: Context, info: Info, onProgress: (Long, Long) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { if (!it.name.contains(info.versionName)) it.delete() }
        val out = File(dir, "wubi-android-${info.versionName}.apk")
        if (out.isFile && out.length() == info.size && Net.sha256(out) == info.sha256) return out
        val part = File(dir, out.name + ".part")
        val sha = Net.download(Net.config(Prefs(context)), info.url, part, info.size + 1) { n, _ -> onProgress(n, info.size) }
        if (part.length() != info.size || sha != info.sha256) { part.delete(); throw IOException("安装包校验失败，请重试") }
        if (!part.renameTo(out)) throw IOException("保存安装包失败")
        return out
    }

    /** Android 8+ 要先允许“安装未知应用” */
    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
