package com.thingory.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.prismui.components.BannerLevel
import com.prismui.components.PrismActivityIndicator
import com.prismui.components.PrismBannerHost
import com.prismui.components.PrismCard
import com.prismui.components.PrismChip
import com.prismui.components.PrismListRow
import com.prismui.components.PrismOutlinedButton
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismSection
import com.prismui.components.PrismSwitch
import com.prismui.components.PrismText
import com.prismui.components.PrismTextField
import com.prismui.components.rememberPrismBannerHostState
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.AmberButton
import com.thingory.core.designsystem.ThingoryTopBar
import com.thingory.shared.domain.WebSearchConfig
import com.thingory.shared.domain.WebSearchProvider
import com.thingory.shared.domain.WebSearchTestResult
import org.koin.compose.viewmodel.koinViewModel
import org.koin.mp.KoinPlatform

private val FREE_ZERO_CONFIG_PROVIDERS: List<WebSearchProvider> = listOf(
    WebSearchProvider.FREE_AUTO,
    WebSearchProvider.BING_CN,
    WebSearchProvider.SO_360,
    WebSearchProvider.BAIDU,
    WebSearchProvider.DUCKDUCKGO,
)

private val API_AND_SELF_HOSTED_PROVIDERS: List<WebSearchProvider> = listOf(
    WebSearchProvider.BOCHA,
    WebSearchProvider.TAVILY,
    WebSearchProvider.SERPER,
    WebSearchProvider.SEARXNG,
    WebSearchProvider.EXA,
    WebSearchProvider.JINA,
    WebSearchProvider.BRAVE,
    WebSearchProvider.CUSTOM_HTTP,
)

