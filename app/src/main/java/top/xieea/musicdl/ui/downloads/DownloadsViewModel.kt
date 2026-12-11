package top.xieea.musicdl.ui.downloads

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
import top.xieea.musicdl.ui.common.DownloadSection
import top.xieea.musicdl.ui.common.UiEvent
import top.xieea.musicdl.ui.common.buildDownloadSections

data class DownloadsUiState(
    val sections: List<DownloadSection> = emptyList(),
    val taskCount: Int = 0,
    val hasFinished: Boolean = false,
    val loading: Boolean = true,
)

class DownloadsViewModel : ViewModel() {

    private val downloadRepo get() = ServiceLocator.downloads

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val state: StateFlow<DownloadsUiState> = runCatching { downloadRepo.tasks }
        .getOrElse { flowOf(emptyList()) }
        .map { tasks ->
            DownloadsUiState(
                sections = buildDownloadSections(tasks),
                taskCount = tasks.size,
                hasFinished = tasks.any { it.status.isTerminal },
                loading = false,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadsUiState())

    fun pause(taskId: Long) = runAction { downloadRepo.pause(taskId) }

    fun resume(taskId: Long) = runAction { downloadRepo.resume(taskId) }

    fun cancel(taskId: Long) = runAction { downloadRepo.cancel(taskId) }

    fun retry(taskId: Long) = runAction { downloadRepo.retry(taskId) }

    fun clearFinished() = runAction { downloadRepo.clearFinished() }

    private fun runAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure { error ->
                _events.tryEmit(
                    UiEvent.Message(
                        R.string.toast_operation_failed,
                        listOf<Any>(error.message ?: error.toString()),
                    )
                )
            }
        }
    }
}
