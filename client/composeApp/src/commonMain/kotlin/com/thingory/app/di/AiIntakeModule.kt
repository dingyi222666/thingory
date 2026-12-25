package com.thingory.app.di

import com.thingory.core.network.ParsedReceiptItem
import com.thingory.core.network.detectImageMimeType
import com.thingory.core.network.koog.KoogIntakeEvent
import com.thingory.core.network.koog.KoogIntakeResult
import com.thingory.core.network.koog.OrganizerBatchItemPatch
import com.thingory.core.network.koog.OrganizerInventoryPort
import com.thingory.core.network.koog.ThingoryIntakeAgent
import com.thingory.core.network.koog.ThingoryOrganizerAgent
import com.thingory.core.network.normalizeDateString
import com.thingory.core.network.search.PageImageExtractor
import com.thingory.core.network.search.WebSearchClient
import com.thingory.shared.domain.AgentLogEntry
import com.thingory.shared.domain.AgentLogKind
import com.thingory.shared.domain.AgentSheetMode
import com.thingory.shared.domain.AgentTaskKind
import com.thingory.shared.domain.AgentTaskPhase
import com.thingory.shared.domain.AgentTaskState
import com.thingory.shared.domain.BrandNormalizer
import com.thingory.shared.domain.Category
import com.thingory.shared.domain.CategoryNormalizer
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.OrganizeItemChange
import com.thingory.shared.domain.OrganizeMode
import com.thingory.shared.domain.OrganizeOptions
import com.thingory.shared.domain.OrganizeUndoSnapshot
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.TaskItemCoverSlot
import com.thingory.shared.domain.WebSearchMode
import com.thingory.shared.repository.AgentTaskManager
import com.thingory.shared.repository.ItemRepository
import com.thingory.shared.repository.LlmConfigRepository
import com.thingory.shared.repository.LocalImageProcessor
import com.thingory.shared.repository.LocalImageStorage
import com.thingory.shared.repository.OrganizeSnapshotStore
import com.thingory.shared.repository.TaxonomyRepository
import com.thingory.shared.repository.WebSearchConfigRepository
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.datetime.LocalDate
import org.koin.core.module.Module
import org.koin.dsl.module

private sealed interface LastTaskRequest {
    data class ImageIntake(
        val imageBytes: ByteArray,
        val mimeType: String,
        val mode: String,
        val prompt: String?,
    ) : LastTaskRequest

    data class ItemCoverSearch(
        val itemId: String,
        val itemName: String,
        val hintQuery: String?,
        val openPickerImmediately: Boolean,
    ) : LastTaskRequest

    data class ItemCoverAiRecognition(
        val itemId: String,
        val itemName: String,
        val coverUri: String?,
        val overrideImageBytes: ByteArray? = null,
    ) : LastTaskRequest

    data class OrganizeAll(
        val options: OrganizeOptions,
    ) : LastTaskRequest
}

/**
 * 应用级后台 Agent 任务中心（与任何 ViewModel / Sheet 生命周期解耦）。
 *
 * 职责：
 * 1. 后台执行 Koog 多模态识图 + 联网商品搜图（实时流式推送 [AgentLogEntry] 与预览缩略图）；
 * 2. 识别成功后立即落盘至 [ItemRepository]，保留 `box_2d` 本地原图裁切作为初始封面与候选第 1 项；
 * 3. 单件物品搜商品图（免 LLM Key 也可运行；已配 LLM 且无 hintQuery 时可先提炼精准型号词）；
 * 4. 候选图就地改词秒搜、双级下载落盘并安全切换封面（永不误删 `originalCropUri`）。
 */
