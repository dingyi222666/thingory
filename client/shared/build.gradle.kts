// shared —— 领域模型 + repository 接口（与 server 契约对齐）
// 注意：虽然本模块没有 androidMain 源码，也必须保留 android target——
// Android 消费方（:composeApp）的 runtime classpath 需要 androidJvm 变体（含运行时工件），
// 纯 common 模块（仅 ios）会被变体匹配拒绝：No matching variant … androidJvm。
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    android {
        namespace = "com.thingory.shared"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
        withHostTest {}
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            api(libs.kotlinx.datetime) // 预留：后续派生「持有天数/日均成本」等
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
