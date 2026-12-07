package com.example.player

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import com.example.ai.AudioExtractionException
import com.example.ai.AudioSegmentExtractor
import com.example.ai.DubbingLanguage
import com.example.ai.DubbingMode
import com.example.ai.DubbedCue
import com.example.ai.GeminiTranslationRepository
import com.example.data.AppDatabase
import com.example.data.SubtitleParser
import com.example.data.UserDubPreferences
import com.example.data.UserPreferencesRepository
import com.example.data.VideoItemEntity
import com.example.data.VideoLibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "PlayerViewModel"
private const val SEGMENT_WINDOW_MS = 25_000L

enum class MxAspectMode(val label: String, val resizeMode: Int) {
    FIT("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    ZOOM("Crop", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    FILL("Stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    FIXED_WIDTH("16:9 Fit", AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH)
}

data class MediaTrackInfo(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean,
    val trackType: Int
)

sealed interface AiDubState {
    data object Idle : AiDubState
    data class ExtractingAudio(val segmentLabel: String) : AiDubState
    data class Translating(val segmentLabel: String) : AiDubState
    data class Ready(val cueCount: Int, val detectedSourceLanguage: String) : AiDubState
    data class Error(val message: String) : AiDubState
}

data class PlayerUiState(
    val video: VideoItemEntity? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val aspectMode: MxAspectMode = MxAspectMode.FIT,
    val isLocked: Boolean = false,
    val isLandscape: Boolean = false,
    val playerError: String? = null,
    val preferences: UserDubPreferences = UserDubPreferences(),
    val aiDubState: AiDubState = AiDubState.Idle,
    val cues: List<DubbedCue> = emptyList(),
    val activeCue: DubbedCue? = null,
    val ttsStatus: TtsStatus = TtsStatus.INITIALIZING,
    val isSpeakingDub: Boolean = false,
    val videoTracks: List<MediaTrackInfo> = emptyList(),
    val audioTracks: List<MediaTrackInfo> = emptyList(),
    val subtitleTracks: List<MediaTrackInfo> = emptyList()
)

@OptIn(UnstableApi::class)
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val libraryRepo = VideoLibraryRepository(application, database)
    private val prefsRepo = UserPreferencesRepository(application)
    private val aiRepo = GeminiTranslationRepository()
    val voiceEngine = DubbingVoiceEngine(application)

    private val renderersFactory = DefaultRenderersFactory(application)
        .setEnableDecoderFallback(true)

    private val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(15_000, 50_000, 2_000, 4_000)
        .build()

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(application, renderersFactory)
        .setLoadControl(loadControl)
        .build()

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val cuesBySegment = mutableMapOf<Int, List<DubbedCue>>()
    private val translatingSegments = mutableSetOf<Int>()
    private var activeTranslationJob: Job? = null
    private var lastSpokenCueStartMs: Long = -1L
    private var lastSavedTick = 0

    init {
        viewModelScope.launch {
            prefsRepo.preferences.collect { prefs ->
                voiceEngine.setLanguage(prefs.targetLanguage)
                val prevLang = _uiState.value.preferences.targetLanguage
                _uiState.update { it.copy(preferences = prefs) }
                applyPlayerVolume(prefs, voiceEngine.isSpeaking.value)

                if (prefs.dubbingMode == DubbingMode.ORIGINAL) {
                    voiceEngine.stop()
                }
                val currentVideo = _uiState.value.video
                if (currentVideo != null && prevLang != prefs.targetLanguage) {
                    onTargetLanguageSwitched(currentVideo.uri, prefs.targetLanguage)
                }
            }
        }

        viewModelScope.launch {
            voiceEngine.status.collect { status ->
                _uiState.update { it.copy(ttsStatus = status) }
            }
        }

        viewModelScope.launch {
            voiceEngine.isSpeaking.collect { speaking ->
                _uiState.update { it.copy(isSpeakingDub = speaking) }
                applyPlayerVolume(_uiState.value.preferences, speaking)
            }
        }

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.update { it.copy(isPlaying = isPlaying) }
                if (!isPlaying) {
                    voiceEngine.stop()
                    saveCurrentProgress()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _uiState.update {
                    it.copy(
                        isBuffering = playbackState == Player.STATE_BUFFERING,
                        durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "ExoPlayer error", error)
                _uiState.update {
                    it.copy(playerError = error.localizedMessage ?: "Unable to play this video.")
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                extractTrackLists(tracks)
            }
        })

        startPlaybackMonitor()
    }

