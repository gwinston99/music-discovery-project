package com.musicdiscovery.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.musicdiscovery.app.data.model.AllMusicLineage
import com.musicdiscovery.app.data.model.ArchiveRecording
import com.musicdiscovery.app.data.model.ArchiveTrack
import com.musicdiscovery.app.data.model.DiscogsCreditItem
import com.musicdiscovery.app.data.model.TrackSource
import com.musicdiscovery.app.data.repository.AllMusicRepository
import com.musicdiscovery.app.data.repository.ArchiveOrgRepository
import com.musicdiscovery.app.data.repository.DiscogsRepository
import com.musicdiscovery.app.data.repository.PlaylistDraftStore
import com.musicdiscovery.app.data.repository.SearchHistoryRepository
import com.musicdiscovery.app.di.AppContainer
import com.musicdiscovery.app.player.AudioPlaybackState
import com.musicdiscovery.app.player.LiveAudioPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscoveryUiState(
    val seedArtist: String = "",
    val isLoadingAllMusic: Boolean = false,
    val allMusic: AllMusicLineage? = null,
    val allMusicError: String? = null,
    val isLoadingDiscogs: Boolean = false,
    val discogsCredits: List<DiscogsCreditItem> = emptyList(),
    val discogsError: String? = null,
    val isLoadingArchive: Boolean = false,
    val archiveRecordings: List<ArchiveRecording> = emptyList(),
    val archiveError: String? = null
)

class DiscoveryViewModel(
    private val initialArtist: String,
    private val searchHistoryRepository: SearchHistoryRepository,
    private val allMusicRepository: AllMusicRepository,
    private val discogsRepository: DiscogsRepository,
    private val archiveOrgRepository: ArchiveOrgRepository,
    private val playlistDraftStore: PlaylistDraftStore,
    private val liveAudioPlayer: LiveAudioPlayer
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiscoveryUiState(seedArtist = initialArtist))
    val uiState: StateFlow<DiscoveryUiState> = _uiState.asStateFlow()

    val playbackState: StateFlow<AudioPlaybackState> = liveAudioPlayer.playbackState

    val playlistTrackCount: StateFlow<Int> = playlistDraftStore.tracks
        .map { tracks -> tracks.count { it.isSelected } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = 0
        )

    init {
        loadArtist(initialArtist, forceRefresh = false)
    }

    fun loadArtist(artist: String, forceRefresh: Boolean = false) {
        val cleaned = artist.trim()
        if (cleaned.isEmpty()) return

        playlistDraftStore.setSeedArtist(cleaned)
        viewModelScope.launch {
            searchHistoryRepository.recordSearch(cleaned)
        }

        _uiState.value = DiscoveryUiState(
            seedArtist = cleaned,
            isLoadingAllMusic = true,
            isLoadingDiscogs = true,
            isLoadingArchive = true
        )

        viewModelScope.launch {
            runCatching { allMusicRepository.getLineage(cleaned, forceRefresh) }
                .onSuccess { lineage ->
                    _uiState.update {
                        it.copy(
                            isLoadingAllMusic = false,
                            allMusic = lineage,
                            allMusicError = null
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoadingAllMusic = false,
                            allMusicError = error.localizedMessage ?: "Failed to load AllMusic data."
                        )
                    }
                }
        }

        viewModelScope.launch {
            runCatching { discogsRepository.searchCredits(cleaned, forceRefresh) }
                .onSuccess { credits ->
                    val genrePreview = credits
                        .flatMap { it.genres + it.styles }
                        .distinctBy { it.lowercase() }
                    if (genrePreview.isNotEmpty()) {
                        searchHistoryRepository.updateTagsPreview(cleaned, genrePreview)
                    }
                    _uiState.update {
                        it.copy(
                            isLoadingDiscogs = false,
                            discogsCredits = credits,
                            discogsError = null
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoadingDiscogs = false,
                            discogsError = error.localizedMessage ?: "Failed to load Discogs credits."
                        )
                    }
                }
        }

        viewModelScope.launch {
            runCatching { archiveOrgRepository.searchLiveRecordings(cleaned, forceRefresh) }
                .onSuccess { recordings ->
                    _uiState.update {
                        it.copy(
                            isLoadingArchive = false,
                            archiveRecordings = recordings,
                            archiveError = null
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoadingArchive = false,
                            archiveError = error.localizedMessage ?: "Failed to load Archive.org recordings."
                        )
                    }
                }
        }
    }

    fun refresh() {
        loadArtist(_uiState.value.seedArtist, forceRefresh = true)
    }

    fun addLineageArtistToPlaylist(artistName: String): Boolean {
        return playlistDraftStore.addTrack(
            artist = artistName,
            title = "$artistName essentials",
            source = TrackSource.LINEAGE
        )
    }

    fun addCreditToPlaylist(credit: DiscogsCreditItem): Boolean {
        val parts = credit.title.split(" - ", limit = 2)
        val artist = if (parts.size == 2) parts[0] else _uiState.value.seedArtist
        val title = if (parts.size == 2) parts[1] else credit.title
        return playlistDraftStore.addTrack(
            artist = artist,
            title = title,
            source = TrackSource.CREDITS
        )
    }

    fun addLiveTrackToPlaylist(track: ArchiveTrack): Boolean {
        return playlistDraftStore.addTrack(
            artist = track.artist,
            title = track.title,
            source = TrackSource.LIVE
        )
    }

    fun toggleTrackPlayback(track: ArchiveTrack) {
        liveAudioPlayer.toggleTrack(track)
    }

    fun togglePlayPause() {
        liveAudioPlayer.togglePlayPause()
    }

    fun seekTo(positionMs: Long) {
        liveAudioPlayer.seekTo(positionMs)
    }

    fun stopPlayback() {
        liveAudioPlayer.stop()
    }

    override fun onCleared() {
        liveAudioPlayer.release()
        super.onCleared()
    }

    companion object {
        fun factory(artist: String, container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return DiscoveryViewModel(
                        initialArtist = artist,
                        searchHistoryRepository = container.searchHistoryRepository,
                        allMusicRepository = container.allMusicRepository,
                        discogsRepository = container.discogsRepository,
                        archiveOrgRepository = container.archiveOrgRepository,
                        playlistDraftStore = container.playlistDraftStore,
                        liveAudioPlayer = container.createLiveAudioPlayer()
                    ) as T
                }
            }
    }
}
