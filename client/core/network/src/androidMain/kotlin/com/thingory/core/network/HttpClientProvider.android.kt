package com.thingory.core.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp

actual fun httpClientProvider(): HttpClientProvider = object : HttpClientProvider {
    override fun create(config: HttpClientConfig<*>.() -> Unit): HttpClient =
        HttpClient(OkHttp) {
            engine {
                // TODO: 连接/读超时、连接池、日志拦截器
            }
            config()
        }
}
