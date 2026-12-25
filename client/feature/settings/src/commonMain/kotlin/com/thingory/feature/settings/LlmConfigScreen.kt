package com.thingory.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.prismui.components.BannerLevel
import com.prismui.components.PrismActivityIndicator
import com.prismui.components.PrismBannerHost
import com.prismui.components.PrismCard
import com.prismui.components.PrismChip
import com.prismui.components.PrismDivider
import com.prismui.components.PrismListRow
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismOutlinedButton
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismSearchField
import com.prismui.components.PrismSection
import com.prismui.components.PrismSegmentedControl
import com.prismui.components.PrismText
import com.prismui.components.PrismTextButton
import com.prismui.components.PrismTextField
import com.prismui.components.rememberPrismBannerHostState
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.AmberButton
import com.thingory.core.designsystem.ConfirmDialog
import com.thingory.core.designsystem.ThingoryTopBar
import com.thingory.shared.domain.LlmConfig
import com.thingory.shared.domain.LlmPreset
import com.thingory.shared.domain.LlmPresets
import com.thingory.shared.domain.LlmProvider
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun LlmConfigScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = koinViewModel(),
) {
    val savedConfig by viewModel.llmConfig.collectAsState()
    val testState by viewModel.llmTestState.collectAsState()
    val savedNotice by viewModel.llmSavedNotice.collectAsState()
    val fetchedModels by viewModel.fetchedModels.collectAsState()
    val fetchingModels by viewModel.fetchingModels.collectAsState()
    val fetchModelsError by viewModel.fetchModelsError.collectAsState()
    val bannerState = rememberPrismBannerHostState()

    var providerName by rememberSaveable { mutableStateOf(savedConfig.provider.name) }
    var baseUrl by rememberSaveable { mutableStateOf(savedConfig.baseUrl) }
    var apiKey by rememberSaveable { mutableStateOf(savedConfig.apiKey) }
    var model by rememberSaveable { mutableStateOf(savedConfig.model) }
    var customPrompt by rememberSaveable { mutableStateOf(savedConfig.customPrompt) }
    var userEdited by rememberSaveable { mutableStateOf(false) }
    var showApiKey by rememberSaveable { mutableStateOf(false) }
    var showClearConfirm by rememberSaveable { mutableStateOf(false) }
    var showModelPicker by rememberSaveable { mutableStateOf(false) }

    val provider = remember(providerName) {
        LlmProvider.entries.firstOrNull { it.name == providerName } ?: LlmProvider.OPENAI_COMPATIBLE
    }

    LaunchedEffect(savedConfig) {
        if (!userEdited) {
            providerName = savedConfig.provider.name
            baseUrl = savedConfig.baseUrl
            apiKey = savedConfig.apiKey
            model = savedConfig.model
            customPrompt = savedConfig.customPrompt
        }
    }

    LaunchedEffect(savedNotice) {
        val notice = savedNotice ?: return@LaunchedEffect
        val isError = notice.contains("失败")
        bannerState.show(
            title = notice,
            level = if (isError) BannerLevel.Error else BannerLevel.Success,
        )
        viewModel.consumeLlmSavedNotice()
    }

    val matchedPreset: LlmPreset? = remember(provider, baseUrl) {
        val normalizedUrl = baseUrl.trim().trimEnd('/')
        LlmPresets.all.firstOrNull { preset ->
            preset.provider == provider && preset.baseUrl.trimEnd('/').equals(normalizedUrl, ignoreCase = true)
        }
    }

    val recommendedModels: List<String> = remember(matchedPreset, provider) {
        matchedPreset?.suggestedModels ?: LlmPresets.all
            .filter { it.provider == provider }
            .flatMap { it.suggestedModels }
            .distinct()
            .ifEmpty { listOf(provider.defaultModel) }
    }

    val currentDraft = LlmConfig(
        provider = provider,
        baseUrl = baseUrl,
        apiKey = apiKey,
        model = model,
        customPrompt = customPrompt,
    )

    // 自动拉取可用模型（防抖 700ms）
    LaunchedEffect(provider, baseUrl.trim(), apiKey.trim()) {
        val trimmedUrl = baseUrl.trim()
        val trimmedKey = apiKey.trim()
        if (trimmedUrl.startsWith("http") && trimmedKey.length >= 8) {
            delay(700)
            viewModel.fetchModels(
                LlmConfig(
                    provider = provider,
                    baseUrl = trimmedUrl,
                    apiKey = trimmedKey,
                    model = model.trim(),
                    customPrompt = customPrompt.trim(),
                ),
            )
        }
    }

    val quickFetchedModels = remember(fetchedModels, model) {
        val selected = model.trim()
        if (fetchedModels.isEmpty()) {
            emptyList()
        } else if (selected.isNotEmpty() && selected in fetchedModels) {
            (listOf(selected) + fetchedModels.filterNot { it == selected }).take(8)
        } else {
            fetchedModels.take(8)
        }
    }

    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    if (showClearConfirm) {
        ConfirmDialog(
            title = "清空配置",
            text = "确定清空当前模型配置？",
            confirmLabel = "清空",
            onConfirm = {
                showClearConfirm = false
                viewModel.clearLlmConfig()
                val defaults = LlmConfig()
                providerName = defaults.provider.name
                baseUrl = defaults.baseUrl
                apiKey = defaults.apiKey
                model = defaults.model
                customPrompt = defaults.customPrompt
                userEdited = false
            },
            onDismissRequest = { showClearConfirm = false },
        )
    }

    if (showModelPicker) {
        ModelPickerSheet(
            models = fetchedModels,
            selectedModel = model.trim(),
            onSelect = { picked ->
                userEdited = true
                model = picked
                viewModel.clearLlmTestState()
                showModelPicker = false
            },
            onDismissRequest = { showModelPicker = false },
        )
    }

    PrismScaffold(
        modifier = modifier,
        topBar = {
            ThingoryTopBar(
                title = "模型配置",
                onBack = onBack,
            )
        },
        overlay = {
            PrismBannerHost(
                state = bannerState,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
    ) { scaffoldPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = scaffoldPadding.calculateTopPadding())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 快捷预设
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LlmPresets.all.forEach { preset ->
                    val selected = matchedPreset?.id == preset.id
                    PrismChip(
                        label = preset.name,
                        selected = selected,
                        onClick = {
                            userEdited = true
                            providerName = preset.provider.name
                            baseUrl = preset.baseUrl
                            model = preset.defaultModel
                            viewModel.clearLlmTestState()
                            viewModel.clearFetchedModels()
                        },
                    )
                }
            }

            // 连接参数
            PrismSection(title = "连接") {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        PrismText(
                            text = "协议",
                            style = typography.footnoteEmphasized,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                        PrismSegmentedControl(
                            options = LlmProvider.entries,
                            selected = provider,
                            onSelect = { next ->
                                userEdited = true
                                val previousDefaultUrl = provider.defaultBaseUrl
                                val previousDefaultModel = provider.defaultModel
                                providerName = next.name
                                if (baseUrl.isBlank() || baseUrl.trimEnd('/') == previousDefaultUrl) {
                                    baseUrl = next.defaultBaseUrl
                                }
                                if (model.isBlank() || model.trim() == previousDefaultModel) {
                                    model = next.defaultModel
                                }
                                viewModel.clearLlmTestState()
                                viewModel.clearFetchedModels()
                            },
                            label = { item ->
                                when (item) {
                                    LlmProvider.OPENAI_COMPATIBLE -> "OpenAI 兼容"
                                    LlmProvider.GEMINI -> "Gemini"
                                    LlmProvider.ANTHROPIC -> "Claude"
                                }
                            },
                        )
                    }

                    PrismTextField(
                        value = baseUrl,
                        onValueChange = {
                            userEdited = true
                            baseUrl = it
                            viewModel.clearLlmTestState()
                        },
                        label = "API 地址",
                        placeholder = provider.defaultBaseUrl,
                        singleLine = true,
                    )

                    PrismTextField(
                        value = apiKey,
                        onValueChange = {
                            userEdited = true
                            apiKey = it
                            viewModel.clearLlmTestState()
                        },
                        label = "API Key",
                        placeholder = when (provider) {
                            LlmProvider.OPENAI_COMPATIBLE -> "sk-..."
                            LlmProvider.GEMINI -> "AIza..."
                            LlmProvider.ANTHROPIC -> "sk-ant-..."
                        },
                        singleLine = true,
                        visualTransformation = if (showApiKey) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailing = {
                            Box(
                                modifier = Modifier
                                    .clip(AppShape.Full)
                                    .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Full)
                                    .clickable { showApiKey = !showApiKey }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                PrismText(
                                    text = if (showApiKey) "隐藏" else "显示",
                                    style = typography.caption1Emphasized,
                                    color = colorScheme.primary,
                                )
                            }
                        },
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            PrismText(
                                text = "模型",
                                style = typography.footnoteEmphasized,
                                color = colorScheme.onSurfaceVariant,
                            )
                            when {
                                fetchingModels -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        PrismActivityIndicator(size = 14.dp, color = colorScheme.primary)
                                        PrismText(
                                            text = "拉取中",
                                            style = typography.caption1,
                                            color = colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                fetchedModels.isNotEmpty() -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(AppShape.Full)
                                                .clickable { showModelPicker = true }
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        ) {
                                            PrismText(
                                                text = "全部模型 (${fetchedModels.size})",
                                                style = typography.caption1Emphasized,
                                                color = colorScheme.primary,
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(AppShape.Full)
                                                .clickable { viewModel.fetchModels(currentDraft) }
                                                .padding(4.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            GlyphIcon(
                                                glyph = Glyphs.Refresh,
                                                size = 15.dp,
                                                color = colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                else -> {
                                    Box(
                                        modifier = Modifier
                                            .clip(AppShape.Full)
                                            .clickable { viewModel.fetchModels(currentDraft) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        PrismText(
                                            text = "拉取列表",
                                            style = typography.caption1Emphasized,
                                            color = colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }

                        PrismTextField(
                            value = model,
                            onValueChange = {
                                userEdited = true
                                model = it
                                viewModel.clearLlmTestState()
                            },
                            placeholder = provider.defaultModel,
                            singleLine = true,
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (quickFetchedModels.isNotEmpty()) {
                                quickFetchedModels.forEach { candidate ->
                                    PrismChip(
                                        label = candidate,
                                        selected = model.trim() == candidate,
                                        onClick = {
                                            userEdited = true
                                            model = candidate
                                            viewModel.clearLlmTestState()
                                        },
                                    )
                                }
                                PrismChip(
                                    label = "搜索全部 (${fetchedModels.size})",
                                    glyph = Glyphs.Search,
                                    onClick = { showModelPicker = true },
                                )
                            } else {
                                recommendedModels.forEach { candidate ->
                                    PrismChip(
                                        label = candidate,
                                        selected = model.trim() == candidate,
                                        onClick = {
                                            userEdited = true
                                            model = candidate
                                            viewModel.clearLlmTestState()
                                        },
                                    )
                                }
                            }
                        }

                        val errorText = fetchModelsError
                        if (errorText != null && apiKey.isNotBlank()) {
                            PrismText(
                                text = errorText,
                                style = typography.caption1,
                                color = colorScheme.error.copy(alpha = 0.85f),
                                maxLines = 2,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }

            // 补充提示词
            PrismSection(title = "补充提示词") {
                Column(modifier = Modifier.padding(16.dp)) {
                    PrismTextField(
                        value = customPrompt,
                        onValueChange = {
                            userEdited = true
                            customPrompt = it
                        },
                        placeholder = "追加到识图提示词",
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                    )
                }
            }

            // 测试结果
            when (val state = testState) {
                is LlmTestState.Success -> {
                    TestResultBanner(
                        isSuccess = true,
                        title = "连接成功",
                        detail = state.message,
                    )
                }
                is LlmTestState.Failure -> {
                    TestResultBanner(
                        isSuccess = false,
                        title = "连接失败",
                        detail = state.reason,
                    )
                }
                else -> Unit
            }

            // 操作区
            val isTesting = testState is LlmTestState.Testing
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PrismOutlinedButton(
                    onClick = { viewModel.testLlmConnection(currentDraft) },
                    enabled = !isTesting,
                    height = 48.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isTesting) {
                        PrismActivityIndicator(size = 18.dp, color = colorScheme.primary)
                        Spacer(Modifier.size(8.dp))
                        PrismText(
                            text = "测试中…",
                            style = typography.subheadlineEmphasized,
                        )
                    } else {
                        GlyphIcon(glyph = Glyphs.Refresh, size = 18.dp, color = colorScheme.primary)
                        Spacer(Modifier.size(8.dp))
                        PrismText(
                            text = "测试连接",
                            style = typography.subheadlineEmphasized,
                        )
                    }
                }

                AmberButton(
                    onClick = { viewModel.saveLlmConfig(currentDraft) },
                    enabled = !isTesting,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    PrismText(
                        text = "保存",
                        style = typography.subheadlineEmphasized,
                    )
                }

                if (savedConfig.isConfigured || apiKey.isNotBlank() || customPrompt.isNotBlank()) {
                    PrismTextButton(
                        text = "清空配置",
                        destructive = true,
                        onClick = { showClearConfirm = true },
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ModelPickerSheet(
    models: List<String>,
    selectedModel: String,
    onSelect: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    var query by rememberSaveable { mutableStateOf("") }

    val filtered = remember(models, query) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) {
            models
        } else {
            models.filter { it.lowercase().contains(needle) }
        }
    }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "选择模型",
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PrismSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索模型",
            )

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    PrismText(
                        text = "无匹配模型",
                        style = typography.footnote,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 380.dp)
                        .clip(AppShape.ListGroup)
                        .background(PrismTheme.raisedSurfaceLevel.colorOf(colorScheme), AppShape.ListGroup),
                ) {
                    itemsIndexed(filtered, key = { _, id -> id }) { index, modelId ->
                        if (index > 0) {
                            PrismDivider(startIndent = 16.dp)
                        }
                        PrismListRow(
                            title = modelId,
                            onClick = { onSelect(modelId) },
                            trailing = if (modelId == selectedModel) {
                                {
                                    GlyphIcon(
                                        glyph = Glyphs.Check,
                                        size = 18.dp,
                                        color = colorScheme.primary,
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TestResultBanner(
    isSuccess: Boolean,
    title: String,
    detail: String,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val bg = if (isSuccess) colorScheme.successContainer else colorScheme.errorContainer
    val fg = if (isSuccess) colorScheme.onSuccessContainer else colorScheme.onErrorContainer
    val iconColor = if (isSuccess) colorScheme.success else colorScheme.error

    PrismCard(
        shape = AppShape.Md,
        backgroundColor = bg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlyphIcon(
                glyph = if (isSuccess) Glyphs.CheckCircle else Glyphs.Error,
                size = 20.dp,
                color = iconColor,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PrismText(
                    text = title,
                    style = typography.subheadlineEmphasized,
                    color = fg,
                )
                PrismText(
                    text = detail,
                    style = typography.footnote,
                    color = fg.copy(alpha = 0.88f),
                )
            }
        }
    }
}
