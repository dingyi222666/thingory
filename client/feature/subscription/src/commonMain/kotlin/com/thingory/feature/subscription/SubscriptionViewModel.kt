package com.thingory.feature.subscription

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.RecognizedSubscriptionDraft
import com.thingory.shared.domain.Subscription
import com.thingory.shared.repository.EntityAiService
import com.thingory.shared.repository.LocalImageStorage
import com.thingory.shared.repository.SubscriptionRepository
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 订阅列表 UI 状态（列表 + 派生的月均/年化成本合计）。 */
data class SubscriptionUiState(
    val loading: Boolean = true,
    /** 下次扣费日升序（未记录排最后）。 */
    val subscriptions: List<Subscription> = emptyList(),
) {
    /** 月均支出合计，按币种分组（分）；多月周期按 cycleMonths 折算。 */
    val monthlyTotals: List<Pair<String, Long>>
        get() = subscriptions
            .groupBy { it.currency }
            .map { (currency, subs) ->
                currency to subs.sumOf { sub -> sub.priceMinor / sub.cycleMonths.coerceAtLeast(1) }
            }
            .sortedWith(compareBy<Pair<String, Long>> { it.first != "CNY" }.thenBy { it.first })

    /** 年化预估合计，按币种分组（分）；保留高精度先乘 12 再除周期月数。 */
    val annualTotals: List<Pair<String, Long>>
        get() = subscriptions
            .groupBy { it.currency }
            .map { (currency, subs) ->
                currency to subs.sumOf { sub -> sub.priceMinor * 12L / sub.cycleMonths.coerceAtLeast(1) }
            }
            .sortedWith(compareBy<Pair<String, Long>> { it.first != "CNY" }.thenBy { it.first })
}

/**
 * 订阅管理 ViewModel（Room 本地数据；server 契约暂无订阅实体，不参与同步）。
 */
class SubscriptionViewModel(
    private val subscriptionRepository: SubscriptionRepository,
    private val entityAiService: EntityAiService,
    private val localImageStorage: LocalImageStorage,
) : ViewModel() {

    val uiState: StateFlow<SubscriptionUiState> = subscriptionRepository.observeSubscriptions()
        .map { SubscriptionUiState(loading = false, subscriptions = it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SubscriptionUiState(loading = true),
        )

    /** 新增/编辑保存（updatedAt 由仓库层回填为本地 now）。 */
    fun save(subscription: Subscription) {
        viewModelScope.launch { subscriptionRepository.upsert(subscription) }
    }

    /** 软删（墓碑，与物品同口径）。 */
    fun delete(uuid: String) {
        viewModelScope.launch { subscriptionRepository.softDelete(uuid, at = nowMs()) }
    }

    suspend fun saveLocalImage(bytes: ByteArray): Result<String> =
        localImageStorage.saveImage(bytes)

    suspend fun searchCoverCandidates(query: String): Result<List<ProductImageCandidate>> =
        entityAiService.searchCoverCandidates(query = query, limit = 9)

    suspend fun downloadCoverToLocal(imageUrl: String): Result<String> =
        entityAiService.downloadCoverToLocal(imageUrl)

    suspend fun recognizeFromImage(bytes: ByteArray): Result<List<RecognizedSubscriptionDraft>> =
        entityAiService.recognizeSubscriptionFromImage(imageBytes = bytes)

    @OptIn(ExperimentalUuidApi::class)
    fun importRecognizedDrafts(drafts: List<RecognizedSubscriptionDraft>) {
        if (drafts.isEmpty()) return
        val now = nowMs()
        viewModelScope.launch {
            for (draft in drafts) {
                val cleanName = draft.name.trim()
                if (cleanName.isEmpty()) continue
                subscriptionRepository.upsert(
                    Subscription(
                        uuid = Uuid.random().toString(),
                        name = cleanName,
                        priceMinor = (draft.priceMinor ?: 0L).coerceAtLeast(0L),
                        currency = draft.currency.trim().ifEmpty { "CNY" },
                        cycleMonths = draft.cycleMonths.coerceAtLeast(1),
                        nextChargeAt = draft.nextChargeAt,
                        notes = draft.notes?.trim()?.takeIf { it.isNotEmpty() },
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            }
        }
    }

    companion object {
        private const val MS_PER_DAY: Long = 86_400_000L

        /** 下次扣费日按真实自然月推进一个周期（未设日期时以今天为基准推进）。 */
        fun advanceCycle(subscription: Subscription): Subscription {
            val base = subscription.nextChargeAt ?: nowMs()
            val months = subscription.cycleMonths.coerceAtLeast(1)
            return subscription.copy(
                nextChargeAt = addCalendarMonths(base, months),
            )
        }

        internal fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

        private fun addCalendarMonths(epochMs: Long, monthsToAdd: Int): Long {
            val days = epochMs.floorDiv(MS_PER_DAY)
            val timeOfDayMs = epochMs - days * MS_PER_DAY

            var z = days + 719_468L
            val era = z.floorDiv(146_097L)
            z -= era * 146_097L
            val yoe = (z - z.floorDiv(1_460L) + z.floorDiv(36_524L) - z.floorDiv(146_096L)).floorDiv(365L)
            val y = yoe + era * 400L
            val doy = z - (365L * yoe + yoe.floorDiv(4L) - yoe.floorDiv(100L))
            val mp = (5L * doy + 2L).floorDiv(153L)
            val day = (doy - (153L * mp + 2L).floorDiv(5L) + 1L).toInt()
            val month = (if (mp < 10L) mp + 3L else mp - 9L).toInt()
            val year = if (month <= 2) y + 1L else y

            val totalMonths = year * 12L + (month - 1) + monthsToAdd
            val targetYear = totalMonths.floorDiv(12L)
            val targetMonth = (totalMonths - targetYear * 12L).toInt() + 1
            val targetDay = day.coerceAtMost(daysInMonth(targetYear, targetMonth))

            val targetDays = daysFromCivil(targetYear, targetMonth, targetDay)
            return targetDays * MS_PER_DAY + timeOfDayMs
        }

        private fun daysInMonth(year: Long, month: Int): Int = when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if ((year % 4L == 0L && year % 100L != 0L) || year % 400L == 0L) 29 else 28
            else -> 30
        }

        private fun daysFromCivil(year: Long, month: Int, day: Int): Long {
            val adjY = if (month <= 2) year - 1L else year
            val era = adjY.floorDiv(400L)
            val yoe = adjY - era * 400L
            val mp = if (month > 2) month - 3 else month + 9
            val doy = (153L * mp + 2L) / 5L + day - 1L
            val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
            return era * 146_097L + doe - 719_468L
        }
    }
}
