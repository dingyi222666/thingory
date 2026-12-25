// feature:wall —— 物品墙
// 保留 android target（androidJvm 运行时变体），原因见 shared/build.gradle.kts 头注。
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    android {
        namespace = "com.thingory.feature.wall"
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
            // 订阅 tab 嵌入家当页（SubscriptionContent / SubscriptionEditDialog / SubscriptionViewModel）
            implementation(project(":feature:subscription"))
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)
            implementation(libs.jetbrains.lifecycle.viewmodel.compose)
            // CMP 1.12 起 compose.* accessor 弃用，改直接坐标
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            // Material 图标（空态/FAB/筛选）：core 常用集 + extended（Inventory2 等全量集）
            implementation(libs.compose.material.icons.core)
            implementation(libs.compose.material.icons.extended)
            // coil3.ImageLoader（Koin 取 Bearer 头 ImageLoader 传入 ItemCard；类型经 coil-compose 可见）
            implementation(libs.coil.compose)
        }
    }
}
