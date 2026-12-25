package com.thingory.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thingory.shared.domain.AppearanceConfig
import com.thingory.shared.domain.BackupSummary
import com.thingory.shared.domain.LlmConfig
import com.thingory.shared.domain.WebSearchConfig
import com.thingory.shared.domain.WebSearchTestResult
import com.thingory.shared.repository.AppUpdateChecker
import com.thingory.shared.repository.AppUpdateInfo
import com.thingory.shared.repository.AppearanceRepository
import com.thingory.shared.repository.LlmConfigRepository
import com.thingory.shared.repository.LlmConnectionTester
import com.thingory.shared.repository.LlmModelFetcher
import com.thingory.shared.repository.LocalDataTransfer
import com.thingory.shared.repository.WebSearchConfigRepository
import com.thingory.shared.repository.WebSearchTester
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** LLM 连通性测试结果状态。 */
sealed interface LlmTestState {
    data object Idle : LlmTestState
    data object Testing : LlmTestState
    data class Success(val message: String) : LlmTestState
    data class Failure(val reason: String) : LlmTestState
}

/** 联网搜图测试结果状态。 */
sealed interface WebSearchTestUiState {
    data object Idle : WebSearchTestUiState
    data object Testing : WebSearchTestUiState
    data class Success(val result: WebSearchTestResult) : WebSearchTestUiState
    data class Failed(val reason: String) : WebSearchTestUiState
}

/** 备份/恢复操作结果反馈。 */
data class BackupActionFeedback(
    val message: String,
    val isError: Boolean = false,
)

/** 应用检查更新状态。 */
sealed interface AppUpdateUiState {
    data object Idle : AppUpdateUiState
    data object Checking : AppUpdateUiState
    data class UpToDate(val currentVersion: String, val latestVersion: String) : AppUpdateUiState
    data class UpdateAvailable(val currentVersion: String, val info: AppUpdateInfo) : AppUpdateUiState
    data class Failed(val message: String) : AppUpdateUiState
}

