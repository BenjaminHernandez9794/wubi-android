// 手写识别 JNI（com.wubi.ime.engine.Handwriting）：Zinnia 识别器，模型直接从 APK 资源映射。
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <jni.h>

#include <string>

#include "zinnia.h"

namespace {

struct Hw {
  AAsset* asset = nullptr;
  zinnia::Recognizer* rec = nullptr;
  ~Hw() {
    delete rec;
    if (asset) AAsset_close(asset);
  }
};

Hw* H(jlong h) { return reinterpret_cast<Hw*>(h); }

}  // namespace

#define HW_FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_wubi_ime_engine_Handwriting_##name

// 打开 assets 里的模型（必须不压缩存放），失败返回 0
HW_FN(jlong, nativeOpen)(JNIEnv* env, jclass, jobject jam, jstring jpath) {
  AAssetManager* am = AAssetManager_fromJava(env, jam);
  if (!am) return 0;
  const char* p = env->GetStringUTFChars(jpath, nullptr);
  AAsset* a = AAssetManager_open(am, p, AASSET_MODE_BUFFER);
  env->ReleaseStringUTFChars(jpath, p);
  if (!a) return 0;
  const void* buf = AAsset_getBuffer(a);
  const off_t len = AAsset_getLength(a);
  if (!buf || len <= 0) { AAsset_close(a); return 0; }
  Hw* hw = new Hw();
  hw->asset = a;
  hw->rec = zinnia::Recognizer::create();
  if (!hw->rec->open(static_cast<const char*>(buf), static_cast<size_t>(len))) {
    delete hw;
    return 0;
  }
  return reinterpret_cast<jlong>(hw);
}

HW_FN(void, nativeClose)(JNIEnv*, jclass, jlong h) { delete H(h); }

// strokes：x0,y0,x1,y1,...，笔画之间用一对 -1,-1 分隔；返回 n 个候选（UTF-8 汉字）
HW_FN(jobjectArray, nativeRecognize)(JNIEnv* env, jclass, jlong h, jfloatArray jpts, jint width, jint height, jint n) {
  jclass sc = env->FindClass("java/lang/String");
  if (!h) return env->NewObjectArray(0, sc, nullptr);
  const jsize len = env->GetArrayLength(jpts);
  jfloat* pts = env->GetFloatArrayElements(jpts, nullptr);
  zinnia::Character* c = zinnia::Character::create();
  c->set_width(width);
  c->set_height(height);
  int stroke = 0;
  bool any = false;
  for (jsize i = 0; i + 1 < len; i += 2) {
    if (pts[i] < 0 && pts[i + 1] < 0) {
      if (any) { ++stroke; any = false; }
      continue;
    }
    c->add(stroke, static_cast<int>(pts[i]), static_cast<int>(pts[i + 1]));
    any = true;
  }
  env->ReleaseFloatArrayElements(jpts, pts, JNI_ABORT);
  zinnia::Result* r = H(h)->rec->classify(*c, static_cast<size_t>(n));
  delete c;
  const jsize m = r ? static_cast<jsize>(r->size()) : 0;
  jobjectArray arr = env->NewObjectArray(m, sc, nullptr);
  for (jsize i = 0; i < m; ++i) {
    // 模型里都是 BMP 汉字，NewStringUTF 足够
    jstring s = env->NewStringUTF(r->value(i));
    env->SetObjectArrayElement(arr, i, s);
    env->DeleteLocalRef(s);
  }
  delete r;
  return arr;
}
