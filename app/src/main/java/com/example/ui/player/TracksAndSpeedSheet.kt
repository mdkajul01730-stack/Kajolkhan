package com.example.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.player.MediaTrackInfo
import com.example.player.PlayerUiState
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurfaceVariant
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TracksAndSpeedSheet(
    uiState: PlayerUiState,
    onSetSpeed: (Float) -> Unit,
    onSelectTrack: (MediaTrackInfo) -> Unit,
    onSubtitleScaleChanged: (Float) -> Unit,
    onShowOriginalChanged: (Boolean) -> Unit,
    onPickSubtitleFile: () -> Unit,
    onDismiss: () -> Unit
) {
    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MidnightSurface,
        contentColor = Color.White
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Text(
                    text = "Playback Speed & Tracks",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Playback Speed",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(speeds) { spd ->
                            val selected = kotlin.math.abs(uiState.playbackSpeed - spd) < 0.05f
                            Surface(
                                color = if (selected) ElectricCyan else SlateSurfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.clickable { onSetSpeed(spd) }
                            ) {
                                Text(
                                    text = "${spd}x",
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) ObsidianBg else Color.White,
                                    fontWeight = FontWeight.Bold
                                )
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
                        Text("Subtitle Size", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${(uiState.preferences.subtitleFontScale * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricCyan
                        )
                    }
                    Slider(
                        value = uiState.preferences.subtitleFontScale,
                        onValueChange = onSubtitleScaleChanged,
                        valueRange = 0.8f..1.5f,
                        colors = SliderDefaults.colors(thumbColor = ElectricCyan, activeTrackColor = ElectricCyan)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Show dual original subtitle line",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Switch(
                            checked = uiState.preferences.showOriginalSubtitle,
                            onCheckedChange = onShowOriginalChanged
                        )
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = onPickSubtitleFile,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Filled.Subtitles, contentDescription = null, tint = WarmAmber)
                    Spacer(Modifier.padding(4.dp))
                    Text("Import & AI-Translate External .SRT / .VTT")
                }
            }

            if (uiState.videoTracks.isNotEmpty()) {
                item {
                    Text(
                        text = "Video Quality (HD / FHD / 4K)",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary
                    )
                }
                items(uiState.videoTracks) { track ->
                    TrackRow(track = track, onClick = { onSelectTrack(track) })
                }
            }

            if (uiState.audioTracks.isNotEmpty()) {
                item {
                    Text(
                        text = "Embedded Audio Tracks",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary
                    )
                }
                items(uiState.audioTracks) { track ->
                    TrackRow(track = track, onClick = { onSelectTrack(track) })
                }
            }

            if (uiState.subtitleTracks.isNotEmpty()) {
                item {
                    Text(
                        text = "Embedded Subtitle Tracks",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary
                    )
                }
                items(uiState.subtitleTracks) { track ->
                    TrackRow(track = track, onClick = { onSelectTrack(track) })
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun TrackRow(track: MediaTrackInfo, onClick: () -> Unit) {
    Surface(
        color = if (track.isSelected) CyanContainer else SlateSurfaceVariant,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = track.label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (track.isSelected) ElectricCyan else Color.White
            )
            if (track.isSelected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "Selected",
                    tint = ElectricCyan
                )
            }
        }
    }
}
