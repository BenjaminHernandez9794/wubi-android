# JNI：native 方法和引擎类名不能混淆
-keepclasseswithmembernames class * { native <methods>; }
-keep class com.wubi.ime.engine.WubiEngine { *; }
