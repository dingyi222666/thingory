package com.thingory.shared.domain

import kotlinx.serialization.Serializable

enum class AgentTaskKind {
    INTAKE,
    COVER_SEARCH,
    ORGANIZE,
}

enum class AgentTaskPhase {
    QUEUED,
    ANALYZING_IMAGE,
    WEB_SEARCHING,
    FETCHING_PAGE_IMAGES,
    SYNTHESIZING,
    READY_FOR_COVER_PICK,
    COMPLETED,
    FAILED,
    CANCELLED,
}

enum class AgentLogKind {
    INFO,
    LLM,
    SEARCH,
    PAGE_FETCH,
    SUCCESS,
    WARNING,
    ERROR,
}

data class AgentLogEntry(
    val id: Long,
    val timestampMs: Long,
    val kind: AgentLogKind,
    val title: String,
    val detail: String? = null,
    val previewThumbnails: List<String> = emptyList(),
)

data class TaskItemCoverSlot(
    val itemId: String,
    val itemName: String,
    val searchQuery: String,
    val currentCoverUri: String?,
    val originalCropUri: String?,
    val candidates: List<ProductImageCandidate>,
    val pickedCandidateId: String? = null,
    val isSearching: Boolean = false,
    val isApplying: Boolean = false,
    val errorMessage: String? = null,
)

enum class AgentSheetMode {
    NONE,
    ACTIVITY,
    COVER_PICKER,
    ORGANIZE_REPORT,
}

@Serializable
enum class OrganizeMode(val displayName: String, val description: String) {
    FILL_MISSING_ONLY("仅补全与细分数码", "仅补全空白品牌/型号，细分「数码」和未分类物品，不动已有分类与名称"),
    FULL_NORMALIZE("全面规范整理", "全局细化分类、统一中英品牌名与规范型号"),
}

@Serializable
data class OrganizeOptions(
    val mode: OrganizeMode = OrganizeMode.FILL_MISSING_ONLY,
    val cleanVerboseNames: Boolean = false,
    val allowCreateCategories: Boolean = true,
    val allowWebSearch: Boolean = true,
)

@Serializable
data class OrganizeItemChange(
    val itemUuid: String,
    val itemDisplayName: String,
    val beforeName: String,
    val afterName: String,
    val beforeCategoryId: Int?,
    val beforeCategoryName: String?,
    val afterCategoryId: Int?,
    val afterCategoryName: String?,
    val beforeBrand: String?,
    val afterBrand: String?,
    val beforeModel: String?,
    val afterModel: String?,
    val reason: String = "",
    val reverted: Boolean = false,
)

@Serializable
data class OrganizeUndoSnapshot(
    val snapshotId: String,
    val createdAtMs: Long,
    val mode: OrganizeMode,
    val summary: String,
    val createdCategoryIds: List<Int> = emptyList(),
    val createdCategoryNames: List<String> = emptyList(),
    val changes: List<OrganizeItemChange> = emptyList(),
    val fullyReverted: Boolean = false,
) {
    val activeChangeCount: Int get() = changes.count { !it.reverted }
}

data class AgentTaskState(
    val taskId: String,
    val kind: AgentTaskKind,
    val title: String,
    val sourcePreviewBytes: ByteArray? = null,
    val modelBadge: String = "",
    val searchBadge: String = "",
    val phase: AgentTaskPhase,
    val statusSummary: String,
    val startedAtMs: Long,
    val finishedAtMs: Long? = null,
    val logs: List<AgentLogEntry> = emptyList(),
    val itemSlots: List<TaskItemCoverSlot> = emptyList(),
    val selectedItemId: String? = null,
    val errorMessage: String? = null,
    val canRetry: Boolean = false,
    val organizeSnapshotId: String? = null,
) {
    val isRunning: Boolean
        get() = phase == AgentTaskPhase.QUEUED ||
            phase == AgentTaskPhase.ANALYZING_IMAGE ||
            phase == AgentTaskPhase.WEB_SEARCHING ||
            phase == AgentTaskPhase.FETCHING_PAGE_IMAGES ||
            phase == AgentTaskPhase.SYNTHESIZING

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AgentTaskState) return false
        return taskId == other.taskId &&
            kind == other.kind &&
            title == other.title &&
            sourcePreviewBytes.contentEquals(other.sourcePreviewBytes) &&
            modelBadge == other.modelBadge &&
            searchBadge == other.searchBadge &&
            phase == other.phase &&
            statusSummary == other.statusSummary &&
            startedAtMs == other.startedAtMs &&
            finishedAtMs == other.finishedAtMs &&
            logs == other.logs &&
            itemSlots == other.itemSlots &&
            selectedItemId == other.selectedItemId &&
            errorMessage == other.errorMessage &&
            canRetry == other.canRetry &&
            organizeSnapshotId == other.organizeSnapshotId
    }

    override fun hashCode(): Int {
        var result = taskId.hashCode()
        result = 31 * result + kind.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + (sourcePreviewBytes?.contentHashCode() ?: 0)
        result = 31 * result + modelBadge.hashCode()
        result = 31 * result + searchBadge.hashCode()
        result = 31 * result + phase.hashCode()
        result = 31 * result + statusSummary.hashCode()
        result = 31 * result + startedAtMs.hashCode()
        result = 31 * result + (finishedAtMs?.hashCode() ?: 0)
        result = 31 * result + logs.hashCode()
        result = 31 * result + itemSlots.hashCode()
        result = 31 * result + (selectedItemId?.hashCode() ?: 0)
        result = 31 * result + (errorMessage?.hashCode() ?: 0)
        result = 31 * result + canRetry.hashCode()
        result = 31 * result + (organizeSnapshotId?.hashCode() ?: 0)
        return result
    }
}
