package com.thingory.app

import android.app.Application
import com.thingory.app.di.appModules
import com.thingory.core.database.initDatabaseContext
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.manualFileKitCoreInitialization
import org.koin.core.context.startKoin

/**
 * 应用入口（2026-09-05 W1）：
 * - 注入 Application Context（core:database 的 Room builder 与 core:sync 的 DataStore 路径共用）；
 * - 启动 Koin：appModules（database/session/network/sync）+ Android 专属 coilImageLoaderModule
 *   （coil-network-okhttp 是 Android 工件，commonMain 的 appModules 无法包含）。
 *
 * 与组合根的关系：koin-compose 4.2.2 的 KoinApplication composable 对已启动的全局上下文
 * 是「复用/re-attach」而非二次启动（CompositionKoinApplicationLoader，缓存 sources 实证），
 * 因此 App.kt 现有的 KoinApplication { ... } 写法不会与之冲突；iOS 侧仍由组合根启动。
 */
class ThingoryApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        initDatabaseContext(this)
        // FileKit（feature:capture 选图依赖，未初始化会抛 FileKitCoreNotInitializedException）：
        // 0.15.0 没有 FileKit.init —— 公开手动入口是 manualFileKitCoreInitialization(context)
        // （FileKit_androidKt，javap 实证）；且 AAR manifest 已注册 androidx.startup 的
        // FileKitInitializer 自动初始化，此调用为显式兜底（幂等）。
        // TODO(verify-compile)：androidApp 编译期需要 implementation(libs.filekit.core)
        //   （filekit 在 feature:capture 是 implementation，经 composeApp 不透传）——
        //   该文件不在本次可改范围；若首编译报 unresolved，直接删掉此调用即可，App Startup 已覆盖。
        FileKit.manualFileKitCoreInitialization(this)
        startKoin {
            modules(appModules + coilImageLoaderModule(this@ThingoryApplication))
        }
    }
}
