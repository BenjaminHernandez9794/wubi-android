# 五笔输入法（安卓端）设计方案 v1

## 1. 目标与范围
- 平台：Android 8.0（API 26）及以上；arm64-v8a、armeabi-v7a，另出 x86_64 供模拟器
- 功能与 Windows 版一致：86 五笔、五笔拼音混输、纯五笔/纯拼音、逐码提示、拼音带五笔编码提示、z 键临时拼音、用户词库（造词/调频/导入导出）、智能标点、快捷输入（rq/sj/xq、zv 符号）、简入繁出
- 第一版不做：手写、语音、云输入、皮肤商店、九宫格拼音

## 2. 总体架构：复用 Windows 版 C++ 引擎
1. 引擎（C++17，平台无关）：直接复用 wubi 仓库的 engine/ 和 data/，以副本方式放在 core/（私有仓库做 submodule 时 Actions 拉不到），用 scripts/sync-core.sh 同步，修一次两端同步
2. JNI 桥 libwubi_jni.so：Engine 生命周期、processKey、selectOnPage、context 转 Kotlin 对象、用户词库操作、配置同步；所有调用在 IME 主线程，单键处理 <1ms
3. Kotlin 前端：
   - WubiImeService（InputMethodService）：按键 → 引擎 → setComposingText / commitText
   - 键盘视图：自绘 View（Canvas），不用 Compose，保证按键延迟最低
   - 候选栏：横向候选 + 展开全屏候选网格
4. 设置 App：Jetpack Compose + Material 3，延续“清新薄荷”配色

## 3. 数据
- 码表 wubi86.bin、pinyin.bin、s2t.bin 构建时由 Python 脚本编译，放 assets（noCompress）
- 首次启动或版本升级时拷到 filesDir，引擎 mmap 只读加载
- 用户词库：filesDir/user_dict；导入导出走系统文件选择器（SAF），与 Windows 版词库格式通用
- 配置：DataStore 存储，变更时推送到引擎 Config

## 4. 软键盘交互
- 布局：26 键全键盘；键面可显示五笔字根小字（新手模式，可关）
- 符号层：数字、中英文符号、全角；长按字母出数字/符号，上滑直接输上档字符
- 空格：点击上屏首选；左右滑动移动光标；长按切换输入模式（纯五笔/混输/纯拼音）
- 退格：长按连续删除，上滑清空组字
- 中/英切换键；Shift 单击大写、双击锁定
- 候选栏：左侧显示当前编码，候选右侧灰字为五笔编码/逐码提示，点 ⌄ 展开全部候选，长按候选可删除用户词
- 回车键按输入框 imeOptions 显示“搜索/发送/下一项/完成”
- 振动与按键音可调；键盘高度可调；单手模式；深浅色跟随系统

## 5. 输入框类型感知
- 密码框：强制英文，不显示候选，不记录任何输入
- 数字/电话：直接弹数字键盘
- 邮箱/网址：默认英文
- 应用要求不学习（IME_FLAG_NO_PERSONALIZED_LEARNING，如无痕模式）：不造词、不调频

## 6. 实体键盘
- onKeyDown 转成引擎 KeyEvent，按键规则与 Windows 版一致（Shift 中英切换、空格上屏、; ' 选二三候选、- = 翻页）
- 连实体键盘时隐藏软键盘，只显示候选条

## 7. 隐私与权限
- 不申请网络权限，词库和输入记录只在本机
- 仅需 VIBRATE 权限

## 8. 工程结构
```
wubi-android/
  core/                  wubi 仓库 engine/ data/ tests/ 的副本（scripts/sync-core.sh 同步，core/UPSTREAM 记录来源提交）
  app/
    src/main/cpp/        JNI 桥 + CMakeLists（引用 core/engine）
    src/main/java/...    ime/（服务、键盘视图、候选栏）settings/（Compose 设置页）
    src/main/assets/     编译好的码表（构建时生成）
  buildSrc 或 gradle 任务：调 core/data/compile_*.py 生成 .bin
  .github/workflows/     构建 APK、跑引擎单测、打 tag 发布到 Releases
```

## 9. 构建与发布
- Gradle（AGP 8.x）、Kotlin 2.x、NDK r27、CMake externalNativeBuild
- GitHub Actions：每次推送构建 debug APK；打 tag 时用仓库 Secrets 里的签名证书出 release APK，发布到 Releases
- 性能目标：键盘弹出 <300ms，按键到候选刷新 <16ms，常驻内存 <60MB

## 10. 里程碑
- v0.1：引擎接入 + 基础全键盘 + 候选栏，能在任意 App 里打五笔/拼音
- v0.2：完整交互（符号层、长按/滑动、展开候选、输入框感知）+ 设置 App + 用户词库
- v0.3：实体键盘、字根提示、主题与键盘高度、快捷输入、简入繁出
- v0.4：稳定性、多机型适配、正式签名发布
