package top.xieea.musicdl.ui.downloads

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.xieea.musicdl.R

/** Placeholder implementation owned by the UI workstream (download task list). */
@Composable
fun DownloadsScreen() {
    Surface(modifier = Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.downloads_empty),
            modifier = Modifier.padding(16.dp),
        )
    }
}
