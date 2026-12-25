package com.thingory.app.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import com.thingory.app.onAppCreate
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.init

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Compose 编译发生在 :composeApp（KGP + composeCompiler）；本模块走 AGP 9 内置 Kotlin。
        onAppCreate()
        // FileKit dialogs（选图器）需要用 Activity 注册 ActivityResultRegistry，
        // 否则点「AI 识别」时抛 FileKitNotInitializedException（2026-09-05 真机实测）。
        // 签名实证：filekit-dialogs-android 0.15.0 的 FileKit_androidKt.init(FileKit, ComponentActivity)
        FileKit.init(this)
    }
}
