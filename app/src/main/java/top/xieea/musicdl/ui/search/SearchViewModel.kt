package top.xieea.musicdl.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import top.xieea.musicdl.R
import top.xieea.musicdl.core.ServiceLocator
import top.xieea.musicdl.core.model.SearchHit
import top.xieea.musicdl.core.model.SearchRecord
import top.xieea.musicdl.core.model.SourceIds
import top.xieea.musicdl.ui.common.UiEvent
import top.xieea.musicdl.ui.common.UiFormat

/** Everything the search screen renders. Selection is stored as indices into [results]. */
data class SearchUiState(
    val keyword: String = "",
    /** Sources enabled in Settings; only these can be searched. */
    val availableSources: List<String> = SourceIds.DEFAULT_ENABLED,
    /** Sources selected for the next search (subset of [availableSources]). */
    val enabledSources: Set<String> = SourceIds.DEFAULT_ENABLED.toSet(),
    val isSearching: Boolean = false,
    val loadingResults: Boolean = false,
    val recordId: Long = -1L,
    val results: List<SearchHit> = emptyList(),
    val selected: Set<Int> = emptySet(),
    val error: String? = null,
    val limitPerSource: Int = 10,
) {
    val selectedCount: Int get() = selected.size

    val hasSearched: Boolean get() = recordId > 0L || results.isNotEmpty() || error != null
}

class SearchViewModel : ViewModel() {

    private val searchRepo get() = ServiceLocator.search
    private val settingsRepo get() = ServiceLocator.settings
    private val downloadsRepo get() = ServiceLocator.downloads

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    /** Currently displayed record; null keeps the results list in sync as empty. */
    private val recordIdFlow = MutableStateFlow<Long?>(null)

    init {
        // Keep the local source selection and per-source limit in sync with settings.
        viewModelScope.launch {
            val settingsFlow = runCatching { settingsRepo.settings }.getOrNull() ?: return@launch
            settingsFlow.collect { settings ->
                val ordered = orderedSources(settings.sources)
                _state.update { current ->
                    val changed = current.availableSources != ordered
                    current.copy(
                        availableSources = ordered,
                        // Reset the per-session selection when Settings changes.
                        enabledSources = if (changed) {
                            ordered.toSet()
                        } else {
                            current.enabledSources.filter { it in ordered }.toSet()
                        },
                        limitPerSource = settings.searchLimitPerSource,
                    )
                }
            }
        }
        // The repository persists a record; the actual hits are replayed from it.
        viewModelScope.launch {
            recordIdFlow
                .flatMapLatest { id ->
                    if (id == null || id <= 0L) {
                        flowOf(emptyList())
                    } else {
                        runCatching { searchRepo.songs(id) }.getOrElse { flowOf(emptyList()) }
                    }
                }
                .collect { recorded ->
                    _state.update {
                        it.copy(
                            results = recorded.map { song -> song.hit },
                            loadingResults = false,
                        )
                    }
                }
        }
    }

    fun onKeywordChange(value: String) {
        _state.update { it.copy(keyword = value) }
    }

    /** Toggles one source for this search session (the saved setting stays untouched). */
    fun toggleSource(source: String) {
        _state.update { current ->
            val enabled = if (source in current.enabledSources) {
                current.enabledSources - source
            } else {
                current.enabledSources + source
            }
            current.copy(enabledSources = enabled)
        }
    }

    fun setSelected(index: Int, selected: Boolean) {
        _state.update { current ->
            current.copy(selected = UiFormat.toggleSelection(current.selected, index, selected))
        }
    }

    fun selectAll() {
        _state.update { it.copy(selected = it.results.indices.toSet()) }
    }

    fun clearSelection() {
        _state.update { it.copy(selected = emptySet()) }
    }

    fun clearResults() {
        recordIdFlow.value = null
        _state.update {
            it.copy(
                results = emptyList(),
                recordId = -1L,
                selected = emptySet(),
                error = null,
                loadingResults = false,
            )
        }
    }

    fun search() {
        val snapshot = _state.value
        val keyword = snapshot.keyword.trim()
        if (keyword.isEmpty() || snapshot.isSearching) return

        val sources = SourceIds.ALL.filter { it in snapshot.enabledSources } +
            snapshot.enabledSources.filter { it !in SourceIds.ALL }
        if (sources.isEmpty()) {
            _events.tryEmit(UiEvent.Message(R.string.toast_select_source))
            return
        }

        recordIdFlow.value = null
        _state.update {
            it.copy(
                keyword = keyword,
                isSearching = true,
                loadingResults = false,
                recordId = -1L,
                results = emptyList(),
                selected = emptySet(),
                error = null,
            )
        }

        viewModelScope.launch {
            val result: Result<SearchRecord> = runCatching {
                searchRepo.search(keyword, sources, snapshot.limitPerSource)
            }.getOrElse { Result.failure(it) }

            result.fold(
                onSuccess = { record ->
                    _state.update {
                        it.copy(
                            isSearching = false,
                            recordId = record.id,
                            loadingResults = true,
                        )
                    }
                    recordIdFlow.value = record.id
                },
                onFailure = { error ->
                    val message = error.message?.takeIf { it.isNotBlank() } ?: error.toString()
                    _state.update { it.copy(isSearching = false, error = message) }
                    val pythonMissing = isPythonNotReady(error)
                    _events.tryEmit(
                        if (pythonMissing) {
                            UiEvent.Message(R.string.toast_python_not_ready)
                        } else {
                            UiEvent.Message(R.string.toast_search_failed, listOf<Any>(message))
                        }
                    )
                },
            )
        }
    }

    /** Enqueues a single hit. Never navigates: browsing stays where it is. */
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
        val hits = snapshot.selected.sorted().mapNotNull { snapshot.results.getOrNull(it) }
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

    private fun orderedSources(sources: List<String>): List<String> {
        val unique = sources.toSet()
        return SourceIds.ALL.filter { it in unique } + unique.filter { it !in SourceIds.ALL }
    }

    private fun isPythonNotReady(error: Throwable): Boolean {
        if (error is UnsupportedOperationException) return true
        val message = error.message?.lowercase() ?: return false
        return "python" in message || "engine" in message || "not ready" in message
    }
}
