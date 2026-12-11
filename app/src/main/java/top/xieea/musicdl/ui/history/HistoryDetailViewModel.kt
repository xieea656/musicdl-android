package top.xieea.musicdl.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import top.xieea.musicdl.R
import top.xieea.musicdl.core.ServiceLocator
import top.xieea.musicdl.core.model.SearchHit
import top.xieea.musicdl.core.model.SearchRecord
import top.xieea.musicdl.ui.common.UiEvent
import top.xieea.musicdl.ui.common.UiFormat

/** Level-2 page state: one saved search record and the songs it produced. */
data class HistoryDetailUiState(
    val record: SearchRecord? = null,
    val songs: List<SearchHit> = emptyList(),
    val loading: Boolean = true,
    val selected: Set<Int> = emptySet(),
) {
    val selectedCount: Int get() = selected.size
}

class HistoryDetailViewModel : ViewModel() {

    private val searchRepo get() = ServiceLocator.search
    private val downloadsRepo get() = ServiceLocator.downloads

    private val _state = MutableStateFlow(HistoryDetailUiState())
    val state: StateFlow<HistoryDetailUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private val recordIdFlow = MutableStateFlow(-1L)

    init {
        viewModelScope.launch {
            recordIdFlow
                .filter { it > 0L }
                .flatMapLatest { id ->
                    runCatching { searchRepo.songs(id) }.getOrElse { flowOf(emptyList()) }
                }
                .collect { recorded ->
                    _state.update { current ->
                        current.copy(
                            songs = recorded.map { song -> song.hit },
                            loading = false,
                            selected = current.selected
                                .filter { index -> index in recorded.indices }
                                .toSet(),
                        )
                    }
                }
        }
        viewModelScope.launch {
            recordIdFlow
                .filter { it > 0L }
                .flatMapLatest { id ->
                    flow { emit(runCatching { searchRepo.getRecord(id) }.getOrNull()) }
                }
                .collect { record ->
                    _state.update { it.copy(record = record) }
                }
        }
    }

    fun open(recordId: Long) {
        if (recordId <= 0L || recordId == recordIdFlow.value) return
        _state.update {
            it.copy(
                loading = true,
                songs = emptyList(),
                record = null,
                selected = emptySet(),
            )
        }
        recordIdFlow.value = recordId
    }

    fun setSelected(index: Int, selected: Boolean) {
        _state.update { current ->
            current.copy(selected = UiFormat.toggleSelection(current.selected, index, selected))
        }
    }

    fun selectAll() {
        _state.update { it.copy(selected = it.songs.indices.toSet()) }
    }

    fun clearSelection() {
        _state.update { it.copy(selected = emptySet()) }
    }

    fun download(hit: SearchHit) {
        viewModelScope.launch {
            runCatching { downloadsRepo.enqueue(hit) }.fold(
                onSuccess = {
                    _events.tryEmit(UiEvent.Message(R.string.toast_added_to_downloads))
                },
                onFailure = { error ->
                    _events.tryEmit(downloadFailure(error))
                },
            )
        }
    }

    fun downloadSelected() {
        val snapshot = _state.value
        if (snapshot.selected.isEmpty()) return
        val hits = snapshot.selected.sorted().mapNotNull { snapshot.songs.getOrNull(it) }
        if (hits.isEmpty()) return
        _state.update { it.copy(selected = emptySet()) }
        viewModelScope.launch {
            runCatching { downloadsRepo.enqueueAll(hits) }.fold(
                onSuccess = { count ->
                    _events.tryEmit(UiEvent.Message(R.string.toast_added_count, listOf<Any>(count)))
                },
                onFailure = { error ->
                    _events.tryEmit(downloadFailure(error))
                },
            )
        }
    }

    private fun downloadFailure(error: Throwable): UiEvent.Message =
        UiEvent.Message(
            R.string.toast_download_failed,
            listOf<Any>(error.message ?: error.toString()),
        )
}
