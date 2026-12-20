package com.musicdiscovery.app.data.repository

import com.musicdiscovery.app.data.model.PlaylistTrackCandidate
import com.musicdiscovery.app.data.model.TrackSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Shared in-memory draft holding tracks selected across Discovery tabs for the Playlist Builder.
 */
class PlaylistDraftStore {
    private val _seedArtist = MutableStateFlow("")
    val seedArtist: StateFlow<String> = _seedArtist.asStateFlow()

    private val _tracks = MutableStateFlow<List<PlaylistTrackCandidate>>(emptyList())
    val tracks: StateFlow<List<PlaylistTrackCandidate>> = _tracks.asStateFlow()

    fun setSeedArtist(artist: String) {
        _seedArtist.value = artist.trim()
    }

    fun addTrack(
        artist: String,
        title: String,
        source: TrackSource,
        youtubeVideoId: String? = null
    ): Boolean {
        val cleanArtist = artist.trim()
        val cleanTitle = title.trim()
        if (cleanArtist.isEmpty() && cleanTitle.isEmpty()) return false

        val duplicate = _tracks.value.any {
            it.artist.equals(cleanArtist, ignoreCase = true) &&
                it.title.equals(cleanTitle, ignoreCase = true)
        }
        if (duplicate) return false

        val candidate = PlaylistTrackCandidate(
            id = UUID.randomUUID().toString(),
            artist = cleanArtist.ifEmpty { _seedArtist.value },
            title = cleanTitle.ifEmpty { cleanArtist },
            source = source,
            youtubeVideoId = youtubeVideoId,
            isSelected = true
        )
        _tracks.update { it + candidate }
        return true
    }

    fun toggleSelection(trackId: String) {
        _tracks.update { list ->
            list.map { track ->
                if (track.id == trackId) track.copy(isSelected = !track.isSelected) else track
            }
        }
    }

    fun setAllSelected(selected: Boolean) {
        _tracks.update { list -> list.map { it.copy(isSelected = selected) } }
    }

    fun removeTrack(trackId: String) {
        _tracks.update { list -> list.filterNot { it.id == trackId } }
    }

    fun clearAll() {
        _tracks.value = emptyList()
    }
}
