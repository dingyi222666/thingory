package com.thingory.shared.repository

import com.thingory.shared.domain.AgentSheetMode
import com.thingory.shared.domain.AgentTaskState
import com.thingory.shared.domain.AppearanceConfig
import com.thingory.shared.domain.BackupSummary
import com.thingory.shared.domain.LlmConfig
import com.thingory.shared.domain.OrganizeOptions
import com.thingory.shared.domain.OrganizeUndoSnapshot
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.WebSearchConfig
import com.thingory.shared.domain.WebSearchTestResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * 本地 LLM 配置存储（DataStore Preferences 实现）。
 * 凭据仅保存在本机，不经过任何自托管后端。
 */
interface LlmConfigRepository {
    val config: Flow<LlmConfig>

    suspend fun current(): LlmConfig

    suspend fun save(config: LlmConfig)

    suspend fun clear()
}

/**
 * 本地 LLM 连通性测试端口（隔离 feature:settings 与 core:network 编译依赖）。
 */
fun interface LlmConnectionTester {
    /**
     * 使用指定配置发一次最小请求验证连通性与鉴权。
     * 成功返回可读摘要（如模型名 + 耗时 ms）；失败返回错误原因。
     */
    suspend fun testConnection(config: LlmConfig): Result<String>
}

/**
 * 本地 LLM 模型列表拉取端口（隔离 feature:settings 与 core:network 编译依赖）。
 */
fun interface LlmModelFetcher {
    /** 拉取当前端点与 Key 可用的模型 ID 列表。 */
    suspend fun fetchModels(config: LlmConfig): Result<List<String>>
}

/**
 * 外观与主题偏好持久化仓库（DataStore Preferences 实现）。
 */
interface AppearanceRepository {
    val appearance: Flow<AppearanceConfig>

    suspend fun save(config: AppearanceConfig)
}

/**
 * 纯本地数据备份与恢复（导出 / 导入 JSON 备份文件，不依赖任何后端服务）。
 */
interface LocalDataTransfer {
    /** 统计当前本地库中各实体数量。 */
    suspend fun summary(): BackupSummary

    /** 将本地全部数据（物品、事件、分类、订阅）序列化为 UTF-8 JSON 字节。 */
    suspend fun exportJson(): Result<ByteArray>

    /** 从 JSON 备份字节恢复并合并到本地 Room 数据库，返回导入结果摘要文本。 */
    suspend fun importJson(bytes: ByteArray): Result<String>
}

/**
 * 纯本地图片存储（将相册/拍照字节持久化到应用私有目录，返回可直接被 Coil 加载的 file:// URI）。
 */
interface LocalImageStorage {
    suspend fun saveImage(bytes: ByteArray): Result<String>

    suspend fun readImageBytes(uri: String): ByteArray?

    suspend fun deleteImage(uri: String)
}

/** 归一化边界框 [ymin, xmin, ymax, xmax]（0..1000 整数，与 VLM box_2d 契约一致）。 */
data class NormalizedBox2D(
    val ymin: Int,
    val xmin: Int,
    val ymax: Int,
    val xmax: Int,
)

/** 从头图提取的视觉氛围信息（供详情页沉浸式头图与弥散氛围背景使用）。 */
data class ImageAmbientPalette(
    /** 主氛围色 ARGB（0xAARRGGBB）。 */
    val primaryArgb: Long,
    /** 次氛围色 ARGB（用于双色弥散渐变）。 */
    val secondaryArgb: Long,
    /** 图片是否包含显著透明背景（如透明底 PNG），详情页据此决定悬浮去框展示。 */
    val hasTransparency: Boolean = false,
    /** 图片四边外框是否为均匀亮白底（如电商白底商品图），详情页据此优化融合呈现。 */
    val hasLightUniformBorder: Boolean = false,
)

/**
 * 纯本地图像处理管线（Android: Bitmap；iOS: CoreGraphics）。
 */
interface LocalImageProcessor {
    /** 按归一化 [box] 裁剪商品头图，并可选自动裁掉四周单色白/灰留白。 */
    suspend fun cropByBox(
        imageBytes: ByteArray,
        box: NormalizedBox2D,
        padRatio: Float = 0.04f,
        trimUniformBorders: Boolean = true,
    ): Result<ByteArray>

    /** 从本地图片 URI / 路径提取主色、次色、透明底与白底边框特征。 */
    suspend fun extractAmbientPalette(uri: String): ImageAmbientPalette?
}

/**
 * 本地联网搜索配置存储（DataStore Preferences 实现）。
 * 凭据仅保存在本机，不经过任何自托管后端。
 */
interface WebSearchConfigRepository {
    val config: Flow<WebSearchConfig>

    suspend fun current(): WebSearchConfig

    suspend fun save(config: WebSearchConfig)

    suspend fun clear()
}

