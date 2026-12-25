# ✅ Android 首编译通过（2026-09-05：assembleDebug 成功产出 APK，169 任务全绿）

> 2026-09-04：全部依赖联网核实至**当前最新稳定版**；按 AGP 9 官方迁移文档完成迁移
> （KMP 库插件 + androidApp 薄壳，见 `docs/agp9-migration.md`）。
> 2026-09-05：**AGP 锁定 9.1.0**（需求方工具链约束）；数据层/UI/同步/AI/导出导入全部实现；**`./gradlew :androidApp:assembleDebug` 实测通过并产出 debug APK**。
> 首编译累计修复 6 处问题（全部记录于下方排错清单 1/2/6 与「集成收口」）：Kotlin 插件被拒、androidJvm 变体缺失、platform 36 半截包、compileSdk 37、命名空间冲突、ComponentActivity 错误 import 等。

「物志 Thingory」客户端：Kotlin Multiplatform + Compose Multiplatform，
Android + iOS 双端（local-first，自托管同步可选）。总体设计见仓库根 `tech-research.md`。

## 构建前提（AGP 9.1.0 链）

- **Gradle JDK 必须选 17 或 21，不要用 JDK 26**（⚠️ 实测坑：JDK 26 下
  `MockableJarTransform: Cannot create mockable android.jar`——mockable jar 生成器
  不支持 Java 26 字节码。AS 设置：Settings → Build Tools → Gradle → Gradle JDK 选
  **jbr-21**（AS 自带）或 Temurin 17/21；命令行则在本机 `~/.gradle/gradle.properties`
  设 `org.gradle.java.home`，勿提交仓库）
- **Android SDK 36**（`compileSdk=36`/`targetSdk=36`；依据 activity-compose 1.13.0 的
  AAR `aar-metadata.properties` 要求 `minCompileSdk=36`）。SDK Manager 若提示
  "SDK XML version 4"：属 cmdline-tools/AS 落后于 platform 36 包，更新 Platform-Tools /
  cmdline-tools 后重装 android-36 即可
- **Gradle 9.7.1 实测通过配置阶段**（wrapper 按此生成；AGP 9.1 要求 ≥9.2）
- **Android Studio**：需支持 AGP 9.1（Otter+）
- iOS：macOS + Xcode（`iosApp/` 已含手写 Xcode 工程，打开验证见其 README）

## 已核实版本（2026-09-04，全部为当日最新稳定）

| 项 | 选定值 | 备注 |
|---|---|---|
| Kotlin | 2.4.10 | 最新稳定（2.4.20-RC3 为 RC，未取） |
| Compose Multiplatform | 1.12.0 | 最新稳定 |
| Compose 编译器插件 | org.jetbrains.kotlin.plugin.compose 2.4.10 | 随 Kotlin |
| **AGP** | **9.1.0（锁定）** | 需求方工具链约束。首编译实测：9.1.0 工件解析与全模块配置通过。KMP 模块用 `com.android.kotlin.multiplatform.library`；androidApp 走内置 Kotlin |
| Gradle（wrapper） | 9.7.1 | 实测通过配置阶段；AGP 9.1 要求 ≥9.2 |
| KSP | 2.3.11 | 与 Kotlin 2.4.x 兼容（官方 2.3.10+ 修复说明） |
| Ktor | 3.5.2 | 最新稳定 |
| Coil 3 | 3.6.2 | 最新稳定（本次 3.6.1→3.6.2） |
| Room / sqlite-bundled | 2.8.4 / 2.6.2 | Room POM 配套（sqlite 2.7.0 属 Room 3.x 线，勿盲升） |
| lifecycle(JB) / navigation(JB) | 2.11.0 / 2.9.2 | 最新稳定（navigation 2.10 仍 alpha） |
| datastore-preferences-core | 1.2.1 | 最新稳定（1.3.0-alpha10 为 alpha，未取） |
| activity-compose | 1.13.0 | 最新稳定 |
| Koin | 4.2.2 | 最新稳定 |
| FileKit（core/dialogs/coil） | 0.15.0 | 最新稳定，三坐标均存在 |
| Spotless 插件 | 8.10.1 | 最新稳定 |
| compileSdk / targetSdk / minSdk | 36 / 36 / 24 | 依据 AAR aar-metadata（activity-compose 要求 36） |