class AgentTaskManagerImpl(
    private val llmConfigRepository: LlmConfigRepository,
    private val webSearchConfigRepository: WebSearchConfigRepository,
    private val thingoryIntakeAgent: ThingoryIntakeAgent,
    private val thingoryOrganizerAgent: ThingoryOrganizerAgent,
    private val webSearchClient: WebSearchClient,
    private val pageImageExtractor: PageImageExtractor,
    private val itemRepository: ItemRepository,
    private val taxonomyRepository: TaxonomyRepository,
    private val organizeSnapshotStore: OrganizeSnapshotStore,
    private val localImageStorage: LocalImageStorage,
    private val localImageProcessor: LocalImageProcessor,
) : AgentTaskManager {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _tasks = MutableStateFlow<List<AgentTaskState>>(emptyList())
    override val tasks: StateFlow<List<AgentTaskState>> = _tasks.asStateFlow()

    override val organizeSnapshots: StateFlow<List<OrganizeUndoSnapshot>> =
        organizeSnapshotStore.snapshots
            .stateIn(appScope, SharingStarted.Eagerly, emptyList())

    private val _selectedTaskId = MutableStateFlow<String?>(null)
    override val selectedTaskId: StateFlow<String?> = _selectedTaskId.asStateFlow()

    override val activeTask: StateFlow<AgentTaskState?> =
        combine(_tasks, _selectedTaskId) { list, selectedId ->
            if (selectedId != null) {
                list.firstOrNull { it.taskId == selectedId } ?: list.firstOrNull()
            } else {
                list.firstOrNull()
            }
        }.stateIn(appScope, SharingStarted.Eagerly, null)

    private val _sheetMode = MutableStateFlow(AgentSheetMode.NONE)
    override val sheetMode: StateFlow<AgentSheetMode> = _sheetMode.asStateFlow()

    /** 识图入库后台并发上限：最多 3 个并行，其余自动排队等待空位。 */
    private val intakeConcurrency = Semaphore(permits = MAX_CONCURRENT_INTAKES)
    private val undoMutex = Mutex()

    /** 纯 KMP commonMain 线程安全容器：基于 MutableStateFlow 原子 CAS 读写，避免并发崩溃。 */
    private val taskJobs = MutableStateFlow<Map<String, Job>>(emptyMap())
    private val slotSearchJobs = MutableStateFlow<Map<String, Job>>(emptyMap())
    private val slotApplyJobs = MutableStateFlow<Map<String, Job>>(emptyMap())
    private val taskRequests = MutableStateFlow<Map<String, LastTaskRequest>>(emptyMap())

    @OptIn(ExperimentalUuidApi::class)
    override fun submitImageIntake(
        imageBytes: ByteArray,
        mimeType: String,
        mode: String,
        prompt: String?,
    ): String {
        val taskId = Uuid.random().toString()
        val startedAt = nowMs()
        val isPhotoMode = mode.equals("photo", ignoreCase = true)
        val title = if (isPhotoMode) "实物识图" else "订单识图"
        val runningIntakes = _tasks.value.count { it.kind == AgentTaskKind.INTAKE && it.isRunning }
        val shouldQueue = runningIntakes >= MAX_CONCURRENT_INTAKES || intakeConcurrency.availablePermits == 0

        val request = LastTaskRequest.ImageIntake(
            imageBytes = imageBytes,
            mimeType = mimeType,
            mode = mode,
            prompt = prompt,
        )

        val initialState = AgentTaskState(
            taskId = taskId,
            kind = AgentTaskKind.INTAKE,
            title = title,
            sourcePreviewBytes = imageBytes,
            phase = AgentTaskPhase.QUEUED,
            statusSummary = if (shouldQueue) "排队等待中…" else "准备识别…",
            startedAtMs = startedAt,
            canRetry = true,
        )

        prependTask(initialState, request)

        launchTaskJob(taskId) {
            if (intakeConcurrency.availablePermits == 0) {
                updateTask(taskId) { state ->
                    if (state.phase == AgentTaskPhase.QUEUED) {
                        state.copy(statusSummary = "排队等待中…")
                    } else {
                        state
                    }
                }
            }
            intakeConcurrency.withPermit {
                runImageIntakeTask(
                    taskId = taskId,
                    imageBytes = imageBytes,
                    mimeType = mimeType,
                    mode = mode,
                    userPrompt = prompt,
                )
            }
        }
        return taskId
    }

    @OptIn(ExperimentalUuidApi::class)
    override fun submitItemCoverSearch(
        itemId: String,
        itemName: String,
        hintQuery: String?,
        openPickerImmediately: Boolean,
    ): String {
        cancelRunningCoverTasksForItem(itemId)
        val taskId = Uuid.random().toString()
        val startedAt = nowMs()
        val trimmedName = itemName.trim()
        val initialQuery = hintQuery?.trim().takeUnless { it.isNullOrBlank() } ?: trimmedName
        val title = if (trimmedName.isNotEmpty()) "搜图 · ${trimmedName.take(12)}" else "搜商品图"

        val request = LastTaskRequest.ItemCoverSearch(
            itemId = itemId,
            itemName = itemName,
            hintQuery = hintQuery,
            openPickerImmediately = openPickerImmediately,
        )

        val initialSlot = TaskItemCoverSlot(
            itemId = itemId,
            itemName = itemName,
            searchQuery = initialQuery,
            currentCoverUri = null,
            originalCropUri = null,
            candidates = emptyList(),
            isSearching = true,
        )

        val initialState = AgentTaskState(
            taskId = taskId,
            kind = AgentTaskKind.COVER_SEARCH,
            title = title,
            phase = AgentTaskPhase.WEB_SEARCHING,
            statusSummary = "正在搜索「${trimmedName.ifEmpty { initialQuery }.take(16)}」…",
            startedAtMs = startedAt,
            itemSlots = listOf(initialSlot),
            selectedItemId = itemId,
            canRetry = true,
        )

        prependTask(initialState, request)
        if (openPickerImmediately) {
            _selectedTaskId.value = taskId
            _sheetMode.value = AgentSheetMode.COVER_PICKER
        }

        launchTaskJob(taskId) {
            runItemCoverSearchTask(
                taskId = taskId,
                itemId = itemId,
                itemName = itemName,
                hintQuery = hintQuery,
                openPickerImmediately = openPickerImmediately,
            )
        }
        return taskId
    }

    @OptIn(ExperimentalUuidApi::class)
    override fun submitItemCoverAiRecognition(
        itemId: String,
        itemName: String,
        coverUri: String?,
        overrideImageBytes: ByteArray?,
    ): String {
        cancelRunningCoverTasksForItem(itemId)
        val taskId = Uuid.random().toString()
        val startedAt = nowMs()
        val trimmedName = itemName.trim()
        val normalizedCoverUri = coverUri?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveOverrideBytes = overrideImageBytes?.takeIf { it.isNotEmpty() }
        val title = if (trimmedName.isNotEmpty()) "AI 识图 · ${trimmedName.take(12)}" else "AI 识别商品图"

        val request = LastTaskRequest.ItemCoverAiRecognition(
            itemId = itemId,
            itemName = itemName,
            coverUri = normalizedCoverUri,
            overrideImageBytes = effectiveOverrideBytes,
        )

        val initialSlot = TaskItemCoverSlot(
            itemId = itemId,
            itemName = itemName,
            searchQuery = trimmedName,
            currentCoverUri = normalizedCoverUri,
            originalCropUri = normalizedCoverUri,
            candidates = emptyList(),
            isSearching = true,
        )

        val initialState = AgentTaskState(
            taskId = taskId,
            kind = AgentTaskKind.COVER_SEARCH,
            title = title,
            sourcePreviewBytes = effectiveOverrideBytes,
            phase = AgentTaskPhase.ANALYZING_IMAGE,
            statusSummary = if (effectiveOverrideBytes != null) {
                "正在识别上传的商品图…"
            } else {
                "准备 AI 识别商品图…"
            },
            startedAtMs = startedAt,
            itemSlots = listOf(initialSlot),
            selectedItemId = itemId,
            canRetry = true,
        )

        prependTask(initialState, request)

        launchTaskJob(taskId) {
            runItemCoverAiRecognitionTask(
                taskId = taskId,
                itemId = itemId,
                itemName = itemName,
                coverUri = normalizedCoverUri,
                overrideImageBytes = effectiveOverrideBytes,
            )
        }
        return taskId
    }

    @OptIn(ExperimentalUuidApi::class)
    override fun submitOrganizeAllItems(options: OrganizeOptions): String {
        val runningOrganize = _tasks.value.firstOrNull {
            it.kind == AgentTaskKind.ORGANIZE && it.isRunning
        }
        if (runningOrganize != null) {
            _selectedTaskId.value = runningOrganize.taskId
            return runningOrganize.taskId
        }

        val taskId = Uuid.random().toString()
        val startedAt = nowMs()
        val request = LastTaskRequest.OrganizeAll(options = options)
        val initialState = AgentTaskState(
            taskId = taskId,
            kind = AgentTaskKind.ORGANIZE,
            title = "AI 整理 · ${options.mode.displayName}",
            phase = AgentTaskPhase.QUEUED,
            statusSummary = "准备整理家当库…",
            startedAtMs = startedAt,
            canRetry = true,
        )

        prependTask(initialState, request)
        launchTaskJob(taskId) {
            runOrganizeAllItemsTask(taskId = taskId, options = options)
        }
        return taskId
    }

    override fun openOrganizeReport(snapshotId: String?) {
        val snapshots = organizeSnapshots.value
        val targetSnapshot = snapshotId?.let { id ->
            snapshots.firstOrNull { it.snapshotId == id }
        } ?: snapshots.firstOrNull()
        if (targetSnapshot == null) return

        val matchingTask = _tasks.value.firstOrNull {
            it.organizeSnapshotId == targetSnapshot.snapshotId
        }
        _selectedTaskId.value = matchingTask?.taskId ?: targetSnapshot.snapshotId
        _sheetMode.value = AgentSheetMode.ORGANIZE_REPORT
    }

    override fun undoOrganizeSnapshot(snapshotId: String) {
        appScope.launch {
            undoMutex.withLock {
                val snapshot = organizeSnapshotStore.current()
                    .firstOrNull { it.snapshotId == snapshotId }
                    ?: return@withLock
                if (snapshot.fullyReverted && snapshot.changes.all { it.reverted }) {
                    return@withLock
                }

                val toUpsert = ArrayList<Item>(snapshot.changes.size)
                val updatedChanges = snapshot.changes.map { change ->
                    if (change.reverted) {
                        change
                    } else {
                        val current = itemRepository.getItem(change.itemUuid)
                        if (current != null && current.deletedAt == null) {
                            buildRevertedItem(current, change)?.let(toUpsert::add)
                        }
                        change.copy(reverted = true)
                    }
                }

                if (toUpsert.isNotEmpty()) {
                    itemRepository.upsertBatch(toUpsert)
                }

                // 整批撤销后自动清理本次新建且已空的非内置分类
                snapshot.createdCategoryIds.forEach { catId ->
                    if (catId > CategoryNormalizer.BUILT_IN_MAX_ID) {
                        taxonomyRepository.deleteCategoryIfEmpty(catId)
                    }
                }

                organizeSnapshotStore.update(
                    snapshot.copy(
                        changes = updatedChanges,
                        fullyReverted = true,
                    ),
                )
            }
        }
    }

    override fun undoSingleOrganizeChange(snapshotId: String, itemUuid: String) {
        appScope.launch {
            undoMutex.withLock {
                val snapshot = organizeSnapshotStore.current()
                    .firstOrNull { it.snapshotId == snapshotId }
                    ?: return@withLock
                val target = snapshot.changes.firstOrNull { it.itemUuid == itemUuid }
                    ?: return@withLock
                if (target.reverted) return@withLock

                val current = itemRepository.getItem(itemUuid)
                if (current != null && current.deletedAt == null) {
                    val revertedItem = buildRevertedItem(current, target)
                    if (revertedItem != null) {
                        itemRepository.upsert(revertedItem)
                    }
                }

                val updatedChanges = snapshot.changes.map { change ->
                    if (change.itemUuid == itemUuid) change.copy(reverted = true) else change
                }
                val allReverted = updatedChanges.all { it.reverted }
                if (allReverted) {
                    snapshot.createdCategoryIds.forEach { catId ->
                        if (catId > CategoryNormalizer.BUILT_IN_MAX_ID) {
                            taxonomyRepository.deleteCategoryIfEmpty(catId)
                        }
                    }
                }

                organizeSnapshotStore.update(
                    snapshot.copy(
                        changes = updatedChanges,
                        fullyReverted = allReverted,
                    ),
                )
            }
        }
    }

    override fun openActivitySheet(taskId: String?) {
        val list = _tasks.value
        if (list.isEmpty()) return
        _selectedTaskId.value = when {
            taskId != null && list.any { it.taskId == taskId } -> taskId
            list.size == 1 -> list.first().taskId
            else -> null
        }
        _sheetMode.value = AgentSheetMode.ACTIVITY
    }

    override fun openCoverPicker(itemId: String?, taskId: String?) {
        val list = _tasks.value
        if (list.isEmpty()) return

        val targetTask = taskId?.let { id -> list.firstOrNull { it.taskId == id } }
            ?: itemId?.let { targetItem ->
                list.firstOrNull { task ->
                    task.itemSlots.any { it.itemId == targetItem } || task.selectedItemId == targetItem
                }
            }
            ?: resolveActiveTask()
            ?: return

        _selectedTaskId.value = targetTask.taskId

        val targetItemId = when {
            itemId != null && targetTask.itemSlots.any { it.itemId == itemId } -> itemId
            targetTask.selectedItemId != null &&
                targetTask.itemSlots.any { it.itemId == targetTask.selectedItemId } -> targetTask.selectedItemId
            else -> targetTask.itemSlots.firstOrNull()?.itemId
        }
        if (targetItemId != null && targetTask.selectedItemId != targetItemId) {
            updateTask(targetTask.taskId) { state ->
                state.copy(selectedItemId = targetItemId)
            }
        }
        _sheetMode.value = AgentSheetMode.COVER_PICKER
    }

    override fun selectTask(taskId: String?) {
        if (taskId == null) {
            _selectedTaskId.value = null
        } else if (_tasks.value.any { it.taskId == taskId }) {
            _selectedTaskId.value = taskId
        }
    }

    override fun selectCoverPickerItem(itemId: String) {
        val target = findTaskForItem(itemId) ?: return
        updateTask(target.taskId) { state ->
            if (state.itemSlots.any { it.itemId == itemId }) {
                state.copy(selectedItemId = itemId)
            } else {
                state
            }
        }
    }

    override fun closeSheet() {
        _sheetMode.value = AgentSheetMode.NONE
    }

    override fun cancelTask(taskId: String) {
        val current = _tasks.value.firstOrNull { it.taskId == taskId } ?: return
        cancelTaskJobs(current)

        val hasBusySlot = current.itemSlots.any { it.isSearching || it.isApplying }
        val hasRequest = taskRequests.value.containsKey(taskId)
        if (current.isRunning) {
            updateTask(taskId) { state ->
                state.withAppendedLog(
                    kind = AgentLogKind.WARNING,
                    title = "已取消任务",
                ).copy(
                    phase = AgentTaskPhase.CANCELLED,
                    statusSummary = "已取消",
                    finishedAtMs = nowMs(),
                    itemSlots = state.itemSlots.map { it.copy(isSearching = false, isApplying = false) },
                    canRetry = hasRequest,
                )
            }
            pruneFinishedIfNeeded()
        } else if (hasBusySlot) {
            updateTask(taskId) { state ->
                state.copy(
                    itemSlots = state.itemSlots.map { it.copy(isSearching = false, isApplying = false) },
                )
            }
        }
    }

    override fun retryTask(taskId: String) {
        val req = taskRequests.value[taskId] ?: return
        val wasSelected = _selectedTaskId.value == taskId
        val existing = _tasks.value.firstOrNull { it.taskId == taskId }
        if (existing != null) {
            cancelTaskJobs(existing)
            taskRequests.update { it - taskId }
            _tasks.update { list -> list.filterNot { it.taskId == taskId } }
        }

        val inActivitySheet = _sheetMode.value == AgentSheetMode.ACTIVITY
        val newTaskId = when (req) {
            is LastTaskRequest.ImageIntake -> {
                submitImageIntake(
                    imageBytes = req.imageBytes,
                    mimeType = req.mimeType,
                    mode = req.mode,
                    prompt = req.prompt,
                )
            }
            is LastTaskRequest.ItemCoverSearch -> {
                submitItemCoverSearch(
                    itemId = req.itemId,
                    itemName = req.itemName,
                    hintQuery = req.hintQuery,
                    openPickerImmediately = if (inActivitySheet) false else req.openPickerImmediately,
                )
            }
            is LastTaskRequest.ItemCoverAiRecognition -> {
                submitItemCoverAiRecognition(
                    itemId = req.itemId,
                    itemName = req.itemName,
                    coverUri = req.coverUri,
                    overrideImageBytes = req.overrideImageBytes,
                )
            }
            is LastTaskRequest.OrganizeAll -> {
                submitOrganizeAllItems(options = req.options)
            }
        }

        if (wasSelected) {
            _selectedTaskId.value = newTaskId
        }
    }

    override fun dismissTask(taskId: String) {
        val existing = _tasks.value.firstOrNull { it.taskId == taskId }
        if (existing != null) {
            cancelTaskJobs(existing)
        } else {
            taskJobs.getAndUpdate { it - taskId }[taskId]?.cancel()
        }
        taskRequests.update { it - taskId }

        val remaining = _tasks.updateAndGet { list -> list.filterNot { it.taskId == taskId } }
        if (_selectedTaskId.value == taskId) {
            _selectedTaskId.value = null
        }
        if (remaining.isEmpty()) {
            _sheetMode.value = AgentSheetMode.NONE
        }
    }

    override fun clearFinishedTasks() {
        var removedTasks: List<AgentTaskState> = emptyList()
        val remaining = _tasks.updateAndGet { list ->
            val (running, finished) = list.partition { it.isRunning }
            removedTasks = finished
            running
        }
        if (removedTasks.isEmpty()) return

        val removedIds = removedTasks.mapTo(HashSet(removedTasks.size)) { it.taskId }
        taskRequests.update { it - removedIds }
        val oldJobs = taskJobs.getAndUpdate { it - removedIds }
        removedIds.forEach { id -> oldJobs[id]?.cancel() }
        removedTasks.forEach(::cancelBusySlotJobs)

        _selectedTaskId.update { current -> if (current in removedIds) null else current }
        if (remaining.isEmpty()) {
            _sheetMode.value = AgentSheetMode.NONE
        }
    }

    override fun cancelActiveTask() {
        val targetId = resolveActiveTask()?.taskId ?: return
        cancelTask(targetId)
    }

    override fun retryActiveTask() {
        val targetId = resolveActiveTask()?.taskId ?: return
        retryTask(targetId)
    }

    override fun dismissActiveTask() {
        val targetId = resolveActiveTask()?.taskId ?: return
        dismissTask(targetId)
    }

    override fun searchSlotCandidates(itemId: String, customQuery: String) {
        val taskId = findTaskForItem(itemId)?.taskId ?: return
        val trimmed = customQuery.trim()
        if (trimmed.isEmpty()) return

        updateSlot(taskId, itemId) { slot ->
            slot.copy(
                searchQuery = trimmed,
                isSearching = true,
                errorMessage = null,
            )
        }

        launchSlotJob(slotSearchJobs, itemId) {
            try {
                val candidates = searchWithPageFallback(query = trimmed, limit = 8).getOrElse { err ->
                    updateSlot(taskId, itemId) { slot ->
                        slot.copy(
                            isSearching = false,
                            errorMessage = err.message?.takeIf { it.isNotBlank() } ?: "搜索失败，请稍后重试",
                        )
                    }
                    return@launchSlotJob
                }

                updateSlot(taskId, itemId) { slot ->
                    val preservedLocals = slot.candidates.filter { it.isLocalCrop }.ifEmpty {
                        listOfNotNull(
                            slot.originalCropUri?.let { localUri ->
                                buildLocalCropCandidate(
                                    itemId = itemId,
                                    localUri = localUri,
                                    title = "原图裁切",
                                    sourceLabel = "原图裁切",
                                )
                            },
                        )
                    }
                    val merged = mergeCandidates(preservedLocals, candidates)
                    slot.copy(
                        candidates = merged,
                        isSearching = false,
                        errorMessage = if (candidates.isEmpty()) "未搜到网图，可换个关键词试试" else null,
                    )
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                updateSlot(taskId, itemId) { slot ->
                    slot.copy(
                        isSearching = false,
                        errorMessage = t.message?.takeIf { it.isNotBlank() } ?: "搜索失败",
                    )
                }
            }
        }
    }

    override fun applyCandidateCover(itemId: String, candidate: ProductImageCandidate) {
        val targetTask = findTaskForItem(itemId) ?: return
        val taskId = targetTask.taskId
        val currentSlot = targetTask.itemSlots.firstOrNull { it.itemId == itemId } ?: return
        if (currentSlot.isApplying) return

        updateSlot(taskId, itemId) { slot ->
            slot.copy(isApplying = true, errorMessage = null)
        }

        launchSlotJob(slotApplyJobs, itemId) {
            try {
                val targetUri: String = if (candidate.isLocalCrop && !candidate.localUri.isNullOrBlank()) {
                    candidate.localUri!!
                } else {
                    val bytes = webSearchClient.downloadImageBytes(candidate).getOrElse { err ->
                        updateSlot(taskId, itemId) { slot ->
                            slot.copy(
                                isApplying = false,
                                errorMessage = err.message?.takeIf { it.isNotBlank() } ?: "下载图片失败，请换一张",
                            )
                        }
                        return@launchSlotJob
                    }
                    localImageStorage.saveImage(bytes).getOrElse { err ->
                        updateSlot(taskId, itemId) { slot ->
                            slot.copy(
                                isApplying = false,
                                errorMessage = err.message?.takeIf { it.isNotBlank() } ?: "保存封面失败",
                            )
                        }
                        return@launchSlotJob
                    }
                }

                val item = itemRepository.getItem(itemId)
                if (item == null) {
                    if (!candidate.isLocalCrop) {
                        localImageStorage.deleteImage(targetUri)
                    }
                    updateSlot(taskId, itemId) { slot ->
                        slot.copy(isApplying = false, errorMessage = "物品不存在或已被删除")
                    }
                    return@launchSlotJob
                }

                val oldCover = item.coverImageHash
                itemRepository.upsert(item.copy(coverImageHash = targetUri))

                val protectedLocalUris = collectProtectedLocalUris(itemId)
                if (oldCover != null &&
                    oldCover != targetUri &&
                    oldCover !in protectedLocalUris &&
                    oldCover.startsWith("file://")
                ) {
                    localImageStorage.deleteImage(oldCover)
                }

                updateSlot(taskId, itemId) { slot ->
                    slot.copy(
                        currentCoverUri = targetUri,
                        pickedCandidateId = candidate.id,
                        isApplying = false,
                        errorMessage = null,
                    )
                }
                syncItemCurrentCoverAcrossOtherTasks(
                    excludeTaskId = taskId,
                    itemId = itemId,
                    newCoverUri = targetUri,
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                updateSlot(taskId, itemId) { slot ->
                    slot.copy(
                        isApplying = false,
                        errorMessage = t.message?.takeIf { it.isNotBlank() } ?: "应用封面失败",
                    )
                }
            }
        }
    }

    override fun applyLocalCoverBytes(itemId: String, bytes: ByteArray) {
        val taskId = findTaskForItem(itemId)?.taskId ?: return
        if (bytes.isEmpty()) return

        updateSlot(taskId, itemId) { slot ->
            slot.copy(isApplying = true, errorMessage = null)
        }

        launchSlotJob(slotApplyJobs, itemId) {
            try {
                val savedUri = localImageStorage.saveImage(bytes).getOrElse { err ->
                    updateSlot(taskId, itemId) { slot ->
                        slot.copy(
                            isApplying = false,
                            errorMessage = err.message?.takeIf { it.isNotBlank() } ?: "保存图片失败",
                        )
                    }
                    return@launchSlotJob
                }
                val item = itemRepository.getItem(itemId)
                if (item == null) {
                    localImageStorage.deleteImage(savedUri)
                    updateSlot(taskId, itemId) { slot ->
                        slot.copy(isApplying = false, errorMessage = "物品不存在或已被删除")
                    }
                    return@launchSlotJob
                }

                val oldCover = item.coverImageHash
                itemRepository.upsert(item.copy(coverImageHash = savedUri))

                val protectedLocalUris = collectProtectedLocalUris(itemId)
                if (oldCover != null &&
                    oldCover != savedUri &&
                    oldCover !in protectedLocalUris &&
                    oldCover.startsWith("file://")
                ) {
                    localImageStorage.deleteImage(oldCover)
                }

                val pickedId = "local_pick_${nowMs()}"
                val pickedCandidate = ProductImageCandidate(
                    id = pickedId,
                    imageUrl = savedUri,
                    thumbnailUrl = savedUri,
                    title = "相册选图",
                    sourceLabel = "相册",
                    isLocalCrop = true,
                    localUri = savedUri,
                )

                updateSlot(taskId, itemId) { slot ->
                    val updatedList = buildList {
                        val existingOriginal = slot.candidates.firstOrNull { it.id == "local_crop_$itemId" }
                        if (existingOriginal != null) add(existingOriginal)
                        add(pickedCandidate)
                        slot.candidates
                            .filterNot { it.id == "local_crop_$itemId" || it.id.startsWith("local_pick_") }
                            .forEach(::add)
                    }
                    slot.copy(
                        currentCoverUri = savedUri,
                        pickedCandidateId = pickedId,
                        candidates = updatedList,
                        isApplying = false,
                        errorMessage = null,
                    )
                }
                syncItemCurrentCoverAcrossOtherTasks(
                    excludeTaskId = taskId,
                    itemId = itemId,
                    newCoverUri = savedUri,
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                updateSlot(taskId, itemId) { slot ->
                    slot.copy(
                        isApplying = false,
                        errorMessage = t.message?.takeIf { it.isNotBlank() } ?: "更新封面失败",
                    )
                }
            }
        }
    }

    override suspend fun searchQuickCandidates(
        query: String,
        limit: Int,
    ): Result<List<ProductImageCandidate>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("请输入搜索关键词"))
        }
        return searchWithPageFallback(query = trimmed, limit = limit)
    }

    override suspend fun downloadCandidateToLocal(candidate: ProductImageCandidate): Result<String> {
        if (candidate.isLocalCrop && !candidate.localUri.isNullOrBlank()) {
            return Result.success(candidate.localUri!!)
        }
        val bytes = webSearchClient.downloadImageBytes(candidate).getOrElse { return Result.failure(it) }
        return localImageStorage.saveImage(bytes)
    }

    // ------------------------------------------------------------------
    // 后台任务执行管线
    // ------------------------------------------------------------------

    @OptIn(ExperimentalUuidApi::class)
    private suspend fun runImageIntakeTask(
        taskId: String,
        imageBytes: ByteArray,
        mimeType: String,
        mode: String,
        userPrompt: String?,
    ) {
        try {
            val llmConfig = llmConfigRepository.current()
            val searchConfig = webSearchConfigRepository.current()

            updateTask(taskId) { state ->
                state.copy(
                    modelBadge = if (llmConfig.isConfigured) llmConfig.model else "",
                    searchBadge = if (searchConfig.isReady) searchConfig.provider.displayName else "未联网",
                )
            }

            if (!llmConfig.isConfigured) {
                failTask(taskId, "请先在设置中配置模型")
                return
            }

            val categories = taxonomyRepository.observeCategories().first()
            val categoryNames = categories.map { it.name }

            updateTask(taskId) { state ->
                state.withAppendedLog(
                    kind = AgentLogKind.LLM,
                    title = "开始识别图片",
                    detail = llmConfig.displaySummary,
                ).copy(
                    phase = AgentTaskPhase.ANALYZING_IMAGE,
                    statusSummary = "正在识别图片…",
                )
            }

            val intakeResult: KoogIntakeResult = thingoryIntakeAgent.runImageIntake(
                config = llmConfig,
                searchConfig = searchConfig,
                imageBytes = imageBytes,
                mimeType = mimeType,
                mode = mode,
                userPrompt = userPrompt,
                categoryNames = categoryNames,
                onEvent = { event -> handleKoogEvent(taskId, event) },
            ).getOrElse { err ->
                if (err is CancellationException) throw err
                failTask(taskId, err.message?.takeIf { it.isNotBlank() } ?: "AI 识别失败，请稍后重试")
                return
            }

            val parsed = intakeResult.parsed
            if (parsed.items.isEmpty()) {
                failTask(taskId, "未能从图片中识别出物品，请换一张更清晰的截图")
                return
            }

            updateTask(taskId) { state ->
                state.withAppendedLog(
                    kind = AgentLogKind.INFO,
                    title = "正在写入本地家当库（${parsed.items.size} 件）",
                ).copy(
                    phase = AgentTaskPhase.SYNTHESIZING,
                    statusSummary = "正在写入 ${parsed.items.size} 件物品…",
                )
            }

            val isPhotoMode = parsed.mode.equals("photo", ignoreCase = true)
            val nowEpochMs = nowMs()
            var fallbackOriginalUri: String? = null
            var fallbackOriginalAttempted = false

            val existingBrands = itemRepository.observeItems().first()
                .mapNotNull { it.brand?.trim()?.takeIf(String::isNotEmpty) }
                .toMutableList()
            val knownCategoryIds = categories
                .mapNotNull { it.uuid.toIntOrNull() }
                .toMutableSet()

            val slots = mutableListOf<TaskItemCoverSlot>()
            val warnings = mutableListOf<String>()

            parsed.items.forEachIndexed { index, parsedItem ->
                val rawCategory = parsedItem.category?.trim()?.takeIf { it.isNotEmpty() }
                val resolvedCategory = rawCategory?.let {
                    taxonomyRepository.resolveOrCreateCategory(rawName = it, allowCreate = true)
                }
                val categoryId = resolvedCategory?.uuid?.toIntOrNull()
                if (resolvedCategory != null && categoryId != null && knownCategoryIds.add(categoryId)) {
                    updateTask(taskId) { state ->
                        state.withAppendedLog(
                            kind = AgentLogKind.INFO,
                            title = "自动新建分类「${resolvedCategory.name}」",
                        )
                    }
                }

                val normalizedBrand = BrandNormalizer.normalizeBrand(parsedItem.brand, existingBrands)
                if (normalizedBrand != null) {
                    existingBrands.add(normalizedBrand)
                }
                val normalizedModel = BrandNormalizer.normalizeModel(parsedItem.model, normalizedBrand)

                val price = parsedItem.paidPriceMinor ?: parsedItem.estimatedPriceMinor
                val currency = parsed.currency
                    ?.trim()
                    ?.uppercase()
                    ?.takeIf { it.isNotEmpty() }
                    ?: if (price != null) "CNY" else null

                val recognizedPurchaseAt = parseDateToEpochMs(parsedItem.purchasedAt)
                    ?: parseDateToEpochMs(parsed.orderTime)
                val purchaseAt = when {
                    recognizedPurchaseAt != null -> recognizedPurchaseAt
                    isPhotoMode -> nowEpochMs
                    else -> null
                }
                val channel = parsed.channel?.trim()?.takeIf { it.isNotEmpty() }
                    ?: parsedItem.shop?.trim()?.takeIf { it.isNotEmpty() }
                val notes = buildNotes(parsedItem, channel)

                val croppedBytes = cropOriginalCoverBytes(
                    imageBytes = imageBytes,
                    parsed = parsedItem,
                    isPhotoMode = isPhotoMode,
                )
                val savedCropUri = if (croppedBytes !== imageBytes) {
                    runNonFatal { localImageStorage.saveImage(croppedBytes) }
                } else {
                    null
                }
                val coverUri = savedCropUri ?: run {
                    if (!fallbackOriginalAttempted) {
                        fallbackOriginalAttempted = true
                        fallbackOriginalUri = runNonFatal { localImageStorage.saveImage(imageBytes) }
                    }
                    fallbackOriginalUri
                }

                val itemUuid = Uuid.random().toString()
                val itemName = parsedItem.name.trim().ifEmpty { "未命名物品" }
                val item = Item(
                    uuid = itemUuid,
                    name = itemName,
                    brand = normalizedBrand,
                    model = normalizedModel,
                    categoryId = categoryId,
                    purchasePrice = price,
                    currency = currency,
                    purchaseAt = purchaseAt,
                    channel = channel,
                    coverImageHash = coverUri,
                    notes = notes,
                )
                itemRepository.upsert(item)

                when {
                    parsedItem.paidPriceMinor == null && parsedItem.estimatedPriceMinor != null ->
                        warnings += "${item.name}：已填入参考估价，建议核对"
                    parsedItem.paidPriceMinor == null && parsedItem.estimatedPriceMinor == null ->
                        warnings += "${item.name}：未识别到价格，已按未估价入库"
                }

                val localCandidate = coverUri?.let { uri ->
                    buildLocalCropCandidate(
                        itemId = itemUuid,
                        localUri = uri,
                        title = "原图裁切",
                        sourceLabel = if (isPhotoMode) "实拍原图" else "订单原图",
                    )
                }
                val webCandidates = intakeResult.candidatesByItemIndex[index].orEmpty()
                val mergedCandidates = mergeCandidates(localCandidate, webCandidates)
                val query = intakeResult.searchQueriesByItemIndex[index]
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: buildDefaultSearchQuery(parsedItem, itemName)

                slots += TaskItemCoverSlot(
                    itemId = itemUuid,
                    itemName = itemName,
                    searchQuery = query,
                    currentCoverUri = coverUri,
                    originalCropUri = coverUri,
                    candidates = mergedCandidates,
                    pickedCandidateId = localCandidate?.id,
                )
            }

            val hasWebCandidates = slots.any { slot -> slot.candidates.any { !it.isLocalCrop } }
            val readyForPick = hasWebCandidates
            val finalPhase = if (readyForPick) {
                AgentTaskPhase.READY_FOR_COVER_PICK
            } else {
                AgentTaskPhase.COMPLETED
            }
            val firstItemName = slots.firstOrNull()?.itemName?.trim()?.take(12).orEmpty()
            val itemsBrief = when {
                firstItemName.isEmpty() -> "已入库 ${slots.size} 件"
                slots.size == 1 -> "已入库：$firstItemName"
                else -> "已入库 ${slots.size} 件：$firstItemName 等"
            }
            val summary = if (readyForPick) {
                "$itemsBrief · 可选封面"
            } else {
                itemsBrief
            }

            updateTask(taskId) { state ->
                var next = state
                warnings.forEach { warn ->
                    next = next.withAppendedLog(kind = AgentLogKind.WARNING, title = warn)
                }
                next.withAppendedLog(
                    kind = AgentLogKind.SUCCESS,
                    title = summary,
                ).copy(
                    phase = finalPhase,
                    statusSummary = summary,
                    finishedAtMs = nowMs(),
                    itemSlots = slots,
                    selectedItemId = slots.firstOrNull()?.itemId,
                )
            }
            pruneFinishedIfNeeded()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            failTask(taskId, t.message?.takeIf { it.isNotBlank() } ?: "AI 识别失败，请稍后重试")
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    private suspend fun runOrganizeAllItemsTask(
        taskId: String,
        options: OrganizeOptions,
    ) {
        try {
            val llmConfig = llmConfigRepository.current()
            val searchConfig = webSearchConfigRepository.current()

            updateTask(taskId) { state ->
                state.copy(
                    modelBadge = if (llmConfig.isConfigured) llmConfig.model else "",
                    searchBadge = if (options.allowWebSearch && searchConfig.isReady) {
                        searchConfig.provider.displayName
                    } else {
                        "未联网"
                    },
                )
            }

            if (!llmConfig.isConfigured) {
                failTask(taskId, "请先在设置中配置模型")
                return
            }

            updateTask(taskId) { state ->
                state.withAppendedLog(
                    kind = AgentLogKind.LLM,
                    title = "开始 AI 整理（${options.mode.displayName}）",
                    detail = llmConfig.displaySummary,
                ).copy(
                    phase = AgentTaskPhase.ANALYZING_IMAGE,
                    statusSummary = "正在分析家当结构…",
                )
            }

            val portMutex = Mutex()
            val createdCategoryIds = LinkedHashSet<Int>()
            val createdCategoryNames = LinkedHashMap<Int, String>()

            val inventoryPort = object : OrganizerInventoryPort {
                override suspend fun listCategories(): List<Category> =
                    taxonomyRepository.observeCategories().first()

                override suspend fun listActiveItems(): List<Item> =
                    itemRepository.observeItems().first().filter { it.deletedAt == null }

                override suspend fun createOrResolveCategory(
                    rawName: String,
                    allowCreate: Boolean,
                ): Pair<Category?, Boolean> {
                    val effectiveAllowCreate = allowCreate && options.allowCreateCategories
                    return portMutex.withLock {
                        val beforeIds = taxonomyRepository.observeCategories().first()
                            .mapNotNull { it.uuid.toIntOrNull() }
                            .toSet()
                        val resolved = taxonomyRepository.resolveOrCreateCategory(
                            rawName = rawName,
                            allowCreate = effectiveAllowCreate,
                        )
                        val resolvedId = resolved?.uuid?.toIntOrNull()
                        val newlyCreated = resolved != null && resolvedId != null && resolvedId !in beforeIds
                        if (newlyCreated && resolvedId != null) {
                            createdCategoryIds.add(resolvedId)
                            createdCategoryNames[resolvedId] = resolved.name
                            updateTask(taskId) { state ->
                                state.withAppendedLog(
                                    kind = AgentLogKind.INFO,
                                    title = "自动新建分类「${resolved.name}」",
                                )
                            }
                        }
                        resolved to newlyCreated
                    }
                }

                override suspend fun mergeCustomCategory(fromCategoryId: Int, toCategoryId: Int): Int {
                    if (fromCategoryId <= CategoryNormalizer.BUILT_IN_MAX_ID || fromCategoryId == toCategoryId) {
                        return 0
                    }
                    return portMutex.withLock {
                        val moved = taxonomyRepository.mergeCategory(fromCategoryId, toCategoryId)
                        if (moved > 0) {
                            createdCategoryIds.remove(fromCategoryId)
                            createdCategoryNames.remove(fromCategoryId)
                        }
                        moved
                    }
                }

                override suspend fun applyBatchPatches(
                    patches: List<OrganizerBatchItemPatch>,
                    options: OrganizeOptions,
                ): List<OrganizeItemChange> {
                    if (patches.isEmpty()) return emptyList()
                    return portMutex.withLock {
                        val categories = taxonomyRepository.observeCategories().first()
                        val categoryNameById = categories.mapNotNull { cat ->
                            cat.uuid.toIntOrNull()?.let { id -> id to cat.name }
                        }.toMap()
                        val activeItems = itemRepository.observeItems().first().filter { it.deletedAt == null }
                        val itemsByUuid = activeItems.associateBy { it.uuid }
                        val existingBrands = activeItems
                            .mapNotNull { it.brand?.trim()?.takeIf(String::isNotEmpty) }
                            .toMutableList()

                        val dedupedPatches = LinkedHashMap<String, OrganizerBatchItemPatch>(patches.size)
                        for (patch in patches) {
                            val uuid = patch.itemUuid.trim()
                            if (uuid.isNotEmpty()) {
                                dedupedPatches[uuid] = patch
                            }
                        }

                        val itemsToUpsert = ArrayList<Item>(dedupedPatches.size)
                        val recordedChanges = ArrayList<OrganizeItemChange>(dedupedPatches.size)

                        for ((uuid, patch) in dedupedPatches) {
                            val current = itemsByUuid[uuid] ?: continue

                            // 分类防火墙：仅允许真实存在的 categoryId；FILL_MISSING_ONLY 绝不改动除 null 与 1(数码) 外的已有分类
                            val requestedCatId = patch.categoryId?.takeIf { it in categoryNameById }
                            val nextCategoryId = when {
                                requestedCatId == null -> current.categoryId
                                options.mode == OrganizeMode.FILL_MISSING_ONLY &&
                                    current.categoryId != null &&
                                    current.categoryId != BROAD_DIGITAL_CATEGORY_ID -> current.categoryId
                                else -> requestedCatId
                            }

                            // 品牌防火墙：FILL_MISSING_ONLY 绝不覆盖已有非空品牌，写入一律归一化
                            val currentBrandClean = current.brand?.trim()?.takeIf { it.isNotEmpty() }
                            val candidateBrand = patch.brand?.let {
                                BrandNormalizer.normalizeBrand(it, existingBrands)
                            }
                            val nextBrand = when {
                                options.mode == OrganizeMode.FILL_MISSING_ONLY && currentBrandClean != null ->
                                    current.brand
                                candidateBrand != null -> {
                                    existingBrands.add(candidateBrand)
                                    candidateBrand
                                }
                                else -> current.brand
                            }

                            // 型号防火墙：FILL_MISSING_ONLY 绝不覆盖已有非空型号，写入一律归一化并去重品牌前缀
                            val currentModelClean = current.model?.trim()?.takeIf { it.isNotEmpty() }
                            val candidateModel = patch.model?.let {
                                BrandNormalizer.normalizeModel(it, nextBrand)
                            }
                            val nextModel = when {
                                options.mode == OrganizeMode.FILL_MISSING_ONLY && currentModelClean != null ->
                                    current.model
                                candidateModel != null -> candidateModel
                                else -> current.model
                            }

                            // 名称防火墙：仅在 FULL_NORMALIZE + cleanVerboseNames 开启时才允许精简名称
                            val candidateName = patch.cleanedName?.trim()?.takeIf { it.isNotEmpty() }
                            val nextName = if (
                                options.mode == OrganizeMode.FULL_NORMALIZE &&
                                options.cleanVerboseNames &&
                                candidateName != null
                            ) {
                                candidateName
                            } else {
                                current.name
                            }

                            val hasDiff = nextName != current.name ||
                                nextCategoryId != current.categoryId ||
                                nextBrand != current.brand ||
                                nextModel != current.model
                            if (!hasDiff) continue

                            // 物理锁死：价格、币种、购买日期、渠道、封面图、备注等字段原封不动
                            itemsToUpsert.add(
                                current.copy(
                                    name = nextName,
                                    categoryId = nextCategoryId,
                                    brand = nextBrand,
                                    model = nextModel,
                                    updatedAt = null,
                                ),
                            )

                            recordedChanges.add(
                                OrganizeItemChange(
                                    itemUuid = current.uuid,
                                    itemDisplayName = nextName.ifBlank { current.name },
                                    beforeName = current.name,
                                    afterName = nextName,
                                    beforeCategoryId = current.categoryId,
                                    beforeCategoryName = current.categoryId?.let { categoryNameById[it] },
                                    afterCategoryId = nextCategoryId,
                                    afterCategoryName = nextCategoryId?.let { categoryNameById[it] },
                                    beforeBrand = current.brand,
                                    afterBrand = nextBrand,
                                    beforeModel = current.model,
                                    afterModel = nextModel,
                                    reason = patch.reason.trim(),
                                    reverted = false,
                                ),
                            )
                        }

                        if (itemsToUpsert.isNotEmpty()) {
                            itemRepository.upsertBatch(itemsToUpsert)
                        }
                        recordedChanges
                    }
                }
            }

            val runResult = thingoryOrganizerAgent.runOrganize(
                config = llmConfig,
                searchConfig = searchConfig,
                options = options,
                port = inventoryPort,
                onEvent = { event -> handleOrganizeEvent(taskId, event) },
            ).getOrElse { err ->
                if (err is CancellationException) throw err
                failTask(taskId, err.message?.takeIf { it.isNotBlank() } ?: "AI 整理失败，请稍后重试")
                return
            }

            val mergedChanges = mergeOrganizeChanges(runResult.changes)
            val finalCreatedIds = (createdCategoryIds + runResult.createdCategoryIds).distinct()
            val finalCreatedNames = buildList {
                val seen = LinkedHashSet<String>()
                (createdCategoryNames.values + runResult.createdCategoryNames).forEach { name ->
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty() && seen.add(trimmed)) add(trimmed)
                }
            }

            val snapshotId = if (mergedChanges.isNotEmpty() || finalCreatedIds.isNotEmpty()) {
                val id = Uuid.random().toString()
                val snapshot = OrganizeUndoSnapshot(
                    snapshotId = id,
                    createdAtMs = nowMs(),
                    mode = options.mode,
                    summary = runResult.summary.ifBlank {
                        buildOrganizeSummary(mergedChanges.size, finalCreatedNames.size)
                    },
                    createdCategoryIds = finalCreatedIds,
                    createdCategoryNames = finalCreatedNames,
                    changes = mergedChanges,
                    fullyReverted = false,
                )
                organizeSnapshotStore.save(snapshot)
                id
            } else {
                null
            }

            val finalSummary = when {
                mergedChanges.isNotEmpty() -> buildOrganizeSummary(mergedChanges.size, finalCreatedNames.size)
                runResult.summary.isNotBlank() -> runResult.summary.take(36)
                else -> "家当库已很规整，无需修改"
            }

            updateTask(taskId) { state ->
                state.withAppendedLog(
                    kind = AgentLogKind.SUCCESS,
                    title = finalSummary,
                    detail = runResult.summary.takeIf { it.isNotBlank() && it != finalSummary },
                ).copy(
                    phase = AgentTaskPhase.COMPLETED,
                    statusSummary = finalSummary,
                    finishedAtMs = nowMs(),
                    organizeSnapshotId = snapshotId,
                )
            }
            pruneFinishedIfNeeded()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            failTask(taskId, t.message?.takeIf { it.isNotBlank() } ?: "AI 整理失败，请稍后重试")
        }
    }

    private fun handleOrganizeEvent(taskId: String, event: KoogIntakeEvent) {
        updateTask(taskId) { state ->
            when (event) {
                is KoogIntakeEvent.Started -> state.withAppendedLog(
                    kind = AgentLogKind.LLM,
                    title = "连接模型 ${event.modelId}",
                ).copy(
                    modelBadge = event.modelId.ifBlank { state.modelBadge },
                    phase = AgentTaskPhase.ANALYZING_IMAGE,
                    statusSummary = "正在分析家当结构…",
                )

                is KoogIntakeEvent.AnalyzingImage -> {
                    val msg = event.message.trim().ifEmpty { "正在分析家当结构…" }
                    state.withAppendedLog(
                        kind = AgentLogKind.LLM,
                        title = msg,
                    ).copy(
                        phase = AgentTaskPhase.ANALYZING_IMAGE,
                        statusSummary = msg.take(26),
                    )
                }

                is KoogIntakeEvent.ToolStarted -> {
                    val isWebSearch = event.toolName.contains("search", ignoreCase = true)
                    val label = event.queryOrUrl.trim().ifEmpty { event.toolName }
                    state.withAppendedLog(
                        kind = if (isWebSearch) AgentLogKind.SEARCH else AgentLogKind.INFO,
                        title = if (isWebSearch) "联网核对型号" else label,
                        detail = if (isWebSearch) label else null,
                    ).copy(
                        phase = if (isWebSearch) AgentTaskPhase.WEB_SEARCHING else AgentTaskPhase.SYNTHESIZING,
                        statusSummary = if (isWebSearch) {
                            "联网核对：${label.take(18)}"
                        } else {
                            label.take(26)
                        },
                    )
                }

                is KoogIntakeEvent.ToolFinished -> {
                    val isWebSearch = event.toolName.contains("search", ignoreCase = true)
                    state.withAppendedLog(
                        kind = if (isWebSearch) AgentLogKind.SEARCH else AgentLogKind.INFO,
                        title = event.summary.ifBlank { "步骤已完成" },
                    )
                }

                is KoogIntakeEvent.ToolFailed -> state.withAppendedLog(
                    kind = AgentLogKind.WARNING,
                    title = "工具调用异常（${event.toolName}）",
                    detail = event.reason,
                )

                is KoogIntakeEvent.Synthesizing -> {
                    val msg = event.message.trim().ifEmpty { "正在整理分类与品牌型号…" }
                    state.withAppendedLog(
                        kind = AgentLogKind.LLM,
                        title = msg,
                    ).copy(
                        phase = AgentTaskPhase.SYNTHESIZING,
                        statusSummary = msg.take(26),
                    )
                }

                is KoogIntakeEvent.Warning -> state.withAppendedLog(
                    kind = AgentLogKind.WARNING,
                    title = event.message,
                )

                is KoogIntakeEvent.LlmNote -> state.withAppendedLog(
                    kind = AgentLogKind.INFO,
                    title = event.text,
                )
            }
        }
    }

    private suspend fun runItemCoverAiRecognitionTask(
        taskId: String,
        itemId: String,
        itemName: String,
        coverUri: String?,
        overrideImageBytes: ByteArray?,
    ) {
        try {
            val existingItem = itemRepository.getItem(itemId)
            val effectiveCoverUri = existingItem?.coverImageHash?.trim()?.takeIf { it.isNotEmpty() } ?: coverUri
            val effectiveItemName = existingItem?.name?.trim()?.takeIf { it.isNotEmpty() } ?: itemName.trim()
            val itemNotes = existingItem?.notes?.trim()?.takeIf { it.isNotEmpty() }

            val originalCandidate = effectiveCoverUri?.let { uri ->
                buildLocalCropCandidate(
                    itemId = itemId,
                    localUri = uri,
                    title = "当前封面",
                    sourceLabel = "原封面",
                )
            }

            val nonEmptyOverride = overrideImageBytes?.takeIf { it.isNotEmpty() }
            val hasOverrideImage = nonEmptyOverride != null
            val uploadedUri = nonEmptyOverride?.let { bytes ->
                runNonFatal { localImageStorage.saveImage(bytes) }
            }
            val uploadedCandidate = uploadedUri?.let { uri ->
                ProductImageCandidate(
                    id = "uploaded_src_${itemId}_${nowMs()}",
                    imageUrl = uri,
                    thumbnailUrl = uri,
                    title = "新上传原图",
                    sourceLabel = "新上传原图",
                    isLocalCrop = true,
                    localUri = uri,
                )
            }

            val targetImageBytes: ByteArray? = nonEmptyOverride ?: effectiveCoverUri?.let { uri ->
                try {
                    localImageStorage.readImageBytes(uri)?.takeIf { it.isNotEmpty() }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                    null
                }
            }
            val targetMimeType = targetImageBytes?.let { detectImageMimeType(it) }
            val localCandidates = listOfNotNull(originalCandidate, uploadedCandidate)

            val searchConfig = webSearchConfigRepository.current()
            val llmConfig = llmConfigRepository.current()

            updateTask(taskId) { state ->
                val updatedSlots = state.itemSlots.map { slot ->
                    if (slot.itemId == itemId) {
                        slot.copy(
                            itemName = effectiveItemName,
                            currentCoverUri = effectiveCoverUri,
                            originalCropUri = effectiveCoverUri,
                            candidates = localCandidates,
                            pickedCandidateId = originalCandidate?.id,
                        )
                    } else {
                        slot
                    }
                }
                state.copy(
                    sourcePreviewBytes = targetImageBytes,
                    modelBadge = if (llmConfig.isConfigured) llmConfig.model else "",
                    searchBadge = if (searchConfig.isReady) searchConfig.provider.displayName else "未启用",
                    itemSlots = updatedSlots,
                )
            }

            if (!searchConfig.isReady) {
                val msg = if (!searchConfig.enabled) {
                    "请先在「设置 → 联网与搜图」中开启联网搜索"
                } else {
                    "联网搜索配置不完整，请检查「设置 → 联网与搜图」"
                }
                updateSlot(taskId, itemId) { it.copy(isSearching = false, errorMessage = msg) }
                failTask(taskId, msg)
                return
            }

            if (!llmConfig.isConfigured) {
                updateTask(taskId) { state ->
                    state.withAppendedLog(
                        kind = AgentLogKind.WARNING,
                        title = "未配置模型，已改用商品名直接搜图",
                    ).copy(
                        phase = AgentTaskPhase.WEB_SEARCHING,
                        statusSummary = "未配置模型，正在用商品名搜图…",
                    )
                }
                runItemCoverSearchTask(
                    taskId = taskId,
                    itemId = itemId,
                    itemName = effectiveItemName,
                    hintQuery = null,
                    openPickerImmediately = false,
                    extraLocalCandidate = uploadedCandidate,
                )
                return
            }

            updateTask(taskId) { state ->
                state.withAppendedLog(
                    kind = AgentLogKind.LLM,
                    title = when {
                        hasOverrideImage -> "开始 AI 识别新上传商品图"
                        targetImageBytes != null -> "开始 AI 识别当前商品图"
                        else -> "开始 AI 分析物品并搜图"
                    },
                    detail = llmConfig.displaySummary,
                ).copy(
                    phase = AgentTaskPhase.ANALYZING_IMAGE,
                    statusSummary = when {
                        hasOverrideImage -> "正在识别上传的商品图…"
                        targetImageBytes != null -> "正在看图识别「${effectiveItemName.take(14)}」…"
                        else -> "正在分析「${effectiveItemName.take(14)}」…"
                    },
                )
            }

            val aiResult = thingoryIntakeAgent.runCoverAiSearch(
                config = llmConfig,
                searchConfig = searchConfig,
                itemName = effectiveItemName,
                notes = itemNotes,
                existingImageBytes = targetImageBytes,
                mimeType = targetMimeType,
                onEvent = { event -> handleKoogEvent(taskId, event) },
            ).getOrElse { err ->
                if (err is CancellationException) throw err
                val reason = err.message?.takeIf { it.isNotBlank() } ?: "AI 识别商品图失败，请稍后重试"
                updateSlot(taskId, itemId) { it.copy(isSearching = false, errorMessage = reason) }
                failTask(taskId, reason)
                return
            }

            val merged = mergeCandidates(localCandidates, aiResult.candidates)
            val webCount = merged.count { !it.isLocalCrop }
            val query = aiResult.searchQuery.trim().ifEmpty { effectiveItemName }
            val summary = if (webCount > 0) {
                "识别完成 · 找到 $webCount 张候选图"
            } else {
                "识别完成 · 未找到网图，可改词重搜"
            }

            updateTask(taskId) { state ->
                val updatedSlots = state.itemSlots.map { slot ->
                    if (slot.itemId == itemId) {
                        slot.copy(
                            searchQuery = query,
                            candidates = merged,
                            isSearching = false,
                            errorMessage = if (webCount == 0) "未搜到网图，可换关键词重试" else null,
                        )
                    } else {
                        slot
                    }
                }
                state.withAppendedLog(
                    kind = if (webCount > 0) AgentLogKind.SUCCESS else AgentLogKind.WARNING,
                    title = summary,
                    detail = query.takeIf { it != effectiveItemName },
                ).copy(
                    phase = AgentTaskPhase.READY_FOR_COVER_PICK,
                    statusSummary = summary,
                    finishedAtMs = nowMs(),
                    itemSlots = updatedSlots,
                    selectedItemId = itemId,
                )
            }
            pruneFinishedIfNeeded()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            val reason = t.message?.takeIf { it.isNotBlank() } ?: "AI 识别商品图失败，请稍后重试"
            updateSlot(taskId, itemId) { it.copy(isSearching = false, errorMessage = reason) }
            failTask(taskId, reason)
        }
    }

    private suspend fun runItemCoverSearchTask(
        taskId: String,
        itemId: String,
        itemName: String,
        hintQuery: String?,
        openPickerImmediately: Boolean,
        extraLocalCandidate: ProductImageCandidate? = null,
    ) {
        try {
            val existingItem = itemRepository.getItem(itemId)
            val existingCoverUri = existingItem?.coverImageHash?.trim()?.takeIf { it.isNotEmpty() }
            val originalCandidate = existingCoverUri?.let { uri ->
                buildLocalCropCandidate(
                    itemId = itemId,
                    localUri = uri,
                    title = "当前封面",
                    sourceLabel = "原封面",
                )
            }
            val localCandidates = listOfNotNull(originalCandidate, extraLocalCandidate)

            val searchConfig = webSearchConfigRepository.current()
            val llmConfig = llmConfigRepository.current()

            updateTask(taskId) { state ->
                val updatedSlots = state.itemSlots.map { slot ->
                    if (slot.itemId == itemId) {
                        slot.copy(
                            currentCoverUri = existingCoverUri,
                            originalCropUri = existingCoverUri,
                            candidates = localCandidates,
                            pickedCandidateId = originalCandidate?.id,
                        )
                    } else {
                        slot
                    }
                }
                state.copy(
                    modelBadge = if (llmConfig.isConfigured) llmConfig.model else "",
                    searchBadge = if (searchConfig.isReady) searchConfig.provider.displayName else "未启用",
                    itemSlots = updatedSlots,
                )
            }

            if (!searchConfig.isReady) {
                val msg = if (!searchConfig.enabled) {
                    "请先在「设置 → 联网与搜图」中开启联网搜索"
                } else {
                    "联网搜索配置不完整，请检查「设置 → 联网与搜图」"
                }
                updateSlot(taskId, itemId) { it.copy(isSearching = false, errorMessage = msg) }
                failTask(taskId, msg)
                return
            }

            var query = hintQuery?.trim().takeUnless { it.isNullOrBlank() } ?: itemName.trim()
            if (hintQuery.isNullOrBlank() && llmConfig.isConfigured) {
                updateTask(taskId) { state ->
                    state.withAppendedLog(
                        kind = AgentLogKind.LLM,
                        title = "提炼商品搜索词",
                        detail = itemName,
                    ).copy(statusSummary = "正在提炼型号搜索词…")
                }
                val refined = try {
                    thingoryIntakeAgent.refineCoverSearchQuery(
                        config = llmConfig,
                        itemName = itemName,
                        hint = hintQuery,
                    )?.trim()?.takeIf { it.isNotEmpty() }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                    null
                }
                if (refined != null) {
                    query = refined
                    updateTask(taskId) { state ->
                        state.withAppendedLog(
                            kind = AgentLogKind.LLM,
                            title = "生成搜索词",
                            detail = refined,
                        )
                    }
                }
            }

            updateSlot(taskId, itemId) { it.copy(searchQuery = query, isSearching = true, errorMessage = null) }
            updateTask(taskId) { state ->
                state.withAppendedLog(
                    kind = AgentLogKind.SEARCH,
                    title = "联网搜索商品图",
                    detail = query,
                ).copy(
                    phase = AgentTaskPhase.WEB_SEARCHING,
                    statusSummary = "正在搜索「${query.take(18)}」…",
                )
            }

            val response = webSearchClient.search(
                query = query,
                mode = WebSearchMode.HYBRID,
                limit = 8,
            ).getOrElse { err ->
                if (err is CancellationException) throw err
                val reason = err.message?.takeIf { it.isNotBlank() } ?: "搜索失败，请稍后重试"
                updateSlot(taskId, itemId) { it.copy(isSearching = false, errorMessage = reason) }
                failTask(taskId, reason)
                return
            }

            val foundImages = response.images.toMutableList()
            updateTask(taskId) { state ->
                state.withAppendedLog(
                    kind = AgentLogKind.SEARCH,
                    title = "${response.providerLabel} 返回 ${foundImages.size} 张图 · ${response.webPages.size} 条网页",
                    previewThumbnails = foundImages.take(4).map { it.thumbnailUrl.ifBlank { it.imageUrl } },
                )
            }

            if (foundImages.isEmpty() && response.webPages.isNotEmpty()) {
                updateTask(taskId) { state ->
                    state.copy(
                        phase = AgentTaskPhase.FETCHING_PAGE_IMAGES,
                        statusSummary = "正在提取网页主图…",
                    )
                }
                for (page in response.webPages.take(2)) {
                    updateTask(taskId) { state ->
                        state.withAppendedLog(
                            kind = AgentLogKind.PAGE_FETCH,
                            title = "提取网页主图",
                            detail = page.title.ifBlank { page.url },
                        )
                    }
                    val extracted = runNonFatal { pageImageExtractor.extractImages(page.url, limit = 4) }.orEmpty()
                    if (extracted.isNotEmpty()) {
                        foundImages.addAll(extracted)
                        updateTask(taskId) { state ->
                            state.withAppendedLog(
                                kind = AgentLogKind.PAGE_FETCH,
                                title = "从网页提取 ${extracted.size} 张候选图",
                                previewThumbnails = extracted.take(4).map { it.thumbnailUrl.ifBlank { it.imageUrl } },
                            )
                        }
                    }
                }
            }

            val merged = mergeCandidates(localCandidates, foundImages)
            val webCount = merged.count { !it.isLocalCrop }
            val summary = if (webCount > 0) {
                "找到 $webCount 张候选图 · 选封面"
            } else {
                "未找到网图 · 可改词重搜"
            }

            updateTask(taskId) { state ->
                val updatedSlots = state.itemSlots.map { slot ->
                    if (slot.itemId == itemId) {
                        slot.copy(
                            searchQuery = query,
                            candidates = merged,
                            isSearching = false,
                            errorMessage = if (webCount == 0) "未搜到网图，可换关键词重试" else null,
                        )
                    } else {
                        slot
                    }
                }
                state.withAppendedLog(
                    kind = if (webCount > 0) AgentLogKind.SUCCESS else AgentLogKind.WARNING,
                    title = summary,
                ).copy(
                    phase = AgentTaskPhase.READY_FOR_COVER_PICK,
                    statusSummary = summary,
                    finishedAtMs = nowMs(),
                    itemSlots = updatedSlots,
                    selectedItemId = itemId,
                )
            }
            pruneFinishedIfNeeded()

            if (openPickerImmediately &&
                _selectedTaskId.value == taskId &&
                _sheetMode.value == AgentSheetMode.NONE
            ) {
                _sheetMode.value = AgentSheetMode.COVER_PICKER
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            val reason = t.message?.takeIf { it.isNotBlank() } ?: "搜索失败，请稍后重试"
            updateSlot(taskId, itemId) { it.copy(isSearching = false, errorMessage = reason) }
            failTask(taskId, reason)
        }
    }

    // ------------------------------------------------------------------
    // 事件映射 & 辅助方法
    // ------------------------------------------------------------------

    private fun handleKoogEvent(taskId: String, event: KoogIntakeEvent) {
        updateTask(taskId) { state ->
            when (event) {
                is KoogIntakeEvent.Started -> state.withAppendedLog(
                    kind = AgentLogKind.LLM,
                    title = "连接模型 ${event.modelId}",
                ).copy(
                    modelBadge = event.modelId.ifBlank { state.modelBadge },
                    phase = AgentTaskPhase.ANALYZING_IMAGE,
                    statusSummary = "正在识别图片…",
                )

                is KoogIntakeEvent.AnalyzingImage -> {
                    val msg = event.message.trim().ifEmpty { "正在识别图片…" }
                    state.withAppendedLog(
                        kind = AgentLogKind.LLM,
                        title = msg,
                    ).copy(
                        phase = AgentTaskPhase.ANALYZING_IMAGE,
                        statusSummary = msg,
                    )
                }

                is KoogIntakeEvent.ToolStarted -> {
                    val isPageFetch = event.toolName.contains("page", ignoreCase = true) ||
                        event.toolName.contains("extract", ignoreCase = true) ||
                        event.queryOrUrl.startsWith("http", ignoreCase = true)
                    val phase = if (isPageFetch) {
                        AgentTaskPhase.FETCHING_PAGE_IMAGES
                    } else {
                        AgentTaskPhase.WEB_SEARCHING
                    }
                    val summary = if (isPageFetch) {
                        "正在提取网页主图…"
                    } else {
                        "正在搜图：${event.queryOrUrl.take(18)}"
                    }
                    state.withAppendedLog(
                        kind = if (isPageFetch) AgentLogKind.PAGE_FETCH else AgentLogKind.SEARCH,
                        title = if (isPageFetch) "提取网页商品图" else "联网搜图",
                        detail = event.queryOrUrl,
                    ).copy(
                        phase = phase,
                        statusSummary = summary,
                    )
                }

                is KoogIntakeEvent.ToolFinished -> {
                    val isPageFetch = event.toolName.contains("page", ignoreCase = true) ||
                        event.toolName.contains("extract", ignoreCase = true)
                    state.withAppendedLog(
                        kind = if (isPageFetch) AgentLogKind.PAGE_FETCH else AgentLogKind.SEARCH,
                        title = event.summary.ifBlank { "工具执行完成" },
                        previewThumbnails = event.previewThumbnails,
                    )
                }

                is KoogIntakeEvent.ToolFailed -> state.withAppendedLog(
                    kind = AgentLogKind.WARNING,
                    title = "搜图工具失败（${event.toolName}）",
                    detail = event.reason,
                )

                is KoogIntakeEvent.Synthesizing -> {
                    val msg = event.message.trim().ifEmpty { "正在整理识别结果…" }
                    state.withAppendedLog(
                        kind = AgentLogKind.LLM,
                        title = msg,
                    ).copy(
                        phase = AgentTaskPhase.SYNTHESIZING,
                        statusSummary = msg,
                    )
                }

                is KoogIntakeEvent.Warning -> state.withAppendedLog(
                    kind = AgentLogKind.WARNING,
                    title = event.message,
                )

                is KoogIntakeEvent.LlmNote -> state.withAppendedLog(
                    kind = AgentLogKind.INFO,
                    title = event.text,
                )
            }
        }
    }

    private suspend fun searchWithPageFallback(
        query: String,
        limit: Int,
    ): Result<List<ProductImageCandidate>> {
        val response = webSearchClient.search(
            query = query,
            mode = WebSearchMode.HYBRID,
            limit = limit,
        ).getOrElse { return Result.failure(it) }

        val collected = response.images.toMutableList()
        if (collected.isEmpty() && response.webPages.isNotEmpty()) {
            for (page in response.webPages.take(2)) {
                val extracted = runNonFatal { pageImageExtractor.extractImages(page.url, limit = 4) }.orEmpty()
                collected.addAll(extracted)
                if (collected.size >= limit) break
            }
        }
        return Result.success(dedupeCandidates(collected).take(limit))
    }

    private suspend fun cropOriginalCoverBytes(
        imageBytes: ByteArray,
        parsed: ParsedReceiptItem,
        isPhotoMode: Boolean,
    ): ByteArray {
        val box = parsed.box2d ?: return imageBytes
        return runNonFatal {
            localImageProcessor.cropByBox(
                imageBytes = imageBytes,
                box = box,
                padRatio = if (isPhotoMode) 0.08f else 0.03f,
                trimUniformBorders = !isPhotoMode,
            )
        }?.takeIf { it.isNotEmpty() } ?: imageBytes
    }

    private fun failTask(taskId: String, reason: String) {
        val hasRequest = taskRequests.value.containsKey(taskId)
        updateTask(taskId) { state ->
            state.withAppendedLog(
                kind = AgentLogKind.ERROR,
                title = "任务失败",
                detail = reason,
            ).copy(
                phase = AgentTaskPhase.FAILED,
                statusSummary = reason.take(28),
                errorMessage = reason,
                finishedAtMs = nowMs(),
                canRetry = hasRequest,
            )
        }
        pruneFinishedIfNeeded()
    }

    private fun resolveActiveTask(): AgentTaskState? {
        val list = _tasks.value
        val selectedId = _selectedTaskId.value
        return if (selectedId != null) {
            list.firstOrNull { it.taskId == selectedId } ?: list.firstOrNull()
        } else {
            list.firstOrNull()
        }
    }

    private fun findTaskForItem(itemId: String): AgentTaskState? {
        val list = _tasks.value
        val selectedId = _selectedTaskId.value
        if (selectedId != null) {
            val selected = list.firstOrNull { it.taskId == selectedId }
            if (selected != null && selected.itemSlots.any { it.itemId == itemId }) {
                return selected
            }
        }
        return list.firstOrNull { task -> task.itemSlots.any { it.itemId == itemId } }
    }

    private fun prependTask(task: AgentTaskState, request: LastTaskRequest) {
        taskRequests.update { it + (task.taskId to request) }
        var evictedIds: Set<String> = emptySet()
        _tasks.update { current ->
            val (kept, evicted) = pruneFinishedTasks(listOf(task) + current)
            evictedIds = evicted
            kept
        }
        cleanupEvictedTasks(evictedIds)
    }

    private fun pruneFinishedIfNeeded() {
        var evictedIds: Set<String> = emptySet()
        _tasks.update { current ->
            val (kept, evicted) = pruneFinishedTasks(current)
            evictedIds = evicted
            kept
        }
        cleanupEvictedTasks(evictedIds)
    }

    private fun pruneFinishedTasks(list: List<AgentTaskState>): Pair<List<AgentTaskState>, Set<String>> {
        var finishedKept = 0
        val kept = ArrayList<AgentTaskState>(list.size)
        val evicted = LinkedHashSet<String>()
        for (task in list) {
            if (task.isRunning) {
                kept.add(task)
            } else if (finishedKept < MAX_FINISHED_TASKS) {
                kept.add(task)
                finishedKept++
            } else {
                evicted.add(task.taskId)
            }
        }
        return kept to evicted
    }

    private fun cleanupEvictedTasks(evictedIds: Set<String>) {
        if (evictedIds.isEmpty()) return
        taskRequests.update { it - evictedIds }
        val removedJobs = taskJobs.getAndUpdate { it - evictedIds }
        evictedIds.forEach { id -> removedJobs[id]?.cancel() }
        _selectedTaskId.update { current -> if (current in evictedIds) null else current }
    }

    private fun launchTaskJob(taskId: String, block: suspend CoroutineScope.() -> Unit) {
        val job = appScope.launch(start = CoroutineStart.LAZY) {
            val selfJob = coroutineContext[Job]
            try {
                block()
            } finally {
                taskJobs.update { map ->
                    if (map[taskId] === selfJob) map - taskId else map
                }
            }
        }
        val previous = taskJobs.getAndUpdate { it + (taskId to job) }[taskId]
        previous?.cancel()
        job.start()
    }

    private fun launchSlotJob(
        registry: MutableStateFlow<Map<String, Job>>,
        itemId: String,
        block: suspend CoroutineScope.() -> Unit,
    ) {
        val job = appScope.launch(start = CoroutineStart.LAZY) {
            val selfJob = coroutineContext[Job]
            try {
                block()
            } finally {
                registry.update { map ->
                    if (map[itemId] === selfJob) map - itemId else map
                }
            }
        }
        val previous = registry.getAndUpdate { it + (itemId to job) }[itemId]
        previous?.cancel()
        job.start()
    }

    private fun cancelRunningCoverTasksForItem(itemId: String) {
        val matchingTaskIds = _tasks.value
            .filter { task ->
                task.kind == AgentTaskKind.COVER_SEARCH &&
                    (task.isRunning || task.itemSlots.any { it.itemId == itemId && it.isSearching }) &&
                    (task.selectedItemId == itemId || task.itemSlots.any { it.itemId == itemId })
            }
            .map { it.taskId }

        matchingTaskIds.forEach { oldTaskId ->
            cancelTask(oldTaskId)
        }
    }

    private fun cancelTaskJobs(task: AgentTaskState) {
        taskJobs.getAndUpdate { it - task.taskId }[task.taskId]?.cancel()
        cancelBusySlotJobs(task)
    }

    private fun cancelBusySlotJobs(task: AgentTaskState) {
        task.itemSlots.forEach { slot ->
            if (slot.isSearching) {
                slotSearchJobs.getAndUpdate { it - slot.itemId }[slot.itemId]?.cancel()
            }
            if (slot.isApplying) {
                slotApplyJobs.getAndUpdate { it - slot.itemId }[slot.itemId]?.cancel()
            }
        }
    }

    private fun collectProtectedLocalUris(itemId: String): Set<String> = buildSet {
        _tasks.value.forEach { task ->
            task.itemSlots
                .filter { it.itemId == itemId }
                .forEach { slot ->
                    slot.originalCropUri?.let(::add)
                    slot.candidates
                        .filter { it.isLocalCrop }
                        .mapNotNull { it.localUri }
                        .forEach(::add)
                }
        }
    }

    private fun syncItemCurrentCoverAcrossOtherTasks(
        excludeTaskId: String,
        itemId: String,
        newCoverUri: String,
    ) {
        _tasks.update { list ->
            var changed = false
            val updated = list.map { task ->
                if (task.taskId == excludeTaskId || task.itemSlots.none { it.itemId == itemId }) {
                    task
                } else {
                    changed = true
                    task.copy(
                        itemSlots = task.itemSlots.map { slot ->
                            if (slot.itemId == itemId) slot.copy(currentCoverUri = newCoverUri) else slot
                        },
                    )
                }
            }
            if (changed) updated else list
        }
    }

    private fun updateTask(taskId: String, transform: (AgentTaskState) -> AgentTaskState) {
        _tasks.update { list ->
            val idx = list.indexOfFirst { it.taskId == taskId }
            if (idx < 0) {
                list
            } else {
                list.toMutableList().apply {
                    this[idx] = transform(this[idx])
                }
            }
        }
    }

    private fun updateSlot(
        taskId: String,
        itemId: String,
        transform: (TaskItemCoverSlot) -> TaskItemCoverSlot,
    ) {
        updateTask(taskId) { state ->
            state.copy(
                itemSlots = state.itemSlots.map { slot ->
                    if (slot.itemId == itemId) transform(slot) else slot
                },
            )
        }
    }

    private fun buildNotes(parsed: ParsedReceiptItem, channel: String?): String? {
        val parts = buildList {
            parsed.color?.trim()?.takeIf { it.isNotEmpty() }?.let { add("颜色：$it") }
            if (parsed.quantity > 1) add("数量：×${parsed.quantity}")
            parsed.shop
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals(channel, ignoreCase = true) }
                ?.let { add("店铺：$it") }
            parsed.description?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            parsed.estimateNote?.trim()?.takeIf { it.isNotEmpty() }?.let { add("估价参考：$it") }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun buildDefaultSearchQuery(parsed: ParsedReceiptItem, fallbackName: String): String {
        val structured = listOfNotNull(
            parsed.brand?.trim()?.takeIf { it.isNotEmpty() },
            parsed.model?.trim()?.takeIf { it.isNotEmpty() },
            parsed.color?.trim()?.takeIf { it.isNotEmpty() },
        ).joinToString(" ")
        return structured.ifBlank { fallbackName }
    }
}

private fun AgentTaskState.withAppendedLog(
    kind: AgentLogKind,
    title: String,
    detail: String? = null,
    previewThumbnails: List<String> = emptyList(),
): AgentTaskState {
    val nextId = (logs.lastOrNull()?.id ?: 0L) + 1L
    val entry = AgentLogEntry(
        id = nextId,
        timestampMs = nowMs(),
        kind = kind,
        title = title,
        detail = detail?.trim()?.takeIf { it.isNotEmpty() },
        previewThumbnails = previewThumbnails,
    )
    return copy(logs = logs + entry)
}

private fun buildLocalCropCandidate(
    itemId: String,
    localUri: String,
    title: String,
    sourceLabel: String,
): ProductImageCandidate = ProductImageCandidate(
    id = "local_crop_$itemId",
    imageUrl = localUri,
    thumbnailUrl = localUri,
    title = title,
    sourceLabel = sourceLabel,
    isLocalCrop = true,
    localUri = localUri,
)

private fun mergeCandidates(
    localCandidate: ProductImageCandidate?,
    webCandidates: List<ProductImageCandidate>,
): List<ProductImageCandidate> = mergeCandidates(listOfNotNull(localCandidate), webCandidates)

private fun mergeCandidates(
    localCandidates: List<ProductImageCandidate>,
    webCandidates: List<ProductImageCandidate>,
): List<ProductImageCandidate> = buildList {
    val seenUris = HashSet<String>()
    for (local in localCandidates) {
        val key = (local.localUri ?: local.imageUrl).trim()
        if (key.isNotEmpty() && seenUris.add(key)) {
            add(local)
        }
    }
    dedupeCandidates(webCandidates)
        .filter { it.imageUrl.trim() !in seenUris }
        .forEach(::add)
}

private fun dedupeCandidates(list: List<ProductImageCandidate>): List<ProductImageCandidate> {
    val seenUrls = HashSet<String>()
    val seenIds = HashSet<String>()
    return buildList {
        for (candidate in list) {
            val urlKey = candidate.imageUrl.trim()
            if (urlKey.isEmpty() || !seenUrls.add(urlKey)) continue
            var unique = candidate
            if (!seenIds.add(unique.id)) {
                unique = unique.copy(id = "${unique.id}_${size}")
                seenIds.add(unique.id)
            }
            add(unique)
        }
    }
}

/**
 * 容错解析 AI 返回的购买/订单日期文本，转为该日 **UTC 正午 12:00** epoch ms，
 * 避免 UTC 00:00 在不同时区展示或计算持有天数时出现少一天偏差。
 */
internal fun parseDateToEpochMs(raw: String?): Long? {
    val normalized = normalizeDateString(raw) ?: return null
    return runCatching {
        LocalDate.parse(normalized).toEpochDays() * MS_PER_DAY + UTC_NOON_OFFSET_MS
    }.getOrNull()
}

private fun buildRevertedItem(current: Item, change: OrganizeItemChange): Item? {
    val nextName = if (change.beforeName != change.afterName && current.name == change.afterName) {
        change.beforeName
    } else {
        current.name
    }
    val nextCategoryId = if (change.beforeCategoryId != change.afterCategoryId &&
        current.categoryId == change.afterCategoryId
    ) {
        change.beforeCategoryId
    } else {
        current.categoryId
    }
    val nextBrand = if (change.beforeBrand != change.afterBrand &&
        current.brand == change.afterBrand
    ) {
        change.beforeBrand
    } else {
        current.brand
    }
    val nextModel = if (change.beforeModel != change.afterModel &&
        current.model == change.afterModel
    ) {
        change.beforeModel
    } else {
        current.model
    }
    val hasDiff = nextName != current.name ||
        nextCategoryId != current.categoryId ||
        nextBrand != current.brand ||
        nextModel != current.model
    return if (hasDiff) {
        current.copy(
            name = nextName,
            categoryId = nextCategoryId,
            brand = nextBrand,
            model = nextModel,
            updatedAt = null,
        )
    } else {
        null
    }
}

private fun mergeOrganizeChanges(changes: List<OrganizeItemChange>): List<OrganizeItemChange> {
    if (changes.isEmpty()) return emptyList()
    val merged = LinkedHashMap<String, OrganizeItemChange>(changes.size)
    for (change in changes) {
        val existing = merged[change.itemUuid]
        if (existing == null) {
            merged[change.itemUuid] = change
        } else {
            merged[change.itemUuid] = existing.copy(
                itemDisplayName = change.itemDisplayName.ifBlank { existing.itemDisplayName },
                afterName = change.afterName,
                afterCategoryId = change.afterCategoryId,
                afterCategoryName = change.afterCategoryName,
                afterBrand = change.afterBrand,
                afterModel = change.afterModel,
                reason = change.reason.ifBlank { existing.reason },
            )
        }
    }
    return merged.values.filter { c ->
        c.beforeName != c.afterName ||
            c.beforeCategoryId != c.afterCategoryId ||
            c.beforeBrand != c.afterBrand ||
            c.beforeModel != c.afterModel
    }
}

private fun buildOrganizeSummary(updatedCount: Int, createdCategoryCount: Int): String = buildString {
    append("已整理 $updatedCount 件物品")
    if (createdCategoryCount > 0) {
        append(" · 新建 $createdCategoryCount 个分类")
    }
}

private const val MAX_CONCURRENT_INTAKES: Int = 3
private const val MAX_FINISHED_TASKS: Int = 20
private const val BROAD_DIGITAL_CATEGORY_ID: Int = 1
private const val MS_PER_DAY: Long = 86_400_000L
private const val UTC_NOON_OFFSET_MS: Long = 12L * 3_600_000L

private fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

private inline fun <T> runNonFatal(block: () -> Result<T>): T? = try {
    block().getOrNull()
} catch (c: CancellationException) {
    throw c
} catch (_: Throwable) {
    null
}

/** 注册：[AgentTaskManager] → [AgentTaskManagerImpl]（已并入 [appModules]）。 */
val aiIntakeModule: Module = module {
    single<AgentTaskManager> {
        AgentTaskManagerImpl(
            llmConfigRepository = get(),
            webSearchConfigRepository = get(),
            thingoryIntakeAgent = get(),
            thingoryOrganizerAgent = get(),
            webSearchClient = get(),
            pageImageExtractor = get(),
            itemRepository = get(),
            taxonomyRepository = get(),
            organizeSnapshotStore = get(),
            localImageStorage = get(),
            localImageProcessor = get(),
        )
    }
}
