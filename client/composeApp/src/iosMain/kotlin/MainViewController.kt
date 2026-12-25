import androidx.compose.ui.window.ComposeViewport
import com.thingory.app.App

/**
 * iOS 入口：Xcode 工程通过 MainViewControllerKt.MainViewController() 挂载
 * （见 iosApp/README.md 与 composeApp 的 iOS framework "ComposeApp"）。
 *
 * 当前写法 ComposeViewport（CMP 1.12 的 v1.12.0 release notes 仍在维护该 API；
 * 旧的 ComposeUIViewController { App() } 亦未移除）。
 * TODO: 若 Xcode 集成报签名/入口问题，以打开项目时的官方模板为准（需 Android Studio，无法离线核实）。
 */
fun MainViewController() = ComposeViewport {
    App()
}
