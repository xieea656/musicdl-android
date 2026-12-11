package top.xieea.musicdl.data

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import top.xieea.musicdl.core.AppContainer
import top.xieea.musicdl.data.db.MusicDlDatabase
import top.xieea.musicdl.data.repo.DefaultSearchRepository
import top.xieea.musicdl.data.repo.DefaultSettingsRepository
import top.xieea.musicdl.download.DownloadEngine
import top.xieea.musicdl.log.BilingualLog
import top.xieea.musicdl.log.LogEvent
import top.xieea.musicdl.storage.DefaultTargetStore

/**
 * Single wiring point for the data layer: builds the Room database, the
 * DataStore settings repository, the target-file store and the download
 * engine, and returns them as the app-wide [AppContainer].
 *
 * Called once from `MusicDlApp.onCreate`; the returned container is installed
 * into [top.xieea.musicdl.core.ServiceLocator] by the application class.
 */
object DependencyGraph {

    fun build(application: Application): AppContainer {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val database = MusicDlDatabase.build(application)

        val targetConfig = TargetConfig()
        val targetStore = DefaultTargetStore(application, targetConfig)
        val settings = DefaultSettingsRepository(application, targetConfig)
        val search = DefaultSearchRepository(database, settings)
        val downloads = DownloadEngine(
            context = application,
            dao = database.downloadDao(),
            settings = settings,
            targetStore = targetStore,
            scope = scope,
        )

        // Mirror the DataStore flow into the non-suspend target config used by
        // DefaultTargetStore.currentDisplayPath() and the download engine.
        scope.launch {
            try {
                settings.settings.collect { value -> targetConfig.update(value) }
            } catch (error: Exception) {
                BilingualLog.exception(
                    LogEvent.APP_CRASH,
                    error,
                    "thread" to "target-config",
                    "error" to (error.message ?: error.javaClass.simpleName),
                )
            }
        }

        return AppContainer(
            search = search,
            downloads = downloads,
            settings = settings,
            targetStore = targetStore,
        )
    }
}
