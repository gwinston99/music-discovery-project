package com.musicdiscovery.app.data.repository

import com.musicdiscovery.app.data.model.CreatedPlaylistResult
import com.musicdiscovery.app.data.model.PlaylistPrivacy
import com.musicdiscovery.app.data.model.PlaylistTrackCandidate
import com.musicdiscovery.app.data.remote.AddYouTubePlaylistItemRequest
import com.musicdiscovery.app.data.remote.CreateYouTubePlaylistRequest
import com.musicdiscovery.app.data.remote.YouTubeApi
import com.musicdiscovery.app.data.remote.YouTubePlaylistItemSnippetRequest
import com.musicdiscovery.app.data.remote.YouTubePlaylistSnippetRequest
import com.musicdiscovery.app.data.remote.YouTubePlaylistStatusRequest
import com.musicdiscovery.app.data.remote.YouTubeResourceId

class YouTubeRepository(
    private val youTubeApi: YouTubeApi
) {
    suspend fun createPlaylistWithTracks(
        accessToken: String,
        title: String,
        description: String,
        privacy: PlaylistPrivacy,
        tracks: List<PlaylistTrackCandidate>,
        onProgress: (String) -> Unit = {}
    ): CreatedPlaylistResult {
        val bearer = "Bearer $accessToken"
        onProgress("Creating YouTube Music playlist...")

        val createdPlaylist = youTubeApi.createPlaylist(
            bearerToken = bearer,
            body = CreateYouTubePlaylistRequest(
                snippet = YouTubePlaylistSnippetRequest(
                    title = title.trim(),
                    description = description.trim()
                ),
                status = YouTubePlaylistStatusRequest(
                    privacyStatus = privacy.apiValue
                )
            )
        )

        var addedCount = 0
        val skipped = mutableListOf<String>()

        tracks.forEachIndexed { index, track ->
            onProgress("Adding track ${index + 1} of ${tracks.size}: ${track.title}")
            val videoId = track.youtubeVideoId ?: resolveVideoId(bearer, track.searchQuery)
            if (videoId.isNullOrBlank()) {
                skipped.add(track.searchQuery)
                return@forEachIndexed
            }

            val inserted = runCatching {
                youTubeApi.addPlaylistItem(
                    bearerToken = bearer,
                    body = AddYouTubePlaylistItemRequest(
                        snippet = YouTubePlaylistItemSnippetRequest(
                            playlistId = createdPlaylist.id,
                            resourceId = YouTubeResourceId(videoId = videoId)
                        )
                    )
                )
            }.isSuccess

            if (inserted) {
                addedCount++
            } else {
                skipped.add(track.searchQuery)
            }
        }

        return CreatedPlaylistResult(
            playlistId = createdPlaylist.id,
            title = createdPlaylist.snippet?.title?.ifBlank { title.trim() } ?: title.trim(),
            addedTrackCount = addedCount,
            skippedTracks = skipped
        )
    }

    private suspend fun resolveVideoId(bearerToken: String, query: String): String? {
        return runCatching {
            youTubeApi.searchMusicVideo(
                bearerToken = bearerToken,
                query = query
            ).items.firstOrNull()?.id?.videoId
        }.getOrNull()
    }
}
