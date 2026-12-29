package com.thingory.app.di

import com.thingory.core.database.AppDatabase
import com.thingory.core.database.RoomEventRepository
import com.thingory.core.database.RoomItemRepository
import com.thingory.core.database.RoomStockRepository
import com.thingory.core.database.RoomSubscriptionRepository
import com.thingory.core.database.RoomTaxonomyRepository
import com.thingory.core.database.RoomWishRepository
import com.thingory.core.database.appDatabaseBuilder
import com.thingory.core.network.GitHubReleaseUpdateChecker
import com.thingory.core.network.httpClientProvider
import com.thingory.core.network.koog.KoogEntityAiService
import com.thingory.core.network.koog.KoogLlmGateway
import com.thingory.core.network.koog.ThingoryIntakeAgent
import com.thingory.core.network.koog.ThingoryOrganizerAgent
import com.thingory.core.network.search.PageImageExtractor
import com.thingory.core.network.search.WebSearchClient
import com.thingory.core.sync.DataStoreAppearanceRepository
import com.thingory.core.sync.DataStoreLlmConfigRepository
import com.thingory.core.sync.DataStoreOrganizeSnapshotStore
import com.thingory.core.sync.DataStoreWebSearchConfigRepository
import com.thingory.core.sync.LocalJsonDataTransfer
import com.thingory.core.sync.createLocalImageProcessor
import com.thingory.core.sync.createLocalImageStorage
import com.thingory.core.sync.createSessionDataStore
import com.thingory.feature.capture.CaptureViewModel
import com.thingory.feature.detail.DetailViewModel
import com.thingory.feature.settings.SettingsViewModel
import com.thingory.feature.stats.StatsViewModel
import com.thingory.feature.stock.StockViewModel
import com.thingory.feature.subscription.SubscriptionViewModel
import com.thingory.feature.wall.WallViewModel
import com.thingory.feature.wishlist.WishlistViewModel
import com.thingory.shared.repository.AppUpdateChecker
import com.thingory.shared.repository.AppearanceRepository
import com.thingory.shared.repository.EntityAiService
import com.thingory.shared.repository.ItemEventRepository
import com.thingory.shared.repository.ItemRepository
import com.thingory.shared.repository.LlmConfigRepository
import com.thingory.shared.repository.LlmConnectionTester
import com.thingory.shared.repository.LlmModelFetcher
import com.thingory.shared.repository.LocalDataTransfer
import com.thingory.shared.repository.LocalImageProcessor
import com.thingory.shared.repository.LocalImageStorage
import com.thingory.shared.repository.OrganizeSnapshotStore
import com.thingory.shared.repository.StockRepository
import com.thingory.shared.repository.SubscriptionRepository
import com.thingory.shared.repository.TaxonomyRepository
import com.thingory.shared.repository.WebSearchConfigRepository
import com.thingory.shared.repository.WebSearchTester
import com.thingory.shared.repository.WishRepository
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Koin 装配（纯本地架构）。
 *
 * 启动方式（双平台）：
 * - Android：ThingoryApplication.onCreate 里 startKoin { modules(appModules + coilImageLoaderModule) }
 *   （coilImageLoaderModule 在 :androidApp，coil-network-okhttp 为 Android 工件，commonMain 无法提供）。
 *   koin-compose 4.2.2 的 KoinApplication 组合入口对「已启动」的全局上下文是复用而非重启，
 *   故与 App.kt 的 KoinApplication { ... } 不冲突。
 * - iOS：由组合根（App.kt 的 KoinApplication）以 modules(appModules) 启动。
 */
val databaseModule: Module = module {
    single {
        appDatabaseBuilder()
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
            )
            .fallbackToDestructiveMigration(true)
            .build()
    }
    single { get<AppDatabase>().itemDao() }
    single { get<AppDatabase>().itemEventDao() }
    single { get<AppDatabase>().categoryDao() }
    single { get<AppDatabase>().subscriptionDao() }
    single { get<AppDatabase>().stockDao() }
    single { get<AppDatabase>().wishDao() }
    single<ItemRepository> { RoomItemRepository(get()) }
    single<ItemEventRepository> { RoomEventRepository(get()) }
    single<TaxonomyRepository> { RoomTaxonomyRepository(categoryDao = get(), itemDao = get()) }
    single<SubscriptionRepository> { RoomSubscriptionRepository(get()) }
    single<StockRepository> { RoomStockRepository(get()) }
    single<WishRepository> { RoomWishRepository(get()) }
}

