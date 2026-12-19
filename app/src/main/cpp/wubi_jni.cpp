// JNI 桥：把 wubi::Engine 暴露给 Kotlin（com.wubi.ime.engine.WubiEngine）。
// 所有调用都在 IME 主线程，一个 Engine 实例对应一个 InputMethodService。
#include <jni.h>

#include <string>
#include <vector>

#include "wubi/engine.h"

namespace {

wubi::Engine* E(jlong h) { return reinterpret_cast<wubi::Engine*>(h); }

std::string ToStd(JNIEnv* env, jstring s) {
  if (!s) return {};
  const char* c = env->GetStringUTFChars(s, nullptr);
  // GetStringUTFChars 给的是 Modified UTF-8；补充平面字符另走 ToStdUtf16
  std::string out(c);
  env->ReleaseStringUTFChars(s, c);
  return out;
}

// 正确处理补充平面（生僻字、emoji）的 UTF-16 -> UTF-8
std::string ToStdUtf16(JNIEnv* env, jstring s) {
  if (!s) return {};
  const jsize n = env->GetStringLength(s);
  const jchar* p = env->GetStringChars(s, nullptr);
  std::string out;
  out.reserve(n * 3);
  for (jsize i = 0; i < n; ++i) {
    uint32_t cp = p[i];
    if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < n && p[i + 1] >= 0xDC00 && p[i + 1] <= 0xDFFF) {
      cp = 0x10000 + ((cp - 0xD800) << 10) + (p[i + 1] - 0xDC00);
      ++i;
    }
    if (cp < 0x80) out.push_back(static_cast<char>(cp));
    else if (cp < 0x800) { out.push_back(0xC0 | (cp >> 6)); out.push_back(0x80 | (cp & 0x3F)); }
    else if (cp < 0x10000) { out.push_back(0xE0 | (cp >> 12)); out.push_back(0x80 | ((cp >> 6) & 0x3F)); out.push_back(0x80 | (cp & 0x3F)); }
    else { out.push_back(0xF0 | (cp >> 18)); out.push_back(0x80 | ((cp >> 12) & 0x3F)); out.push_back(0x80 | ((cp >> 6) & 0x3F)); out.push_back(0x80 | (cp & 0x3F)); }
  }
  env->ReleaseStringChars(s, p);
  return out;
}

// UTF-8 -> jstring（NewStringUTF 不认 4 字节 UTF-8，自己转 UTF-16）
jstring ToJ(JNIEnv* env, const std::string& s) {
  std::vector<jchar> u;
  u.reserve(s.size());
  for (size_t i = 0; i < s.size();) {
    unsigned char c = s[i];
    uint32_t cp;
    int len;
    if (c < 0x80) { cp = c; len = 1; }
    else if ((c >> 5) == 6) { cp = c & 0x1F; len = 2; }
    else if ((c >> 4) == 14) { cp = c & 0x0F; len = 3; }
    else if ((c >> 3) == 30) { cp = c & 0x07; len = 4; }
    else { ++i; continue; }
    if (i + len > s.size()) break;
    for (int k = 1; k < len; ++k) cp = (cp << 6) | (s[i + k] & 0x3F);
    i += len;
    if (cp >= 0x10000) {
      cp -= 0x10000;
      u.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
      u.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
    } else {
      u.push_back(static_cast<jchar>(cp));
    }
  }
  return env->NewString(u.data(), static_cast<jsize>(u.size()));
}

// 结果约定：null = 引擎不处理（交给编辑框）；"" = 已处理无上屏；否则为上屏文本
jstring Result(JNIEnv* env, const wubi::KeyResult& r) {
  if (!r.handled) return nullptr;
  return ToJ(env, r.commit);
}

}  // namespace

#define JNI_FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_wubi_ime_engine_WubiEngine_##name

JNI_FN(jlong, nativeCreate)(JNIEnv*, jclass) { return reinterpret_cast<jlong>(new wubi::Engine()); }

JNI_FN(void, nativeDestroy)(JNIEnv*, jclass, jlong h) { delete E(h); }

JNI_FN(jstring, nativeLoad)(JNIEnv* env, jclass, jlong h, jstring dir) {
  std::string err;
  if (E(h)->Load(ToStd(env, dir), &err)) return nullptr;
  return ToJ(env, err.empty() ? "load failed" : err);
}

