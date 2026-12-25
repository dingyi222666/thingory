package com.thingory.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.thingory.shared.domain.LlmConfig
import com.thingory.shared.domain.LlmProvider
import com.thingory.shared.repository.LlmConfigRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * [LlmConfigRepository] 的本机 DataStore Preferences 实现。
 * 持久化 provider / baseUrl / apiKey / model / customPrompt，所有凭据仅留存在设备本地。
 */
class DataStoreLlmConfigRepository(
    private val dataStore: DataStore<Preferences>,
) : LlmConfigRepository {

    private object Keys {
        val PROVIDER = stringPreferencesKey("llm_provider")
        val BASE_URL = stringPreferencesKey("llm_base_url")
        val API_KEY = stringPreferencesKey("llm_api_key")
        val MODEL = stringPreferencesKey("llm_model")
        val CUSTOM_PROMPT = stringPreferencesKey("llm_custom_prompt")
    }

    override val config: Flow<LlmConfig> = dataStore.data.map(::decode)

    override suspend fun current(): LlmConfig = decode(dataStore.data.first())

    override suspend fun save(config: LlmConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.PROVIDER] = config.provider.name
            prefs[Keys.BASE_URL] = config.baseUrl.trim()
            prefs[Keys.API_KEY] = config.apiKey.trim()
            prefs[Keys.MODEL] = config.model.trim()
            prefs[Keys.CUSTOM_PROMPT] = config.customPrompt
        }
    }

    override suspend fun clear() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.PROVIDER)
            prefs.remove(Keys.BASE_URL)
            prefs.remove(Keys.API_KEY)
            prefs.remove(Keys.MODEL)
            prefs.remove(Keys.CUSTOM_PROMPT)
        }
    }

    private fun decode(prefs: Preferences): LlmConfig {
        val providerName = prefs[Keys.PROVIDER]
        val provider = LlmProvider.entries.firstOrNull { it.name == providerName }
            ?: LlmProvider.OPENAI_COMPATIBLE
        return LlmConfig(
            provider = provider,
            baseUrl = prefs[Keys.BASE_URL] ?: provider.defaultBaseUrl,
            apiKey = prefs[Keys.API_KEY] ?: "",
            model = prefs[Keys.MODEL] ?: provider.defaultModel,
            customPrompt = prefs[Keys.CUSTOM_PROMPT] ?: "",
        )
    }
}
