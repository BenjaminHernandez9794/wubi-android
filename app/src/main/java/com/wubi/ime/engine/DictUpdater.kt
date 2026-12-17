package com.wubi.ime.engine

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * 在线词库：与 Windows 版共用 wubi 仓库预发布 “dicts” 里的词库（CI 每周从白霜拼音、极点五笔、OpenCC 编译）。
 * 每天后台检查一次，有新版本就静默下载 → 校验 SHA-256 → 解压 → 试加载 → 换上；输入法不用重启。
 * 清单格式见 core/data/make_dicts_manifest.py（与 core/tools/update_core.h ParseDictManifest 同样的校验）。
 */
object DictUpdater {
    const val MANIFEST_URL = "https://github.com/BenjaminHernandez9794/wubi/releases/download/dicts/dicts.json"
    private const val FORMAT = 1
    private val NAMES = setOf("pinyin.bin", "wubi86.bin", "s2t.bin")
    private const val MAX_SIZE = 96L shl 20
    private const val JOB_DAILY = 7101
    private const val JOB_NOW = 7102
    private const val TAG = "DictUpdater"

    enum class Result { UPDATED, UP_TO_DATE, DISABLED, FAILED }

    /** 检查结果 + 给设置页看的一句话 */
    data class Outcome(val result: Result, val message: String)

    private val lock = Any()

    /** 安排每天的后台检查；还没有在线词库时再加一个“有网就跑”的一次性任务（失败按 1 小时退避重试） */
    fun schedule(context: Context) {
        val prefs = Prefs(context)
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (!prefs.dictAutoUpdate) {
            js.cancel(JOB_DAILY); js.cancel(JOB_NOW)
            return
        }
        val net = if (prefs.dictWifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY
        val cn = ComponentName(context, DictUpdateJob::class.java)
        val daily = js.getPendingJob(JOB_DAILY)
        if (daily == null || daily.networkType != net) {
            js.schedule(JobInfo.Builder(JOB_DAILY, cn)
                .setRequiredNetworkType(net)
                .setPeriodic(24L * 3600_000L)
                .setPersisted(true)
                .build())
        }
        val hasOnline = currentOnlineDir(context) != null
        val now = js.getPendingJob(JOB_NOW)
        if (!hasOnline && (now == null || now.networkType != net)) {
            js.schedule(JobInfo.Builder(JOB_NOW, cn)
                .setRequiredNetworkType(net)
                .setBackoffCriteria(3600_000L, JobInfo.BACKOFF_POLICY_LINEAR)
                .setPersisted(true)
                .build())
        }
    }

    /** 当前可用的在线词库目录；没有或文件不全返回 null */
    fun currentOnlineDir(context: Context): File? {
        val path = Prefs(context).dictDir
        if (path.isEmpty()) return null
        val dir = File(path)
        return if (NAMES.all { File(dir, it).isFile }) dir else null
    }

    private fun root(context: Context) = File(context.filesDir, "dicts-online")

    /** 镜像前缀拼接（与 update_core.h ApplyMirror 一致）：空 = 直连；没写协议补 https://；末尾补 / */
    fun applyMirror(mirror: String, url: String): String {
        var m = mirror.trim()
        if (m.isEmpty()) return url
        if (!m.startsWith("http://") && !m.startsWith("https://")) m = "https://$m"
        if (!m.endsWith("/")) m += "/"
        return m + url
    }

    /** 在后台线程调用。force = 设置页“立即检查”（关了自动更新也查）。 */
    fun runOnce(context: Context, force: Boolean = false): Outcome = synchronized(lock) {
        val prefs = Prefs(context)
        if (!force && !prefs.dictAutoUpdate) return Outcome(Result.DISABLED, "已关闭自动更新")
        try {
            val m = parseManifest(String(fetch(applyMirror(prefs.dictMirror, MANIFEST_URL), 1 shl 20), Charsets.UTF_8))
            prefs.markDictChecked()
            if (currentOnlineDir(context) != null && m.version <= prefs.dictVersion)
                return Outcome(Result.UP_TO_DATE, "已是最新（${prefs.dictLabel.ifEmpty { prefs.dictVersion }}）")
            val dir = File(root(context), m.version).apply { mkdirs() }
            for (f in m.files) install(prefs, f, dir)
            // 试加载一遍，坏了不换
            WubiEngine().use { e -> e.load(dir.absolutePath)?.let { throw IOException("词库加载失败：$it") } }
            val previous = prefs.dictDir
            prefs.setOnlineDict(dir.absolutePath, m.version, m.label)
            // 只留这一版和上一版（上一版可能还被输入法映射着，下次再删）
            root(context).listFiles()?.forEach {
                if (it.absolutePath != dir.absolutePath && it.absolutePath != previous) it.deleteRecursively()
            }
            context.getSystemService(JobScheduler::class.java)?.cancel(JOB_NOW)
            Log.i(TAG, "online dict ${m.version} installed")
            Outcome(Result.UPDATED, "已更新到 ${m.label}")
        } catch (t: Throwable) {
            Log.w(TAG, "update failed", t)
            Outcome(Result.FAILED, "更新失败：${t.message ?: t.javaClass.simpleName}")
        }
    }

    private data class DictFile(val name: String, val url: String, val size: Long, val sha256: String,
                                val rawSize: Long, val rawSha256: String)
    private data class Manifest(val version: String, val label: String, val files: List<DictFile>)

    private val HEX64 = Regex("[0-9a-f]{64}")

    private fun parseManifest(text: String): Manifest {
        val o = JSONObject(text)
        val version = o.getString("version")
        if (!version.matches(Regex("\\d{8,14}"))) throw IOException("清单版本号不对")
        if (o.getInt("format") != FORMAT) throw IOException("词库格式 ${o.getInt("format")} 不支持，请升级输入法")
        val arr = o.getJSONArray("files")
        val files = (0 until arr.length()).map { i ->
            val f = arr.getJSONObject(i)
            DictFile(f.getString("name"), f.getString("url"), f.getLong("size"), f.getString("sha256").lowercase(),
                f.getLong("raw_size"), f.getString("raw_sha256").lowercase())
        }
        if (files.map { it.name }.toSet() != NAMES || files.size != NAMES.size) throw IOException("清单文件列表不对")
        for (f in files) {
            if (!f.url.startsWith("https://github.com/")) throw IOException("清单地址不对")
            if (!f.sha256.matches(HEX64) || !f.rawSha256.matches(HEX64)) throw IOException("清单校验值不对")
            if (f.size !in 1..MAX_SIZE || f.rawSize !in 1..MAX_SIZE) throw IOException("清单大小不对")
        }
        return Manifest(version, o.optString("label", version), files)
    }

    /** 下载一个文件到 dir/name；已有且校验通过的跳过（断点后重跑接着来） */
    private fun install(prefs: Prefs, f: DictFile, dir: File) {
        val out = File(dir, f.name)
        if (out.isFile && out.length() == f.rawSize && sha256(out) == f.rawSha256) return
        var last: Throwable? = null
        repeat(3) { attempt ->
            try {
                val gz = fetch(applyMirror(prefs.dictMirror, f.url), f.size + 1)
                if (gz.size.toLong() != f.size || sha256(gz) != f.sha256) throw IOException("${f.name} 校验失败")
                val part = File(dir, f.name + ".part")
                val md = MessageDigest.getInstance("SHA-256")
                var n = 0L
                GZIPInputStream(gz.inputStream()).use { inp ->
                    part.outputStream().use { os ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val r = inp.read(buf); if (r < 0) break
                            n += r
                            if (n > f.rawSize) throw IOException("${f.name} 解压后大小不对")
                            md.update(buf, 0, r); os.write(buf, 0, r)
                        }
                    }
                }
                if (n != f.rawSize || hex(md.digest()) != f.rawSha256) { part.delete(); throw IOException("${f.name} 解压校验失败") }
                if (!part.renameTo(out)) throw IOException("${f.name} 写入失败")
                return
            } catch (t: Throwable) {
                last = t
                if (attempt < 2) Thread.sleep(3000L * (attempt + 1))
            }
        }
        throw last ?: IOException("${f.name} 下载失败")
    }