/**
 * 本地联网搜索连通性测试端口（隔离 feature:settings 与 core:network 编译依赖）。
 */
fun interface WebSearchTester {
    suspend fun testSearch(config: WebSearchConfig, query: String): Result<WebSearchTestResult>
}

/**
 * GitHub Release 最新版本信息。
 */
data class AppUpdateInfo(
    val tagName: String,
    val versionName: String,
    val releaseName: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    val androidApkUrl: String? = null,
    val androidApkSizeBytes: Long? = null,
    val iosIpaUrl: String? = null,
    val iosIpaSizeBytes: Long? = null,
    val publishedAt: String? = null,
)

/**
 * 应用检查更新端口（隔离 feature:settings 与 core:network 编译依赖）。
 */
fun interface AppUpdateChecker {
    suspend fun fetchLatestRelease(): Result<AppUpdateInfo>
}

/**
 * 本地持久化最近若干次 AI 整理快照（支持跨重启一键全部撤销与单条撤回）。
 */
interface OrganizeSnapshotStore {
    val snapshots: Flow<List<OrganizeUndoSnapshot>>

    suspend fun current(): List<OrganizeUndoSnapshot>

    suspend fun save(snapshot: OrganizeUndoSnapshot)

    suspend fun update(snapshot: OrganizeUndoSnapshot)
}

/**
 * 全局后台 Agent 任务管理器（负责多任务识图录入、一键自动整理与联网搜图封面挑选的生命周期与状态流）。
 */
interface AgentTaskManager {
    /** 全部后台任务列表（最新提交的排在最前面，支持同时存在多个识图入库与搜图任务）。 */
    val tasks: StateFlow<List<AgentTaskState>>

    /** 最近持久化的整理快照列表（最新排最前，供查看变更明细与一键/单条撤销）。 */
    val organizeSnapshots: StateFlow<List<OrganizeUndoSnapshot>>

    /** 当前在弹窗中聚焦查看的任务 ID（为 null 且存在多个任务时，活动面板展示多任务总览列表）。 */
    val selectedTaskId: StateFlow<String?>

    /** 当前聚焦的任务快照（兼容原有单任务读取：优先返回 selectedTaskId 对应任务，否则返回最新任务）。 */
    val activeTask: StateFlow<AgentTaskState?>

    val sheetMode: StateFlow<AgentSheetMode>

    fun submitImageIntake(
        imageBytes: ByteArray,
        mimeType: String = "image/jpeg",
        mode: String = "order",
        prompt: String? = null,
    ): String

    fun submitItemCoverSearch(
        itemId: String,
        itemName: String,
        hintQuery: String? = null,
        openPickerImmediately: Boolean = false,
    ): String

    fun submitItemCoverAiRecognition(
        itemId: String,
        itemName: String,
        coverUri: String?,
        overrideImageBytes: ByteArray? = null,
    ): String

    /** 提交后台全库 AI 自动整理任务，返回 taskId。 */
    fun submitOrganizeAllItems(options: OrganizeOptions = OrganizeOptions()): String

    /** 打开指定整理快照的变更明细与撤销报告面板（传 null 默认打开最新快照）。 */
    fun openOrganizeReport(snapshotId: String? = null)

    /** 一键撤销指定整理快照内的全部未撤回变更，并清理本次新建的空分类。 */
    fun undoOrganizeSnapshot(snapshotId: String)

    /** 仅撤回指定整理快照中某一件物品的变更。 */
    fun undoSingleOrganizeChange(snapshotId: String, itemUuid: String)

    /** 打开任务中心/活动面板；传入 [taskId] 直接聚焦该任务详情日志，传 null 则根据任务数量自动决定总览或单任务日志。 */
    fun openActivitySheet(taskId: String? = null)

    /** 打开指定任务或指定物品的候选封面挑选面板。 */
    fun openCoverPicker(itemId: String? = null, taskId: String? = null)

    /** 在任务中心内切换当前聚焦的任务（传 null 返回多任务总览列表）。 */
    fun selectTask(taskId: String?)

    fun selectCoverPickerItem(itemId: String)

    fun closeSheet()

    fun cancelTask(taskId: String)

    fun retryTask(taskId: String)

    fun dismissTask(taskId: String)

    fun clearFinishedTasks()

    fun cancelActiveTask()

    fun retryActiveTask()

    fun dismissActiveTask()

    fun searchSlotCandidates(itemId: String, customQuery: String)

    fun applyCandidateCover(itemId: String, candidate: ProductImageCandidate)

    fun applyLocalCoverBytes(itemId: String, bytes: ByteArray)

    suspend fun searchQuickCandidates(query: String, limit: Int = 8): Result<List<ProductImageCandidate>>

    suspend fun downloadCandidateToLocal(candidate: ProductImageCandidate): Result<String>
}
