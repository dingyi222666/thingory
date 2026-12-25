// feature:capture —— 截图导入 + AI 解析确认
// 保留 android target（androidJvm 运行时变体），原因见 shared/build.gradle.kts 头注。
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    android {
        namespace = "com.thingory.feature.capture"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:designsystem"))
            // 集成收口（2026-09-05）：VM 构造参数为契约接口（AiIntakeRepository 为本模块定义）；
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
            // Material 图标（返回/下拉箭头/占位与错误态插图）：core + extended（Image/SentimentDissatisfied）
            implementation(libs.compose.material.icons.core)
            implementation(libs.compose.material.icons.extended)
            implementation(libs.kotlinx.coroutines.core)
            // FileKit：filekit-core / filekit-dialogs（选图 picker）/ filekit-coil（Coil 3 集成）
            // 三个坐标均已在 Maven Central 核实存在（io.github.vinceglb:*，0.15.0）。
            implementation(libs.filekit.core)
            implementation(libs.filekit.dialogs)
            implementation(libs.coil.compose)
        }
    }
}
