package top.xieea.musicdl.ui.common

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.xieea.musicdl.R
import top.xieea.musicdl.core.model.DownloadStatus
import top.xieea.musicdl.core.model.SourceIds

/** Gradient + music note placeholder: we intentionally do not load remote art. */
@Composable
fun CoverPlaceholder(
    size: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = 10.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.secondaryContainer,
                    )
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(size * 0.45f),
        )
    }
}

fun sourceNameRes(source: String): Int = when (source) {
    SourceIds.KUWO -> R.string.source_kuwo
    SourceIds.KUGOU -> R.string.source_kugou
    SourceIds.NETEASE -> R.string.source_netease
    SourceIds.QIANQIAN -> R.string.source_qianqian
    SourceIds.MIGU -> R.string.source_migu
    SourceIds.QQ -> R.string.source_qq
    else -> R.string.source_other
}

fun sourceDisplayName(context: Context, source: String): String =
    context.getString(sourceNameRes(source))

@Composable
fun SourceBadge(source: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = stringResource(sourceNameRes(source)),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

fun statusLabelRes(status: DownloadStatus): Int = when (status) {
    DownloadStatus.QUEUED -> R.string.downloads_status_queued
    DownloadStatus.RUNNING -> R.string.downloads_status_running
    DownloadStatus.PAUSED -> R.string.downloads_status_paused
    DownloadStatus.COMPLETED -> R.string.downloads_status_completed
    DownloadStatus.INTERRUPTED -> R.string.downloads_status_interrupted
    DownloadStatus.FAILED -> R.string.downloads_status_failed
    DownloadStatus.CANCELED -> R.string.downloads_status_canceled
}

fun downloadGroupLabelRes(group: DownloadGroup): Int = when (group) {
    DownloadGroup.ACTIVE -> R.string.downloads_status_running
    DownloadGroup.INTERRUPTED -> R.string.downloads_status_interrupted
    DownloadGroup.COMPLETED -> R.string.downloads_status_completed
    DownloadGroup.CANCELED -> R.string.downloads_status_canceled
}

@Composable
fun StatusChip(status: DownloadStatus, modifier: Modifier = Modifier) {
    val colorScheme = MaterialTheme.colorScheme
    val container = when (status) {
        DownloadStatus.QUEUED -> colorScheme.secondaryContainer
        DownloadStatus.RUNNING -> colorScheme.primaryContainer
        DownloadStatus.PAUSED -> colorScheme.surfaceVariant
        DownloadStatus.COMPLETED -> colorScheme.tertiaryContainer
        DownloadStatus.INTERRUPTED, DownloadStatus.FAILED -> colorScheme.errorContainer
        DownloadStatus.CANCELED -> colorScheme.surfaceVariant
    }
    val content = when (status) {
        DownloadStatus.QUEUED -> colorScheme.onSecondaryContainer
        DownloadStatus.RUNNING -> colorScheme.onPrimaryContainer
        DownloadStatus.PAUSED -> colorScheme.onSurfaceVariant
        DownloadStatus.COMPLETED -> colorScheme.onTertiaryContainer
        DownloadStatus.INTERRUPTED, DownloadStatus.FAILED -> colorScheme.onErrorContainer
        DownloadStatus.CANCELED -> colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = container,
        contentColor = content,
    ) {
        Text(
            text = stringResource(statusLabelRes(status)),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** Centered icon + title + optional hint, used as the empty state of every list. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(52.dp),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        if (hint != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            action()
        }
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier, text: String? = null) {
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(32.dp),
            strokeWidth = 3.dp,
            color = MaterialTheme.colorScheme.primary,
        )
        if (text != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    dismissLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmLabel,
                    color = if (destructive) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissLabel)
            }
        },
    )
}

@Composable
fun ListSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Small label/value line used by the settings and detail screens. */
@Composable
fun InfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1.4f),
            textAlign = TextAlign.End,
        )
    }
}