    private fun fetch(url: String, limit: Long): ByteArray {
        var u = URL(url)
        repeat(6) {
            val c = (u.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "wubi-android")
            }
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    u = URL(u, c.getHeaderField("Location") ?: throw IOException("跳转没有地址"))
                    if (u.protocol != "https") throw IOException("拒绝非 https 跳转")
                    return@repeat
                }
                if (code != 200) throw IOException("HTTP $code")
                return c.inputStream.use { readLimited(it, limit) }
            } finally { c.disconnect() }
        }
        throw IOException("跳转次数过多")
    }

    private fun readLimited(inp: InputStream, limit: Long): ByteArray {
        val bos = java.io.ByteArrayOutputStream()
        val buf = ByteArray(1 shl 16)
        var total = 0L
        while (true) {
            val r = inp.read(buf); if (r < 0) break
            total += r
            if (total > limit) throw IOException("文件太大")
            bos.write(buf, 0, r)
        }
        return bos.toByteArray()
    }

    private fun sha256(b: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(b))
    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp ->
            val buf = ByteArray(1 shl 16)
            while (true) { val r = inp.read(buf); if (r < 0) break; md.update(buf, 0, r) }
        }
        return hex(md.digest())
    }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}

/** JobScheduler 入口：每天一次 + 首次“有网就跑” */
class DictUpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            val r = DictUpdater.runOnce(applicationContext)
            jobFinished(params, r.result == DictUpdater.Result.FAILED && !params.jobInfoIsPeriodic())
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    private fun JobParameters.jobInfoIsPeriodic() = jobId == 7101
}
