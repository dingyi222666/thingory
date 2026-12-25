import SwiftUI
// KMP 产出的 framework：baseName = "ComposeApp"（isStatic = true），
// 由 Run Script 阶段的 :composeApp:embedAndSignAppleFrameworkForXcode 编译并就位，
// Swift 侧 import 的模块名即 ComposeApp。
import ComposeApp

// 把 Compose 的 UIViewController 挂进 SwiftUI。
// MainViewControllerKt 是 Kotlin 顶层函数 MainViewController() 的默认导出类名
//（源码：composeApp/src/iosMain/kotlin/MainViewController.kt）。
// TODO(verify-xcode): 若 Kotlin 侧改用 @JvmName / explicitApi，需同步更新此调用名。
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea(.keyboard) // Compose 有自己的键盘处理（官方模板写法）
        // TODO(verify-xcode): 若希望内容延伸到屏幕底部安全区，改为
        // .ignoresSafeArea(.all, edges: .bottom)
    }
}

// TODO(verify-xcode): Swift 预览需要 framework 已编译；默认不提供，避免误导。
#Preview {
    ContentView()
}
