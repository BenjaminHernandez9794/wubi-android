# 五笔输入法 · 安卓端

86 五笔 + 拼音混输输入法的 Android 版，复用 [wubi](https://github.com/BenjaminHernandez9794/wubi)（Windows 版）的 C++ 引擎和码表。

- 最低 Android 8.0（API 26），arm64-v8a / armeabi-v7a / x86_64
- 不申请网络权限，词库和输入记录只在本机
- 设计方案：[docs/design-v1.md](docs/design-v1.md)，UI 稿：[design/ui-v1/mockup.png](design/ui-v1/mockup.png)

## 目录

```
core/        引擎、码表源、单测（来自 wubi 仓库，见 core/UPSTREAM；不要在这里改引擎）
app/         Android 应用
  src/main/cpp/     JNI 桥（libwubi_jni.so）
  src/main/java/com/wubi/ime/
    engine/         WubiEngine（JNI 封装）、码表安装、设置存储
    ime/            WubiImeService、自绘键盘 KeyboardView、候选栏 CandidateBarView
    settings/       设置 App（Compose）
scripts/     build-dicts.sh 编译码表；sync-core.sh 从 wubi 仓库同步引擎
```

## 构建

需要 JDK 17、Android SDK（compileSdk 35）、NDK 27.2、Python 3。

```bash
./gradlew assembleDebug          # 码表在构建时自动编译进 assets
```

引擎单测（宿主机）：

```bash
cmake -S core -B build/core && cmake --build build/core -j
scripts/build-dicts.sh build/dicts && build/core/engine_tests build/dicts
```

## 发布

推送到 main 时 GitHub Actions 构建 APK（Artifacts）；打 `v*` 标签时发布到 Releases。
正式签名证书放在仓库 Secrets：`WUBI_KEYSTORE_B64`、`WUBI_KEYSTORE_PASSWORD`、`WUBI_KEY_ALIAS`、`WUBI_KEY_PASSWORD`；未配置时用 `app/dev.p12` 开发证书。

## 引擎更新

引擎 bug 修在 wubi 仓库，然后：

```bash
scripts/sync-core.sh ../wubi
```

## 许可

码表来源：极点五笔 86（core/data/src/LICENSE.wubi86_jidian）、rime 简体拼音（LICENSE.pinyin_simp）、OpenCC（LICENSE.opencc）。
