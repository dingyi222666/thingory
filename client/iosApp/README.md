# iosApp —— Thingory（物志）iOS 壳工程

手写的 Xcode 工程，形态对照 JetBrains 官方 CMP 模板（compose-multiplatform-template /
KMP 向导生成的 `iosApp`）。单 target（`iosApp`，SwiftUI 生命周期），通过官方
「直接集成」方式挂载 `composeApp` 产出的静态 framework `ComposeApp`，
入口 `MainViewControllerKt.MainViewController()`（来自
`composeApp/src/iosMain/kotlin/MainViewController.kt`）。

> **注意：本机无 Xcode 可验证，工程由脚本生成并通过 `plutil` / 结构校验，
> 但尚未在 Xcode 中实际打开构建。** 所有不确定处已在文件内标注 `TODO(verify-xcode)`。

## 目录结构

```
iosApp/
├── iosApp.xcodeproj/
│   ├── project.pbxproj                     # 手写工程文件（objectVersion 56 / Xcode 14.0 兼容）
│   └── project.xcworkspace/contents.xcworkspacedata
├── iosApp/
│   ├── ThingoryApp.swift                   # @main SwiftUI App
│   ├── ContentView.swift                   # UIViewControllerRepresentable 包 Compose
│   ├── Info.plist                          # 显示名「物志」、UILaunchScreen、四向
│   ├── Assets.xcassets/                    # AppIcon（1024 占位，无图）+ AccentColor
│   └── Preview Content/
│       └── Preview Assets.xcassets/
└── README.md                               # 本文件
```

## 首次打开与构建

1. **（可选，预热 Gradle）** 在仓库 `client/` 目录先跑一次 iOS 编译，
   避免首次 Xcode 构建时 Gradle 下载依赖超时被 Xcode 判失败：

   ```bash
   cd client
   ./gradlew :composeApp:compileKotlinIosArm64
   # 或者只编模拟器 framework（产物路径 build/bin/iosSimulatorArm64/debugFramework）：
   ./gradlew :composeApp:linkDebugFrameworkIosSimulatorArm64
   ```

   也可以跳过此步：Xcode 第一次 Build 时，「Compile Kotlin」Run Script 阶段会自动触发 Gradle。
   注意：**不要在终端直接执行** `:composeApp:embedAndSignAppleFrameworkForXcode` ——
   它必须由 Xcode 调用（读取 `SDK_NAME / CONFIGURATION / TARGET_BUILD_DIR / ARCHS /
   FRAMEWORKS_FOLDER_PATH` 环境变量，缺了会直接报错，见下文常见错误）。

2. 用 Xcode 16+ 打开 `client/iosApp/iosApp.xcodeproj`。
3. 真机调试需要签名：选中 target **iosApp → Signing & Capabilities → Team**
   选择你的 Apple ID / 开发者团队（对应 build settings 的 `DEVELOPMENT_TEAM`）。
   模拟器运行**不需要**签名，可先跳过。
4. Scheme 选 **iosApp**，目标设备选任意 iPhone 模拟器（Apple Silicon 上即
   `iosSimulatorArm64` 架构；本工程未配置 `iosX64`，Intel 模拟器不受支持）。
5. `Cmd+R` 运行。首次构建流程：
   Run Script「Compile Kotlin」→ `cd $SRCROOT/.. && ./gradlew :composeApp:embedAndSignAppleFrameworkForXcode`
   → framework 落到 `composeApp/build/xcode-frameworks/<Configuration>/<SDK_NAME>/`
   → 链接进 App（`FRAMEWORK_SEARCH_PATHS` + `OTHER_LDFLAGS -framework ComposeApp`）。

## 集成机制（为什么 Frameworks 阶段是空的）

`composeApp` 的 framework 是**静态**的（`isStatic = true`）。按 Kotlin Gradle Plugin
的实现（Kotlin 2.4.10 `AppleXcodeTasks.kt`），静态 framework 在
`embedAndSignAppleFrameworkForXcode` 中**不做 embed/签名**，只把编译产物拷贝到
`composeApp/build/xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)/ComposeApp.framework`；
因此本工程（与官方模板一致）：

- 「Compile Kotlin」Run Script 阶段排在 **Compile Sources 之前**，且
  `alwaysOutOfDate = 1`（等价于取消勾选 Based on dependency analysis，每次构建都执行）；
