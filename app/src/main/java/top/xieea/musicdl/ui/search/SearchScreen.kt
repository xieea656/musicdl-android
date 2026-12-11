package top.xieea.musicdl.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.xieea.musicdl.R

/**
 * Placeholder implementation owned by the UI workstream. Replaced with the real
 * cross-source search screen (input, source chips, results list, multi-select
 * download) without changing the public composable signature.
 */
@Composable
fun SearchScreen(onSearchFinished: (Long) -> Unit) {
    var keyword by remember { mutableStateOf("") }
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = stringResource(R.string.search_button), style = MaterialTheme.typography.headlineSmall)
            TextField(value = keyword, onValueChange = { keyword = it }, label = { Text(stringResource(R.string.search_hint)) })
            Text(text = stringResource(R.string.search_empty), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