class SettingsViewModel(
    private val llmConfigRepository: LlmConfigRepository,
    private val llmConnectionTester: LlmConnectionTester,
    private val llmModelFetcher: LlmModelFetcher,
    private val webSearchConfigRepository: WebSearchConfigRepository,
    private val webSearchTester: WebSearchTester,
    private val appearanceRepository: AppearanceRepository,
    private val localDataTransfer: LocalDataTransfer,
    private val appUpdateChecker: AppUpdateChecker,
) : ViewModel() {

    val llmConfig: StateFlow<LlmConfig> = llmConfigRepository.config
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LlmConfig())

    val webSearchConfig: StateFlow<WebSearchConfig> = webSearchConfigRepository.config
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WebSearchConfig())

    val appearance: StateFlow<AppearanceConfig> = appearanceRepository.appearance
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppearanceConfig())

    // ---- 联网与搜图配置测试与保存状态 ----

    private val _webSearchTestState = MutableStateFlow<WebSearchTestUiState>(WebSearchTestUiState.Idle)
    val webSearchTestState: StateFlow<WebSearchTestUiState> = _webSearchTestState.asStateFlow()

    private val _webSearchSavedNotice = MutableStateFlow<String?>(null)
    val webSearchSavedNotice: StateFlow<String?> = _webSearchSavedNotice.asStateFlow()

    // ---- LLM 配置测试、拉取与保存状态 ----

    private val _llmTestState = MutableStateFlow<LlmTestState>(LlmTestState.Idle)
    val llmTestState: StateFlow<LlmTestState> = _llmTestState.asStateFlow()

    private val _llmSavedNotice = MutableStateFlow<String?>(null)
    val llmSavedNotice: StateFlow<String?> = _llmSavedNotice.asStateFlow()

    private val _fetchedModels = MutableStateFlow<List<String>>(emptyList())
    val fetchedModels: StateFlow<List<String>> = _fetchedModels.asStateFlow()

    private val _fetchingModels = MutableStateFlow(false)
    val fetchingModels: StateFlow<Boolean> = _fetchingModels.asStateFlow()

    private val _fetchModelsError = MutableStateFlow<String?>(null)
    val fetchModelsError: StateFlow<String?> = _fetchModelsError.asStateFlow()

    private var fetchModelsJob: Job? = null
    private var fetchModelsRequestId: Long = 0L

    // ---- 本地备份与恢复状态 ----

    private val _backupSummary = MutableStateFlow(BackupSummary())
    val backupSummary: StateFlow<BackupSummary> = _backupSummary.asStateFlow()

    private val _loadingSummary = MutableStateFlow(false)
    val loadingSummary: StateFlow<Boolean> = _loadingSummary.asStateFlow()

    private val _exporting = MutableStateFlow(false)
    val exporting: StateFlow<Boolean> = _exporting.asStateFlow()

    private val _exportFeedback = MutableStateFlow<BackupActionFeedback?>(null)
    val exportFeedback: StateFlow<BackupActionFeedback?> = _exportFeedback.asStateFlow()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _importFeedback = MutableStateFlow<BackupActionFeedback?>(null)
    val importFeedback: StateFlow<BackupActionFeedback?> = _importFeedback.asStateFlow()

    // ---- GitHub Releases 检查更新状态 ----

    private val _appUpdateState = MutableStateFlow<AppUpdateUiState>(AppUpdateUiState.Idle)
    val appUpdateState: StateFlow<AppUpdateUiState> = _appUpdateState.asStateFlow()

    init {
        refreshBackupSummary()
    }

    // ---- LLM 配置操作 ----

    fun saveLlmConfig(config: LlmConfig) {
        val normalized = normalizeLlmConfig(config)
        viewModelScope.launch {
            runCatching { llmConfigRepository.save(normalized) }
                .onSuccess {
                    _llmSavedNotice.value = "已保存"
                }
                .onFailure { error ->
                    _llmSavedNotice.value = "保存失败：${error.message ?: "未知错误"}"
                }
        }
    }

    fun clearLlmConfig() {
        viewModelScope.launch {
            runCatching { llmConfigRepository.clear() }
                .onSuccess {
                    _llmTestState.value = LlmTestState.Idle
                    clearFetchedModels()
                    _llmSavedNotice.value = "已清空"
                }
                .onFailure { error ->
                    _llmSavedNotice.value = "清空失败：${error.message ?: "未知错误"}"
                }
        }
    }

    fun testLlmConnection(config: LlmConfig) {
        if (_llmTestState.value is LlmTestState.Testing) return
        val normalized = normalizeLlmConfig(config)
        if (normalized.baseUrl.isBlank()) {
            _llmTestState.value = LlmTestState.Failure("请填写 API 地址")
            return
        }
        if (normalized.apiKey.isBlank()) {
            _llmTestState.value = LlmTestState.Failure("请填写 API Key")
            return
        }
        if (normalized.model.isBlank()) {
            _llmTestState.value = LlmTestState.Failure("请填写模型")
            return
        }
        _llmTestState.value = LlmTestState.Testing
        viewModelScope.launch {
            llmConnectionTester.testConnection(normalized)
                .onSuccess { summary ->
                    _llmTestState.value = LlmTestState.Success(summary)
                }
                .onFailure { error ->
                    _llmTestState.value = LlmTestState.Failure(
                        error.message?.takeIf { it.isNotBlank() } ?: "连接失败",
                    )
                }
        }
    }

    fun fetchModels(config: LlmConfig) {
        val normalized = normalizeLlmConfig(config)
        if (normalized.baseUrl.isBlank()) {
            _fetchModelsError.value = "请填写 API 地址"
            return
        }
        if (normalized.apiKey.isBlank()) {
            _fetchModelsError.value = "请填写 API Key"
            return
        }
        val requestId = ++fetchModelsRequestId
        fetchModelsJob?.cancel()
        _fetchingModels.value = true
        _fetchModelsError.value = null
        fetchModelsJob = viewModelScope.launch {
            try {
                llmModelFetcher.fetchModels(normalized)
                    .onSuccess { models ->
                        if (requestId == fetchModelsRequestId) {
                            val distinctModels = models.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                            _fetchedModels.value = distinctModels
                            _fetchModelsError.value = if (distinctModels.isEmpty()) "未获取到模型" else null
                        }
                    }
                    .onFailure { error ->
                        if (requestId == fetchModelsRequestId) {
                            _fetchModelsError.value = error.message?.takeIf { it.isNotBlank() } ?: "拉取失败"
                        }
                    }
            } finally {
                if (requestId == fetchModelsRequestId) {
                    _fetchingModels.value = false
                }
            }
        }
    }

    fun clearFetchedModels() {
        fetchModelsRequestId++
        fetchModelsJob?.cancel()
        fetchModelsJob = null
        _fetchingModels.value = false
        _fetchedModels.value = emptyList()
        _fetchModelsError.value = null
    }

    fun clearLlmTestState() {
        _llmTestState.value = LlmTestState.Idle
    }

    fun consumeLlmSavedNotice() {
        _llmSavedNotice.value = null
    }

    private fun normalizeLlmConfig(config: LlmConfig): LlmConfig = config.copy(
        baseUrl = config.baseUrl.trim().trimEnd('/'),
        apiKey = config.apiKey.trim(),
        model = config.model.trim(),
        customPrompt = config.customPrompt.trim(),
    )

    // ---- 联网与搜图配置操作 ----

    fun saveWebSearchConfig(config: WebSearchConfig) {
        val normalized = normalizeWebSearchConfig(config)
        viewModelScope.launch {
            runCatching { webSearchConfigRepository.save(normalized) }
                .onSuccess {
                    _webSearchSavedNotice.value = "已保存"
                }
                .onFailure { error ->
                    _webSearchSavedNotice.value = "保存失败：${error.message ?: "未知错误"}"
                }
        }
    }

    fun testWebSearch(config: WebSearchConfig, query: String = "Sony WH-1000XM5") {
        if (_webSearchTestState.value is WebSearchTestUiState.Testing) return
        val normalized = normalizeWebSearchConfig(config)
        if (normalized.provider.requiresEndpointUrl && normalized.effectiveEndpointUrl.isBlank()) {
            _webSearchTestState.value = WebSearchTestUiState.Failed("请填写接口地址")
            return
        }
        if (normalized.provider.requiresApiKey && normalized.apiKey.isBlank()) {
            _webSearchTestState.value = WebSearchTestUiState.Failed("请填写 API Key")
            return
        }
        val effectiveQuery = query.trim().ifEmpty { "Sony WH-1000XM5" }
        _webSearchTestState.value = WebSearchTestUiState.Testing
        viewModelScope.launch {
            webSearchTester.testSearch(normalized, effectiveQuery)
                .onSuccess { result ->
                    _webSearchTestState.value = WebSearchTestUiState.Success(result)
                }
                .onFailure { error ->
                    _webSearchTestState.value = WebSearchTestUiState.Failed(
                        error.message?.takeIf { it.isNotBlank() } ?: "搜图失败",
                    )
                }
        }
    }

    fun clearWebSearchTestState() {
        _webSearchTestState.value = WebSearchTestUiState.Idle
    }

    fun consumeWebSearchSavedNotice() {
        _webSearchSavedNotice.value = null
    }

    private fun normalizeWebSearchConfig(config: WebSearchConfig): WebSearchConfig = config.copy(
        endpointUrl = config.endpointUrl.trim().trimEnd('/'),
        apiKey = config.apiKey.trim(),
    )

    // ---- 外观偏好操作 ----

    fun saveAppearance(config: AppearanceConfig) {
        viewModelScope.launch {
            runCatching { appearanceRepository.save(config) }
        }
    }

    // ---- 备份与恢复操作 ----

    fun refreshBackupSummary() {
        if (_loadingSummary.value) return
        _loadingSummary.value = true
        viewModelScope.launch {
            runCatching { localDataTransfer.summary() }
                .onSuccess { _backupSummary.value = it }
            _loadingSummary.value = false
        }
    }

    fun exportBackup(onSaveBytes: suspend (ByteArray) -> Boolean) {
        if (_exporting.value || _importing.value) return
        _exporting.value = true
        _exportFeedback.value = null
        viewModelScope.launch {
            localDataTransfer.exportJson()
                .onSuccess { bytes ->
                    runCatching { onSaveBytes(bytes) }
                        .onSuccess { saved ->
                            _exportFeedback.value = if (saved) {
                                BackupActionFeedback(
                                    message = "已导出（${formatByteSize(bytes.size)}）",
                                    isError = false,
                                )
                            } else {
                                null
                            }
                        }
                        .onFailure { error ->
                            _exportFeedback.value = BackupActionFeedback(
                                message = "写入失败：${error.message ?: "请检查存储权限"}",
                                isError = true,
                            )
                        }
                }
                .onFailure { error ->
                    _exportFeedback.value = BackupActionFeedback(
                        message = "导出失败：${error.message ?: "未知错误"}",
                        isError = true,
                    )
                }
            _exporting.value = false
        }
    }

    fun importBackup(bytes: ByteArray) {
        if (_importing.value || _exporting.value) return
        _importing.value = true
        _importFeedback.value = null
        viewModelScope.launch {
            localDataTransfer.importJson(bytes)
                .onSuccess { summaryText ->
                    _importFeedback.value = BackupActionFeedback(
                        message = summaryText.ifBlank { "已导入" },
                        isError = false,
                    )
                    refreshBackupSummary()
                }
                .onFailure { error ->
                    _importFeedback.value = BackupActionFeedback(
                        message = "导入失败：${error.message ?: "文件格式无效"}",
                        isError = true,
                    )
                }
            _importing.value = false
        }
    }

    fun clearBackupFeedback() {
        _exportFeedback.value = null
        _importFeedback.value = null
    }

    // ---- GitHub Releases 检查更新 ----

    fun checkForUpdates(currentVersion: String) {
        if (_appUpdateState.value is AppUpdateUiState.Checking) return
        val normalizedCurrent = normalizeVersionText(currentVersion)
        _appUpdateState.value = AppUpdateUiState.Checking
        viewModelScope.launch {
            appUpdateChecker.fetchLatestRelease()
                .onSuccess { info ->
                    val normalizedLatest = normalizeVersionText(info.versionName.ifBlank { info.tagName })
                    _appUpdateState.value = if (isNewerVersion(normalizedLatest, normalizedCurrent)) {
                        AppUpdateUiState.UpdateAvailable(
                            currentVersion = normalizedCurrent,
                            info = info,
                        )
                    } else {
                        AppUpdateUiState.UpToDate(
                            currentVersion = normalizedCurrent,
                            latestVersion = normalizedLatest,
                        )
                    }
                }
                .onFailure { error ->
                    _appUpdateState.value = AppUpdateUiState.Failed(
                        error.message?.takeIf { it.isNotBlank() } ?: "检查更新失败",
                    )
                }
        }
    }

    fun resetUpdateCheckState() {
        _appUpdateState.value = AppUpdateUiState.Idle
    }
}

