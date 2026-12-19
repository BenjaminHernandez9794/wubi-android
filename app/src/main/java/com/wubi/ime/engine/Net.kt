package com.wubi.ime.engine

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest

/**
 * 下载（在线词库、应用更新共用）：GitHub 加速镜像前缀 + 网络代理。
 * 代理写法：`127.0.0.1:7890`（HTTP）、`http://主机:端口`、`socks5://主机:端口`；留空 = 不用代理。
 */
object Net {
    class Config(val mirror: String, val proxy: Proxy)

    fun config(prefs: Prefs) = Config(prefs.dictMirror, parseProxy(prefs.proxy))

    /** 解析代理地址；格式不对抛 IllegalArgumentException（设置页用来提示） */
    fun parseProxy(text: String): Proxy {
        var s = text.trim()
        if (s.isEmpty()) return Proxy.NO_PROXY
        var type = Proxy.Type.HTTP
        val scheme = s.substringBefore("://", "")
        if (scheme.isNotEmpty()) {
            type = when (scheme.lowercase()) {
                "http", "https" -> Proxy.Type.HTTP
                "socks", "socks5", "socks5h", "socks4" -> Proxy.Type.SOCKS
                else -> throw IllegalArgumentException("不支持的代理类型：$scheme")
            }
            s = s.substringAfter("://")
        }
        s = s.trimEnd('/')
        val host = s.substringBeforeLast(':', "")
        val port = s.substringAfterLast(':', "").toIntOrNull()
        if (host.isEmpty() || port == null || port !in 1..65535) throw IllegalArgumentException("代理要写成 主机:端口")
        return Proxy(type, InetSocketAddress.createUnresolved(host.removePrefix("[").removeSuffix("]"), port))
    }

    /** 镜像前缀拼接（与 update_core.h ApplyMirror 一致）：空 = 直连；没写协议补 https://；末尾补 / */
    fun applyMirror(mirror: String, url: String): String {
        var m = mirror.trim()
        if (m.isEmpty()) return url
        if (!m.startsWith("http://") && !m.startsWith("https://")) m = "https://$m"
        if (!m.endsWith("/")) m += "/"
        return m + url
    }

    /** 跟随 https 跳转打开；返回 200 的连接（调用方负责 disconnect） */
    private fun open(cfg: Config, url: String): HttpURLConnection {
        var u = URL(applyMirror(cfg.mirror, url))
        repeat(6) {
            val c = (u.openConnection(cfg.proxy) as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "wubi-android")
            }
            val code = try { c.responseCode } catch (t: Throwable) { c.disconnect(); throw t }
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                u = URL(u, loc ?: throw IOException("跳转没有地址"))
                if (u.protocol != "https") throw IOException("拒绝非 https 跳转")
                return@repeat
            }
            if (code != 200) { c.disconnect(); throw IOException("HTTP $code") }
            return c
        }
        throw IOException("跳转次数过多")
    }

    fun fetch(cfg: Config, url: String, limit: Long): ByteArray {
        val c = open(cfg, url)
        try { return c.inputStream.use { readLimited(it, limit) } } finally { c.disconnect() }
    }

    /** 下载到文件，边下边算 SHA-256；返回十六进制摘要。onProgress(已下载, 总大小或 -1) */
    fun download(cfg: Config, url: String, out: File, limit: Long, onProgress: (Long, Long) -> Unit = { _, _ -> }): String {
        val c = open(cfg, url)
        try {
            val total = c.contentLengthLong
            val md = MessageDigest.getInstance("SHA-256")
            var n = 0L
            var lastReport = 0L
            c.inputStream.use { inp ->
                out.outputStream().use { os ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val r = inp.read(buf); if (r < 0) break
                        n += r
                        if (n > limit) throw IOException("文件太大")
                        md.update(buf, 0, r); os.write(buf, 0, r)
                        if (n - lastReport > 256 * 1024) { lastReport = n; onProgress(n, total) }
                    }
                }
            }
            onProgress(n, total)
            return hex(md.digest())
        } finally { c.disconnect() }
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

    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp ->
            val buf = ByteArray(1 shl 16)
            while (true) { val r = inp.read(buf); if (r < 0) break; md.update(buf, 0, r) }
        }
        return hex(md.digest())
    }
}
