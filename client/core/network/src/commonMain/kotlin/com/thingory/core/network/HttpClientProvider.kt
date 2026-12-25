package com.thingory.core.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig

/**
 * 平台 HTTP 引擎抽象：
 * - android → OkHttp（ktor-client-okhttp）
 * - ios     → Darwin（ktor-client-darwin）
 */
interface HttpClientProvider {
    fun create(config: HttpClientConfig<*>.() -> Unit = {}): HttpClient
}

expect fun httpClientProvider(): HttpClientProvider
