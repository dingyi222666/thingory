package com.thingory.feature.capture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thingory.core.designsystem.parseYuanToMinor
import com.thingory.shared.domain.BrandNormalizer
import com.thingory.shared.domain.Category
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.repository.AgentTaskManager
import com.thingory.shared.repository.ItemRepository
import com.thingory.shared.repository.LocalImageStorage
import com.thingory.shared.repository.TaxonomyRepository
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.FileKitMode
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.openFilePicker
import io.github.vinceglb.filekit.readBytes
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 手动录入表单（currency 约定 "CNY" | "USD"）。 */
data class ManualForm(
    val name: String = "",
    val brand: String = "",
    val model: String = "",
    val priceText: String = "",
    val currency: String = "CNY",
    /** 选中分类（null = 未分类）；保存时经 [Category.uuid] 映射回本地分类 id。 */
    val category: Category? = null,
    /** 购入日期（epoch ms，默认今天，可清空）。 */
    val purchaseAt: Long? = Clock.System.now().toEpochMilliseconds(),
    /** 购买渠道（选填）。 */
    val channel: String = "",
    val notes: String = "",
    /** 本地封面图 URI（file://...，选填）。 */
    val coverImageUri: String? = null,
)

/** 手动录入草稿的轻量商品搜图小窗状态。 */
data class DraftCoverSearchState(
    val open: Boolean = false,
    val query: String = "",
    val isSearching: Boolean = false,
    val applyingCandidateId: String? = null,
    val candidates: List<ProductImageCandidate> = emptyList(),
    val errorMessage: String? = null,
)

/**
 * 录入（后台 AI 识图任务派发 + 手动录入与草稿搜图）ViewModel（纯本地）。
 */