val preferencesModule: Module = module {
    single { createSessionDataStore() }
    single<LlmConfigRepository> { DataStoreLlmConfigRepository(get()) }
    single<WebSearchConfigRepository> { DataStoreWebSearchConfigRepository(get()) }
    single<AppearanceRepository> { DataStoreAppearanceRepository(get()) }
    single<OrganizeSnapshotStore> { DataStoreOrganizeSnapshotStore(get()) }
    single<LocalDataTransfer> {
        LocalJsonDataTransfer(
            itemDao = get(),
            itemEventDao = get(),
            categoryDao = get(),
            subscriptionDao = get(),
            stockDao = get(),
            wishDao = get(),
        )
    }
    single<LocalImageStorage> { createLocalImageStorage() }
    single<LocalImageProcessor> { createLocalImageProcessor() }
}

val networkModule: Module = module {
    single {
        httpClientProvider().create {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
            // 多模态大模型识图与 Agent 联网工具链耗时较长，预留 180s 超时上限
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = 180_000
                socketTimeoutMillis = 180_000
            }
        }
    }
    single { KoogLlmGateway(get()) }
    single<LlmConnectionTester> { get<KoogLlmGateway>() }
    single<LlmModelFetcher> { get<KoogLlmGateway>() }
    single { WebSearchClient(get(), get()) }
    single<WebSearchTester> { get<WebSearchClient>() }
    single { PageImageExtractor(get(), get()) }
    single { ThingoryIntakeAgent(get(), get(), get()) }
    single { ThingoryOrganizerAgent(get(), get()) }
    single<EntityAiService> {
        KoogEntityAiService(
            httpClient = get(),
            llmConfigRepository = get(),
            webSearchConfigRepository = get(),
            webSearchClient = get(),
            pageImageExtractor = get(),
            localImageStorage = get(),
        )
    }
    single<AppUpdateChecker> { GitHubReleaseUpdateChecker(get()) }
}

val viewModelModule: Module = module {
    factory {
        WallViewModel(
            itemRepository = get(),
            eventRepository = get(),
            taxonomyRepository = get(),
            agentTaskManager = get(),
        )
    }
    factory {
        CaptureViewModel(
            itemRepository = get(),
            taxonomyRepository = get(),
            localImageStorage = get(),
            agentTaskManager = get(),
        )
    }
    factory {
        DetailViewModel(
            itemRepository = get(),
            eventRepository = get(),
            taxonomyRepository = get(),
            localImageStorage = get(),
            localImageProcessor = get(),
            agentTaskManager = get(),
        )
    }
    factory {
        SettingsViewModel(
            llmConfigRepository = get(),
            llmConnectionTester = get(),
            llmModelFetcher = get(),
            webSearchConfigRepository = get(),
            webSearchTester = get(),
            appearanceRepository = get(),
            localDataTransfer = get(),
            appUpdateChecker = get(),
        )
    }
    factory {
        SubscriptionViewModel(
            subscriptionRepository = get(),
            entityAiService = get(),
            localImageStorage = get(),
        )
    }
    factory {
        StockViewModel(
            stockRepository = get(),
            entityAiService = get(),
            localImageStorage = get(),
        )
    }
    factory {
        WishlistViewModel(
            wishRepository = get(),
            entityAiService = get(),
            localImageStorage = get(),
        )
    }
    factory {
        StatsViewModel(
            itemRepository = get(),
            eventRepository = get(),
            subscriptionRepository = get(),
            taxonomyRepository = get(),
        )
    }
}

/** 组合根汇总：App.kt 用 modules(appModules)（Android 侧 ThingoryApplication 额外并 coilImageLoaderModule）。 */
val appModules: List<Module> = listOf(
    databaseModule,
    preferencesModule,
    networkModule,
    aiIntakeModule,
    viewModelModule,
)
