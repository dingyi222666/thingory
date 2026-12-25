package com.thingory.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thingory.core.designsystem.parseYuanToMinor
import com.thingory.shared.domain.AgentTaskKind
import com.thingory.shared.domain.AgentTaskState
import com.thingory.shared.domain.BrandNormalizer
import com.thingory.shared.domain.Category
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.ItemEvent
import com.thingory.shared.domain.ItemEventType
import com.thingory.shared.domain.ItemLedgerSummary
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.computeItemLedger
import com.thingory.shared.repository.AgentTaskManager
import com.thingory.shared.repository.ImageAmbientPalette
import com.thingory.shared.repository.ItemEventRepository
import com.thingory.shared.repository.ItemRepository
import com.thingory.shared.repository.LocalImageProcessor
import com.thingory.shared.repository.LocalImageStorage
import com.thingory.shared.repository.TaxonomyRepository
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.openFilePicker
import io.github.vinceglb.filekit.readBytes
import kotlin.time.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 物品详情 ViewModel（纯本地账本聚合）。
 *
 * 构造参数全部为 shared.repository 契约接口；Koin 注册由 composeApp/di/KoinModules.kt 完成。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DetailViewModel(
    private val itemRepository: ItemRepository,
    private val eventRepository: ItemEventRepository,
    private val taxonomyRepository: TaxonomyRepository,
    private val localImageStorage: LocalImageStorage,
    private val localImageProcessor: LocalImageProcessor,
    private val agentTaskManager: AgentTaskManager,
) : ViewModel() {

    /** 本地分类表（taxonomy）。 */
    val categories: StateFlow<List<Category>> = taxonomyRepository.observeCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 全库物品已有品牌（按出现频次降序、名称升序去重，供编辑页快选与品牌归一化对齐）。 */
    val existingBrands: StateFlow<List<String>> = itemRepository.observeItems()
        .map { list ->
            list.mapNotNull { it.brand?.trim()?.takeIf { b -> b.isNotEmpty() } }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Int>> { it.value }
                        .thenBy { it.key.lowercase() },
                )
                .map { it.key }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val uuid = MutableStateFlow("")

    /** 物品（observeItems 过滤，软删后流里消失 → null → Screen 返回）。 */
    val item: StateFlow<Item?> = uuid
        .flatMapLatest { id ->
            if (id.isEmpty()) {
                flowOf(null)
            } else {
                itemRepository.observeItems().map { list -> list.firstOrNull { it.uuid == id } }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 封面大图地址：若 [Item.coverImageHash] 为 http/https/file:/ 绝对路径则直接返回，
     * 否则返回 null（Screen 自适应隐藏封面占位框）。
     */
    val imageUrl: StateFlow<String?> = item
        .map { current ->
            val raw = current?.coverImageHash?.trim().orEmpty()
            if (raw.startsWith("http") || raw.startsWith("file:") || raw.startsWith("/")) {
                raw
            } else {
                null
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 封面氛围调色盘（主/次氛围色 + 是否透明底），响应 [imageUrl] 变化异步提取。 */
    val ambientPalette: StateFlow<ImageAmbientPalette?> = imageUrl
        .flatMapLatest { url ->
            if (url == null) {
                flowOf<ImageAmbientPalette?>(null)
            } else {
                flow<ImageAmbientPalette?> {
                    emit(runCatching { localImageProcessor.extractAmbientPalette(url) }.getOrNull())
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 生命周期事件流。 */
    val events: StateFlow<List<ItemEvent>> = uuid
        .flatMapLatest { id ->
            if (id.isEmpty()) flowOf(emptyList()) else eventRepository.observeEvents(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 实时账本聚合指标（净投入 / 日均成本 / 持有时长 / 出手状态）。 */
    val ledger: StateFlow<ItemLedgerSummary> = combine(item, events) { currentItem, currentEvents ->
        if (currentItem == null) {
            ItemLedgerSummary()
        } else {
            computeItemLedger(currentItem, currentEvents, nowMs())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ItemLedgerSummary())

    /** 与当前物品匹配的封面搜索/入库候选封面任务（从多任务列表中按物品 uuid 精准匹配最新任务）。 */
    val coverSearchTask: StateFlow<AgentTaskState?> = combine(
        uuid,
        agentTaskManager.tasks,
    ) { currentId, tasks ->
        if (currentId.isEmpty()) {
            null
        } else {
            tasks.firstOrNull { task ->
                task.itemSlots.any { it.itemId == currentId } ||
                    (task.kind == AgentTaskKind.COVER_SEARCH && task.selectedItemId == currentId)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _itemDeleted = MutableStateFlow(false)

    /** 软删成功后为 true，Screen 收集后执行返回。 */
    val itemDeleted: StateFlow<Boolean> = _itemDeleted

    /** 事件表单错误（null = 无）。 */
    private val _eventFormError = MutableStateFlow<String?>(null)

    val eventFormError: StateFlow<String?> = _eventFormError

    private var pickingCover = false

    /** 导航参数注入（uuid）。 */
    fun load(id: String) {
        uuid.value = id
    }

    /** 详情页直选封面图并立即落盘更新当前物品。 */
    fun pickAndUpdateCover() {
        if (pickingCover) return
        val current = item.value ?: return
        pickingCover = true
        viewModelScope.launch {
            try {
                val file = FileKit.openFilePicker(type = FileKitType.Image) ?: return@launch
                val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@launch
                val savedUri = localImageStorage.saveImage(bytes).getOrNull() ?: return@launch
                val latest = item.value ?: current
                if (latest.uuid != current.uuid) {
                    localImageStorage.deleteImage(savedUri)
                    return@launch
                }
                val oldCover = latest.coverImageHash
                itemRepository.upsert(latest.copy(coverImageHash = savedUri))
                if (oldCover != null && oldCover != savedUri && oldCover.startsWith("file://")) {
                    localImageStorage.deleteImage(oldCover)
                }
            } finally {
                pickingCover = false
            }
        }
    }

    /** 发起当前物品的联网搜商品图任务（在详情页内嵌展示进度与候选图）；若正在搜当前物品则打开活动日志。 */
    fun searchCurrentItemCover() {
        val current = item.value ?: return
        val active = coverSearchTask.value
        val isSearchingCurrent = active != null && (
            active.isRunning ||
                active.itemSlots.any { it.itemId == current.uuid && it.isSearching }
            )
        if (isSearchingCurrent) {
            agentTaskManager.openActivitySheet(active.taskId)
            return
        }
        agentTaskManager.submitItemCoverSearch(
            itemId = current.uuid,
            itemName = current.name,
            openPickerImmediately = false,
        )
    }

    /** 发起当前物品的 AI 重新识别商品图任务（识别已有封面图 + 联网搜图，在详情页内嵌展示进度与候选图）。 */
    fun reRecognizeCurrentItemCover() {
        val current = item.value ?: return
        agentTaskManager.submitItemCoverAiRecognition(
            itemId = current.uuid,
            itemName = current.name,
            coverUri = current.coverImageHash,
        )
    }

    /** 使用新上传图片字节发起当前物品的 AI 重新识别商品图任务（看图识品 + 联网搜图）。 */
    fun reRecognizeCurrentItemCoverWithImage(bytes: ByteArray) {
        val current = item.value ?: return
        if (bytes.isEmpty()) return
        agentTaskManager.submitItemCoverAiRecognition(
            itemId = current.uuid,
            itemName = current.name,
            coverUri = current.coverImageHash,
            overrideImageBytes = bytes,
        )
    }

    /** 从相册选择图片并发起 AI 重新识别商品图任务。 */
    fun pickImageAndReRecognizeCover() {
        if (pickingCover) return
        val current = item.value ?: return
        pickingCover = true
        viewModelScope.launch {
            try {
                val file = FileKit.openFilePicker(type = FileKitType.Image) ?: return@launch
                val bytes = runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }
                    ?: return@launch
                val latest = item.value ?: current
                if (latest.uuid != current.uuid) return@launch
                reRecognizeCurrentItemCoverWithImage(bytes)
            } finally {
                pickingCover = false
            }
        }
    }

    fun openTaskActivity() {
        val taskId = coverSearchTask.value?.taskId ?: return
        agentTaskManager.openActivitySheet(taskId)
    }

    fun openTaskCoverPicker() {
        val id = uuid.value.takeIf { it.isNotEmpty() }
        val taskId = coverSearchTask.value?.taskId
        agentTaskManager.openCoverPicker(itemId = id, taskId = taskId)
    }

    fun applyTaskCandidate(candidate: ProductImageCandidate) {
        val id = uuid.value
        if (id.isEmpty()) return
        agentTaskManager.applyCandidateCover(id, candidate)
    }

    fun cancelCoverTask() {
        val taskId = coverSearchTask.value?.taskId ?: return
        agentTaskManager.cancelTask(taskId)
    }

    fun retryCoverTask() {
        val taskId = coverSearchTask.value?.taskId ?: return
        agentTaskManager.retryTask(taskId)
    }

    fun dismissCoverTask() {
        val taskId = coverSearchTask.value?.taskId ?: return
        agentTaskManager.dismissTask(taskId)
    }

    /** 编辑弹窗快速检索候选商品图。 */
    suspend fun searchDraftCovers(query: String): Result<List<ProductImageCandidate>> =
        agentTaskManager.searchQuickCandidates(query)

    /** 将选中的候选商品图下载落盘到本地，返回 file:// URI。 */
    suspend fun downloadDraftCover(candidate: ProductImageCandidate): Result<String> =
        agentTaskManager.downloadCandidateToLocal(candidate)

    /** 将编辑弹窗选中的图片字节持久化到本地，返回 file:// URI 供即时预览。 */
    suspend fun savePickedCover(bytes: ByteArray): String? =
        localImageStorage.saveImage(bytes).getOrNull()

    /** 清理编辑弹窗中未保存/被替换的本地临时封面图。 */
    fun discardDraftCover(uri: String) {
        if (!uri.startsWith("file://")) return
        viewModelScope.launch {
            localImageStorage.deleteImage(uri)
        }
    }

    /**
     * 新增或更新单条生命周期事件。
     * - [amountText] 为空时按 0L（保养/维修允许 0 元记录）；
     * - 非法格式设置 [eventFormError] 并返回 false；
     * - 合法则写入 repository 并返回 true。
     */
    fun saveEvent(
        existingUuid: String?,
        type: ItemEventType,
        amountText: String,
        occurredAt: Long?,
        note: String,
    ): Boolean {
        val id = uuid.value
        if (id.isEmpty()) return false
        val amount = if (amountText.isBlank()) {
            0L
        } else {
            parseYuanToMinor(amountText) ?: run {
                _eventFormError.value = "金额格式不对（例：199.00）"
                return false
            }
        }
        _eventFormError.value = null
        viewModelScope.launch {
            eventRepository.upsert(
                ItemEvent(
                    uuid = existingUuid?.takeIf { it.isNotBlank() } ?: newUuid(),
                    itemUuid = id,
                    type = type,
                    amount = amount,
                    occurredAt = occurredAt ?: nowMs(),
                    note = note.trim().ifEmpty { null },
                ),
            )
        }
        return true
    }

    fun clearEventFormError() {
        _eventFormError.value = null
    }

    /** 删除本地生命周期事件。 */
    fun deleteEvent(uuid: String) {
        if (uuid.isEmpty()) return
        viewModelScope.launch {
            eventRepository.deleteEvent(uuid)
        }
    }

    /** 软删物品 → [itemDeleted] 置 true。 */
    fun deleteItem() {
        val id = uuid.value
        if (id.isEmpty() || _itemDeleted.value) return
        viewModelScope.launch {
            itemRepository.softDelete(id, nowMs())
            _itemDeleted.value = true
        }
    }

    /**
     * 编辑物品基本信息（名称/品牌/型号/价格/币种/分类/购入日期/渠道/备注/封面图）。
     */
    fun updateItem(
        name: String,
        priceText: String,
        currency: String,
        categoryId: Int?,
        purchaseAt: Long?,
        channel: String,
        notes: String,
        coverImageHash: String? = item.value?.coverImageHash,
        brand: String? = null,
        model: String? = null,
    ) {
        val current = item.value ?: return
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return

        val price = if (priceText.isBlank()) {
            null
        } else {
            parseYuanToMinor(priceText) ?: return
        }

        val normalizedBrand = brand?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { BrandNormalizer.normalizeBrand(it, existingBrands.value) }
            ?.takeIf { it.isNotBlank() }
        val normalizedModel = model?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { BrandNormalizer.normalizeModel(it, normalizedBrand) }
            ?.takeIf { it.isNotBlank() }

        val oldCover = current.coverImageHash
        viewModelScope.launch {
            itemRepository.upsert(
                current.copy(
                    name = trimmedName,
                    brand = normalizedBrand,
                    model = normalizedModel,
                    purchasePrice = price,
                    currency = if (price != null) currency else null,
                    categoryId = categoryId,
                    purchaseAt = purchaseAt,
                    channel = channel.trim().ifEmpty { null },
                    notes = notes.trim().ifEmpty { null },
                    coverImageHash = coverImageHash,
                ),
            )
            if (oldCover != null && oldCover != coverImageHash && oldCover.startsWith("file://")) {
                localImageStorage.deleteImage(oldCover)
            }
        }
    }
}

private fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

@OptIn(kotlin.uuid.ExperimentalUuidApi::class)
private fun newUuid(): String = kotlin.uuid.Uuid.random().toString()