## 模块结构（AGP 9 迁移后）

```
client/
├── settings.gradle.kts          # include 全部模块（含 :androidApp）
├── build.gradle.kts             # 根：插件别名 apply false
├── gradle/libs.versions.toml    # 版本目录（2026-09-04 最新稳定版）
├── gradle.properties
├── androidApp/                  # ★ Android 应用壳：com.android.application + AGP 9 内置 Kotlin
│   │                            #   （零 Kotlin 插件、零 Compose 代码；桥见 composeApp androidMain）
│   └── src/main/…               # AndroidManifest + MainActivity（调 onAppCreate()）
├── composeApp/                  # 共享 UI 入口（KMP 库：androidKmpLibrary 插件）
│   │                            #   App()（Navigation Compose MP 五路由）+ Koin + onAppCreate() 桥 + iosMain
├── core/
│   ├── database/                # Room KMP（androidKmpLibrary，有 androidMain）
│   ├── network/                 # Ktor（androidKmpLibrary，有 androidMain）
│   ├── sync/                    # 同步契约（androidKmpLibrary 保留 android target）
│   └── designsystem/            # Compose 组件（androidKmpLibrary）
├── shared/                      # 领域模型（androidKmpLibrary）
├── feature/*                    # Compose 页面（6 个，androidKmpLibrary）
└── iosApp/                      # 手写 Xcode 工程（pbxproj 已过 plutil 校验；打开验证见其 README）
```

> ⚠️ 结构要点：**所有被 :composeApp Android 端消费的 KMP 模块都必须保留 android target**
> （androidKmpLibrary），即使模块内没有 androidMain 源码——否则 runtime classpath 变体匹配失败
> （`No matching variant … androidJvm`，2026-09-05 首编译实测）。

## AGP 9 首编译排错清单（按命中率排序）

1. ~~androidApp 的 `org.jetbrains.kotlin.android` 被拒~~ **已解决（2026-09-05 实测）**：
   AGP 9 直接拒绝该插件（"no longer required for Kotlin support since AGP 9.0"，
   kotl.in/gradle/agp-built-in-kotlin）。最终形态：**androidApp 走内置 Kotlin、不应用任何
   Kotlin 插件、不写 Compose 代码**——`setContent{App()}` 桥在 :composeApp androidMain 的
   `ComponentActivity.onAppCreate()` 里。
2. ~~`No matching variant of project ':shared' … androidJvm`~~ **已解决（2026-09-05 实测）**：
   被 Android 端消费的 KMP 模块**必须保留 android target**（runtime classpath 需要 androidJvm
   变体），即使没有 androidMain 源码。曾把 9 个「纯 common」模块去掉 android target 导致
   composeApp 的 androidRuntimeClasspath 解析失败，已全部用 androidKmpLibrary 加回。
3. **KMP 库模块缺 `kotlin{android{}}` 配置**：AGP 9 无顶层 `android{}`；namespace/compileSdk/minSdk
   都在 `kotlin{android{}}` 内（官方文档），已按此写好，报错时对照
   developer.android.com/kotlin/multiplatform/plugin。
4. **KGP↔AGP 兼容**：KGP 2.4.10 + AGP 9.4.0 组合若报兼容错，按 AGP 9 发布说明在根
   build.gradle.kts 加 buildscript classpath 覆盖（`org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.10`
   与对应 KSP）。
5. **Room schema 目录**：`core/database/schemas/` 为空目录时不影响构建；Room 插件会生成。
6. **`MockableJarTransform: Cannot create mockable android.jar`**（2026-09-05 实测，
   JDK 26 环境）：mockable jar 生成器不支持 Java 26 字节码。把 Gradle JDK 换成 17/21
   （AS 设置 jbr-21 或本机 `~/.gradle/gradle.properties` 的 `org.gradle.java.home`）。
   顺带：日志中 "SDK XML version 4" 警告 = cmdline-tools/AS 落后于 platform 36 包，
   在 SDK Manager 更新 Platform-Tools/cmdline-tools 后重装 android-36。