    fun openVideo(video: VideoItemEntity) {
        val currentUri = _uiState.value.video?.uri
        if (currentUri == video.uri && exoPlayer.mediaItemCount > 0) {
            return
        }

        activeTranslationJob?.cancel()
        cuesBySegment.clear()
        translatingSegments.clear()
        lastSpokenCueStartMs = -1L
        voiceEngine.stop()

        _uiState.update {
            it.copy(
                video = video,
                playerError = null,
                cues = emptyList(),
                activeCue = null,
                aiDubState = AiDubState.Idle,
                positionMs = video.lastPositionMs,
                durationMs = video.durationMs
            )
        }

        val mediaItem = MediaItem.fromUri(Uri.parse(video.uri))
        exoPlayer.setMediaItem(mediaItem)
        exoPlayer.prepare()
        if (video.lastPositionMs > 2_000L &&
            (video.durationMs <= 0L || video.lastPositionMs < video.durationMs - 5_000L)
        ) {
            exoPlayer.seekTo(video.lastPositionMs)
        }
        exoPlayer.playWhenReady = true

        val prefs = _uiState.value.preferences
        viewModelScope.launch {
            loadCachedAndMaybeTranslate(video.uri, prefs.targetLanguage, video.lastPositionMs)
        }
    }

    private suspend fun onTargetLanguageSwitched(videoUri: String, newLanguage: DubbingLanguage) {
        activeTranslationJob?.cancel()
        cuesBySegment.clear()
        translatingSegments.clear()
        lastSpokenCueStartMs = -1L
        voiceEngine.stop()
        _uiState.update {
            it.copy(cues = emptyList(), activeCue = null, aiDubState = AiDubState.Idle)
        }
        loadCachedAndMaybeTranslate(videoUri, newLanguage, exoPlayer.currentPosition.coerceAtLeast(0L))
    }

    private suspend fun loadCachedAndMaybeTranslate(
        videoUri: String,
        language: DubbingLanguage,
        positionMs: Long
    ) {
        val cached = libraryRepo.getCachedCues(videoUri, language)
        if (cached.isNotEmpty()) {
            cached.groupBy { (it.startMs / SEGMENT_WINDOW_MS).toInt() }.forEach { (seg, list) ->
                cuesBySegment[seg] = list
            }
            val merged = mergeCues()
            _uiState.update {
                it.copy(
                    cues = merged,
                    aiDubState = AiDubState.Ready(
                        cueCount = merged.size,
                        detectedSourceLanguage = merged.first().detectedSourceLanguage
                    )
                )
            }
        }

        val prefs = _uiState.value.preferences
        val currentSeg = (positionMs / SEGMENT_WINDOW_MS).toInt().coerceAtLeast(0)
        if (prefs.dubbingMode != DubbingMode.ORIGINAL && !cuesBySegment.containsKey(currentSeg)) {
            translateSegmentAt(currentSeg)
        }
    }

    fun translateCurrentScene() {
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val segIndex = (pos / SEGMENT_WINDOW_MS).toInt()
        translateSegmentAt(segIndex, forceRefresh = true)
    }

