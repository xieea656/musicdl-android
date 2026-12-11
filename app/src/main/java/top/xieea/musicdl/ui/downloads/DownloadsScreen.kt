package top.xieea.musicdl.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import top.xieea.musicdl.R
import top.xieea.musicdl.core.model.DownloadStatus
import top.xieea.musicdl.core.model.DownloadTask
import top.xieea.musicdl.ui.common.ConfirmDialog
import top.xieea.musicdl.ui.common.CoverPlaceholder
import top.xieea.musicdl.ui.common.EmptyState
import top.xieea.musicdl.ui.common.ListSectionHeader
import top.xieea.musicdl.ui.common.LoadingBox
import top.xieea.musicdl.ui.common.StatusChip
import top.xieea.musicdl.ui.common.UiFormat
import top.xieea.musicdl.ui.common.downloadGroupLabelRes
import top.xieea.musicdl.ui.common.resolve
import java.util.Locale

/** Level-1 downloads page: grouped live task list with pause/resume/cancel/retry. */
@Composable
fun DownloadsScreen() {
    val viewModel: DownloadsViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var showClearFinished by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            snackbarHostState.showSnackbar(event.resolve(context))
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(stringResource(R.string.downloads_title)) },
                actions = {
                    if (state.hasFinished) {
                        IconButton(onClick = { showClearFinished = true }) {
                            Icon(
                                imageVector = Icons.Filled.ClearAll,
                                contentDescription = stringResource(R.string.action_clear_finished),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )

            when {
                state.loading -> LoadingBox(text = stringResource(R.string.loading))
                state.sections.isEmpty() -> EmptyState(
                    icon = Icons.Filled.Download,
                    title = stringResource(R.string.downloads_empty),
                    hint = stringResource(R.string.downloads_empty_hint),
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.sections.forEach { section ->
                        item(key = "download-group-${section.group.name}") {
                            ListSectionHeader(
                                title = stringResource(downloadGroupLabelRes(section.group)),
                                trailing = stringResource(
                                    R.string.downloads_tasks_count,
                                    section.tasks.size,
                                ),
                            )
                        }
                        items(section.tasks, key = { "download-task-${it.id}" }) { task ->
                            DownloadRow(
                                task = task,
                                onPause = { viewModel.pause(task.id) },
                                onResume = { viewModel.resume(task.id) },
                                onCancel = { viewModel.cancel(task.id) },
                                onRetry = { viewModel.retry(task.id) },
                            )
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp),
        )
    }

    if (showClearFinished) {
        ConfirmDialog(
            title = stringResource(R.string.action_clear_finished),
            text = stringResource(R.string.downloads_clear_finished_confirm),
            confirmLabel = stringResource(R.string.action_clear),
            dismissLabel = stringResource(R.string.action_cancel),
            destructive = true,
            onConfirm = {
                viewModel.clearFinished()
                showClearFinished = false
            },
            onDismiss = { showClearFinished = false },
        )
    }
}

@Composable
private fun DownloadRow(
    task: DownloadTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
) {
    val chinese = Locale.getDefault().language.startsWith("zh")
    val showProgress = task.status == DownloadStatus.QUEUED ||
        task.status == DownloadStatus.RUNNING ||
        task.status == DownloadStatus.PAUSED ||
        task.status == DownloadStatus.INTERRUPTED ||
        task.status == DownloadStatus.FAILED

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoverPlaceholder(size = 42.dp)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                ) {
                    Text(
                        text = task.title.ifBlank {
                            task.fileName.ifBlank { task.sourceId }
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildArtistLine(task),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                StatusChip(status = task.status)
            }

            if (showProgress) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { UiFormat.fraction(task.progressBytes, task.totalBytes) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (task.totalBytes > 0L) {
                            stringResource(
                                R.string.downloads_progress_bytes,
                                UiFormat.bytes(task.progressBytes),
                                UiFormat.bytes(task.totalBytes),
                            )
                        } else {
                            UiFormat.bytes(task.progressBytes)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (task.status == DownloadStatus.RUNNING && task.bytesPerSecond > 0L) {
                        Text(
                            text = stringResource(
                                R.string.downloads_speed,
                                UiFormat.bytes(task.bytesPerSecond),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else if (task.totalBytes > 0L) {
                        Text(
                            text = stringResource(
                                R.string.downloads_percent,
                                UiFormat.percent(task.progressBytes, task.totalBytes),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val meta = buildMeta(task)
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (task.status == DownloadStatus.COMPLETED) {
                val savedPath = task.targetDisplayPath.ifBlank { task.fileName }
                if (savedPath.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.downloads_completed_to, savedPath),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (task.status == DownloadStatus.INTERRUPTED || task.status == DownloadStatus.FAILED) {
                val errorText = UiFormat.localizedError(task, chinese)
                    .ifBlank { stringResource(R.string.downloads_unknown_error) }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.downloads_error, errorText),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val actions = buildActionList(task, onPause, onResume, onCancel, onRetry)
            if (actions.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    actions.forEach { action ->
                        IconButton(onClick = action.onClick, modifier = Modifier.size(40.dp)) {
                            Icon(
                                imageVector = action.icon,
                                contentDescription = stringResource(action.labelRes),
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class DownloadAction(
    val icon: ImageVector,
    val labelRes: Int,
    val onClick: () -> Unit,
)

private fun buildActionList(
    task: DownloadTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
): List<DownloadAction> = when (task.status) {
    DownloadStatus.QUEUED, DownloadStatus.RUNNING -> listOf(
        DownloadAction(Icons.Filled.Pause, R.string.action_pause, onPause),
        DownloadAction(Icons.Filled.Cancel, R.string.action_cancel, onCancel),
    )
    DownloadStatus.PAUSED -> listOf(
        DownloadAction(Icons.Filled.PlayArrow, R.string.action_resume, onResume),
        DownloadAction(Icons.Filled.Cancel, R.string.action_cancel, onCancel),
    )
    DownloadStatus.INTERRUPTED, DownloadStatus.FAILED -> listOf(
        DownloadAction(Icons.Filled.Refresh, R.string.action_retry, onRetry),
        DownloadAction(Icons.Filled.Cancel, R.string.action_cancel, onCancel),
    )
    DownloadStatus.COMPLETED, DownloadStatus.CANCELED -> emptyList()
}

@Composable
private fun buildArtistLine(task: DownloadTask): String {
    val artist = task.artist.ifBlank { stringResource(R.string.unknown_artist) }
    return if (task.album.isBlank()) artist else "$artist · ${task.album}"
}

private fun buildMeta(task: DownloadTask): String {
    val parts = mutableListOf<String>()
    if (task.ext.isNotBlank()) parts.add(task.ext.uppercase(Locale.US))
    if (task.qualityLabel.isNotBlank()) parts.add(task.qualityLabel)
    return parts.joinToString(" · ")
}
