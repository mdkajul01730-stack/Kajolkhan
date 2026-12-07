package com.example.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.DubbingLanguage
import com.example.ai.DubbingMode
import com.example.ai.DubbedCue
import com.example.player.AiDubState
import com.example.player.PlayerUiState
import com.example.player.TtsStatus
import com.example.player.formatDuration
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.ErrorContainerDark
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.SlateSurfaceVariant
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiDubbingSheet(
    uiState: PlayerUiState,
    onSelectLanguage: (DubbingLanguage) -> Unit,
    onSelectMode: (DubbingMode) -> Unit,
    onOriginalMixChanged: (Float) -> Unit,
    onVoiceSpeedChanged: (Float) -> Unit,
    onAutoNextChanged: (Boolean) -> Unit,
    onTranslateCurrentScene: () -> Unit,
    onPickSubtitleFile: () -> Unit,
    onInstallTtsVoice: () -> Unit,
    onSeekToCue: (DubbedCue) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val prefs = uiState.preferences

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MidnightSurface,
        contentColor = Color.White
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = ElectricCyan
                        )
                        Column {
                            Text(
                                text = "AI Voice Dubbing Studio",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Convert video speech into any language live",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            item {
                DubStatusCard(
                    aiDubState = uiState.aiDubState,
                    ttsStatus = uiState.ttsStatus,
                    language = prefs.targetLanguage,
                    onRetry = onTranslateCurrentScene,
                    onInstallVoice = onInstallTtsVoice
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Target Language",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(DubbingLanguage.entries) { lang ->
                            val selected = prefs.targetLanguage == lang
                            Surface(
                                color = if (selected) ElectricCyan else SlateSurfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .clickable { onSelectLanguage(lang) }
                                    .testTag("sheet_lang_${lang.code}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = lang.nativeLabel,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (selected) ObsidianBg else Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = lang.englishName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) ObsidianBg.copy(alpha = 0.8f) else TextMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Dubbing Mode",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DubbingMode.entries.forEach { mode ->
                            val selected = prefs.dubbingMode == mode
                            Surface(
                                color = if (selected) CyanContainer else SlateSurfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        if (selected) ElectricCyan else OutlineSubtle,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onSelectMode(mode) }
                                    .testTag("mode_${mode.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = mode.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (selected) ElectricCyan else Color.White,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = mode.subtitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = TextSecondary
                                        )
                                    }
                                    if (selected) {
                                        Text(
                                            text = "ON",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ElectricCyan,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Original Video Audio Mix",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "${(prefs.originalAudioMix * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricCyan
                        )
                    }
                    Slider(
                        value = prefs.originalAudioMix,
                        onValueChange = onOriginalMixChanged,
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricCyan,
                            activeTrackColor = ElectricCyan
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Dubbed Voice Speed",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "${String.format("%.2f", prefs.dubVoiceSpeed)}x",
                            style = MaterialTheme.typography.labelMedium,
                            color = WarmAmber
                        )
                    }
                    Slider(
                        value = prefs.dubVoiceSpeed,
                        onValueChange = onVoiceSpeedChanged,
                        valueRange = 0.8f..1.4f,
                        colors = SliderDefaults.colors(
                            thumbColor = WarmAmber,
                            activeTrackColor = WarmAmber
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-dub upcoming scenes",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Pre-translates next 60s segments for long movies",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextMuted
                            )
                        }
                        Switch(
                            checked = prefs.autoTranslateNextSegments,
                            onCheckedChange = onAutoNextChanged,
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = ElectricCyan)
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onTranslateCurrentScene,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("dub_current_scene_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan,
                            contentColor = ObsidianBg
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Dub Scene", fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = onPickSubtitleFile,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("load_srt_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp), tint = WarmAmber)
                        Spacer(Modifier.width(6.dp))
                        Text("Load .SRT/.VTT", color = Color.White)
                    }
                }
            }

            if (uiState.cues.isNotEmpty()) {
                item {
                    Text(
                        text = "Translated Dialogue Timeline (${uiState.cues.size} lines)",
                        style = MaterialTheme.typography.titleSmall,
                        color = ElectricCyan
                    )
                }

                items(uiState.cues) { cue ->
                    val isActive = uiState.activeCue?.startMs == cue.startMs
                    Surface(
                        color = if (isActive) CyanContainer else SlateSurfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSeekToCue(cue) }
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${formatDuration(cue.startMs)} -> ${formatDuration(cue.endMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricCyan
                                )
                                if (isActive) {
                                    Text(
                                        text = "SPEAKING",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldLive,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Text(
                                text = cue.translatedText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (cue.originalText.isNotBlank()) {
                                Text(
                                    text = cue.originalText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun DubStatusCard(
    aiDubState: AiDubState,
    ttsStatus: TtsStatus,
    language: DubbingLanguage,
    onRetry: () -> Unit,
    onInstallVoice: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (aiDubState) {
            is AiDubState.Idle -> {
                Surface(color = SlateSurfaceVariant, shape = RoundedCornerShape(12.dp)) {
                    Text(
                        text = "Tap 'Dub Scene' or play a video to translate dialogue into ${language.nativeLabel}.",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }

            is AiDubState.ExtractingAudio -> {
                Surface(color = CyanContainer, shape = RoundedCornerShape(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = ElectricCyan
                        )
                        Text(
                            text = "Extracting video speech (${aiDubState.segmentLabel})...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ElectricCyan
                        )
                    }
                }
            }

            is AiDubState.Translating -> {
                Surface(color = CyanContainer, shape = RoundedCornerShape(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = WarmAmber
                        )
                        Text(
                            text = "Translating ${aiDubState.segmentLabel} into ${language.nativeLabel}...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                    }
                }
            }

            is AiDubState.Ready -> {
                Surface(color = EmeraldLive.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = EmeraldLive
                        )
                        Text(
                            text = "${aiDubState.detectedSourceLanguage} -> ${language.nativeLabel} • ${aiDubState.cueCount} lines ready",
                            style = MaterialTheme.typography.bodyMedium,
                            color = EmeraldLive,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            is AiDubState.Error -> {
                Surface(color = ErrorContainerDark, shape = RoundedCornerShape(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = CoralError
                        )
                        Text(
                            text = aiDubState.message,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                        TextButton(onClick = onRetry) {
                            Text("Retry", color = ElectricCyan, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (ttsStatus == TtsStatus.VOICE_MISSING) {
            Surface(
                color = WarmAmber.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        tint = WarmAmber
                    )
                    Text(
                        text = "${language.englishName} TTS voice pack is not installed on this device yet. Subtitles still work!",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = WarmAmber
                    )
                    TextButton(onClick = onInstallVoice) {
                        Text("Install", color = ElectricCyan, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