JNI_FN(jboolean, nativeOpenUserDict)(JNIEnv* env, jclass, jlong h, jstring path) {
  return E(h)->OpenUserDict(ToStd(env, path)) ? JNI_TRUE : JNI_FALSE;
}

JNI_FN(jstring, nativeProcessKey)(JNIEnv* env, jclass, jlong h, jint code, jint ch) {
  wubi::KeyEvent k;
  k.code = static_cast<wubi::KeyEvent::Code>(code);
  k.ch = static_cast<char>(ch);
  return Result(env, E(h)->ProcessKey(k));
}

JNI_FN(jstring, nativeSelectOnPage)(JNIEnv* env, jclass, jlong h, jint i) {
  return Result(env, E(h)->SelectOnPage(i));
}

JNI_FN(jstring, nativeTakeRawInput)(JNIEnv* env, jclass, jlong h) { return ToJ(env, E(h)->TakeRawInput()); }

JNI_FN(void, nativeReset)(JNIEnv*, jclass, jlong h) { E(h)->Reset(); }

JNI_FN(void, nativeResetPunctState)(JNIEnv*, jclass, jlong h) { E(h)->ResetPunctState(); }

JNI_FN(void, nativeNotePassthrough)(JNIEnv*, jclass, jlong h, jint c) { E(h)->NotePassthrough(static_cast<char>(c)); }

JNI_FN(void, nativeSetAsciiMode)(JNIEnv*, jclass, jlong h, jboolean v) { E(h)->set_ascii_mode(v == JNI_TRUE); }

JNI_FN(jboolean, nativeIsComposing)(JNIEnv*, jclass, jlong h) { return E(h)->composing() ? JNI_TRUE : JNI_FALSE; }

// flags 位：0 自动上屏唯一 1 五码顶字 2 逐码提示 3 拼音带五笔码 4 中文标点 5 全角 6 造词
//          7 拼音调频 8 五笔调频 9 临时拼音 10 智能标点 11 快捷输入 12 简入繁出 13 空码清屏
JNI_FN(void, nativeSetConfig)(JNIEnv*, jclass, jlong h, jint mode, jint page_size, jint flags) {
  auto& c = E(h)->config();
  c.mode = static_cast<wubi::InputMode>(mode);
  c.page_size = page_size;
  auto bit = [flags](int b) { return (flags >> b) & 1; };
  c.auto_commit_unique = bit(0);
  c.fifth_code_commit = bit(1);
  c.prefix_hints = bit(2);
  c.pinyin_wubi_hint = bit(3);
  c.chinese_punct = bit(4);
  c.full_shape = bit(5);
  c.learn_words = bit(6);
  c.adaptive_pinyin = bit(7);
  c.adaptive_wubi = bit(8);
  c.temp_pinyin = bit(9);
  c.smart_punct = bit(10);
  c.shortcuts = bit(11);
  c.traditional = bit(12) && E(h)->traditional_available();
  c.empty_code_clear = bit(13);
  c.comma_period_paging = false;
  E(h)->Reset();
}

// 上下文压平成字符串数组：[preedit, input, pageIndex, highlighted, hasPrev, hasNext, text0, comment0, src0, ...]
JNI_FN(jobjectArray, nativeContext)(JNIEnv* env, jclass, jlong h) {
  const wubi::Context& c = E(h)->context();
  const bool composing = E(h)->composing();
  const size_t n = composing ? c.page.size() : 0;
  jclass sc = env->FindClass("java/lang/String");
  jobjectArray arr = env->NewObjectArray(static_cast<jsize>(6 + n * 3), sc, nullptr);
  auto put = [&](jsize i, const std::string& s) {
    jstring js = ToJ(env, s);
    env->SetObjectArrayElement(arr, i, js);
    env->DeleteLocalRef(js);
  };
  put(0, composing ? c.preedit : std::string());
  put(1, composing ? c.input : std::string());
  put(2, std::to_string(c.page_index));
  put(3, std::to_string(c.highlighted));
  put(4, composing && c.has_prev ? "1" : "0");
  put(5, composing && c.has_next ? "1" : "0");
  for (size_t i = 0; i < n; ++i) {
    put(static_cast<jsize>(6 + i * 3), c.page[i].text);
    put(static_cast<jsize>(7 + i * 3), c.page[i].comment);
    put(static_cast<jsize>(8 + i * 3), std::to_string(static_cast<int>(c.page[i].source)));
  }
  return arr;
}