internal fun isNewerVersion(latest: String, current: String): Boolean {
    val latestParsed = parseSemVer(latest) ?: return false
    val currentParsed = parseSemVer(current) ?: return true

    val maxLen = maxOf(latestParsed.numbers.size, currentParsed.numbers.size)
    for (i in 0 until maxLen) {
        val l = latestParsed.numbers.getOrElse(i) { 0 }
        val c = currentParsed.numbers.getOrElse(i) { 0 }
        if (l != c) return l > c
    }

    val latestPre = latestParsed.preRelease
    val currentPre = currentParsed.preRelease
    return when {
        latestPre == null && currentPre != null -> true
        latestPre != null && currentPre == null -> false
        latestPre != null && currentPre != null -> comparePreRelease(latestPre, currentPre) > 0
        else -> false
    }
}

private data class ParsedSemVer(
    val numbers: List<Int>,
    val preRelease: String?,
)

private fun normalizeVersionText(raw: String): String =
    raw.trim().removePrefix("v").removePrefix("V").trim()

private fun parseSemVer(raw: String): ParsedSemVer? {
    val cleaned = normalizeVersionText(raw).substringBefore('+').trim()
    if (cleaned.isEmpty()) return null
    val corePart = cleaned.substringBefore('-').trim()
    val prePart = cleaned.substringAfter('-', missingDelimiterValue = "").trim().takeIf { it.isNotEmpty() }
    val segments = corePart.split('.').mapNotNull { part ->
        val digits = part.trim().takeWhile { it.isDigit() }
        digits.toIntOrNull()
    }
    if (segments.isEmpty()) return null
    return ParsedSemVer(numbers = segments, preRelease = prePart)
}

