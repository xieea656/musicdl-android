package top.xieea.musicdl

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import top.xieea.musicdl.ui.MusicDlRoot
import top.xieea.musicdl.ui.theme.MusicDlTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MusicDlTheme {
                MusicDlRoot()
            }
        }
    }
}
