package com.thingory.core.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.darwin.Darwin

actual fun httpClientProvider(): HttpClientProvider = object : HttpClientProvider {
    override fun create(config: HttpClientConfig<*>.() -> Unit): HttpClient =
        HttpClient(Darwin) {
            engine {
                // TODO: 超时等 NSURLSession 配置
            }
            config()
        }
}
