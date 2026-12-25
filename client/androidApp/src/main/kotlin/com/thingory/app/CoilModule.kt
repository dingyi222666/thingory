package com.thingory.app

import android.content.Context
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.OkHttpClient
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Android 专属 Coil ImageLoader（commonMain 无法提供 Android 工件的绑定）。
 *
 * 纯本地客户端模式，使用默认 [OkHttpClient] 加载网络或本地图片，不附带后端鉴权拦截器。
 */
fun coilImageLoaderModule(context: Context): Module = module {
    single<ImageLoader> {
        val callFactory = OkHttpClient()

        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = callFactory))
            }
            .build()
    }
}
