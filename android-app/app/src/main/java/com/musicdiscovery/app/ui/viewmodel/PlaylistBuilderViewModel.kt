package com.musicdiscovery.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.musicdiscovery.app.data.model.CreatedPlaylistResult
import com.musicdiscovery.app.data.model.PlaylistPrivacy
import com.musicdiscovery.app.data.model.PlaylistTrackCandidate
import com.musicdiscovery.app.data.model.TrackSource
import com.musicdiscovery.app.data.repository.PlaylistDraftStore
import com.musicdiscovery.app.data.repository.YouTubeRepository
import com.musicdiscovery.app.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

data class PlaylistBuilderUiState(
    val playlistTitle: String = "",
    val playlistDescription: String = "Curated with Music Discovery",
    val privacy: PlaylistPrivacy = PlaylistPrivacy.PRIVATE,
    val customArtistInput: String = "",
    val customTrackInput: String = "",
    val isSaving: Boolean = false,
    val progressMessage: String? = null,
    val errorMessage: String? = null,
    val createdPlaylist: CreatedPlaylistResult? = null
)

class PlaylistBuilderViewModel(
    private val playlistDraftStore: PlaylistDraftStore,
    private val youTubeRepository: YouTubeRepository
) : ViewModel() {

    val tracks: StateFlow<List<PlaylistTrackCandidate>> = playlistDraftStore.tracks

    private val _uiState = MutableStateFlow(
        PlaylistBuilderUiState(
            playlistTitle = buildDefaultTitle(playlistDraftStore.seedArtist.value)
        )
    )
    val uiState: StateFlow<PlaylistBuilderUiState> = _uiState.asStateFlow()

    fun onTitleChange(title: String) {
        _uiState.update { it.copy(playlistTitle = title, errorMessage = null) }
    }

    fun onDescriptionChange(description: String) {
        _uiState.update { it.copy(playlistDescription = description) }
    }

    fun onPrivacyChange(privacy: PlaylistPrivacy) {
        _uiState.update { it.copy(privacy = privacy) }
    }

    fun onCustomArtistChange(value: String) {
        _uiState.update { it.copy(customArtistInput = value) }
    }

    fun onCustomTrackChange(value: String) {
        _uiState.update { it.copy(customTrackInput = value) }
    }

    fun addCustomTrack() {
        val state = _uiState.value
        val artist = state.customArtistInput.trim().ifEmpty { playlistDraftStore.seedArtist.value }
        val title = state.customTrackInput.trim()
        if (title.isEmpty()) return

        playlistDraftStore.addTrack(
            artist = artist,
            title = title,
            source = TrackSource.CUSTOM
        )
        _uiState.update { it.copy(customTrackInput = "", customArtistInput = "") }
    }

    fun toggleTrackSelection(trackId: String) {
        playlistDraftStore.toggleSelection(trackId)
    }

    fun setAllSelected(selected: Boolean) {
        playlistDraftStore.setAllSelected(selected)
    }

    fun removeTrack(trackId: String) {
        playlistDraftStore.removeTrack(trackId)
    }

    fun setProgress(message: String) {
        _uiState.update { it.copy(isSaving = true, progressMessage = message, errorMessage = null) }
    }

    fun setError(message: String) {
        _uiState.update { it.copy(isSaving = false, progressMessage = null, errorMessage = message) }
    }

    fun clearStatus() {
        _uiState.update { it.copy(errorMessage = null, progressMessage = null) }
    }

    fun savePlaylistWithAccessToken(
        accessToken: String,
        onPlaylistCreated: (CreatedPlaylistResult) -> Unit
    ) {
        val state = _uiState.value
        val selectedTracks = tracks.value.filter { it.isSelected }
        val title = state.playlistTitle.trim().ifEmpty {
            buildDefaultTitle(playlistDraftStore.seedArtist.value)
        }

        if (selectedTracks.isEmpty()) {
            setError("Select at least one track before saving to YouTube Music.")
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSaving = true,
                    progressMessage = "Authorizing with YouTube Music...",
                    errorMessage = null,
                    createdPlaylist = null
                )
            }

            runCatching {
                youTubeRepository.createPlaylistWithTracks(
                    accessToken = accessToken,
                    title = title,
                    description = state.playlistDescription,
                    privacy = state.privacy,
                    tracks = selectedTracks,
                    onProgress = { progress ->
                        _uiState.update { it.copy(progressMessage = progress) }
                    }
                )
            }.onSuccess { result ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        progressMessage = null,
                        errorMessage = null,
                        createdPlaylist = result
                    )
                }
                onPlaylistCreated(result)
            }.onFailure { error ->
                val detail = if (error is HttpException) {
                    val body = runCatching { error.response()?.errorBody()?.string() }.getOrNull()
                    val snippet = body?.take(240)?.trim().orEmpty()
                    if (snippet.isNotEmpty()) "YouTube API HTTP ${error.code()}: $snippet"
                    else "YouTube API HTTP ${error.code()}: ${error.message()}"
                } else {
                    error.localizedMessage ?: "Failed to create YouTube Music playlist."
                }
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        progressMessage = null,
                        errorMessage = detail
                    )
                }
            }
        }
    }

    private fun buildDefaultTitle(seedArtist: String): String {
        return if (seedArtist.isNotBlank()) {
            "$seedArtist Discovery Mix"
        } else {
            "Music Discovery Mix"
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return PlaylistBuilderViewModel(
                        playlistDraftStore = container.playlistDraftStore,
                        youTubeRepository = container.youTubeRepository
                    ) as T
                }
            }
    }
}
