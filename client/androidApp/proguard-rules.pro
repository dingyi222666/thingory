# =============================================================================
# Thingory / 物志 —— Android R8 / ProGuard 规则
#
# 说明：
# - build.gradle.kts 中当前默认 isMinifyEnabled = false（保证 Koog 1.5.0 / Room KMP
#   / Koin 在实机全链路回归前零反射崩溃）。
# - 本文件已预置完整的安全 keep 规则，开启 R8（isMinifyEnabled = true）前请结合真机
#   实测检查：冷启动、Room 读写、Ktor 请求、Koog AI 识物、Coil 图片加载与 FileKit 选图。
# =============================================================================

# ---- 通用 Kotlin / 泛型 / 注解属性 ----
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, Exceptions, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault
-keep class kotlin.Metadata { *; }
-keep class kotlin.jvm.JvmField { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# ---- Thingory 业务领域模型 / 网络 DTO / 数据库 / 应用入口 ----
-keep class com.thingory.shared.** { *; }
-keep class com.thingory.core.network.** { *; }
-keep class com.thingory.core.database.** { *; }
-keep class com.thingory.app.ThingoryApplication { *; }
-keep class com.thingory.app.android.MainActivity { *; }
-keep class com.thingory.app.di.** { *; }

# ---- Kotlinx Serialization ----
# 官方推荐规则：保留 @Serializable 类、Companion.serializer()、$$serializer 与枚举
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class **$$serializer { *; }
-keepclassmembers class * {
    static ** Companion;
}
-keepclasseswithmembers class * {
    public <init>(int, ..., kotlinx.serialization.internal.SerializationConstructorMarker);
}
-keep @kotlinx.serialization.Serializable class * { *; }
-keepclassmembers @kotlinx.serialization.Serializable class * {
    *;
}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---- JetBrains Koog 1.5.0（AI Agent / LLM Client / 结构化输出 / 反射） ----
-keep class ai.koog.** { *; }
-keep interface ai.koog.** { *; }
-keep @ai.koog.** class * { *; }
-keepclassmembers @ai.koog.** class * { *; }
-dontwarn ai.koog.**

# ---- Ktor Client & OkHttp & Okio ----
-keep class io.ktor.** { *; }
-keep interface io.ktor.** { *; }
-keep class * implements io.ktor.client.HttpClientEngineFactory { *; }
-keep class * implements io.ktor.client.HttpClientEngineContainer { *; }
-dontwarn io.ktor.**
-dontwarn kotlinx.atomicfu.**
-dontwarn org.slf4j.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ---- Room KMP & Bundled SQLite ----
-keep class androidx.room.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class * implements androidx.room.RoomDatabaseConstructor { *; }
-keep class * extends androidx.room.migration.AutoMigrationSpec { *; }
-keep class androidx.sqlite.** { *; }
-keepclassmembers class androidx.sqlite.driver.bundled.** { *; }
-dontwarn androidx.room.**
-dontwarn androidx.sqlite.**

# ---- Koin DI（Maven 组 io.insert-koin，运行时包名 org.koin） & ViewModel ----
-keep class org.koin.** { *; }
-keep class io.insert-koin.** { *; }
-keep class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}
-dontwarn org.koin.**
-dontwarn io.insert-koin.**

# ---- Kotlinx Coroutines ----
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# ---- Coil 3 / FileKit / Kermit / Backdrop ----
-dontwarn coil3.**
-dontwarn io.github.vinceglb.filekit.**
-dontwarn co.touchlab.kermit.**
-dontwarn io.github.kyant.**