7. ~~IDE 同步报 `Could not find compile target android-37`~~（2026-09-05 已修复）：
   该错误发生在 platform 37 被修复之前——当时 platforms/android-36、android-37 均为
   半截包（首次 sync 中途自动安装被打断，android.jar 缺失）。修复后命令行冷评估
   （`--stop` + 清配置缓存 + `--rerun-tasks`，312 任务）实测通过。若 IDE 仍报错：
   ① `cd client && ./gradlew --stop` 后重新 Sync；② File → Invalidate Caches & Restart；
   ③ 确认 `~/Library/Android/sdk/platforms/android-37/android.jar` 存在（约 43MB）。

## 契约（2026-09-04 对齐版；已按 server 运行代码逐字段核实，另见根 shared/contract/）

- **Item**（JSON 字段名一律 **camelCase**）：uuid, name, categoryId?(Int), roomId?,
  tagIds(Int 列表), purchasePrice?(最小货币单位 Long), currency?（枚举 CNY|USD）,
  purchaseAt?(epoch ms), channel?, coverImageHash?, notes?, createdAt/updatedAt/deletedAt
  （ISO-8601 字符串；POST/PUT/push 请求体的 updatedAt 为 epoch ms，PUT 必带）
- **ItemEvent**：type ∈ {buy, maintenance, repair, accessory, sell}（小写传输），amount 非负
- **API**：auth/register|login；items CRUD（LWW 409）；sync/push|pull（op=upsert|delete，
  pull → `{changes,cursor}`）；blobs/check|PUT|GET（`{missing}`）；ai/parse-receipt；
  events（W2 客户端接入）；export/import（zip，见 contract api-v1.md）。

## 集成收口（2026-09-05：数据层 C2 + UI 层 U 接缝闭合）

> 本节由集成轮交付，**未编译验证**，首编译时按下文 TODO(verify-compile) 处理。

- **feature/{wall,capture,detail,settings} 四模块补依赖**（此前缺 shared 契约接口与
  koinViewModel 接线，编译阻断）：`project(":shared")`、`libs.koin.compose`、
  `libs.koin.compose.viewmodel`、`libs.jetbrains.lifecycle.viewmodel.compose`
  （wishlist/subscription 只用 designsystem，未动）。
- **Koin VM 装配正式化**（composeApp/di/KoinModules.kt）：TODO(ui) 注释块替换为
  `viewModelModule`，注册 wall/capture/detail/settings 四个 VM（wishlist 无 VM）。
  写法用 `factory {}` 而非 viewModel DSL —— 实证：koin-compose 4.2.2 不传递
  koin-compose-viewmodel（缓存 .module：common 变体仅 koin-core+compose），
  koin-core-viewmodel 的 DSL 只随 koin-android 达 android 变体；且该 DSL 源码就是
  `return factory(…)`，koinViewModel() 解析走 ViewModelProvider，语义等价。
- **AiIntakeRepository 实现落位**（composeApp/di/AiIntakeModule.kt）：feature:capture 的
  UI 契约 → `AiIntakeRepositoryImpl(ThingoryApi, ItemRepository)`，POST /api/v1/ai/intake
  → toDomain → 逐条 upsert（本地立即可见，uuid 与服务端一致 sync 幂等）→ warnings 汇总；
  已注册进 `appModules`（`aiIntakeModule`）。
- **App.kt** 组合根改为 `modules(appModules)`（原只挂 networkModule，VM/库绑定不会加载）。
- **FileKit 初始化**（androidApp/ThingoryApplication）：0.15.0 无 `FileKit.init`，公开手动
  入口为 `FileKit.manualFileKitCoreInitialization(context)`（javap 实证）；AAR manifest 同时
  注册了 androidx.startup 的 `FileKitInitializer` 自动初始化，手动调用为显式兜底（幂等）。

**TODO(verify-compile)（首编译时逐项核对）：**

1. androidApp 需补 `implementation(libs.filekit.core)`（filekit 在 feature:capture 是
   implementation，经 composeApp 不透传编译期；该 build 文件不在集成轮可改范围）。
   若 ThingoryApplication 里 `manualFileKitCoreInitialization` 报 unresolved：补依赖，或
   直接删掉该调用——App Startup 自动初始化已覆盖运行期需求。
