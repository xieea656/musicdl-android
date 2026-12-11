package top.xieea.musicdl.data

import top.xieea.musicdl.core.model.AppSettings
import top.xieea.musicdl.core.model.TargetMode

/**
 * Process-wide, thread-safe view of the current target folder.
 *
 * The settings repository writes here as soon as a change is persisted and
 * [DependencyGraph] mirrors the DataStore flow into it on start-up, so the
 * non-suspend [top.xieea.musicdl.core.contracts.TargetStoreApi.currentDisplayPath]
 * has a value without blocking on disk.
 */
class TargetConfig(initial: AppSettings = AppSettings()) {

    @Volatile
    var mode: TargetMode = initial.targetMode
        private set

    @Volatile
    var treeUri: String = initial.treeUri
        private set

    @Volatile
    var displayPath: String = initial.targetDisplayPath
        private set

    fun update(settings: AppSettings) {
        update(settings.targetMode, settings.treeUri, settings.targetDisplayPath)
    }

    fun update(mode: TargetMode, treeUri: String, displayPath: String) {
        this.mode = mode
        this.treeUri = treeUri
        this.displayPath = displayPath
    }

    data class Snapshot(
        val mode: TargetMode,
        val treeUri: String,
        val displayPath: String,
    )

    fun snapshot(): Snapshot = Snapshot(mode = mode, treeUri = treeUri, displayPath = displayPath)
}
