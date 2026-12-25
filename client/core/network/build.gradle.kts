// core:network —— Ktor client + 纯本地直连 LLM 多模态客户端
// AGP 9 迁移：com.android.kotlin.multiplatform.library（配置在 kotlin{android{}}，无顶层 android{}）。
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    android {
        namespace = "com.thingory.core.network"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
        withHostTest {}
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            implementation(project.dependencies.platform(libs.ktor.bom))
            api(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            api(libs.kotlinx.serialization.json)
            implementation(libs.kermit)
            // JetBrains Koog 1.5.0（全量替代手写 LLM 客户端）
            implementation(libs.koog.agents.core)
            implementation(libs.koog.agents.event.handler)
            implementation(libs.koog.http.client.ktor)
            implementation(libs.koog.anthropic.client)
            implementation(libs.koog.google.client)
            api(project(":shared"))
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