class CaptureViewModel(
    private val itemRepository: ItemRepository,
    taxonomyRepository: TaxonomyRepository,
    private val localImageStorage: LocalImageStorage,
    private val agentTaskManager: AgentTaskManager,
) : ViewModel() {

    /** 分类下拉数据（taxonomy）。 */
    val categories: StateFlow<List<Category>> = taxonomyRepository.observeCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _form = MutableStateFlow(ManualForm())
    val form: StateFlow<ManualForm> = _form.asStateFlow()

    private val _formError = MutableStateFlow<String?>(null)
    val formError: StateFlow<String?> = _formError.asStateFlow()

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    private val _coverSearch = MutableStateFlow(DraftCoverSearchState())
    val coverSearch: StateFlow<DraftCoverSearchState> = _coverSearch.asStateFlow()

    private var intakePickJob: Job? = null
    private var coverPickJob: Job? = null
    private var coverSearchJob: Job? = null
    private var coverApplyJob: Job? = null

    /**
     * 支持单张或多选截图/实物照片，逐张派发至后台 Agent 识别队列；
     * 只要至少 1 张成功提交，即回调 [onSubmitted] 关闭弹窗。
     */
    fun pickAndSubmitAiIntake(onSubmitted: () -> Unit) {
        if (intakePickJob?.isActive == true) return
        _formError.value = null
        intakePickJob = viewModelScope.launch {
            try {
                val files = FileKit.openFilePicker(
                    type = FileKitType.Image,
                    mode = FileKitMode.Multiple(),
                )
                if (files.isNullOrEmpty()) return@launch

                var submittedCount = 0
                for (file in files) {
                    val bytes = runCatching { file.readBytes() }.getOrNull()
                    if (bytes == null || bytes.isEmpty()) continue
                    agentTaskManager.submitImageIntake(
                        imageBytes = bytes,
                        mimeType = sniffImageMimeType(bytes),
                    )
                    submittedCount++
                }

                if (submittedCount > 0) {
                    onSubmitted()
                } else {
                    _formError.value = "读取图片失败，请换一张试试"
                }
            } finally {
                intakePickJob = null
            }
        }
    }

    /** 重置手动表单与临时状态（Sheet 关闭或重新打开时调用）。 */
    fun reset() {
        intakePickJob?.cancel()
        intakePickJob = null
        coverPickJob?.cancel()
        coverPickJob = null
        coverSearchJob?.cancel()
        coverSearchJob = null
        coverApplyJob?.cancel()
        coverApplyJob = null
        val unsavedCover = _form.value.coverImageUri
        _form.value = ManualForm()
        _formError.value = null
        _saving.value = false
        _coverSearch.value = DraftCoverSearchState()
        if (unsavedCover != null && unsavedCover.startsWith("file://")) {
            viewModelScope.launch {
                localImageStorage.deleteImage(unsavedCover)
            }
        }
    }

    // ------------------------------------------------------------------
    // 手动录入表单
    // ------------------------------------------------------------------

    fun updateName(value: String) {
        _form.value = _form.value.copy(name = value)
        if (_formError.value != null) _formError.value = null
    }

    fun updateBrand(value: String) {
        _form.value = _form.value.copy(brand = value)
    }

    fun updateModel(value: String) {
        _form.value = _form.value.copy(model = value)
    }

    fun updatePriceText(value: String) {
        _form.value = _form.value.copy(priceText = value)
        if (_formError.value != null) _formError.value = null
    }

    fun updateCurrency(value: String) {
        _form.value = _form.value.copy(currency = value)
    }

    fun updateCategory(value: Category?) {
        _form.value = _form.value.copy(category = value)
    }

    fun updatePurchaseAt(value: Long?) {
        _form.value = _form.value.copy(purchaseAt = value)
    }

    fun updateChannel(value: String) {
        _form.value = _form.value.copy(channel = value)
    }

    fun updateNotes(value: String) {
        _form.value = _form.value.copy(notes = value)
    }

    /** 为手动表单从本地相册选择封面图并保存到应用私有目录。 */
    fun pickManualCover() {
        if (coverPickJob?.isActive == true || _saving.value) return
        coverPickJob = viewModelScope.launch {
            try {
                val file = FileKit.openFilePicker(type = FileKitType.Image) ?: return@launch
                val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@launch
                val savedUri = localImageStorage.saveImage(bytes).getOrNull() ?: return@launch
                replaceManualCoverUri(savedUri)
            } finally {
                coverPickJob = null
            }
        }
    }

    /** 清空手动表单已选封面图并 best-effort 删除临时文件。 */
    fun clearManualCover() {
        val currentUri = _form.value.coverImageUri
        _form.value = _form.value.copy(coverImageUri = null)
        if (currentUri != null && currentUri.startsWith("file://")) {
            viewModelScope.launch {
                localImageStorage.deleteImage(currentUri)
            }
        }
    }

    // ------------------------------------------------------------------
    // 手动表单草稿搜商品图
    // ------------------------------------------------------------------

    fun openCoverSearch() {
        val f = _form.value
        val structured = listOf(f.brand.trim(), f.model.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        val initialQuery = f.name.trim().ifEmpty { structured }
        _coverSearch.value = DraftCoverSearchState(
            open = true,
            query = initialQuery,
        )
        if (initialQuery.isNotEmpty()) {
            searchDraftCovers(initialQuery)
        }
    }

    fun closeCoverSearch() {
        coverSearchJob?.cancel()
        coverSearchJob = null
        coverApplyJob?.cancel()
        coverApplyJob = null
        _coverSearch.value = DraftCoverSearchState(open = false)
    }

    fun updateCoverSearchQuery(query: String) {
        _coverSearch.value = _coverSearch.value.copy(query = query, errorMessage = null)
    }

    fun searchDraftCovers(customQuery: String = _coverSearch.value.query) {
        val trimmed = customQuery.trim()
        if (trimmed.isEmpty()) {
            _coverSearch.value = _coverSearch.value.copy(errorMessage = "请输入商品名称或型号")
            return
        }
        coverSearchJob?.cancel()
        _coverSearch.value = _coverSearch.value.copy(
            query = trimmed,
            isSearching = true,
            errorMessage = null,
        )
        coverSearchJob = viewModelScope.launch {
            agentTaskManager.searchQuickCandidates(query = trimmed, limit = 8)
                .onSuccess { list ->
                    _coverSearch.value = _coverSearch.value.copy(
                        isSearching = false,
                        candidates = list,
                        errorMessage = if (list.isEmpty()) "未找到商品图，可换个关键词试试" else null,
                    )
                }
                .onFailure { err ->
                    _coverSearch.value = _coverSearch.value.copy(
                        isSearching = false,
                        errorMessage = err.message?.takeIf { it.isNotBlank() } ?: "搜索失败，请稍后重试",
                    )
                }
        }
    }

    fun selectDraftCoverCandidate(candidate: ProductImageCandidate) {
        if (_coverSearch.value.applyingCandidateId != null) return
        coverApplyJob?.cancel()
        _coverSearch.value = _coverSearch.value.copy(
            applyingCandidateId = candidate.id,
            errorMessage = null,
        )
        coverApplyJob = viewModelScope.launch {
            agentTaskManager.downloadCandidateToLocal(candidate)
                .onSuccess { savedUri ->
                    replaceManualCoverUri(savedUri)
                    _coverSearch.value = DraftCoverSearchState(open = false)
                }
                .onFailure { err ->
                    _coverSearch.value = _coverSearch.value.copy(
                        applyingCandidateId = null,
                        errorMessage = err.message?.takeIf { it.isNotBlank() } ?: "下载图片失败，请换一张试试",
                    )
                }
        }
    }

    private fun replaceManualCoverUri(newUri: String) {
        val previous = _form.value.coverImageUri
        _form.value = _form.value.copy(coverImageUri = newUri)
        if (previous != null && previous != newUri && previous.startsWith("file://")) {
            viewModelScope.launch {
                localImageStorage.deleteImage(previous)
            }
        }
    }

    /**
     * 保存手动录入 → [ItemRepository.upsert] → 回调 [onSaved] 返回物品墙。
     */
    fun saveManual(onSaved: () -> Unit) {
        val f = _form.value
        val name = f.name.trim()
        if (name.isEmpty()) {
            _formError.value = "请填写物品名称"
            return
        }
        val price = if (f.priceText.isBlank()) {
            null
        } else {
            parseYuanToMinor(f.priceText).also {
                if (it == null) _formError.value = "价格格式不对（例：1944.00）"
            } ?: return
        }
        if (_saving.value) return
        _saving.value = true
        viewModelScope.launch {
            try {
                val existingBrands = itemRepository.observeItems().first().mapNotNull { it.brand }
                val normalizedBrand = BrandNormalizer.normalizeBrand(f.brand, existingBrands)
                val normalizedModel = BrandNormalizer.normalizeModel(f.model, normalizedBrand)
                itemRepository.upsert(
                    Item(
                        uuid = newUuid(),
                        name = name,
                        brand = normalizedBrand,
                        model = normalizedModel,
                        categoryId = f.category?.uuid?.toIntOrNull(),
                        purchasePrice = price,
                        currency = if (price != null) f.currency else null,
                        purchaseAt = f.purchaseAt,
                        channel = f.channel.trim().ifEmpty { null },
                        coverImageHash = f.coverImageUri,
                        notes = f.notes.trim().ifEmpty { null },
                    ),
                )
                _form.value = ManualForm()
                _formError.value = null
                _coverSearch.value = DraftCoverSearchState()
                onSaved()
            } finally {
                _saving.value = false
            }
        }
    }

    fun clearFormError() {
        _formError.value = null
    }
}

private fun sniffImageMimeType(bytes: ByteArray): String = when {
    bytes.size >= 4 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() -> "image/png"
    bytes.size >= 12 &&
        bytes[0] == 0x52.toByte() &&
        bytes[1] == 0x49.toByte() &&
        bytes[2] == 0x46.toByte() &&
        bytes[3] == 0x46.toByte() &&
        bytes[8] == 0x57.toByte() &&
        bytes[9] == 0x45.toByte() &&
        bytes[10] == 0x42.toByte() &&
        bytes[11] == 0x50.toByte() -> "image/webp"
    bytes.size >= 4 &&
        bytes[0] == 0x47.toByte() &&
        bytes[1] == 0x49.toByte() &&
        bytes[2] == 0x46.toByte() &&
        bytes[3] == 0x38.toByte() -> "image/gif"
    else -> "image/jpeg"
}

@OptIn(ExperimentalUuidApi::class)
private fun newUuid(): String = Uuid.random().toString()
