package top.xieea.musicdl.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import top.xieea.musicdl.R
import top.xieea.musicdl.core.ServiceLocator
import top.xieea.musicdl.core.model.AppSettings
import top.xieea.musicdl.core.model.LogLevel
import top.xieea.musicdl.core.model.SourceIds
import top.xieea.musicdl.log.BilingualLog
import top.xieea.musicdl.ui.common.UiEvent

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val loading: Boolean = true,
)

class SettingsViewModel : ViewModel() {

    private val settingsRepo get() = ServiceLocator.settings
    private val targetStore get() = ServiceLocator.targetStore

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val state: StateFlow<SettingsUiState> = runCatching { settingsRepo.settings }
        .getOrElse { flowOf(AppSettings()) }
        .map { SettingsUiState(settings = it, loading = false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /** Best effort display path for the current target folder. */
    fun currentDisplayPath(): String {
        val configured = state.value.settings.targetDisplayPath
        if (configured.isNotBlank()) return configured
        return runCatching { targetStore.currentDisplayPath() }.getOrDefault("")
    }

    fun setTargetTree(uri: String, displayPath: String) {
        viewModelScope.launch {
            runCatching { settingsRepo.setTargetTree(uri, displayPath) }
                .onSuccess { _events.tryEmit(UiEvent.Message(R.string.toast_folder_changed)) }
                .onFailure { _events.tryEmit(failure(it)) }
        }
    }

    fun resetTargetToDefault() {
        viewModelScope.launch {
            runCatching { settingsRepo.resetTargetToDefault() }
                .onSuccess { _events.tryEmit(UiEvent.Message(R.string.toast_target_reset)) }
                .onFailure { _events.tryEmit(failure(it)) }
        }
    }

    fun setSourceEnabled(source: String, enabled: Boolean) {
        viewModelScope.launch {
            runCatching {
                val current = settingsRepo.snapshot().sources
                val target = if (enabled) {
                    (current + source).toSet()
                } else {
                    current.toSet() - source
                }
                val ordered = SourceIds.ALL.filter { it in target } +
                    target.filter { it !in SourceIds.ALL }
                settingsRepo.setSources(ordered)
            }.onFailure { _events.tryEmit(failure(it)) }
        }
    }

    fun setPreferLossless(value: Boolean) = runSetting { settingsRepo.setPreferLossless(value) }

    fun setWriteLrc(value: Boolean) = runSetting { settingsRepo.setWriteLrc(value) }

    fun setEmbedCover(value: Boolean) = runSetting { settingsRepo.setEmbedCover(value) }

    fun setEmbedLyrics(value: Boolean) = runSetting { settingsRepo.setEmbedLyrics(value) }

    fun setLogLevel(level: LogLevel) = runSetting { settingsRepo.setLogLevel(level) }

    fun setSearchLimitPerSource(value: Int) =
        runSetting { settingsRepo.setSearchLimitPerSource(value) }

    fun setMaxConcurrentDownloads(value: Int) =
        runSetting { settingsRepo.setMaxConcurrentDownloads(value) }

    fun exportLogs() {
        viewModelScope.launch {
            val files = runCatching { BilingualLog.listLogFiles() }.getOrDefault(emptyList())
            val outcome = runCatching { targetStore.exportLogs(files) }
            outcome.fold(
                onSuccess = { result ->
                    result.fold(
                        onSuccess = { path ->
                            _events.tryEmit(UiEvent.Message(R.string.toast_logs_exported, listOf<Any>(path)))
                        },
                        onFailure = { error ->
                            _events.tryEmit(
                                UiEvent.Message(
                                    R.string.toast_export_failed,
                                    listOf<Any>(error.message ?: error.toString()),
                                )
                            )
                        },
                    )
                },
                onFailure = { error ->
                    _events.tryEmit(
                        UiEvent.Message(
                            R.string.toast_export_failed,
                            listOf<Any>(error.message ?: error.toString()),
                        )
                    )
                },
            )
        }
    }

    fun logFileCount(): Int = runCatching { BilingualLog.listLogFiles().size }.getOrDefault(0)

    private fun runSetting(block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure { _events.tryEmit(failure(it)) }
        }
    }

    private fun failure(error: Throwable): UiEvent.Message =
        UiEvent.Message(
            R.string.toast_operation_failed,
            listOf<Any>(error.message ?: error.toString()),
        )
}
