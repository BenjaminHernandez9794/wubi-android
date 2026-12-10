package com.wubi.ime.engine

/** 输入模式，序号与 C++ wubi::InputMode 一致。 */
enum class InputMode { WUBI, MIXED, PINYIN }

/** 候选来源，序号与 C++ wubi::CandidateSource 一致。 */
enum class CandidateSource { WUBI, WUBI_HINT, PINYIN, SENTENCE, COMPLETION }

data class Candidate(val text: String, val comment: String, val source: CandidateSource)

data class ComposeContext(
    val preedit: String,
    val input: String,
    val pageIndex: Int,
    val highlighted: Int,
    val hasPrev: Boolean,
    val hasNext: Boolean,
    val candidates: List<Candidate>,
) {
    /** 手写时没有编码，只有候选，也算组字中（候选栏显示候选而不是工具栏） */
    val composing: Boolean get() = input.isNotEmpty() || preedit.isNotEmpty() || candidates.isNotEmpty()

    companion object {
        val EMPTY = ComposeContext("", "", 0, 0, false, false, emptyList())
    }
}

/** 引擎配置；对应 C++ wubi::Config。 */
data class EngineConfig(
    val mode: InputMode = InputMode.MIXED,
    val pageSize: Int = 9,
    val autoCommitUnique: Boolean = true,
    val fifthCodeCommit: Boolean = true,
    val prefixHints: Boolean = true,
    val pinyinWubiHint: Boolean = true,
    val chinesePunct: Boolean = true,
    val fullShape: Boolean = false,
    val learnWords: Boolean = true,
    val adaptivePinyin: Boolean = true,
    val adaptiveWubi: Boolean = false,
    val tempPinyin: Boolean = true,
    val smartPunct: Boolean = true,
    val shortcuts: Boolean = true,
    val traditional: Boolean = false,
    val emptyCodeClear: Boolean = false,
) {
    internal fun flags(): Int {
        val bits = listOf(
            autoCommitUnique, fifthCodeCommit, prefixHints, pinyinWubiHint, chinesePunct, fullShape,
            learnWords, adaptivePinyin, adaptiveWubi, tempPinyin, smartPunct, shortcuts, traditional,
            emptyCodeClear,
        )
        var f = 0
        bits.forEachIndexed { i, b -> if (b) f = f or (1 shl i) }
        return f
    }
}

/**
 * C++ 五笔引擎的薄封装。非线程安全：只在 IME 主线程使用。
 *
 * 按键结果：null 表示引擎不处理（交给编辑框），空串表示已处理但没有上屏文本。
 */
class WubiEngine : AutoCloseable {
    private var handle: Long = nativeCreate()

    /** 加载 dataDir 下的 wubi86.bin / pinyin.bin（s2t.bin 可选），失败返回错误信息。 */
    fun load(dataDir: String): String? = nativeLoad(handle, dataDir)

    fun openUserDict(path: String): Boolean = nativeOpenUserDict(handle, path)
    fun flushUserDict() = nativeFlushUserDict(handle)

    fun processKey(code: Key, ch: Char = '\u0000'): String? = nativeProcessKey(handle, code.ordinal, ch.code)
    fun processChar(ch: Char): String? = nativeProcessKey(handle, Key.CHAR.ordinal, ch.code)
    fun selectOnPage(index: Int): String? = nativeSelectOnPage(handle, index)
    fun takeRawInput(): String = nativeTakeRawInput(handle)
    fun reset() = nativeReset(handle)
    fun resetPunctState() = nativeResetPunctState(handle)
    fun notePassthrough(ch: Char) = nativeNotePassthrough(handle, ch.code)
    fun setAsciiMode(ascii: Boolean) = nativeSetAsciiMode(handle, ascii)
    val composing: Boolean get() = nativeIsComposing(handle)

    fun setConfig(c: EngineConfig) = nativeSetConfig(handle, c.mode.ordinal, c.pageSize.coerceIn(1, 9), c.flags())

