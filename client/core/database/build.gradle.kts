// core:database —— Room KMP（离线优先主存储）
// AGP 9 迁移：com.android.kotlin.multiplatform.library（配置在 kotlin{android{}}，无顶层 android{}）。
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

kotlin {
    android {
        namespace = "com.thingory.core.database"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    // 按决策只配这两个 iOS target（不走 Intel 模拟器 iosX64）
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(libs.androidx.room.runtime)
            api(libs.kotlinx.coroutines.core)
            // Room 仓库实现 shared.repository 接口（RoomRepositories.kt）；api 便于消费方（composeApp/sync）直取
            api(project(":shared"))
        }
        androidMain.dependencies {
            // Android 用系统 SQLite（framework），无需 bundled driver
        }
        iosMain.dependencies {
            // iOS 用打包进 app 的 SQLite（BundledSQLiteDriver）
            implementation(libs.androidx.sqlite.bundled)
        }
    }
}

// Room Gradle 插件：schema 导出到本模块 schemas/ 目录（迁移测试/评审用）
room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    // Room 编译期处理：生成 AppDatabase_Impl / ItemDao_Impl（KMP 需按 target 注册 ksp 配置）
    // KSP 2.3.11（独立版本号方案，已核实兼容 Kotlin 2.4.x，见 libs.versions.toml）
    add("kspAndroid", libs.androidx.room.compiler)
    add("kspIosArm64", libs.androidx.room.compiler)
    add("kspIosSimulatorArm64", libs.androidx.room.compiler)
}