    fun translateSegmentAt(segmentIndex: Int, forceRefresh: Boolean = false) {
        val video = _uiState.value.video ?: return
        val language = _uiState.value.preferences.targetLanguage

        if (!forceRefresh && (cuesBySegment.containsKey(segmentIndex) || translatingSegments.contains(segmentIndex))) {
            return
        }

        translatingSegments.add(segmentIndex)
        val segStartMs = segmentIndex * SEGMENT_WINDOW_MS
        val label = "${formatDuration(segStartMs)} – ${formatDuration(segStartMs + SEGMENT_WINDOW_MS)}"

        val job = viewModelScope.launch {
            try {
                if (!forceRefresh) {
                    val cached = libraryRepo.getCachedSegmentCues(video.uri, language, segmentIndex)
                    if (cached.isNotEmpty()) {
                        cuesBySegment[segmentIndex] = cached
                        val merged = mergeCues()
                        _uiState.update {
                            it.copy(
                                cues = merged,
                                aiDubState = AiDubState.Ready(merged.size, cached.first().detectedSourceLanguage)
                            )
                        }
                        return@launch
                    }
                }

                _uiState.update { it.copy(aiDubState = AiDubState.ExtractingAudio(label)) }
                val audioSegment = AudioSegmentExtractor.extractAudioWindow(
                    context = getApplication(),
                    videoUri = Uri.parse(video.uri),
                    startMs = segStartMs,
                    windowMs = SEGMENT_WINDOW_MS + 2_000L
                )

                _uiState.update { it.copy(aiDubState = AiDubState.Translating(label)) }
                val newCues = aiRepo.translateAudioSegment(audioSegment, language)

                libraryRepo.cacheSegmentCues(video.uri, language, segmentIndex, newCues)
                cuesBySegment[segmentIndex] = newCues
                val merged = mergeCues()
                val detected = newCues.firstOrNull()?.detectedSourceLanguage
                    ?: (_uiState.value.aiDubState as? AiDubState.Ready)?.detectedSourceLanguage
                    ?: "Detected"

                _uiState.update {
                    it.copy(
                        cues = merged,
                        aiDubState = AiDubState.Ready(merged.size, detected)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AudioExtractionException) {
                Log.w(TAG, "Audio extraction failed for segment $segmentIndex", e)
                _uiState.update {
                    it.copy(aiDubState = AiDubState.Error(e.message ?: "Unable to extract audio."))
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI translation timed out", e)
                _uiState.update {
                    it.copy(aiDubState = AiDubState.Error("Translation timed out. Tap Retry to try again."))
                }
            } catch (e: Exception) {
                Log.e(TAG, "AI translation failed", e)
                _uiState.update {
                    it.copy(
                        aiDubState = AiDubState.Error(
                            e.localizedMessage ?: "AI translation failed. Check connection and retry."
                        )
                    )
                }
            } finally {
                translatingSegments.remove(segmentIndex)
            }
        }
        activeTranslationJob = job
    }

    fun loadExternalSubtitleUri(uri: Uri) {
        val video = _uiState.value.video ?: return
        val language = _uiState.value.preferences.targetLanguage

        activeTranslationJob?.cancel()
        activeTranslationJob = viewModelScope.launch {
            try {
                _uiState.update { it.copy(aiDubState = AiDubState.ExtractingAudio("Parsing subtitle file")) }
                val rawCues = getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                    SubtitleParser.parse(it)
                }.orEmpty()

                if (rawCues.isEmpty()) {
                    _uiState.update {
                        it.copy(aiDubState = AiDubState.Error("No valid .srt or .vtt cues found in selected file."))
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(aiDubState = AiDubState.Translating("${rawCues.size} subtitle lines"))
                }
                val translated = aiRepo.translateSubtitleBatch(rawCues, language)
                cuesBySegment.clear()
                translated.groupBy { (it.startMs / SEGMENT_WINDOW_MS).toInt() }.forEach { (seg, list) ->
                    cuesBySegment[seg] = list
                    libraryRepo.cacheSegmentCues(video.uri, language, seg, list)
                }
                val merged = mergeCues()
                val detected = translated.firstOrNull()?.detectedSourceLanguage ?: "Subtitles"
                _uiState.update {
                    it.copy(
                        cues = merged,
                        aiDubState = AiDubState.Ready(merged.size, detected)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: TimeoutCancellationException) {
                _uiState.update {
                    it.copy(aiDubState = AiDubState.Error("Subtitle translation timed out. Please retry."))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Subtitle translation failed", e)
                _uiState.update {
                    it.copy(aiDubState = AiDubState.Error(e.localizedMessage ?: "Subtitle translation failed."))
                }
            }
        }
    }

    private fun startPlaybackMonitor() {
        viewModelScope.launch {
            while (isActive) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                val state = _uiState.value

                val active = state.cues.lastOrNull { cue ->
                    val effectiveEnd = cue.endMs.coerceAtLeast(cue.startMs + 800L)
                    pos in cue.startMs..effectiveEnd
                }
                if (active != state.activeCue || kotlin.math.abs(pos - state.positionMs) >= 120L) {
                    _uiState.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = if (dur > 0L) dur else it.durationMs,
                            activeCue = active
                        )
                    }
                }

                if (exoPlayer.isPlaying &&
                    state.preferences.dubbingMode == DubbingMode.VOICE_AND_SUBTITLES &&
                    active != null &&
                    active.startMs != lastSpokenCueStartMs
                ) {
                    lastSpokenCueStartMs = active.startMs
                    voiceEngine.speakCue(active, state.preferences.dubVoiceSpeed)
                }

                // Auto-prefetch next 60s segment when crossing halfway through current segment
                if (exoPlayer.isPlaying &&
                    state.video != null &&
                    state.preferences.dubbingMode != DubbingMode.ORIGINAL &&
                    state.preferences.autoTranslateNextSegments &&
                    state.aiDubState !is AiDubState.Error
                ) {
                    val currentSeg = (pos / SEGMENT_WINDOW_MS).toInt()
                    val posInsideSeg = pos % SEGMENT_WINDOW_MS
                    if (!cuesBySegment.containsKey(currentSeg) && !translatingSegments.contains(currentSeg)) {
                        translateSegmentAt(currentSeg)
                    } else if (posInsideSeg > SEGMENT_WINDOW_MS / 2) {
                        val nextSeg = currentSeg + 1
                        val nextStartMs = nextSeg * SEGMENT_WINDOW_MS
                        if ((dur <= 0L || nextStartMs < dur) &&
                            !cuesBySegment.containsKey(nextSeg) &&
                            !translatingSegments.contains(nextSeg)
                        ) {
                            translateSegmentAt(nextSeg)
                        }
                    }
                }

                lastSavedTick++
                if (lastSavedTick >= 25) {
                    lastSavedTick = 0
                    saveCurrentProgress()
                }
                delay(120L)
            }
        }
    }

    private fun mergeCues(): List<DubbedCue> {
        val sorted = cuesBySegment.values.flatten().sortedBy { it.startMs }
        val deduped = mutableListOf<DubbedCue>()
        for (cue in sorted) {
            val prev = deduped.lastOrNull()
            if (prev != null && kotlin.math.abs(cue.startMs - prev.startMs) < 600L) {
                continue
            }
            deduped.add(cue)
        }
        return deduped
    }

    private fun applyPlayerVolume(prefs: UserDubPreferences, isSpeakingDub: Boolean) {
        val targetVol = when (prefs.dubbingMode) {
            DubbingMode.ORIGINAL -> 1.0f
            DubbingMode.SUBTITLES_ONLY -> 1.0f
            DubbingMode.VOICE_AND_SUBTITLES -> {
                if (isSpeakingDub) prefs.originalAudioMix
                else (prefs.originalAudioMix + 0.12f).coerceAtMost(1.0f)
            }
        }
        exoPlayer.volume = targetVol.coerceIn(0f, 1f)
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            exoPlayer.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        val clamped = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        lastSpokenCueStartMs = -1L
        voiceEngine.stop()
        exoPlayer.seekTo(clamped)
        val targetSeg = (clamped / SEGMENT_WINDOW_MS).toInt()
        val prevSeg = (_uiState.value.positionMs / SEGMENT_WINDOW_MS).toInt()
        if (targetSeg != prevSeg && _uiState.value.aiDubState is AiDubState.Error) {
            _uiState.update { it.copy(positionMs = clamped, aiDubState = AiDubState.Idle) }
        } else {
            _uiState.update { it.copy(positionMs = clamped) }
        }
    }

    fun seekBy(deltaMs: Long) {
        seekTo(exoPlayer.currentPosition + deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        exoPlayer.playbackParameters = PlaybackParameters(clamped)
        _uiState.update { it.copy(playbackSpeed = clamped) }
    }

    fun cycleAspectMode() {
        val all = MxAspectMode.entries
        val next = all[(all.indexOf(_uiState.value.aspectMode) + 1) % all.size]
        _uiState.update { it.copy(aspectMode = next) }
    }

    fun toggleLock() {
        _uiState.update { it.copy(isLocked = !it.isLocked) }
    }

    fun toggleOrientation() {
        _uiState.update { it.copy(isLandscape = !it.isLandscape) }
    }

    fun setTargetLanguage(language: DubbingLanguage) {
        viewModelScope.launch { prefsRepo.setTargetLanguage(language) }
    }

    fun setDubbingMode(mode: DubbingMode) {
        viewModelScope.launch { prefsRepo.setDubbingMode(mode) }
    }

    fun setOriginalAudioMix(mix: Float) {
        viewModelScope.launch { prefsRepo.setOriginalAudioMix(mix) }
    }

    fun setDubVoiceSpeed(speed: Float) {
        viewModelScope.launch { prefsRepo.setDubVoiceSpeed(speed) }
    }

    fun setSubtitleFontScale(scale: Float) {
        viewModelScope.launch { prefsRepo.setSubtitleFontScale(scale) }
    }

    fun setAutoTranslateNext(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoTranslateNextSegments(enabled) }
    }

    fun setShowOriginalSubtitle(show: Boolean) {
        viewModelScope.launch { prefsRepo.setShowOriginalSubtitle(show) }
    }

    fun selectTrack(track: MediaTrackInfo) {
        val groups = exoPlayer.currentTracks.groups
        if (track.groupIndex !in groups.indices) return
        val mediaGroup = groups[track.groupIndex].mediaTrackGroup
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(mediaGroup, track.trackIndex))
            .build()
    }

    fun clearVideoTrackOverride() {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .build()
    }

    private fun extractTrackLists(tracks: Tracks) {
        val video = mutableListOf<MediaTrackInfo>()
        val audio = mutableListOf<MediaTrackInfo>()
        val subs = mutableListOf<MediaTrackInfo>()
        tracks.groups.forEachIndexed { gIndex, group ->
            for (tIndex in 0 until group.length) {
                val format = group.getTrackFormat(tIndex)
                val info = if (group.type == C.TRACK_TYPE_VIDEO) {
                    val h = format.height
                    val qualityTag = when {
                        h >= 2160 -> "4K (${format.width}x$h)"
                        h >= 1080 -> "1080p FHD (${format.width}x$h)"
                        h >= 720 -> "720p HD (${format.width}x$h)"
                        h > 0 -> "${h}p (${format.width}x$h)"
                        else -> "Video Track"
                    }
                    MediaTrackInfo(
                        groupIndex = gIndex,
                        trackIndex = tIndex,
                        label = qualityTag,
                        isSelected = group.isTrackSelected(tIndex),
                        trackType = group.type
                    )
                } else {
                    val lang = format.language ?: "und"
                    val label = format.label ?: lang.uppercase()
                    MediaTrackInfo(
                        groupIndex = gIndex,
                        trackIndex = tIndex,
                        label = "$label (${format.codecs ?: "track"})",
                        isSelected = group.isTrackSelected(tIndex),
                        trackType = group.type
                    )
                }
                when (group.type) {
                    C.TRACK_TYPE_VIDEO -> video.add(info)
                    C.TRACK_TYPE_AUDIO -> audio.add(info)
                    C.TRACK_TYPE_TEXT -> subs.add(info)
                }
            }
        }
        _uiState.update { it.copy(videoTracks = video, audioTracks = audio, subtitleTracks = subs) }
    }

    fun pauseAndSaveOnExit() {
        exoPlayer.pause()
        voiceEngine.stop()
        saveCurrentProgress()
        _uiState.update { it.copy(isLandscape = false, isLocked = false) }
    }

    private fun saveCurrentProgress() {
        val video = _uiState.value.video ?: return
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        viewModelScope.launch {
            libraryRepo.savePlaybackProgress(video.uri, pos, dur)
        }
    }

    override fun onCleared() {
        super.onCleared()
        saveCurrentProgress()
        exoPlayer.release()
        voiceEngine.release()
    }
}

fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%02d:%02d", minutes, seconds)
    }
}
