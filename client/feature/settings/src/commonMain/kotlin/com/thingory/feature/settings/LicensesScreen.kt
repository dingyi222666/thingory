package com.thingory.feature.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismui.components.BannerLevel
import com.prismui.components.PressLook
import com.prismui.components.PressSurface
import com.prismui.components.PrismBannerHost
import com.prismui.components.PrismChip
import com.prismui.components.PrismDivider
import com.prismui.components.PrismListRow
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismSearchField
import com.prismui.components.PrismSection
import com.prismui.components.PrismText
import com.prismui.components.PrismTextButton
import com.prismui.components.PrismTonalChip
import com.prismui.components.rememberPrismBannerHostState
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.EmptyState
import com.thingory.core.designsystem.ThingoryTopBar

@Suppress("DEPRECATION")
@Composable
fun LicensesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboardManager = LocalClipboardManager.current
    val bannerState = rememberPrismBannerHostState()

    var query by rememberSaveable { mutableStateOf("") }
    var selectedSpdxName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedLibraryId by rememberSaveable { mutableStateOf<String?>(null) }

    val appVersion = rememberAppVersionName()
    val allLibraries = remember(appVersion) {
        OpenSourceLicenses.all.map { lib ->
            if (lib.id == "thingory") lib.copy(version = appVersion) else lib
        }
    }

    val selectedSpdx = remember(selectedSpdxName) {
        selectedSpdxName?.let { name -> LicenseSpdx.entries.firstOrNull { it.name == name } }
    }
    val selectedLibrary = remember(selectedLibraryId, allLibraries) {
        selectedLibraryId?.let { id -> allLibraries.firstOrNull { it.id == id } }
    }

    val filteredLibraries = remember(query, selectedSpdx, allLibraries) {
        val needle = query.trim().lowercase()
        allLibraries.filter { lib ->
            val spdxMatch = selectedSpdx == null || lib.license == selectedSpdx
            val textMatch = needle.isEmpty() ||
                lib.name.lowercase().contains(needle) ||
                lib.author.lowercase().contains(needle) ||
                lib.license.spdxId.lowercase().contains(needle) ||
                lib.description.lowercase().contains(needle)
            spdxMatch && textMatch
        }
    }

    val groupedLibraries = remember(filteredLibraries) {
        LicenseCategory.entries.mapNotNull { category ->
            val items = filteredLibraries.filter { it.category == category }
            if (items.isEmpty()) null else category to items
        }
    }

    fun copyText(label: String, content: String) {
        clipboardManager.setText(AnnotatedString(content))
        bannerState.show(
            title = "已复制$label",
            level = BannerLevel.Success,
        )
    }

    if (selectedLibrary != null) {
        LicenseDetailSheet(
            library = selectedLibrary,
            onCopyUrl = { copyText("链接", selectedLibrary.url) },
            onCopyLicense = { copyText("协议", selectedLibrary.license.licenseText) },
            onDismissRequest = { selectedLibraryId = null },
        )
    }

    PrismScaffold(
        modifier = modifier,
        topBar = {
            ThingoryTopBar(
                title = "开源协议",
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PrismSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索",
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PrismChip(
                    label = "全部 (${OpenSourceLicenses.all.size})",
                    selected = selectedSpdx == null,
                    onClick = { selectedSpdxName = null },
                )
                LicenseSpdx.entries.forEach { spdx ->
                    val count = OpenSourceLicenses.all.count { it.license == spdx }
                    PrismChip(
                        label = "${spdx.spdxId} ($count)",
                        selected = selectedSpdx == spdx,
                        onClick = {
                            selectedSpdxName = if (selectedSpdx == spdx) null else spdx.name
                        },
                    )
                }
            }

            if (groupedLibraries.isEmpty()) {
                EmptyState(
                    title = "无匹配结果",
                    description = null,
                    glyph = Glyphs.Search,
                    ctaLabel = "重置",
                    onCta = {
                        query = ""
                        selectedSpdxName = null
                    },
                )
            } else {
                groupedLibraries.forEach { (category, items) ->
                    PrismSection(title = category.title) {
                        items.forEachIndexed { index, lib ->
                            if (index > 0) {
                                PrismDivider(startIndent = 16.dp)
                            }
                            PrismListRow(
                                title = lib.name,
                                subtitle = "${lib.author} · ${lib.version}",
                                onClick = { selectedLibraryId = lib.id },
                                trailing = {
                                    LicenseSpdxBadge(spdx = lib.license)
                                },
                                showChevron = true,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun LicenseSpdxBadge(spdx: LicenseSpdx) {
    val colorScheme = PrismTheme.colorScheme
    val (bg, fg) = when (spdx) {
        LicenseSpdx.AGPL_3_0, LicenseSpdx.GPL_3_0 -> {
            colorScheme.primaryContainer to colorScheme.onPrimaryContainer
        }
        LicenseSpdx.APACHE_2_0 -> {
            colorScheme.secondaryContainer to colorScheme.onSecondaryContainer
        }
        LicenseSpdx.MIT -> {
            colorScheme.tertiaryContainer to colorScheme.onTertiaryContainer
        }
    }
    PrismTonalChip(
        label = spdx.spdxId,
        containerColor = bg,
        contentColor = fg,
    )
}

@Composable
private fun LicenseDetailSheet(
    library: OpenSourceLibrary,
    onCopyUrl: () -> Unit,
    onCopyLicense: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = library.name,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LicenseSpdxBadge(spdx = library.license)
                PrismTonalChip(
                    label = "v${library.version}",
                    containerColor = SurfaceLevel.Block.colorOf(colorScheme),
                    contentColor = colorScheme.onSurfaceVariant,
                )
            }

            PrismText(
                text = library.author,
                style = typography.footnoteEmphasized,
                color = colorScheme.onSurface,
            )

            PrismText(
                text = library.description,
                style = typography.footnote,
                color = colorScheme.onSurfaceVariant,
            )

            if (library.notice != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShape.Sm)
                        .background(colorScheme.primaryContainer.copy(alpha = 0.55f), AppShape.Sm)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    PrismText(
                        text = library.notice,
                        style = typography.caption1,
                        color = colorScheme.onPrimaryContainer,
                    )
                }
            }

            PressSurface(
                onClick = onCopyUrl,
                shape = AppShape.Md,
                look = PressLook.Ink,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Md),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GlyphIcon(
                        glyph = Glyphs.Link,
                        size = 16.dp,
                        color = colorScheme.primary,
                    )
                    PrismText(
                        text = library.url,
                        style = typography.caption1,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    GlyphIcon(
                        glyph = Glyphs.Copy,
                        size = 15.dp,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrismText(
                    text = library.license.fullName,
                    style = typography.caption1Emphasized,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                PrismTextButton(
                    text = "复制协议",
                    onClick = onCopyLicense,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 340.dp)
                    .clip(AppShape.Md)
                    .background(SurfaceLevel.Inset.colorOf(colorScheme), AppShape.Md)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                SelectionContainer {
                    PrismText(
                        text = library.license.licenseText,
                        style = typography.caption1.copy(fontFamily = FontFamily.Monospace),
                        color = colorScheme.onSurface.copy(alpha = 0.88f),
                    )
                }
            }
        }
    }
}
