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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wubi.ime.BuildConfig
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
    var test by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("五笔输入法", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("86 五笔 · 五笔拼音混输 · 不联网", color = MaterialTheme.colorScheme.onSurfaceVariant)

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
            Text("也可以长按键盘上的“中/英”键，或点工具栏的“键盘”切换。9 键只用于拼音，五笔请用 26 键。手写离线识别，不联网。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Section("繁体") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("简入繁出", Modifier.weight(1f))
                Switch(checked = traditional, onCheckedChange = { traditional = it; prefs.traditional = it })
            }
            Text("照常用五笔、拼音或手写输入简体，候选和上屏的是繁体（OpenCC 词典，词组优先，如“头发”→“頭髮”）。也可以点键盘工具栏的“简体/繁体”切换。",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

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

        Text("版本 ${BuildConfig.VERSION_NAME} · 码表：极点五笔 86、rime 简体拼音、OpenCC",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
    }
}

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
