package com.thingory.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.thingory.shared.domain.WebSearchConfig
import com.thingory.shared.domain.WebSearchProvider
import com.thingory.shared.repository.WebSearchConfigRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * [WebSearchConfigRepository] 的本机 DataStore Preferences 实现。
 * 持久化 enabled / provider / endpointUrl / apiKey / preferSquareProductShot，所有凭据仅留存在设备本地。
 */
class DataStoreWebSearchConfigRepository(
    private val dataStore: DataStore<Preferences>,
) : WebSearchConfigRepository {

    private object Keys {
        val ENABLED = booleanPreferencesKey("web_search_enabled")
        val PROVIDER = stringPreferencesKey("web_search_provider")
        val ENDPOINT_URL = stringPreferencesKey("web_search_endpoint_url")
        val API_KEY = stringPreferencesKey("web_search_api_key")
        val PREFER_SQUARE = booleanPreferencesKey("web_search_prefer_square")
    }

    override val config: Flow<WebSearchConfig> = dataStore.data.map(::decode)

    override suspend fun current(): WebSearchConfig = decode(dataStore.data.first())

    override suspend fun save(config: WebSearchConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.ENABLED] = config.enabled
            prefs[Keys.PROVIDER] = config.provider.name
            prefs[Keys.ENDPOINT_URL] = config.endpointUrl.trim()
            prefs[Keys.API_KEY] = config.apiKey.trim()
            prefs[Keys.PREFER_SQUARE] = config.preferSquareProductShot
        }
    }

    override suspend fun clear() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.ENABLED)
            prefs.remove(Keys.PROVIDER)
            prefs.remove(Keys.ENDPOINT_URL)
            prefs.remove(Keys.API_KEY)
            prefs.remove(Keys.PREFER_SQUARE)
        }
    }

    private fun decode(prefs: Preferences): WebSearchConfig {
        val defaults = WebSearchConfig()
        val providerName = prefs[Keys.PROVIDER]
        val provider = WebSearchProvider.entries.firstOrNull { it.name == providerName }
            ?: defaults.provider
        return WebSearchConfig(
            enabled = prefs[Keys.ENABLED] ?: defaults.enabled,
            provider = provider,
            endpointUrl = prefs[Keys.ENDPOINT_URL] ?: defaults.endpointUrl,
            apiKey = prefs[Keys.API_KEY] ?: defaults.apiKey,
            preferSquareProductShot = prefs[Keys.PREFER_SQUARE] ?: defaults.preferSquareProductShot,
        )
    }
}
