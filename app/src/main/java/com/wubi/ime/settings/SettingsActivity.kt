package com.wubi.ime.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wubi.ime.BuildConfig
import com.wubi.ime.engine.AppUpdater
import com.wubi.ime.engine.DictUpdater
import com.wubi.ime.engine.Net
import androidx.compose.material3.LinearProgressIndicator
import com.wubi.ime.engine.InputMode
import com.wubi.ime.engine.KeyboardKind
import com.wubi.ime.engine.Prefs

/** 设置 App（v0.1）：启用引导、输入模式、振动、试打框。完整设置页在 v0.2。 */
class SettingsActivity : ComponentActivity() {
    private val status = mutableStateOf(ImeStatus(enabled = false, selected = false))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs(this)
        DictUpdater.schedule(this)
        setContent {
            MintTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    SettingsScreen(
                        status = status.value,
                        prefs = prefs,
                        onEnable = { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                        onPick = { getSystemService(InputMethodManager::class.java).showInputMethodPicker() },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        status.value = ImeStatus.of(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) status.value = ImeStatus.of(this)  // 输入法选择框关闭后刷新
    }
}

data class ImeStatus(val enabled: Boolean, val selected: Boolean) {
    companion object {
        fun of(context: Context): ImeStatus {
            val imm = context.getSystemService(InputMethodManager::class.java)
            val enabled = imm.enabledInputMethodList.any { it.packageName == context.packageName }
            val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
            return ImeStatus(enabled, current.startsWith(context.packageName + "/"))
        }
    }
}

private val Mint = Color(0xFF2DB39E)
private val MintDark = Color(0xFF127D6C)

@Composable
fun MintTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Color(0xFF7FE3CF), onPrimary = Color(0xFF0E2A25), primaryContainer = Color(0xFF1F4740),
            background = Color(0xFF11181C), surface = Color(0xFF11181C), surfaceVariant = Color(0xFF1D272D))
    } else {
        lightColorScheme(primary = Mint, onPrimary = Color.White, primaryContainer = Color(0xFFE3F6F1),
            onPrimaryContainer = MintDark, background = Color(0xFFF6F8F9), surface = Color(0xFFF6F8F9),
            surfaceVariant = Color.White)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun SettingsScreen(status: ImeStatus, prefs: Prefs, onEnable: () -> Unit, onPick: () -> Unit) {
    var mode by remember { mutableStateOf(prefs.mode) }
    var vibrate by remember { mutableStateOf(prefs.vibrate) }
    var layout by remember { mutableStateOf(prefs.layout) }
    var traditional by remember { mutableStateOf(prefs.traditional) }
    var clipboard by remember { mutableStateOf(prefs.clipboardHistory) }
    var prediction by remember { mutableStateOf(prefs.prediction) }
    var test by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("五笔输入法", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("86 五笔 · 五笔拼音混输 · 输入内容不上传", color = MaterialTheme.colorScheme.onSurfaceVariant)

        Section("启用") {
            Step(1, "在系统设置里开启“五笔输入法”", status.enabled) {
                if (!status.enabled) Button(onClick = onEnable) { Text("去开启") }
            }
            Step(2, "切换到五笔输入法", status.selected) {
                if (status.enabled && !status.selected) Button(onClick = onPick) { Text("切换") }
            }
        }

        Section("输入模式") {
            for ((m, label) in listOf(InputMode.MIXED to "五笔拼音混输", InputMode.WUBI to "纯五笔", InputMode.PINYIN to "纯拼音")) {
                Row(
                    Modifier.fillMaxWidth().selectable(selected = mode == m, onClick = { mode = m; prefs.mode = m }).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = mode == m, onClick = { mode = m; prefs.mode = m })
                    Text(label)
                }
            }
            Text("也可以点键盘候选栏左侧的模式按钮切换。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Section("键盘布局") {
            for (k in KeyboardKind.entries) {
                val enabled = true
                Row(
                    Modifier.fillMaxWidth().selectable(selected = layout == k, enabled = enabled,
                        onClick = { layout = k; prefs.layout = k }).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = layout == k, enabled = enabled, onClick = { layout = k; prefs.layout = k })
                    Text(if (enabled) k.label else k.label + "（不可用）",
                        color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text("也可以长按键盘上的“中/英”键，或点工具栏的“键盘”切换。9 键只用于拼音，五笔请用 26 键。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Section("繁体") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("简入繁出", Modifier.weight(1f))
                Switch(checked = traditional, onCheckedChange = { traditional = it; prefs.traditional = it })
            }
            Text("照常用五笔或拼音输入简体，候选和上屏的是繁体（OpenCC 词典，词组优先，如“头发”→“頭髮”）。也可以点键盘工具栏的“简体/繁体”切换。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Section("联想") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("打字联想", Modifier.weight(1f))
                Switch(checked = prediction, onCheckedChange = { prediction = it; prefs.prediction = it })
            }
            Text("上屏一个字词后，候选栏接着给出常跟在后面的字词（如“中”→“国”“华”），点一下直接上屏，还能接着联想；点右边 × 收起，打字也会自动收起。常连着打的词会记住并排到前面（只存在手机里）。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Section("剪贴板") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("记录剪贴板历史", Modifier.weight(1f))
                Switch(checked = clipboard, onCheckedChange = { clipboard = it; prefs.clipboardHistory = it })
            }
            Text("点键盘工具栏的“剪贴板”查看最近复制的 50 条文字，点一下直接粘贴，长按置顶，× 删除。只存在手机里，不上传；密码框和标记为敏感的内容（Android 13+）不记录。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        UpdateSection(prefs)

        DictSection(prefs)

        NetSection(prefs)

        Section("按键") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("按键振动", Modifier.weight(1f))
                Switch(checked = vibrate, onCheckedChange = { vibrate = it; prefs.vibrate = it })
            }
        }

        Section("试一试") {
            OutlinedTextField(value = test, onValueChange = { test = it }, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("点这里试打，例如 ggtt 王") }, minLines = 3)
            if (!status.selected && status.enabled) OutlinedButton(onClick = onPick) { Text("选择输入法") }
        }

        Text("版本 ${BuildConfig.VERSION_NAME} · 码表：极点五笔 86（MIT）、白霜拼音 rime-frost（GPL-3.0，在线下载）、rime 简体拼音（内置）、OpenCC",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
    }
}

/** 在线词库：当前版本、自动更新、仅 Wi-Fi、镜像、立即检查 */
@Composable
private fun DictSection(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var auto by remember { mutableStateOf(prefs.dictAutoUpdate) }
    var wifi by remember { mutableStateOf(prefs.dictWifiOnly) }
    var current by remember { mutableStateOf(dictStatus(context, prefs)) }
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }

    Section("词库") {
        Text(current)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("自动更新词库", Modifier.weight(1f))
            Switch(checked = auto, onCheckedChange = { auto = it; prefs.dictAutoUpdate = it; DictUpdater.schedule(context) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("只用 Wi-Fi 下载", Modifier.weight(1f))
            Switch(checked = wifi, enabled = auto,
                onCheckedChange = { wifi = it; prefs.dictWifiOnly = it; DictUpdater.schedule(context) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(enabled = !checking, onClick = {
                checking = true; result = "正在检查…"
                scope.launch {
                    val r = withContext(Dispatchers.IO) { DictUpdater.runOnce(context.applicationContext, force = true) }
                    result = r.message; checking = false; current = dictStatus(context, prefs)
                }
            }) { Text("立即检查") }
            if (result.isNotEmpty()) Text(result, Modifier.padding(start = 12.dp), fontSize = 13.sp)
        }
        Text("拼音用白霜拼音（约 61 万词），五笔码表和繁体词典也一起更新。每天在后台检查一次，有新版本就静默下载、校验后换上，不用重启输入法；下载完成前用内置词库。网络只用来下载词库，输入内容不会上传。",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NetSection(prefs: Prefs) {
    var mirror by remember { mutableStateOf(prefs.dictMirror) }
    var proxy by remember { mutableStateOf(prefs.proxy) }
    val proxyError = try { Net.parseProxy(proxy); null } catch (e: IllegalArgumentException) { e.message }
    Section("下载网络") {
        OutlinedTextField(value = proxy, onValueChange = { proxy = it; prefs.proxy = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true, isError = proxyError != null,
            label = { Text("代理地址（可留空）") }, placeholder = { Text("例如 127.0.0.1:7890 或 socks5://192.168.1.2:1080") },
            supportingText = proxyError?.let { { Text(it) } })
        OutlinedTextField(value = mirror, onValueChange = { mirror = it; prefs.dictMirror = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("GitHub 加速镜像（可留空）") }, placeholder = { Text("例如 https://ghfast.top/") })
        Text("在线词库和应用更新都从 GitHub 下载，连不上时可以填代理（HTTP 或 SOCKS5，写 主机:端口；不写类型按 HTTP）或加速镜像（加在下载地址前面）。两个都填时经代理访问镜像。",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun UpdateSection(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (_, curName) = remember { AppUpdater.currentVersion(context) }
    var auto by remember { mutableStateOf(prefs.appAutoCheck) }
    var info by remember { mutableStateOf<AppUpdater.Info?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(-1f) }
    var message by remember { mutableStateOf(prefs.updateAvailable.let { if (it.isEmpty()) "" else "有新版本 $it，点“检查更新”查看" }) }

    fun check() {
        busy = true; message = "正在检查…"
        scope.launch {
            message = try {
                val r = withContext(Dispatchers.IO) { AppUpdater.check(context.applicationContext) }
                info = r
                if (r == null) "已是最新版本" else "发现新版本 ${r.versionName}"
            } catch (t: Throwable) { "检查失败：${t.message ?: t.javaClass.simpleName}" }
            busy = false
        }
    }

    fun downloadAndInstall(i: AppUpdater.Info) {
        if (!AppUpdater.canInstall(context)) {
            message = "请先允许本应用“安装未知应用”，再回来点一次"
            AppUpdater.openInstallPermission(context)
            return
        }
        busy = true; progress = 0f; message = "正在下载…"
        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    AppUpdater.download(context.applicationContext, i) { n, total ->
                        scope.launch { progress = if (total > 0) n.toFloat() / total else -1f }
                    }
                }
                message = "下载完成，按提示安装"
                AppUpdater.install(context, apk)
            } catch (t: Throwable) {
                message = "下载失败：${t.message ?: t.javaClass.simpleName}"
            }
            progress = -1f; busy = false
        }
    }

    Section("应用更新") {
        Text("当前版本 $curName")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("每天自动检查新版本", Modifier.weight(1f))
            Switch(checked = auto, onCheckedChange = { auto = it; prefs.appAutoCheck = it; DictUpdater.schedule(context) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(enabled = !busy, onClick = { check() }) { Text("检查更新") }
            info?.let { i ->
                Button(enabled = !busy, modifier = Modifier.padding(start = 12.dp), onClick = { downloadAndInstall(i) }) {
                    Text("下载并安装")
                }
            }
        }
        if (progress >= 0f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message, fontSize = 13.sp)
        info?.notes?.takeIf { it.isNotBlank() }?.let {
            Text(it.lines().filter { l -> l.isNotBlank() && !l.startsWith("下载") }.map { l -> l.trimStart('#', ' ') }.take(12).joinToString("\n"),
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("新版本从 GitHub 下载，校验通过后交给系统安装，设置和词库都保留。有新版本时键盘工具栏的“设置”上会有小红点。",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun dictStatus(context: Context, prefs: Prefs): String =
    if (DictUpdater.currentOnlineDir(context) != null) "当前：在线词库 ${prefs.dictLabel.ifEmpty { prefs.dictVersion }}（白霜拼音）"
    else "当前：内置词库（rime 简体拼音），在线词库等待下载"

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun Step(n: Int, text: String, done: Boolean, action: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (done) "✓" else "$n", Modifier.padding(end = 12.dp), fontWeight = FontWeight.Bold,
            color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        Text(text, Modifier.weight(1f))
        action()
    }
}
