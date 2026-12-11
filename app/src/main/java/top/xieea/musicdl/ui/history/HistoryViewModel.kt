package top.xieea.musicdl.ui.history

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
import top.xieea.musicdl.core.model.SearchRecord
import top.xieea.musicdl.ui.common.UiEvent

data class HistoryUiState(
    val records: List<SearchRecord> = emptyList(),
    val loading: Boolean = true,
)

class HistoryViewModel : ViewModel() {

    private val searchRepo get() = ServiceLocator.search

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val state: StateFlow<HistoryUiState> = runCatching { searchRepo.history }
        .getOrElse { flowOf(emptyList()) }
        .map { records ->
            HistoryUiState(
                records = records.sortedByDescending { it.createdAt },
                loading = false,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())

    fun deleteRecord(recordId: Long) {
        viewModelScope.launch {
            runCatching { searchRepo.deleteRecord(recordId) }.onFailure { error ->
                _events.tryEmit(operationFailed(error))
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            runCatching { searchRepo.clearHistory() }.onFailure { error ->
                _events.tryEmit(operationFailed(error))
            }
        }
    }

    private fun operationFailed(error: Throwable): UiEvent.Message =
        UiEvent.Message(
            R.string.toast_operation_failed,
            listOf<Any>(error.message ?: error.toString()),
        )
}
