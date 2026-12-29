// Thingory / 物志 —— client Gradle 设置（脚手架，未编译验证）
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "thingory-client"

// Android 应用壳（com.android.application，经典 DSL；UI 全部在 :composeApp 共享）
include(":androidApp")

// 组合入口（Android + iOS 共享 Compose UI）
include(":composeApp")

// 领域模型 + repository 接口
include(":shared")

// 基础设施
include(":core:database") // Room KMP（离线优先主存储）
include(":core:network")  // Ktor client + DTO
include(":core:sync")     // 同步引擎契约（pull/push/LWW，骨架不实现）
include(":core:designsystem") // 主题与通用组件

// 独立移植的 iOS 风格 Compose Multiplatform 组件库（移植自 chen08209/prism_ui）
include(":prism-ui")

// 业务功能
include(":feature:wall")
include(":feature:capture")
include(":feature:detail")
include(":feature:wishlist")
include(":feature:stock")
include(":feature:subscription")
include(":feature:settings")
include(":feature:stats")
