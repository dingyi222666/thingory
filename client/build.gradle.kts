// Thingory / 物志 —— client 根构建脚本（脚手架，未编译验证）
//
// 插件版本统一由 gradle/libs.versions.toml（version catalog）管理；
// 根项目只声明「可用」（apply false），子模块用 alias(...) 按需应用。
plugins {
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinSerialization) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidKmpLibrary) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false

    // Spotless（ktlint）版本已在 libs.versions.toml 核实（8.10.1）；W7 接入时取消下行注释即可
    // alias(libs.plugins.spotless) apply false
    // 注：AGP 9 内置 Kotlin 后不再使用 org.jetbrains.kotlin.android（androidApp 走内置 Kotlin；
    // toml 中的 kotlinAndroid 条目仅为 gradle.properties 全局退出（android.builtInKotlin=false）时的备用）
}
