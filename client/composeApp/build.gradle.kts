// composeApp —— Android + iOS 共享应用 UI（KMP 库模块）。
// AGP 9 迁移：Android 壳拆到 :androidApp（com.android.application，经典 DSL）；
// 本模块用 com.android.kotlin.multiplatform.library（配置在 kotlin{android{}}，无顶层 android{}）。
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    // AGP 9 KMP 库插件：配置收进 kotlin.android{}；无 Java 源码故不 withJava()
    android {
        namespace = "com.thingory.app"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            // Xcode 工程通过此 framework 挂载 Compose UI（见 iosApp/README.md）
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            // CMP 1.12 起 compose.* accessor 弃用，改直接坐标（解析版本与原 accessor 一致，缓存实证）
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            // 底部导航图标（material-icons-core；CMP 1.8 起图标移出主发行版，独立坐标 1.7.3）
            implementation(libs.compose.material.icons.core)
            // 订阅 tab 的 Autorenew 在 extended 集（wall/capture/detail 已带，运行时零增量）
            implementation(libs.compose.material.icons.extended)

            implementation(project(":shared"))
            implementation(project(":core:database"))
            implementation(project(":core:network"))
            implementation(project(":core:sync"))
            implementation(project(":core:designsystem"))
            implementation(project(":feature:wall"))
            implementation(project(":feature:capture"))
            implementation(project(":feature:detail"))
            implementation(project(":feature:wishlist"))
            implementation(project(":feature:stock"))
            implementation(project(":feature:subscription"))
            implementation(project(":feature:settings"))
            implementation(project(":feature:stats"))

            // Navigation Compose MP（org.jetbrains.androidx.navigation）
            implementation(libs.jetbrains.navigation.compose)
            // Lifecycle ViewModel Compose（KMP 坐标；TODO(W1): 各 feature 接 ViewModel 时使用）
            implementation(libs.jetbrains.lifecycle.viewmodel.compose)

            // Koin
            implementation(libs.koin.core)
            implementation(libs.koin.compose)

            // di/KoinModules.kt 直接使用（core:network、core:sync 为 implementation 不透传）：
            // ContentNegotiation + kotlinx json（HttpClient 装配）、DataStore 类型（session 装配）
            implementation(project.dependencies.platform(libs.ktor.bom))
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            implementation(libs.androidx.datastore.preferences.core)
        }
        androidMain.dependencies {
            // onAppCreate() 桥：ComponentActivity + setContent（App() 的 Compose 编译在本模块完成）
            implementation(libs.androidx.activity.compose)
        }
        iosMain.dependencies {
            // iOS 侧 Coil ImageLoader + Ktor3 Darwin 网络拉图（与 Android 侧 coil-network-okhttp 对齐）
            implementation(libs.coil)
            implementation(libs.coil.network.ktor3)
            implementation(libs.ktor.client.darwin)
        }
    }
}
