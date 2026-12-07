package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.data.VideoItemEntity
import com.example.player.PlayerViewModel
import com.example.ui.library.LibraryScreen
import com.example.ui.library.LibraryViewModel
import com.example.ui.player.PlayerScreen
import com.example.ui.theme.BhashaPlayTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before rendering UI or creating ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            BhashaPlayTheme {
                val libraryViewModel: LibraryViewModel = viewModel()
                val playerViewModel: PlayerViewModel = viewModel()
                var activeVideo by remember { mutableStateOf<VideoItemEntity?>(null) }

                if (activeVideo == null) {
                    LibraryScreen(
                        viewModel = libraryViewModel,
                        onPlayVideo = { video ->
                            playerViewModel.openVideo(video)
                            activeVideo = video
                        }
                    )
                } else {
                    PlayerScreen(
                        viewModel = playerViewModel,
                        onBack = { activeVideo = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
    }
}