private fun comparePreRelease(latest: String, current: String): Int {
    val lTokens = latest.split('.', '-').filter { it.isNotEmpty() }
    val cTokens = current.split('.', '-').filter { it.isNotEmpty() }
    val minLen = minOf(lTokens.size, cTokens.size)
    for (i in 0 until minLen) {
        val l = lTokens[i]
        val c = cTokens[i]
        if (l.equals(c, ignoreCase = true)) continue
        val lInt = l.toIntOrNull()
        val cInt = c.toIntOrNull()
        if (lInt != null && cInt != null) {
            return lInt.compareTo(cInt)
        }
        val lRank = preReleaseStageRank(l)
        val cRank = preReleaseStageRank(c)
        if (lRank != cRank) {
            return lRank.compareTo(cRank)
        }
        return l.lowercase().compareTo(c.lowercase())
    }
    return lTokens.size.compareTo(cTokens.size)
}

private fun preReleaseStageRank(token: String): Int = when (token.lowercase()) {
    "dev", "snapshot", "nightly" -> 0
    "alpha", "a" -> 1
    "beta", "b" -> 2
    "rc" -> 3
    else -> 4
}

private fun formatByteSize(bytes: Int): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024}.${((bytes % 1024) * 10) / 1024} KB"
    else -> "${bytes / (1024 * 1024)}.${((bytes % (1024 * 1024)) * 10) / (1024 * 1024)} MB"
}
