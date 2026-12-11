package top.xieea.musicdl.ui.history

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import top.xieea.musicdl.R
import top.xieea.musicdl.ui.common.EmptyState
import top.xieea.musicdl.ui.common.LoadingBox
import top.xieea.musicdl.ui.common.SelectionActionBar
import top.xieea.musicdl.ui.common.SongRow
import top.xieea.musicdl.ui.common.UiFormat
import top.xieea.musicdl.ui.common.resolve
import top.xieea.musicdl.ui.common.sourceDisplayName

/**
 * Level-2 page (route `history/{recordId}`): the songs saved with one search
 * record, with multi-select download. Downloads only enqueue.
 */
@Composable
fun HistoryDetailScreen(recordId: Long, onBack: () -> Unit) {
    val viewModel: HistoryDetailViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(recordId) {
        viewModel.open(recordId)
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            snackbarHostState.showSnackbar(event.resolve(context))
        }
    }

    val record = state.record
    val sourcesText = remember(record?.sources) {
        val sources = record?.sources.orEmpty()
        if (sources.isEmpty()) {
            ""
        } else {
            sources.joinToString(", ") { source -> sourceDisplayName(context, source) }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
        ) {
            TopAppBar(
                title = {
                    Text(
                        text = record?.keyword?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.history_detail_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                actions = {
                    if (state.songs.isNotEmpty()) {
                        TextButton(onClick = viewModel::selectAll) {
                            Text(stringResource(R.string.action_select_all))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )

            when {
                state.loading -> LoadingBox(text = stringResource(R.string.history_loading))
                state.songs.isEmpty() -> EmptyState(
                    icon = Icons.Filled.MusicNote,
                    title = stringResource(R.string.history_detail_empty),
                )
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        item(key = "detail-header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.history_songs_count,
                                        state.songs.size,
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                if (record != null) {
                                    Text(
                                        text = UiFormat.timestamp(record.createdAt),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (sourcesText.isNotBlank()) {
                                Text(
                                    text = stringResource(R.string.history_sources_label, sourcesText),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                        itemsIndexed(
                            items = state.songs,
                            key = { index, hit -> "detail-${hit.source}-$index" },
                        ) { index, hit ->
                            SongRow(
                                hit = hit,
                                checked = index in state.selected,
                                onCheckedChange = { checked -> viewModel.setSelected(index, checked) },
                                onDownload = { viewModel.download(hit) },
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
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
        )
    }
}
