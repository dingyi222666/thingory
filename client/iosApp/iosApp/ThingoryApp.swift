import SwiftUI

// SwiftUI 应用入口（App 生命周期），窗口根视图为 ContentView。
// ContentView 内部通过 KMP 导出的 MainViewControllerKt.MainViewController() 挂载 Compose UI。
@main
struct ThingoryApp: App {
    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
