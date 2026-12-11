package top.xieea.musicdl.core

import top.xieea.musicdl.core.contracts.DownloadRepositoryApi
import top.xieea.musicdl.core.contracts.SearchRepositoryApi
import top.xieea.musicdl.core.contracts.SettingsRepositoryApi
import top.xieea.musicdl.core.contracts.TargetStoreApi

/** Dependency container. Implementations are built in `data/DependencyGraph.kt`. */
data class AppContainer(
    val search: SearchRepositoryApi,
    val downloads: DownloadRepositoryApi,
    val settings: SettingsRepositoryApi,
    val targetStore: TargetStoreApi,
)

/**
 * Global, process-wide access point for the container.
 * Repositories are safe to use from any thread; they expose state as Flows.
 */
object ServiceLocator {
    @Volatile
    private var container: AppContainer? = null

    fun install(value: AppContainer) {
        container = value
    }

    fun container(): AppContainer =
        container ?: error("ServiceLocator not initialised (call MusicDlApp.onCreate first)")

    val search: SearchRepositoryApi get() = container().search
    val downloads: DownloadRepositoryApi get() = container().downloads
    val settings: SettingsRepositoryApi get() = container().settings
    val targetStore: TargetStoreApi get() = container().targetStore
}
