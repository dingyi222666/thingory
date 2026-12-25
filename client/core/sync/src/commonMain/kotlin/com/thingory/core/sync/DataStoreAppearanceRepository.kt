package com.thingory.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.thingory.shared.domain.AppearanceConfig
import com.thingory.shared.repository.AppearanceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * [AppearanceRepository] 的本机 DataStore Preferences 实现。
 * 持久化主题种子色（0L = 跟随系统 MD3 动态壁纸取色）、色板风格、纯黑模式、液态玻璃与深浅色覆盖
 * （-1 = 跟随系统，0 = 浅色，1 = 深色）。
 */
class DataStoreAppearanceRepository(
    private val dataStore: DataStore<Preferences>,
) : AppearanceRepository {

    private object Keys {
        val SEED_COLOR_ARGB = longPreferencesKey("appearance_seed_color_argb")
        val COLOR_STYLE_NAME = stringPreferencesKey("appearance_color_style_name")
        val PURE_BLACK = booleanPreferencesKey("appearance_pure_black")
        val LIQUID_GLASS = booleanPreferencesKey("appearance_liquid_glass")
        val DARK_MODE_OVERRIDE = intPreferencesKey("appearance_dark_mode_override")
    }

    override val appearance: Flow<AppearanceConfig> = dataStore.data.map { prefs ->
        val defaults = AppearanceConfig()
        val storedSeed = prefs[Keys.SEED_COLOR_ARGB]
        AppearanceConfig(
            // 未持久化时默认跟随系统（0L）；已存储的 0L 原样保留为 SYSTEM_SEED_COLOR_ARGB
            seedColorArgb = storedSeed ?: AppearanceConfig.SYSTEM_SEED_COLOR_ARGB,
            colorStyleName = prefs[Keys.COLOR_STYLE_NAME] ?: defaults.colorStyleName,
            pureBlack = prefs[Keys.PURE_BLACK] ?: defaults.pureBlack,
            liquidGlass = prefs[Keys.LIQUID_GLASS] ?: defaults.liquidGlass,
            darkModeOverride = when (prefs[Keys.DARK_MODE_OVERRIDE]) {
                DARK_MODE_LIGHT -> false
                DARK_MODE_DARK -> true
                else -> null
            },
        )
    }

    override suspend fun save(config: AppearanceConfig) {
        dataStore.edit { prefs ->
            prefs[Keys.SEED_COLOR_ARGB] = config.seedColorArgb
            prefs[Keys.COLOR_STYLE_NAME] = config.colorStyleName
            prefs[Keys.PURE_BLACK] = config.pureBlack
            prefs[Keys.LIQUID_GLASS] = config.liquidGlass
            prefs[Keys.DARK_MODE_OVERRIDE] = when (config.darkModeOverride) {
                null -> DARK_MODE_SYSTEM
                false -> DARK_MODE_LIGHT
                true -> DARK_MODE_DARK
            }
        }
    }

    private companion object {
        const val DARK_MODE_SYSTEM = -1
        const val DARK_MODE_LIGHT = 0
        const val DARK_MODE_DARK = 1
    }
}
