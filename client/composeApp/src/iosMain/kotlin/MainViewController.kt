import androidx.compose.ui.window.ComposeUIViewController
import coil3.ImageLoader
import coil3.PlatformContext
import com.thingory.app.App
import org.koin.dsl.module

private val iosCoilImageLoaderModule = module {
    // coil-network-ktor3 通过 Coil ServiceLoader 自动注册 Ktor Darwin 网络 Fetcher，
    // 确保 iOS 端本地封面与网络商品候选图均可正常渲染。
    single<ImageLoader> {
        ImageLoader.Builder(PlatformContext.INSTANCE).build()
    }
}

/**
 * iOS 入口：Xcode 工程通过 MainViewControllerKt.MainViewController() 挂载
 * （见 iosApp/README.md 与 composeApp 的 iOS framework "ComposeApp"）。
 */
fun MainViewController() = ComposeUIViewController {
    App(extraModules = listOf(iosCoilImageLoaderModule))
}
