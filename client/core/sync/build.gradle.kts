// core:sync —— 纯本地 DataStore 配置存储（LLM 配置 / 外观偏好）+ 本地 JSON 备份导入导出
// 保留 android target（androidJvm 运行时变体），原因见 shared/build.gradle.kts 头注。
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    android {
        namespace = "com.thingory.core.sync"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        iosMain.dependencies {
            // createWithPath 需要 okio.Path（仅 iOS 侧；Android 用 File 形态 create()）
            implementation("com.squareup.okio:okio:3.9.1")
        }
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            // LlmConfigRepository / AppearanceRepository / LocalDataTransfer 接口与实现
            api(project(":shared"))
            implementation(project(":core:database"))
            // 纯 KMP Preferences DataStore
            implementation(libs.androidx.datastore.preferences.core)
        }
    }
}
