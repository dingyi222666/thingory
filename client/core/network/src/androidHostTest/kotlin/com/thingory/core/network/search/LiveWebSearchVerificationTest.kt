package com.thingory.core.network.search

import com.thingory.core.network.httpClientProvider
import com.thingory.shared.domain.WebSearchConfig
import com.thingory.shared.domain.WebSearchMode
import com.thingory.shared.domain.WebSearchProvider
import com.thingory.shared.repository.WebSearchConfigRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

class LiveWebSearchVerificationTest {

    @Test
    fun liveXiaomiBand8SearchVerification() = runBlocking {
        if (System.getenv("RUN_LIVE_SEARCH_TESTS") != "1") return@runBlocking

        val repo = object : WebSearchConfigRepository {
            private val state = MutableStateFlow(WebSearchConfig())
            override val config: Flow<WebSearchConfig> = state
            override suspend fun current(): WebSearchConfig = state.value
            override suspend fun save(config: WebSearchConfig) {
                state.value = config
            }
            override suspend fun clear() {
                state.value = WebSearchConfig()
            }
        }

        val httpClient = httpClientProvider().create()
        try {
            val client = WebSearchClient(httpClient, repo)
            for (provider in listOf(WebSearchProvider.FREE_AUTO, WebSearchProvider.BING_CN, WebSearchProvider.SO_360)) {
                val cfg = WebSearchConfig(
                    enabled = true,
                    provider = provider,
                    preferSquareProductShot = true,
                )
                val res = client.search(
                    query = "小米手环8",
                    mode = WebSearchMode.HYBRID,
                    limit = 8,
                    overrideConfig = cfg,
                ).getOrThrow()

                println("=== LIVE [$provider] (${res.providerLabel}) images=${res.images.size}, pages=${res.webPages.size} ===")
                res.images.forEachIndexed { idx, img ->
                    println("  [$idx] ${img.width}x${img.height} | ${img.sourceLabel} | ${img.title} | thumb=${img.thumbnailUrl.take(65)}")
                }
                assertTrue(res.images.isNotEmpty(), "$provider should return images for 小米手环8")
                assertTrue(
                    res.images.take(3).all { it.title.contains("小米") || it.title.contains("手环") },
                    "$provider top 3 should be relevant to 小米手环8: ${res.images.take(3).map { it.title }}",
                )
            }
        } finally {
            httpClient.close()
        }
    }
}
