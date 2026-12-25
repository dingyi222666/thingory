// androidApp —— Android 应用壳（AGP 9 迁移新增）
//
// 为什么拆这个模块：AGP 9 新 DSL 禁止 com.android.application 与
// org.jetbrains.kotlin.multiplatform 同模块共存，故共享 UI 留在 :composeApp（KMP 库）。
//
// 本模块走 AGP 9 内置 Kotlin（built-in Kotlin，默认开启）：不应用任何 Kotlin 插件，
// 也不写 Compose 代码——setContent{App()} 的桥在 :composeApp androidMain 的
// `ComponentActivity.onAppCreate()` 扩展里（compose 编译在 :composeApp 完成）。
// 若曾尝试 org.jetbrains.kotlin.android，AGP 9 会直接拒绝：
// "no longer required for Kotlin support since AGP 9.0"（kotl.in/gradle/agp-built-in-kotlin）。
plugins {
    alias(libs.plugins.androidApplication)
}

// =============================================================================
// Release 签名与版本号环境变量注入（兼容 Gradle Configuration Cache）
// - CI（GitHub Actions）与本地 Release 打包均通过环境变量传入，密钥绝不入仓。
// - 当 4 个签名环境变量齐全且 keystore 文件存在时启用正式 release 签名；
//   否则安全回退到 debug 签名，确保本地无密钥或 Fork 仓库也能顺利产出可安装 APK。
// =============================================================================
val keystorePath = providers.environmentVariable("ANDROID_KEYSTORE_PATH")
    .orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
val keystorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD")
    .orNull
    ?.takeIf { it.isNotEmpty() }
val keyAliasEnv = providers.environmentVariable("ANDROID_KEY_ALIAS")
    .orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
val keyPasswordEnv = providers.environmentVariable("ANDROID_KEY_PASSWORD")
    .orNull
    ?.takeIf { it.isNotEmpty() }

val keystoreFile = keystorePath?.let { path ->
    val candidate = file(path)
    if (candidate.isFile) candidate else rootProject.file(path)
}?.takeIf { it.isFile }

val hasReleaseSigning =
    keystoreFile != null &&
        keystorePassword != null &&
        keyAliasEnv != null &&
        keyPasswordEnv != null

val resolvedVersionName = providers.environmentVariable("THINGORY_VERSION_NAME")
    .orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?: "0.1.0"

val resolvedVersionCode = providers.environmentVariable("THINGORY_VERSION_CODE")
    .orNull
    ?.trim()
    ?.toIntOrNull()
    ?.takeIf { it > 0 }
    ?: 1

android {
    namespace = "com.thingory.app.android"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.thingory.app"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = keystoreFile
                storePassword = keystorePassword
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // 本项目集成 JetBrains Koog 1.5.0（含反射 / Ktor / Kotlinx Serialization typeToken）、
            // Room KMP 与 Koin；在未经实机全链路验证前，默认关闭 R8 混淆与资源压缩，
            // 先保证 CI 产出的 Release APK 与真机功能 100% 一致、零反射崩溃。
            // proguard-rules.pro 已预置完善 keep 规则，全链路真机验证后可随时切换为 true。
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/INDEX.LIST",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // 共享 Compose UI + onAppCreate() 桥（setContent { App() }）+ appModules（com.thingory.app.di）
    implementation(project(":composeApp"))
    // ThingoryApplication 的 initDatabaseContext（composeApp 对 core:database 同为 implementation，不透传）
    implementation(project(":core:database"))
    // MainActivity 的 ComponentActivity/setContent
    implementation(libs.androidx.activity.compose)
    // ThingoryApplication 的 startKoin
    implementation(libs.koin.core)
    // Coil 3 图片加载（Android 侧）：ImageLoader + OkHttp 网络（okhttp 为其 api 依赖，可直接用 okhttp3 类型）
    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)
    // ThingoryApplication 的 FileKit.manualFileKitCoreInitialization（filekit 在 feature:capture 是 implementation 不透传）
    implementation(libs.filekit.core)
    implementation(libs.filekit.dialogs) // FileKit.init(activity)：选图器注册表（capture 的 AI 选图）
}