JNI_FN(jstring, nativeAddUserWord)(JNIEnv* env, jclass, jlong h, jstring text) {
  return ToJ(env, E(h)->AddUserWord(ToStdUtf16(env, text)));
}

JNI_FN(void, nativeFlushUserDict)(JNIEnv*, jclass, jlong h) { E(h)->user_dict().Flush(); }

// ---- 9 键拼音 ----

JNI_FN(void, nativeSetT9)(JNIEnv*, jclass, jlong h, jboolean v) { E(h)->set_t9(v == JNI_TRUE); }

JNI_FN(jstring, nativeT9Digit)(JNIEnv* env, jclass, jlong h, jint d) {
  return Result(env, E(h)->T9Digit(static_cast<char>(d)));
}

JNI_FN(jboolean, nativeT9Pick)(JNIEnv*, jclass, jlong h, jint i) {
  return E(h)->T9PickSyllable(i) ? JNI_TRUE : JNI_FALSE;
}

JNI_FN(jobjectArray, nativeT9Syllables)(JNIEnv* env, jclass, jlong h) {
  const auto& v = E(h)->context().t9_syllables;
  jclass sc = env->FindClass("java/lang/String");
  jobjectArray arr = env->NewObjectArray(static_cast<jsize>(v.size()), sc, nullptr);
  for (size_t i = 0; i < v.size(); ++i) {
    jstring s = ToJ(env, v[i]);
    env->SetObjectArrayElement(arr, static_cast<jsize>(i), s);
    env->DeleteLocalRef(s);
  }
  return arr;
}

// 单字/词的五笔编码（手写候选旁边显示用），无法编码返回空串
JNI_FN(jstring, nativeCodeFor)(JNIEnv* env, jclass, jlong h, jstring text) {
  return ToJ(env, E(h)->CodeFor(ToStdUtf16(env, text)));
}

JNI_FN(jboolean, nativeTraditionalAvailable)(JNIEnv*, jclass, jlong h) {
  return E(h)->traditional_available() ? JNI_TRUE : JNI_FALSE;
}

JNI_FN(jstring, nativeOutput)(JNIEnv* env, jclass, jlong h, jstring text) {
  return ToJ(env, E(h)->Output(ToStdUtf16(env, text)));
}

// ---- 联想（com.wubi.ime.engine.Predictor）----
// Build 在后台线程做完后才交给主线程用，之后所有调用都在主线程。
#include "predictor.h"

#define PRED_FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_wubi_ime_engine_Predictor_##name

static wubi::Predictor* P(jlong h) { return reinterpret_cast<wubi::Predictor*>(h); }

PRED_FN(jlong, nativeCreate)(JNIEnv*, jclass) { return reinterpret_cast<jlong>(new wubi::Predictor()); }

PRED_FN(void, nativeDestroy)(JNIEnv*, jclass, jlong h) { delete P(h); }

PRED_FN(jstring, nativeBuild)(JNIEnv* env, jclass, jlong h, jstring pinyinBin, jstring userPath) {
  P(h)->OpenUser(ToStd(env, userPath));
  std::string err;
  if (P(h)->Build(ToStd(env, pinyinBin), &err)) return nullptr;
  return ToJ(env, err.empty() ? "build failed" : err);
}

PRED_FN(jobjectArray, nativePredict)(JNIEnv* env, jclass, jlong h, jstring context, jint limit, jint charset) {
  auto v = P(h)->Predict(ToStdUtf16(env, context), limit, charset);
  jclass sc = env->FindClass("java/lang/String");
  jobjectArray arr = env->NewObjectArray(static_cast<jsize>(v.size()), sc, nullptr);
  for (size_t i = 0; i < v.size(); ++i) {
    jstring s = ToJ(env, v[i]);
    env->SetObjectArrayElement(arr, static_cast<jsize>(i), s);
    env->DeleteLocalRef(s);
  }
  return arr;
}

PRED_FN(void, nativeLearnPair)(JNIEnv* env, jclass, jlong h, jstring prev, jstring next) {
  P(h)->LearnPair(ToStdUtf16(env, prev), ToStdUtf16(env, next));
}

PRED_FN(void, nativeSave)(JNIEnv*, jclass, jlong h) { P(h)->SaveUser(); }
