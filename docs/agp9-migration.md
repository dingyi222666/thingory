# AGP 9.4.0 迁移记录（2026-09-04）

> 需求方拍板直接上最新稳定 AGP 9.4.0 并自行编译验证。本文记录迁移形态、依据与首编译排错入口。
> 依据文档：developer.android.com/kotlin/multiplatform/plugin（KMP 库插件，2026-08-14 版）、
> developer.android.com/build/releases/past-releases/agp-9-0-0-release-notes（AGP 9 变更）。

## 迁移形态

| 模块类型 | 模块 | 处理 |
|---|---|---|
| KMP 库（有 androidMain） | composeApp、core:database、core:network | `com.android.library` → **`com.android.kotlin.multiplatform.library`**；配置移入 `kotlin{android{namespace/compileSdk/minSdk/compilerOptions}}`；**删除顶层 android{}**；不再声明 androidTarget() |
| 纯 common（无 androidMain 源码） | shared、core:sync、core:designsystem、feature×6 | **同样用 `com.android.kotlin.multiplatform.library` 保留 android target**（无 androidMain 源码也无妨）。⚠️ 首编译实测：Android 消费方的 runtime classpath 需要 androidJvm 变体，去掉 android target 会得到 `No matching variant … androidJvm` |
| 纯 Android 应用壳 | androidApp（**新增**） | `com.android.application` + **AGP 9 内置 Kotlin**（不应用任何 Kotlin 插件）；壳内无 Compose 代码——`setContent{App()}` 桥为 :composeApp androidMain 的 `ComponentActivity.onAppCreate()` 扩展 |

> **首编译实测更正（2026-09-05）**：androidApp 最初尝试「com.android.application + 模块级
> builtInKotlin=false/newDsl=false + kotlin-android」，被 AGP 9.4 拒绝
> （"org.jetbrains.kotlin.android is no longer required… since AGP 9.0"；且退出开关
> `android.builtInKotlin=false` 是 gradle.properties 属性、非 android{} DSL）。最终按官方
> 文档改为**内置 Kotlin + 桥函数**形态（如上表）。

## 为什么拆 androidApp

AGP 9 新 DSL 禁止 `com.android.application` 与 `org.jetbrains.kotlin.multiplatform` 同模块共存
（官方迁移文档）。共享 UI 留在 :composeApp（KMP 库），Android 壳独立成 :androidApp，
依赖 `project(":composeApp")` 与 `project(":core:database")`。

## 版本链（2026-09-05 更正：AGP 由 9.4.0 调整为锁定的 9.1.0）

AGP **9.1.0（锁定，2026-09-05 需求方工具链约束；9.1.0 首编译配置阶段实测通过）** ｜ Gradle 9.7.1（实测；AGP 9.1 要求 ≥9.2）｜ KGP 2.4.10 ｜
KSP 2.3.11 ｜ compileSdk/targetSdk 36 ｜ minSdk 24 ｜ **Gradle 运行 JDK 17/21（勿用 26：mockable jar 生成器不支持，实测报 Cannot create mockable android.jar）**

## 首编译排错（按命中率）

1. androidApp `builtInKotlin/newDsl` 属性位置：android{} 内 → 不行则放模块 gradle.properties。
2. androidApp Compose：`buildFeatures.compose=true` + composeCompiler（2.4.10）+ CMP runtime
   （`org.jetbrains.compose.runtime:runtime:1.12.0`，含 Android 变体）。
3. KGP↔AGP 兼容报错：根 build.gradle.kts 加 buildscript classpath 覆盖
   （kotlin-gradle-plugin 2.4.10 与 KSP，AGP 9 发布说明的做法）。
4. KMP 库模块报「missing android block」：确认配置在 `kotlin{android{}}` 内、无顶层 android{}。
5. Compose 预览相关已知 bug 已在 AGP 9.0.0-alpha13+ 修复；需 Android Studio Otter 2 Feature Drop 或更新。

## 回滚

`libs.versions.toml`：`agp = "8.13.2"`、恢复 `androidLibrary` 插件别名、各 KMP 库模块换回
`com.android.library` + 顶层 android{}（git 历史有迁移前形态）；androidApp 目录删除、composeApp
恢复 application 配置。wrapper 降回 8.14。