    fun addUserWord(text: String): String = nativeAddUserWord(handle, text)
    /** 五笔编码（单字给全码），没有返回空串 */
    fun codeFor(text: String): String = nativeCodeFor(handle, text)
    /** 繁体词典（s2t.bin）是否已加载 */
    val traditionalAvailable: Boolean get() = nativeTraditionalAvailable(handle)
    /** 按当前设置输出：开了简入繁出就转繁体（手写候选用） */
    fun output(text: String): String = nativeOutput(handle, text)

    // ---- 9 键拼音：打开后用 t9Digit 输入数字，候选、空格、退格、回车照常走 processKey/selectOnPage ----
    fun setT9(on: Boolean) = nativeSetT9(handle, on)
    /** d 为 '1'..'9'（1 = 分词）；返回值约定同 processKey */
    fun t9Digit(d: Char): String? = nativeT9Digit(handle, d.code)
    fun t9Pick(index: Int): Boolean = nativeT9Pick(handle, index)
    /** 音节栏：组字时可选的首段音节 */
    fun t9Syllables(): List<String> = nativeT9Syllables(handle).toList()

    fun context(): ComposeContext {
        val a = nativeContext(handle)
        val n = (a.size - 6) / 3
        val sources = CandidateSource.entries
        val cands = List(n) { i ->
            Candidate(a[6 + i * 3], a[7 + i * 3], sources.getOrElse(a[8 + i * 3].toInt()) { CandidateSource.WUBI })
        }
        return ComposeContext(a[0], a[1], a[2].toInt(), a[3].toInt(), a[4] == "1", a[5] == "1", cands)
    }

    override fun close() {
        if (handle != 0L) {
            nativeFlushUserDict(handle)
            nativeDestroy(handle)
            handle = 0L
        }
    }

    /** 序号与 C++ wubi::KeyEvent::Code 一致。 */
    enum class Key { CHAR, SPACE, ENTER, BACKSPACE, ESCAPE, UP, DOWN, PAGE_UP, PAGE_DOWN }

    private companion object {
        init { System.loadLibrary("wubi_jni") }

        @JvmStatic external fun nativeCreate(): Long
        @JvmStatic external fun nativeDestroy(h: Long)
        @JvmStatic external fun nativeLoad(h: Long, dir: String): String?
        @JvmStatic external fun nativeOpenUserDict(h: Long, path: String): Boolean
        @JvmStatic external fun nativeFlushUserDict(h: Long)
        @JvmStatic external fun nativeProcessKey(h: Long, code: Int, ch: Int): String?
        @JvmStatic external fun nativeSelectOnPage(h: Long, i: Int): String?
        @JvmStatic external fun nativeTakeRawInput(h: Long): String
        @JvmStatic external fun nativeReset(h: Long)
        @JvmStatic external fun nativeResetPunctState(h: Long)
        @JvmStatic external fun nativeNotePassthrough(h: Long, c: Int)
        @JvmStatic external fun nativeSetAsciiMode(h: Long, v: Boolean)
        @JvmStatic external fun nativeIsComposing(h: Long): Boolean
        @JvmStatic external fun nativeSetConfig(h: Long, mode: Int, pageSize: Int, flags: Int)
        @JvmStatic external fun nativeContext(h: Long): Array<String>
        @JvmStatic external fun nativeAddUserWord(h: Long, text: String): String
        @JvmStatic external fun nativeCodeFor(h: Long, text: String): String
        @JvmStatic external fun nativeTraditionalAvailable(h: Long): Boolean
        @JvmStatic external fun nativeOutput(h: Long, text: String): String
        @JvmStatic external fun nativeSetT9(h: Long, v: Boolean)
        @JvmStatic external fun nativeT9Digit(h: Long, d: Int): String?
        @JvmStatic external fun nativeT9Pick(h: Long, i: Int): Boolean
        @JvmStatic external fun nativeT9Syllables(h: Long): Array<String>
    }
}
