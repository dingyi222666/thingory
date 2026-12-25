package com.thingory.app


import androidx.activity.compose.setContent
import androidx.activity.ComponentActivity

/**
 * Android 壳（:androidApp，AGP 9 内置 Kotlin）与共享 UI（:composeApp，KGP + composeCompiler）
 * 之间的桥：把 `setContent { App() }` 收进 :composeApp 的 androidMain，
 * 让应用壳模块不含任何 @Composable 代码，从而无需 Compose 编译器插件。
 *
 * 注意：Context 注入（initDatabaseContext）与 Koin 启动已迁到 ThingoryApplication.onCreate
 * （:androidApp，2026-09-05 W1），此处只保留 setContent 桥，避免重复初始化。
 */
fun ComponentActivity.onAppCreate() {
    setContent {
        App()
    }
}
