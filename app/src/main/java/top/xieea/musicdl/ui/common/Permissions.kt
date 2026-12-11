package top.xieea.musicdl.ui.common

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import top.xieea.musicdl.log.BilingualLog
import top.xieea.musicdl.log.LogEvent

/**
 * Requests the runtime permissions the app needs, once per activity creation:
 *  - POST_NOTIFICATIONS on Android 13+ (download progress notification);
 *  - WRITE_EXTERNAL_STORAGE on Android 9 and below (pre scoped storage).
 *
 * Both permissions are declared in AndroidManifest.xml; a denied result is
 * written to the bilingual log but never blocks the UI.
 */
@Composable
fun StartupPermissionRequest() {
    val context = LocalContext.current
    var requested by rememberSaveable { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        permissions.forEach { (permission, granted) ->
            if (granted) return@forEach
            runCatching {
                when (permission) {
                    Manifest.permission.POST_NOTIFICATIONS ->
                        BilingualLog.w(LogEvent.NOTIFICATION_PERMISSION_DENIED)
                    Manifest.permission.WRITE_EXTERNAL_STORAGE ->
                        BilingualLog.w(
                            LogEvent.STORAGE_PERMISSION_DENIED,
                            "permission" to permission,
                        )
                    else -> Unit
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (requested) return@LaunchedEffect
        requested = true
        val missing = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        if (missing.isNotEmpty()) {
            runCatching { launcher.launch(missing.toTypedArray()) }
        }
    }
}
