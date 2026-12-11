package top.xieea.musicdl.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import top.xieea.musicdl.BuildConfig
import top.xieea.musicdl.R
import top.xieea.musicdl.core.model.LogLevel
import top.xieea.musicdl.core.model.SourceIds
import top.xieea.musicdl.log.BilingualLog
import top.xieea.musicdl.ui.common.ConfirmDialog
import top.xieea.musicdl.ui.common.resolve
import top.xieea.musicdl.ui.common.sourceNameRes

private const val LICENSE_URL = "https://polyformproject.org/licenses/noncommercial/1.0.0/"
private const val REPO_URL = "https://github.com/xieea656/musicdl-android"

/** Level-1 settings page. */
@Composable
fun SettingsScreen() {
    val viewModel: SettingsViewModel = viewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings = state.settings
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var showResetTarget by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            snackbarHostState.showSnackbar(event.resolve(context))
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            viewModel.setTargetTree(uri.toString(), treeDisplayPath(uri))
        }
    }

    val defaultPath = stringResource(R.string.settings_target_dir_default)
    val displayPath = viewModel.currentDisplayPath().ifBlank { defaultPath }
    val isCustomTarget = settings.treeUri.isNotBlank() || settings.targetDisplayPath.isNotBlank()
    val englishLogPath = remember { runCatching { BilingualLog.englishLogPath() }.getOrDefault("") }
    val chineseLogPath = remember { runCatching { BilingualLog.chineseLogPath() }.getOrDefault("") }
    val logFileCount = remember(settings.logLevel) { viewModel.logFileCount() }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "settings-target") {
                    SettingsCard(title = stringResource(R.string.settings_target_dir)) {
                        Text(
                            text = displayPath,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { runCatching { folderPicker.launch(null) } }) {
                                Icon(
                                    imageVector = Icons.Filled.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.settings_target_dir_change))
                            }
                            if (isCustomTarget) {
                                TextButton(onClick = { showResetTarget = true }) {
                                    Text(stringResource(R.string.settings_target_dir_reset))
                                }
                            }
                        }
                    }
                }

                item(key = "settings-sources") {
                    SettingsCard(title = stringResource(R.string.settings_sources)) {
                        Text(
                            text = stringResource(R.string.settings_sources_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        SourceIds.ALL.forEach { source ->
                            SwitchRow(
                                title = stringResource(sourceNameRes(source)),
                                checked = source in settings.sources,
                                onCheckedChange = { enabled ->
                                    viewModel.setSourceEnabled(source, enabled)
                                },
                            )
                        }
                    }
                }

                item(key = "settings-download-options") {
                    SettingsCard(title = stringResource(R.string.settings_download_options)) {
                        SwitchRow(
                            title = stringResource(R.string.settings_quality),
                            checked = settings.preferLossless,
                            onCheckedChange = viewModel::setPreferLossless,
                        )
                        SwitchRow(
                            title = stringResource(R.string.settings_write_lrc),
                            checked = settings.writeLrc,
                            onCheckedChange = viewModel::setWriteLrc,
                        )
                        SwitchRow(
                            title = stringResource(R.string.settings_embed_cover),
                            checked = settings.embedCover,
                            onCheckedChange = viewModel::setEmbedCover,
                        )
                        SwitchRow(
                            title = stringResource(R.string.settings_embed_lyrics),
                            checked = settings.embedLyrics,
                            onCheckedChange = viewModel::setEmbedLyrics,
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 6.dp),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        StepperRow(
                            title = stringResource(R.string.settings_search_limit),
                            value = settings.searchLimitPerSource,
                            range = 1..50,
                            onChange = viewModel::setSearchLimitPerSource,
                        )
                        StepperRow(
                            title = stringResource(R.string.settings_concurrent),
                            value = settings.maxConcurrentDownloads,
                            range = 1..5,
                            onChange = viewModel::setMaxConcurrentDownloads,
                        )
                    }
                }

                item(key = "settings-logs") {
                    SettingsCard(title = stringResource(R.string.settings_logs)) {
                        LogLevelRow(
                            level = settings.logLevel,
                            onSelect = viewModel::setLogLevel,
                        )
                        Spacer(Modifier.height(8.dp))
                        LogPathBlock(
                            label = stringResource(R.string.settings_log_path_en),
                            path = englishLogPath,
                        )
                        LogPathBlock(
                            label = stringResource(R.string.settings_log_path_zh),
                            path = chineseLogPath,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.settings_log_files_count,
                                    logFileCount,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Button(onClick = { viewModel.exportLogs() }) {
                                Text(stringResource(R.string.settings_export_logs))
                            }
                        }
                    }
                }

                item(key = "settings-about") {
                    SettingsCard(title = stringResource(R.string.settings_about)) {
                        Text(
                            text = stringResource(
                                R.string.settings_about_version,
                                BuildConfig.VERSION_NAME,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        LinkRow(
                            label = stringResource(R.string.settings_about_license),
                            value = stringResource(R.string.settings_about_license_value),
                            onClick = { openLink(context, LICENSE_URL) },
                        )
                        LinkRow(
                            label = stringResource(R.string.settings_about_repo),
                            value = stringResource(R.string.settings_about_repo_value),
                            onClick = { openLink(context, REPO_URL) },
                        )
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

    if (showResetTarget) {
        ConfirmDialog(
            title = stringResource(R.string.action_reset),
            text = stringResource(R.string.settings_target_reset_confirm),
            confirmLabel = stringResource(R.string.action_reset),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = {
                viewModel.resetTargetToDefault()
                showResetTarget = false
            },
            onDismiss = { showResetTarget = false },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StepperRow(
    title: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = { onChange((value - 1).coerceIn(range.first, range.last)) },
            enabled = value > range.first,
        ) {
            Icon(
                imageVector = Icons.Filled.Remove,
                contentDescription = stringResource(R.string.action_decrease),
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 30.dp),
        )
        IconButton(
            onClick = { onChange((value + 1).coerceIn(range.first, range.last)) },
            enabled = value < range.last,
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = stringResource(R.string.action_increase),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun LogLevelRow(level: LogLevel, onSelect: (LogLevel) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.settings_log_level),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Box {
            OutlinedButton(onClick = { expanded = true }) {
                Text(logLevelLabel(level))
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                LogLevel.entries.forEach { candidate ->
                    DropdownMenuItem(
                        text = { Text(logLevelLabel(candidate)) },
                        onClick = {
                            expanded = false
                            onSelect(candidate)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun logLevelLabel(level: LogLevel): String = stringResource(
    when (level) {
        LogLevel.ERROR -> R.string.log_level_error
        LogLevel.WARN -> R.string.log_level_warn
        LogLevel.INFO -> R.string.log_level_info
        LogLevel.DEBUG -> R.string.log_level_debug
    }
)

@Composable
private fun LogPathBlock(label: String, path: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = path.ifBlank { "—" },
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun LinkRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onClick) {
            Text(text = value, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun treeDisplayPath(uri: Uri): String {
    val documentId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        ?: uri.lastPathSegment
        ?: return uri.toString()
    if (documentId.isBlank()) return uri.toString()
    val separator = documentId.indexOf(':')
    if (separator < 0) return documentId
    val relative = documentId.substring(separator + 1)
    return relative.ifBlank { documentId }
}

private fun openLink(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