private val OPTIONAL_PROXY_ENDPOINT_PROVIDERS: Set<WebSearchProvider> = setOf(
    WebSearchProvider.BOCHA,
    WebSearchProvider.TAVILY,
    WebSearchProvider.SERPER,
    WebSearchProvider.EXA,
    WebSearchProvider.JINA,
    WebSearchProvider.BRAVE,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebSearchConfigScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = koinViewModel(),
) {
    val savedConfig by viewModel.webSearchConfig.collectAsState()
    val testState by viewModel.webSearchTestState.collectAsState()
    val savedNotice by viewModel.webSearchSavedNotice.collectAsState()
    val bannerState = rememberPrismBannerHostState()
    val imageLoader = remember { KoinPlatform.getKoin().getOrNull<ImageLoader>() }

    var enabled by rememberSaveable { mutableStateOf(savedConfig.enabled) }
    var providerName by rememberSaveable { mutableStateOf(savedConfig.provider.name) }
    var endpointUrl by rememberSaveable { mutableStateOf(savedConfig.endpointUrl) }
    var apiKey by rememberSaveable { mutableStateOf(savedConfig.apiKey) }
    var preferSquareProductShot by rememberSaveable { mutableStateOf(savedConfig.preferSquareProductShot) }
    var testQuery by rememberSaveable { mutableStateOf("Sony WH-1000XM5") }
    var userEdited by rememberSaveable { mutableStateOf(false) }
    var showApiKey by rememberSaveable { mutableStateOf(false) }

    val provider = remember(providerName) {
        WebSearchProvider.entries.firstOrNull { it.name == providerName } ?: WebSearchProvider.FREE_AUTO
    }

    LaunchedEffect(savedConfig) {
        if (!userEdited) {
            enabled = savedConfig.enabled
            providerName = savedConfig.provider.name
            endpointUrl = savedConfig.endpointUrl
            apiKey = savedConfig.apiKey
            preferSquareProductShot = savedConfig.preferSquareProductShot
        }
    }

    LaunchedEffect(savedNotice) {
        val notice = savedNotice ?: return@LaunchedEffect
        val isError = notice.contains("失败")
        bannerState.show(
            title = notice,
            level = if (isError) BannerLevel.Error else BannerLevel.Success,
        )
        viewModel.consumeWebSearchSavedNotice()
    }

    val currentDraft = WebSearchConfig(
        enabled = enabled,
        provider = provider,
        endpointUrl = endpointUrl,
        apiKey = apiKey,
        preferSquareProductShot = preferSquareProductShot,
    )

    val showEndpointInput = provider.requiresEndpointUrl || provider in OPTIONAL_PROXY_ENDPOINT_PROVIDERS
    val showApiKeyInput = provider.requiresApiKey ||
        provider == WebSearchProvider.SEARXNG ||
        provider == WebSearchProvider.CUSTOM_HTTP

    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    PrismScaffold(
        modifier = modifier,
        topBar = {
            ThingoryTopBar(
                title = "联网与搜图",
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
            // 顶层总开关
            PrismSection {
                PrismListRow(
                    title = "联网搜图",
                    onClick = {
                        userEdited = true
                        enabled = !enabled
                        viewModel.clearWebSearchTestState()
                    },
                    trailing = {
                        PrismSwitch(
                            checked = enabled,
                            onCheckedChange = { next ->
                                userEdited = true
                                enabled = next
                                viewModel.clearWebSearchTestState()
                            },
                        )
                    },
                )
            }

            // 13 源选择
            PrismSection(title = "搜索引擎") {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrismText(
                            text = "免配直连",
                            style = typography.footnoteEmphasized,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FREE_ZERO_CONFIG_PROVIDERS.forEach { item ->
                                PrismChip(
                                    label = item.displayName,
                                    selected = provider == item,
                                    onClick = {
                                        if (provider != item) {
                                            userEdited = true
                                            val previousDefault = provider.defaultEndpointUrl
                                            providerName = item.name
                                            if (endpointUrl.trim().trimEnd('/') == previousDefault.trimEnd('/')) {
                                                endpointUrl = ""
                                            }
                                            viewModel.clearWebSearchTestState()
                                        }
                                    },
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrismText(
                            text = "API / 自托管",
                            style = typography.footnoteEmphasized,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            API_AND_SELF_HOSTED_PROVIDERS.forEach { item ->
                                PrismChip(
                                    label = item.displayName,
                                    selected = provider == item,
                                    onClick = {
                                        if (provider != item) {
                                            userEdited = true
                                            val previousDefault = provider.defaultEndpointUrl
                                            providerName = item.name
                                            if (endpointUrl.trim().trimEnd('/') == previousDefault.trimEnd('/')) {
                                                endpointUrl = ""
                                            }
                                            viewModel.clearWebSearchTestState()
                                        }
                                    },
                                )
                            }
                        }
                    }

                    if (provider.subtitle.isNotBlank()) {
                        PrismText(
                            text = provider.subtitle,
                            style = typography.footnote,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                }
            }

            // 动态连接参数
            if (showEndpointInput || showApiKeyInput) {
                PrismSection(title = "连接参数") {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (showEndpointInput) {
                            val endpointLabel = if (provider.requiresEndpointUrl) {
                                "接口地址"
                            } else {
                                "接口地址（选填）"
                            }
                            val endpointPlaceholder = provider.defaultEndpointUrl.ifBlank {
                                "https://example.com/search"
                            }
                            PrismTextField(
                                value = endpointUrl,
                                onValueChange = {
                                    userEdited = true
                                    endpointUrl = it
                                    viewModel.clearWebSearchTestState()
                                },
                                label = endpointLabel,
                                placeholder = endpointPlaceholder,
                                singleLine = true,
                            )
                        }

                        if (showApiKeyInput) {
                            val keyLabel = if (provider.requiresApiKey) {
                                "API Key"
                            } else {
                                "API Key（选填）"
                            }
                            PrismTextField(
                                value = apiKey,
                                onValueChange = {
                                    userEdited = true
                                    apiKey = it
                                    viewModel.clearWebSearchTestState()
                                },
                                label = keyLabel,
                                placeholder = if (provider.requiresApiKey) "API Key" else "",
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
                        }
                    }
                }
            }

            // 偏好开关
            PrismSection(title = "偏好") {
                PrismListRow(
                    title = "优先 1:1 商品图",
                    onClick = {
                        userEdited = true
                        preferSquareProductShot = !preferSquareProductShot
                        viewModel.clearWebSearchTestState()
                    },
                    trailing = {
                        PrismSwitch(
                            checked = preferSquareProductShot,
                            onCheckedChange = { next ->
                                userEdited = true
                                preferSquareProductShot = next
                                viewModel.clearWebSearchTestState()
                            },
                        )
                    },
                )
            }

            // 测试关键词
            PrismSection(title = "搜图测试") {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PrismTextField(
                        value = testQuery,
                        onValueChange = { testQuery = it },
                        label = "测试关键词",
                        placeholder = "Sony WH-1000XM5",
                        singleLine = true,
                    )

                    when (val state = testState) {
                        is WebSearchTestUiState.Success -> {
                            WebSearchTestSuccessCard(
                                result = state.result,
                                imageLoader = imageLoader,
                            )
                        }
                        is WebSearchTestUiState.Failed -> {
                            WebSearchTestFailureCard(reason = state.reason)
                        }
                        else -> Unit
                    }
                }
            }

            // 操作区
            val isTesting = testState is WebSearchTestUiState.Testing
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PrismOutlinedButton(
                    onClick = { viewModel.testWebSearch(currentDraft, testQuery) },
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
                        GlyphIcon(glyph = Glyphs.Search, size = 18.dp, color = colorScheme.primary)
                        Spacer(Modifier.size(8.dp))
                        PrismText(
                            text = "测试搜图",
                            style = typography.subheadlineEmphasized,
                        )
                    }
                }

                AmberButton(
                    onClick = { viewModel.saveWebSearchConfig(currentDraft) },
                    enabled = !isTesting,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    PrismText(
                        text = "保存配置",
                        style = typography.subheadlineEmphasized,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun WebSearchTestSuccessCard(
    result: WebSearchTestResult,
    imageLoader: ImageLoader?,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val previewImages = remember(result.images) { result.images.take(4) }

    PrismCard(
        shape = AppShape.Md,
        backgroundColor = colorScheme.successContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlyphIcon(
                    glyph = Glyphs.CheckCircle,
                    size = 20.dp,
                    color = colorScheme.success,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    PrismText(
                        text = "搜图成功 · ${result.providerLabel}",
                        style = typography.subheadlineEmphasized,
                        color = colorScheme.onSuccessContainer,
                    )
                    PrismText(
                        text = "耗时 ${result.elapsedMs} ms · 命中 ${result.webPageCount} 条网页 · ${result.images.size} 张商品图",
                        style = typography.footnote,
                        color = colorScheme.onSuccessContainer.copy(alpha = 0.88f),
                    )
                }
            }

            if (previewImages.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val thumbShape = RoundedCornerShape(10.dp)
                    previewImages.forEach { candidate ->
                        val model = candidate.localUri
                            ?: candidate.thumbnailUrl.ifBlank { candidate.imageUrl }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(thumbShape)
                                .background(Color(0xFFFBFBFB), thumbShape)
                                .border(
                                    width = 0.5.dp,
                                    color = colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    shape = thumbShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (imageLoader != null) {
                                AsyncImage(
                                    model = model,
                                    imageLoader = imageLoader,
                                    contentDescription = candidate.title,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(4.dp),
                                )
                            } else {
                                AsyncImage(
                                    model = model,
                                    contentDescription = candidate.title,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(4.dp),
                                )
                            }
                        }
                    }
                    // 不足 4 张时补透明占位，保持 1:1 等宽比例不拉伸
                    repeat((4 - previewImages.size).coerceAtLeast(0)) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun WebSearchTestFailureCard(reason: String) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    PrismCard(
        shape = AppShape.Md,
        backgroundColor = colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlyphIcon(
                glyph = Glyphs.Error,
                size = 20.dp,
                color = colorScheme.error,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PrismText(
                    text = "搜图失败",
                    style = typography.subheadlineEmphasized,
                    color = colorScheme.onErrorContainer,
                )
                PrismText(
                    text = reason,
                    style = typography.footnote,
                    color = colorScheme.onErrorContainer.copy(alpha = 0.88f),
                )
            }
        }
    }
}
