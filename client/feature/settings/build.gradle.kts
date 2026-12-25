// feature:settings —— 设置（含 server link 配置）
// 保留 android target（androidJvm 运行时变体），原因见 shared/build.gradle.kts 头注。
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    android {
        namespace = "com.thingory.feature.settings"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:designsystem"))
            // 集成收口（2026-09-05）：VM 构造参数为 shared.repository 契约接口；
            // Screen 内 koinViewModel()（koin-compose-viewmodel）+ JB lifecycle ViewModel/collectAsState
            implementation(project(":shared"))
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)
            implementation(libs.jetbrains.lifecycle.viewmodel.compose)
            // CMP 1.12 起 compose.* accessor 弃用，改直接坐标
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            // Material 图标（设置项图标：CloudSync/UploadFile 等 extended 集）
            implementation(libs.compose.material.icons.core)
            implementation(libs.compose.material.icons.extended)
            // server link 等 KV 存储（TODO(W4): 真正读写；最新稳定 1.2.1，最新 alpha 1.3.0-alpha10）
            implementation(libs.androidx.datastore.preferences.core)
            // FileKit：导出/导入文件保存与选择（0.15.0，与 feature:capture 同版本）
            implementation(libs.filekit.core)
            implementation(libs.filekit.dialogs)
            // 联网搜图测试预览缩略图
            implementation(libs.coil.compose)
        }
    }
}
