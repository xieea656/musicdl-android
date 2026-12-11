package top.xieea.musicdl.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import top.xieea.musicdl.R
import top.xieea.musicdl.core.model.SearchHit
import top.xieea.musicdl.core.model.SourceIds
import top.xieea.musicdl.ui.common.EmptyState
import top.xieea.musicdl.ui.common.ListSectionHeader
import top.xieea.musicdl.ui.common.LoadingBox
import top.xieea.musicdl.ui.common.SelectionActionBar
import top.xieea.musicdl.ui.common.SongRow
import top.xieea.musicdl.ui.common.resolve
import top.xieea.musicdl.ui.common.sourceNameRes

/**
 * Level-1 search page: keyword input, source chips, mixed results with
 * multi-select, and enqueue-only downloads (never navigates away).
 */
@Composable
fun SearchScreen() {
    val viewModel: SearchViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            snackbarHostState.showSnackbar(event.resolve(context))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_search)) },
                actions = {
                    if (state.hasSearched) {
                        IconButton(onClick = viewModel::clearResults) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.search_clear),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.keyword,
                    onValueChange = viewModel::onKeywordChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    leadingIcon = {
                        Icon(imageVector = Icons.Filled.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (state.keyword.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onKeywordChange("") }) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.action_clear),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(26.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            focusManager.clearFocus()
                            viewModel.search()
                        },
                    ),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        focusManager.clearFocus()
                        viewModel.search()
                    },
                    enabled = !state.isSearching && state.keyword.isNotBlank(),
                    modifier = Modifier.height(52.dp),
                ) {
                    if (state.isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(stringResource(R.string.search_button))
                    }
                }
            }

            if (state.availableSources.isEmpty()) {
                Text(
                    text = stringResource(R.string.search_no_source),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            } else {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.availableSources, key = { it }) { source ->
                        val checked = source in state.enabledSources
                        FilterChip(
                            selected = checked,
                            onClick = { viewModel.toggleSource(source) },
                            label = { Text(stringResource(sourceNameRes(source))) },
                            leadingIcon = if (checked) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    state.isSearching -> LoadingBox(text = stringResource(R.string.search_loading))
                    state.error != null -> EmptyState(
                        icon = Icons.Filled.Warning,
                        title = stringResource(R.string.search_error_title),
                        hint = state.error,
                        action = {
                            TextButton(onClick = viewModel::search) {
                                Text(stringResource(R.string.action_retry))
                            }
                        },
                    )
                    state.loadingResults -> LoadingBox(text = stringResource(R.string.search_loading))
                    !state.hasSearched -> EmptyState(
                        icon = Icons.Filled.Search,
                        title = stringResource(R.string.search_empty),
                    )
                    state.results.isEmpty() -> EmptyState(
                        icon = Icons.Filled.Search,
                        title = stringResource(R.string.search_no_results),
                    )
                    else -> SearchResultsList(
                        results = state.results,
                        selected = state.selected,
                        onSelectedChange = viewModel::setSelected,
                        onDownload = viewModel::download,
                    )
                }
            }

            if (state.selectedCount > 0) {
                SelectionActionBar(
                    selectedCount = state.selectedCount,
                    onDownloadSelected = viewModel::downloadSelected,
                    onClearSelection = viewModel::clearSelection,
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp),
        )
    }
}

@Composable
private fun SearchResultsList(
    results: List<SearchHit>,
    selected: Set<Int>,
    onSelectedChange: (Int, Boolean) -> Unit,
    onDownload: (SearchHit) -> Unit,
) {
    // Mixed results are displayed grouped by source, in the canonical source order.
    val sections = remember(results) {
        val indexed = results.mapIndexed { index, hit -> index to hit }
        val grouped = indexed.groupBy { pair -> pair.second.source }
        val orderedSources = SourceIds.ALL.filter { grouped.containsKey(it) } +
            grouped.keys.filter { it !in SourceIds.ALL }
        orderedSources.map { source -> source to grouped.getValue(source) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
    ) {
        item(key = "results-header") {
            Text(
                text = stringResource(R.string.search_results_count, results.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )
        }
        sections.forEach { (source, rows) ->
            item(key = "source-header-$source") {
                ListSectionHeader(
                    title = stringResource(sourceNameRes(source)),
                    trailing = stringResource(R.string.history_songs_count, rows.size),
                )
            }
            itemsIndexed(
                items = rows,
                key = { index, pair -> "song-${pair.first}-$index" },
            ) { _, pair ->
                val globalIndex = pair.first
                val hit = pair.second
                SongRow(
                    hit = hit,
                    checked = globalIndex in selected,
                    onCheckedChange = { checked -> onSelectedChange(globalIndex, checked) },
                    onDownload = { onDownload(hit) },
                )
            }
        }
    }
}