2. `koin-compose-viewmodel:4.2.2` 在 Maven Central 存在（已核），feature 四模块的
   `koinViewModel()` 应可解析；若报缺工件查 gradle 缓存/网络。
3. koin-compose 4.2.2 `KoinApplication` composable 签名与官方 CMP 模板一致性（原未决清单
   第 3 条，仍待首编译确认）。

## 2026-09-05 收尾轮（遗留问题清理，`:androidApp:assembleDebug` 实测通过）

- **手动录入分类保存接线（契约缺口闭合）**：`CaptureViewModel.saveManual` 现将所选
  分类经 `Category.uuid`（categories 表以 uuid 字符串承载服务端自增 id，与
  `RoomTaxonomyRepository`/`WallViewModel` 分类名 join 同口径）映射为
  `Item.categoryId` 一并入库同步，此前手动保存 categoryId 恒为 null。
- **物品墙空态 CTA 分流**：`WallUiState` 新增 `connected`；物品为空且未连服务器时，
  空态 CTA 改为「去设置连接服务器」（`WallScreen` 新增 `onSettingsClicked` 参数，
  App.kt 已接线导航），已连接时仍为「去录入」。
- **错误展示 Elvis 收口**：Settings/Capture/Detail 三处 `error ?: ""`（collectAsState
  委托属性无法 smart cast 的存量写法）改为局部变量判空，展示真实错误信息。
- **compose.* 弃用收尾核实**：全仓已无 `compose.*` 版本目录 accessor（全部为
  org.jetbrains.compose 直接坐标）；构建日志 compose 相关弃用告警为 0（仅余一条
  第三方插件内部 "Project object as dependency" 的 Gradle 10 告警，与本仓脚本无关）。
- **gradle.properties**：`org.gradle.configuration-cache=true` 开启（Room/KSP/CMP/
  Koin/AGP 9.1 实测兼容，日志确认 "Configuration cache entry stored"）；移除已废弃的
  `kotlin.mpp.androidSourceSetLayout`（KGP 2.0.20 起 v2 为唯一布局，设置反被提示过时）。
- **iOS 侧静态检查**：composeApp/iosMain 与 core/{database,network,sync}/iosMain 四个
  Kotlin 文件逐行核对 import/API/拼写，无问题（无 Xcode，编译验证仍留待工程打开后）。

## 下一步清单

1. [ ] `gradle wrapper --gradle-version 9.6.0` 并首次 sync（按「首编译排错清单」+「集成收口 TODO(verify-compile)」处理）
2. [x] Room：ItemEventEntity / CategoryEntity / RoomEntity / TagEntity / ImageRefEntity（W1 数据层已交付）
3. [x] Room + repository 的 Koin 装配（2026-09-05 集成收口：appModules 六模块全量挂载）
4. [x] FileKit 接入选图（capture 已用 dialogs；初始化见集成收口章节）
5. [x] SyncEngine 实现（响应形状已按 server 对齐）
6. [x] AI 接入（client 侧）：capture → POST /api/v1/ai/intake（AiIntakeRepositoryImpl，2026-09-05；server 已通，见 server/AI-TEST.md）
7. [ ] 生成 iosApp Xcode 工程
8. [ ] Spotless（ktlint）+ 测试

## 未决清单（无法联网核实，保留为普通 TODO）

1. `/api/v1/devices/pair`（设备配对）是否保留：待产品决策（ServerLinkSection 注释有提示）。
2. ImageKind 字面量扩充（收据/保修凭证）：待 W2 与 server 对齐。
3. koin-compose `KoinApplication` 签名与官方 CMP 模板一致性：需实际构建验证。
4. iOS 入口 `ComposeViewport` 写法：需在 IDE 打开后确认。
5. ~~androidApp 模块级 `builtInKotlin/newDsl` 的确切 DSL 位置~~ 已解决：不再退出内置 Kotlin，
   androidApp 零 Kotlin 插件 + 零 Compose 代码（桥在 :composeApp androidMain）。