- `FRAMEWORK_SEARCH_PATHS` 追加
  `$(SRCROOT)/../composeApp/build/xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)`；
- `OTHER_LDFLAGS` 追加 `-framework ComposeApp`；
- **不需要**把 framework 加进 Link Binary / Embed 阶段。

Debug/Release 与 真机/模拟器 由 Xcode 环境变量自动驱动（`CONFIGURATION`、`SDK_NAME`），
无需手动切换。工程内已设 `ENABLE_USER_SCRIPT_SANDBOXING = NO`
（KGP 要求，否则 `checkSandboxAndWriteProtection` 报错）。

## 常见错误对照

| 现象 / 报错 | 原因 | 处理 |
| --- | --- | --- |
| `framework not found ComposeApp`（ld） | framework 尚未生成（首次构建顺序/缓存问题） | 先跑一次 `./gradlew :composeApp:linkDebugFrameworkIosSimulatorArm64`，再回 Xcode Clean Build Folder（⌘⇧K）后重新 Build |
| `Please run the ... task from Xcode ('SDK_NAME', 'CONFIGURATION', ... not provided)` | 在终端直接跑了 `embedAndSignAppleFrameworkForXcode` | 该任务只能在 Xcode 构建中触发；终端预热请用 `linkDebugFramework*` / `compileKotlin*` |
| `checkSandboxAndWriteProtection` 失败 / 脚本阶段提示 sandbox | User Script Sandboxing 被打开 | Build Settings 搜 `ENABLE_USER_SCRIPT_SANDBOXING` 置为 NO（工程默认已 NO）；若曾被沙箱运行过，执行 `./gradlew --stop` 重启 daemon |
| Run Script 没有执行 / Kotlin 改动未生效 | 脚本阶段被依赖分析跳过 | 工程已设 `alwaysOutOfDate = 1`；若手动重建了脚本阶段，记得取消勾选 Based on dependency analysis |
| IDE（Android Studio / Fleet）里看到 Gradle 跑了两遍 | IDE 已预编译 framework | 正常现象：脚本检测到 `OVERRIDE_KOTLIN_BUILD_IDE_SUPPORTED=YES` 会自动跳过 |
| 真机安装失败：`device provisioning` / 签名错误 | 未选 Team 或 Bundle ID 冲突 | Signing & Capabilities 选 Team；Bundle ID 为 `com.thingory.app`，需要时改 `PRODUCT_BUNDLE_IDENTIFIER` |
| 模拟器列表空白 / Intel Mac 无法运行 | 只配置了 `iosArm64` + `iosSimulatorArm64` | 用 Apple Silicon Mac + iOS 模拟器；如需 Intel 模拟器需在 `composeApp/build.gradle.kts` 增加 `iosX64()`（本项目决策不支持） |
| 首次构建卡在 Gradle 很久 | Kotlin/Native 编译器下载、依赖解析 | 属首次正常现象；可先用上面的预热命令在终端跑完下载 |

## 与 Gradle 侧的契约

- `composeApp/build.gradle.kts`：`iosArm64()` + `iosSimulatorArm64()`，
  `binaries.framework { baseName = "ComposeApp"; isStatic = true }`。
- Swift 侧模块名：`import ComposeApp`；入口：`MainViewControllerKt.MainViewController()`。
- Kotlin 2.4.10 / CMP 1.12.0；本工程 `IPHONEOS_DEPLOYMENT_TARGET = 16.0`。

## TODO(verify-xcode) 清单（打开后请核对）

1. `project.pbxproj` 能否被当前 Xcode 版本正常打开/升级（objectVersion 56，建议 Xcode 16）。
2. Run Script 阶段名称与勾选状态（应显示为 Compile Kotlin，无 Based on dependency analysis 勾选）。
3. `ContentView.swift` 中 `.ignoresSafeArea(.keyboard)` 是否满足安全区预期（可改 `.all`）。
4. `Assets.xcassets` 中 AppIcon 只有 1024 位图占位（当前无图片文件，构建会有 icon 警告），需补一张真实图标。
5. `embedAndSignAppleFrameworkForXcode` 任务名在 Kotlin 2.4.10 下仍然有效（源码已核对，理论成立，未实机验证）。
