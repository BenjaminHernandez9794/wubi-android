plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val versionNameStr = "0.2.0"
val versionCodeInt = 4

// 码表在构建时由 core/data 下的 Python 脚本编译，不进仓库
val dictOut = layout.buildDirectory.dir("generated/dictAssets")
val generateDicts by tasks.registering(Exec::class) {
    val core = rootProject.file("core/data")
    inputs.dir(core)
    outputs.dir(dictOut)
    commandLine("bash", rootProject.file("scripts/build-dicts.sh").absolutePath,
        dictOut.get().dir("dicts").asFile.absolutePath)
}

// 手写模型（Tegaki/Zinnia，LGPL-2.1）构建时下载并校验，不进仓库；HW_MODEL=light|full
val hwModel = providers.environmentVariable("HW_MODEL").orElse("light")
val fetchHwModel by tasks.registering(Exec::class) {
    inputs.property("kind", hwModel)
    outputs.dir(dictOut.map { it.dir("hw") })
    commandLine("bash", rootProject.file("scripts/fetch-hw-model.sh").absolutePath,
        dictOut.get().dir("hw").asFile.absolutePath, hwModel.get())
}

android {
    namespace = "com.wubi.ime"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.wubi.ime"
        minSdk = 26
        targetSdk = 35
        versionCode = versionCodeInt
        versionName = versionNameStr
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    signingConfigs {
        // 正式证书从环境变量读（CI 里来自仓库 Secrets）；没有就用仓库里的开发证书 app/dev.p12
        create("release") {
            val ks = System.getenv("WUBI_KEYSTORE")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("WUBI_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WUBI_KEY_ALIAS")
                keyPassword = System.getenv("WUBI_KEY_PASSWORD")
            } else {
                storeFile = file("dev.p12")
                storeType = "pkcs12"
                storePassword = "wubidev"
                keyAlias = "wubidev"
                keyPassword = "wubidev"
            }
        }
        getByName("debug") {
            storeFile = file("dev.p12")
            storeType = "pkcs12"
            storePassword = "wubidev"
            keyAlias = "wubidev"
            keyPassword = "wubidev"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    sourceSets["main"].assets.srcDir(dictOut)
    // 码表和手写模型不压缩：运行时直接从 APK 映射（手写模型用 AAsset 缓冲，不再拷一份到磁盘）
    androidResources { noCompress += listOf("bin", "model") }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { jniLibs { useLegacyPackaging = false } }
}

tasks.named("preBuild") { dependsOn(generateDicts, fetchHwModel) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
}
