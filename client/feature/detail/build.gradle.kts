// feature:detail —— 物品详情/一生/残值
// 保留 android target（androidJvm 运行时变体），原因见 shared/build.gradle.kts 头注。
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    android {
        namespace = "com.thingory.feature.detail"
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
            // Material 图标（返回/删除行/大图占位/FAB）：core + extended（Image 全量集）
            implementation(libs.compose.material.icons.core)
            implementation(libs.compose.material.icons.extended)
            // 详情大图 AsyncImage
            implementation(libs.coil.compose)
            // FileKit：详情页与编辑物品选图换封面
            implementation(libs.filekit.core)
            implementation(libs.filekit.dialogs)
        }
    }
}
