package com.example.ui.library

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.DubbingLanguage
import com.example.ai.DubbingMode
import com.example.data.AppDatabase
import com.example.data.UserDubPreferences
import com.example.data.UserPreferencesRepository
import com.example.data.VideoItemEntity
import com.example.data.VideoLibraryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibraryFilter(val label: String) {
    ALL("All"),
    MOVIES("Movies / Long"),
    SHORTS("Shorts"),
    DUBBED("AI Dubbed"),
    STREAMS("Streams")
}

data class LibraryUiState(
    val videos: List<VideoItemEntity> = emptyList(),
    val filteredVideos: List<VideoItemEntity> = emptyList(),
    val filter: LibraryFilter = LibraryFilter.ALL,
    val searchQuery: String = "",
    val preferences: UserDubPreferences = UserDubPreferences(),
    val isImporting: Boolean = false,
    val statusMessage: String? = null
)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val repository = VideoLibraryRepository(application, database)
    private val prefsRepo = UserPreferencesRepository(application)

    private val filterFlow = MutableStateFlow(LibraryFilter.ALL)
    private val searchFlow = MutableStateFlow("")
    private val importingFlow = MutableStateFlow(false)
    private val messageFlow = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            repository.seedDemoShowcaseIfEmpty()
        }
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        repository.observeVideos(),
        filterFlow,
        searchFlow,
        prefsRepo.preferences,
        importingFlow,
        messageFlow
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val allVideos = values[0] as List<VideoItemEntity>
        val filter = values[1] as LibraryFilter
        val query = values[2] as String
        val prefs = values[3] as UserDubPreferences
        val importing = values[4] as Boolean
        val message = values[5] as String?

        val filtered = allVideos.filter { video ->
            val matchesQuery = query.isBlank() ||
                video.title.contains(query, ignoreCase = true)
            val matchesFilter = when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.MOVIES -> video.durationMs >= 180_000L
                LibraryFilter.SHORTS -> video.durationMs in 1L until 180_000L
                LibraryFilter.DUBBED -> video.cachedDubLanguages.isNotBlank()
                LibraryFilter.STREAMS -> video.isNetworkStream
            }
            matchesQuery && matchesFilter
        }

        LibraryUiState(
            videos = allVideos,
            filteredVideos = filtered,
            filter = filter,
            searchQuery = query,
            preferences = prefs,
            isImporting = importing,
            statusMessage = message
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LibraryUiState()
    )

    fun setFilter(filter: LibraryFilter) {
        filterFlow.value = filter
    }

    fun setSearchQuery(query: String) {
        searchFlow.value = query
    }

    fun setDefaultTargetLanguage(language: DubbingLanguage) {
        viewModelScope.launch { prefsRepo.setTargetLanguage(language) }
    }

    fun setDefaultDubbingMode(mode: DubbingMode) {
        viewModelScope.launch { prefsRepo.setDubbingMode(mode) }
    }

    fun importLocalVideo(uri: Uri, onReadyToPlay: (VideoItemEntity) -> Unit) {
        viewModelScope.launch {
            importingFlow.value = true
            try {
                val added = repository.addLocalVideo(uri)
                onReadyToPlay(added)
            } catch (e: Exception) {
                messageFlow.value = e.localizedMessage ?: "Failed to load selected video."
            } finally {
                importingFlow.value = false
            }
        }
    }

    fun addNetworkUrl(url: String, title: String, onReadyToPlay: (VideoItemEntity) -> Unit) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            messageFlow.value = "Enter a valid http:// or https:// video stream URL."
            return
        }
        viewModelScope.launch {
            val item = repository.addNetworkStream(trimmed, title)
            onReadyToPlay(item)
        }
    }

    fun deleteVideo(uri: String) {
        viewModelScope.launch {
            repository.removeVideo(uri)
        }
    }

    fun clearMessage() {
        messageFlow.value = null
    }
}
