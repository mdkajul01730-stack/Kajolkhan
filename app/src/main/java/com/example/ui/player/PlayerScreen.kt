package com.example.ui.player

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.example.ai.DubbingLanguage
import com.example.ai.DubbingMode
import com.example.player.AiDubState
import com.example.player.PlayerViewModel
import com.example.player.formatDuration
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurfaceVariant
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class GestureAxis { NONE, HORIZONTAL_SEEK, LEFT_BRIGHTNESS, RIGHT_VOLUME }

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    var showControls by remember { mutableStateOf(true) }
    var showAiSheet by remember { mutableStateOf(false) }
    var showTracksSheet by remember { mutableStateOf(false) }

    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var gestureHudProgress by remember { mutableFloatStateOf(-1f) }
    var gestureHudType by remember { mutableStateOf(GestureAxis.NONE) }
    var doubleTapHint by remember { mutableStateOf<String?>(null) }

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubTargetMs by remember { mutableLongStateOf(0L) }

    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.loadExternalSubtitleUri(uri)
        }
    }

    val handleExit: () -> Unit = {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        viewModel.pauseAndSaveOnExit()
        onBack()
    }

    BackHandler(onBack = handleExit)

    LaunchedEffect(uiState.isLandscape) {
        activity?.requestedOrientation = if (uiState.isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    DisposableEffect(Unit) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Auto-hide controls after 4 seconds while playing
    LaunchedEffect(showControls, uiState.isPlaying, showAiSheet, showTracksSheet) {
        if (showControls && uiState.isPlaying && !showAiSheet && !showTracksSheet) {
            delay(4000L)
            showControls = false
        }
    }

    LaunchedEffect(doubleTapHint) {
        if (doubleTapHint != null) {
            delay(750L)
            doubleTapHint = null
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val boxWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val boxHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        // Video Surface
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = viewModel.exoPlayer
                    resizeMode = uiState.aspectMode.resizeMode
                }
            },
            update = { playerView ->
                if (playerView.player !== viewModel.exoPlayer) {
                    playerView.player = viewModel.exoPlayer
                }
                playerView.resizeMode = uiState.aspectMode.resizeMode
            },
            modifier = Modifier.fillMaxSize()
        )

        // MX Player Gesture Layer
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(uiState.isLocked, uiState.durationMs) {
                    detectTapGestures(
                        onTap = {
                            showControls = !showControls
                        },
                        onDoubleTap = { offset ->
                            if (!uiState.isLocked) {
                                when {
                                    offset.x < boxWidthPx * 0.35f -> {
                                        viewModel.seekBy(-10_000L)
                                        doubleTapHint = "-10s"
                                    }
                                    offset.x > boxWidthPx * 0.65f -> {
                                        viewModel.seekBy(10_000L)
                                        doubleTapHint = "+10s"
                                    }
                                    else -> {
                                        viewModel.togglePlayPause()
                                        doubleTapHint = if (uiState.isPlaying) "Paused" else "Playing"
                                    }
                                }
                            }
                        }
                    )
                }
                .pointerInput(uiState.isLocked, uiState.durationMs) {
                    var activeAxis = GestureAxis.NONE
                    var startBrightness = 0.5f
                    var startVolume = 0
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    var startPosMs = 0L
                    var totalDragX = 0f
                    var totalDragY = 0f

                    detectDragGestures(
                        onDragStart = { startOffset ->
                            if (uiState.isLocked) {
                                activeAxis = GestureAxis.NONE
                                return@detectDragGestures
                            }
                            activeAxis = GestureAxis.NONE
                            totalDragX = 0f
                            totalDragY = 0f
                            startPosMs = viewModel.exoPlayer.currentPosition.coerceAtLeast(0L)
                            startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            val winBright = activity?.window?.attributes?.screenBrightness ?: -1f
                            startBrightness = if (winBright in 0f..1f) winBright else 0.5f
                            isScrubbing = false
                        },
                        onDrag = { change, dragAmount ->
                            if (uiState.isLocked) return@detectDragGestures
                            change.consume()
                            totalDragX += dragAmount.x
                            totalDragY += dragAmount.y

                            if (activeAxis == GestureAxis.NONE && (abs(totalDragX) > 18f || abs(totalDragY) > 18f)) {
                                activeAxis = if (abs(totalDragX) > abs(totalDragY)) {
                                    GestureAxis.HORIZONTAL_SEEK
                                } else if (change.position.x < boxWidthPx / 2f) {
                                    GestureAxis.LEFT_BRIGHTNESS
                                } else {
                                    GestureAxis.RIGHT_VOLUME
                                }
                            }

                            when (activeAxis) {
                                GestureAxis.HORIZONTAL_SEEK -> {
                                    isScrubbing = true
                                    val deltaMs = ((totalDragX / boxWidthPx) * 90_000f).toLong()
                                    val dur = uiState.durationMs.coerceAtLeast(0L)
                                    val target = if (dur > 0L) (startPosMs + deltaMs).coerceIn(0L, dur) else (startPosMs + deltaMs).coerceAtLeast(0L)
                                    scrubTargetMs = target
                                    val sign = if (deltaMs >= 0) "+" else "-"
                                    gestureHudType = GestureAxis.HORIZONTAL_SEEK
                                    gestureHudText = "${formatDuration(target)} ($sign${formatDuration(abs(deltaMs))})"
                                    gestureHudProgress = -1f
                                }

                                GestureAxis.LEFT_BRIGHTNESS -> {
                                    val delta = (-totalDragY / (boxHeightPx * 0.65f))
                                    val nextBright = (startBrightness + delta).coerceIn(0.05f, 1.0f)
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = nextBright
                                        win.attributes = lp
                                    }
                                    gestureHudType = GestureAxis.LEFT_BRIGHTNESS
                                    gestureHudProgress = nextBright
                                    gestureHudText = "${(nextBright * 100).roundToInt()}%"
                                }

                                GestureAxis.RIGHT_VOLUME -> {
                                    val deltaVol = ((-totalDragY / (boxHeightPx * 0.65f)) * maxVol).roundToInt()
                                    val nextVol = (startVolume + deltaVol).coerceIn(0, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                    val pct = nextVol.toFloat() / maxVol.toFloat()
                                    gestureHudType = GestureAxis.RIGHT_VOLUME
                                    gestureHudProgress = pct
                                    gestureHudText = "${(pct * 100).roundToInt()}%"
                                }

                                GestureAxis.NONE -> Unit
                            }
                        },
                        onDragEnd = {
                            if (activeAxis == GestureAxis.HORIZONTAL_SEEK && isScrubbing) {
                                viewModel.seekTo(scrubTargetMs)
                            }
                            isScrubbing = false
                            gestureHudType = GestureAxis.NONE
                            gestureHudText = null
                            gestureHudProgress = -1f
                        },
                        onDragCancel = {
                            isScrubbing = false
                            gestureHudType = GestureAxis.NONE
                            gestureHudText = null
                            gestureHudProgress = -1f
                        }
                    )
                }
        )

        // Buffering Spinner
        if (uiState.isBuffering) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = ElectricCyan
            )
        }

        // Video Playback Error Overlay
        if (uiState.playerError != null) {
            Surface(
                color = ObsidianBg.copy(alpha = 0.9f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = CoralError, modifier = Modifier.size(36.dp))
                    Text(
                        text = uiState.playerError ?: "Playback error",
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = handleExit) {
                        Text("Back to Library")
                    }
                }
            }
        }

        // MX Gesture Feedback HUD (Brightness / Volume / Seek)
        if (gestureHudText != null) {
            Surface(
                color = ObsidianBg.copy(alpha = 0.85f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (gestureHudType == GestureAxis.LEFT_BRIGHTNESS) {
                        Icon(Icons.Filled.BrightnessHigh, contentDescription = null, tint = WarmAmber)
                    } else if (gestureHudType == GestureAxis.RIGHT_VOLUME) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = ElectricCyan)
                    }
                    Text(
                        text = gestureHudText.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    if (gestureHudProgress >= 0f) {
                        LinearProgressIndicator(
                            progress = { gestureHudProgress },
                            modifier = Modifier
                                .width(120.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = if (gestureHudType == GestureAxis.LEFT_BRIGHTNESS) WarmAmber else ElectricCyan,
                            trackColor = SlateSurfaceVariant
                        )
                    }
                }
            }
        }

        // Double-Tap Jump Indicator
        AnimatedVisibility(
            visible = doubleTapHint != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                color = ObsidianBg.copy(alpha = 0.78f),
                shape = CircleShape
            ) {
                Text(
                    text = doubleTapHint.orEmpty(),
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                    style = MaterialTheme.typography.headlineSmall,
                    color = ElectricCyan,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Real-Time AI Translated Dual Subtitles + Live Dubbing Pill
        if (uiState.preferences.dubbingMode != DubbingMode.ORIGINAL && uiState.activeCue != null) {
            val cue = uiState.activeCue!!
            val bottomOffset = if (showControls && !uiState.isLocked) 128.dp else 28.dp
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp)
                    .padding(bottom = bottomOffset),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (uiState.preferences.showOriginalSubtitle && cue.originalText.isNotBlank()) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.58f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = cue.originalText,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = (13f * uiState.preferences.subtitleFontScale).sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (uiState.isSpeakingDub) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = "AI speaking",
                                tint = EmeraldLive,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = cue.translatedText,
                            color = Color.White,
                            fontSize = (17f * uiState.preferences.subtitleFontScale).sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Top Translucent AI Status / Error Pill (always visible during translation or on error)
        if (uiState.aiDubState is AiDubState.ExtractingAudio ||
            uiState.aiDubState is AiDubState.Translating ||
            uiState.aiDubState is AiDubState.Error
        ) {
            AiMiniStatusBanner(
                aiDubState = uiState.aiDubState,
                language = uiState.preferences.targetLanguage,
                onRetry = viewModel::translateCurrentScene,
                onClick = { showAiSheet = true },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = if (showControls && !uiState.isLocked) 66.dp else 12.dp, start = 16.dp, end = 16.dp)
            )
        }

        // Locked Mode Overlay
        if (uiState.isLocked && showControls) {
            IconButton(
                onClick = viewModel::toggleLock,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 20.dp)
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(ObsidianBg.copy(alpha = 0.78f))
                    .testTag("unlock_screen_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "Unlock screen",
                    tint = WarmAmber
                )
            }
        }

        // Full MX Player Controls HUD
        AnimatedVisibility(
            visible = showControls && !uiState.isLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(ObsidianBg.copy(alpha = 0.9f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = handleExit,
                        modifier = Modifier.testTag("player_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = uiState.video?.title ?: "Video Player",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Bold
                        )
                        val statusText = when (val s = uiState.aiDubState) {
                            is AiDubState.ExtractingAudio -> "Extracting speech..."
                            is AiDubState.Translating -> "Translating -> ${uiState.preferences.targetLanguage.nativeLabel}..."
                            is AiDubState.Ready -> "${s.detectedSourceLanguage} -> ${uiState.preferences.targetLanguage.nativeLabel}"
                            is AiDubState.Error -> "AI Dubbing paused (tap AI Dub)"
                            AiDubState.Idle -> uiState.preferences.dubbingMode.label
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (uiState.aiDubState is AiDubState.Error) CoralError else ElectricCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Quick AI Dubbing Studio Pill
                    Surface(
                        color = if (uiState.preferences.dubbingMode == DubbingMode.ORIGINAL) {
                            SlateSurfaceVariant.copy(alpha = 0.85f)
                        } else {
                            CyanContainer
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .clickable { showAiSheet = true }
                            .testTag("open_ai_dub_studio_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = "AI Dubbing",
                                tint = ElectricCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = uiState.preferences.targetLanguage.nativeLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = ElectricCyan,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    IconButton(
                        onClick = { showTracksSheet = true },
                        modifier = Modifier.testTag("tracks_speed_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = "Audio, subtitles and speed",
                            tint = Color.White
                        )
                    }

                    IconButton(
                        onClick = viewModel::cycleAspectMode,
                        modifier = Modifier.testTag("aspect_ratio_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AspectRatio,
                            contentDescription = "Aspect ratio ${uiState.aspectMode.label}",
                            tint = Color.White
                        )
                    }
                }

                // Center Transport Buttons
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { viewModel.seekBy(-10_000L) },
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(ObsidianBg.copy(alpha = 0.55f))
                            .testTag("rewind_10s_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Replay10,
                            contentDescription = "Rewind 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    IconButton(
                        onClick = viewModel::togglePlayPause,
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(ElectricCyan.copy(alpha = 0.92f))
                            .testTag("play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (uiState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (uiState.isPlaying) "Pause" else "Play",
                            tint = ObsidianBg,
                            modifier = Modifier.size(38.dp)
                        )
                    }

                    IconButton(
                        onClick = { viewModel.seekBy(10_000L) },
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(ObsidianBg.copy(alpha = 0.55f))
                            .testTag("forward_10s_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Forward10,
                            contentDescription = "Forward 10 seconds",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                // Bottom Controls Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, ObsidianBg.copy(alpha = 0.94f))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    val displayPos = if (isScrubbing) scrubTargetMs else uiState.positionMs
                    val totalDur = uiState.durationMs.coerceAtLeast(1L)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = formatDuration(displayPos),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                        Slider(
                            value = (displayPos.toFloat() / totalDur.toFloat()).coerceIn(0f, 1f),
                            onValueChange = { frac ->
                                isScrubbing = true
                                scrubTargetMs = (frac * totalDur).toLong()
                            },
                            onValueChangeFinished = {
                                viewModel.seekTo(scrubTargetMs)
                                isScrubbing = false
                            },
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = ElectricCyan,
                                activeTrackColor = ElectricCyan,
                                inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                            )
                        )
                        Text(
                            text = formatDuration(uiState.durationMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = viewModel::toggleLock,
                                modifier = Modifier.testTag("lock_screen_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LockOpen,
                                    contentDescription = "Lock controls",
                                    tint = Color.White
                                )
                            }
                            Surface(
                                color = SlateSurfaceVariant.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .clickable { showTracksSheet = true }
                                    .testTag("speed_pill_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Filled.Speed, contentDescription = null, tint = WarmAmber, modifier = Modifier.size(15.dp))
                                    Text(
                                        text = "${uiState.playbackSpeed}x",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White
                                    )
                                }
                            }
                            Text(
                                text = uiState.aspectMode.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Quick Bangla / Hindi Switch Pills directly on Player Bar
                            listOf(DubbingLanguage.BENGALI, DubbingLanguage.HINDI).forEach { lang ->
                                val active = uiState.preferences.targetLanguage == lang &&
                                    uiState.preferences.dubbingMode != DubbingMode.ORIGINAL
                                Surface(
                                    color = if (active) ElectricCyan else SlateSurfaceVariant.copy(alpha = 0.85f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .clickable {
                                            if (uiState.preferences.dubbingMode == DubbingMode.ORIGINAL) {
                                                viewModel.setDubbingMode(DubbingMode.VOICE_AND_SUBTITLES)
                                            }
                                            viewModel.setTargetLanguage(lang)
                                        }
                                        .testTag("player_quick_${lang.code}")
                                ) {
                                    Text(
                                        text = lang.nativeLabel,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (active) ObsidianBg else Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            IconButton(
                                onClick = viewModel::toggleOrientation,
                                modifier = Modifier.testTag("rotate_screen_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ScreenRotation,
                                    contentDescription = "Rotate screen",
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAiSheet) {
        AiDubbingSheet(
            uiState = uiState,
            onSelectLanguage = viewModel::setTargetLanguage,
            onSelectMode = viewModel::setDubbingMode,
            onOriginalMixChanged = viewModel::setOriginalAudioMix,
            onVoiceSpeedChanged = viewModel::setDubVoiceSpeed,
            onAutoNextChanged = viewModel::setAutoTranslateNext,
            onTranslateCurrentScene = viewModel::translateCurrentScene,
            onPickSubtitleFile = {
                showAiSheet = false
                subtitlePickerLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*"))
            },
            onInstallTtsVoice = {
                runCatching {
                    context.startActivity(viewModel.voiceEngine.createInstallVoiceIntent())
                }
            },
            onSeekToCue = { cue ->
                viewModel.seekTo(cue.startMs)
                showAiSheet = false
            },
            onDismiss = { showAiSheet = false }
        )
    }

    if (showTracksSheet) {
        TracksAndSpeedSheet(
            uiState = uiState,
            onSetSpeed = viewModel::setPlaybackSpeed,
            onSelectTrack = viewModel::selectTrack,
            onSubtitleScaleChanged = viewModel::setSubtitleFontScale,
            onShowOriginalChanged = viewModel::setShowOriginalSubtitle,
            onPickSubtitleFile = {
                showTracksSheet = false
                subtitlePickerLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*"))
            },
            onDismiss = { showTracksSheet = false }
        )
    }
}

@Composable
private fun AiMiniStatusBanner(
    aiDubState: AiDubState,
    language: DubbingLanguage,
    onRetry: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ObsidianBg.copy(alpha = 0.90f),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (aiDubState) {
                is AiDubState.ExtractingAudio -> {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ElectricCyan)
                    Text("Extracting audio (${aiDubState.segmentLabel})...", style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
                }
                is AiDubState.Translating -> {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = WarmAmber)
                    Text("Translating -> ${language.nativeLabel}...", style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
                is AiDubState.Error -> {
                    Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = CoralError, modifier = Modifier.size(16.dp))
                    Text(
                        text = aiDubState.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = CoralError,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = "Retry",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
                else -> Unit
            }
        }
    }
}
