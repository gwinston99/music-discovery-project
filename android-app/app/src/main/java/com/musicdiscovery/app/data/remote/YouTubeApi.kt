package com.musicdiscovery.app.data.remote

import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query

interface YouTubeApi {
    @POST("youtube/v3/playlists")
    suspend fun createPlaylist(
        @Header("Authorization") bearerToken: String,
        @Query("part") part: String = "snippet,status",
        @Body body: CreateYouTubePlaylistRequest
    ): YouTubePlaylistResponseDto

    @POST("youtube/v3/playlistItems")
    suspend fun addPlaylistItem(
        @Header("Authorization") bearerToken: String,
        @Query("part") part: String = "snippet",
        @Body body: AddYouTubePlaylistItemRequest
    ): YouTubePlaylistItemResponseDto

    @GET("youtube/v3/search")
    suspend fun searchMusicVideo(
        @Header("Authorization") bearerToken: String,
        @Query("part") part: String = "snippet",
        @Query("q") query: String,
        @Query("type") type: String = "video",
        @Query("videoCategoryId") videoCategoryId: String = "10",
        @Query("maxResults") maxResults: Int = 1
    ): YouTubeSearchResponseDto
}

@Serializable
data class CreateYouTubePlaylistRequest(
    val snippet: YouTubePlaylistSnippetRequest,
    val status: YouTubePlaylistStatusRequest
)

@Serializable
data class YouTubePlaylistSnippetRequest(
    val title: String,
    val description: String = ""
)

@Serializable
data class YouTubePlaylistStatusRequest(
    val privacyStatus: String = "private"
)

@Serializable
data class YouTubePlaylistResponseDto(
    val id: String,
    val snippet: YouTubePlaylistSnippetResponseDto? = null
)

@Serializable
data class YouTubePlaylistSnippetResponseDto(
    val title: String = "",
    val description: String = ""
)

@Serializable
data class AddYouTubePlaylistItemRequest(
    val snippet: YouTubePlaylistItemSnippetRequest
)

@Serializable
data class YouTubePlaylistItemSnippetRequest(
    val playlistId: String,
    val resourceId: YouTubeResourceId
)

@Serializable
data class YouTubeResourceId(
    val kind: String = "youtube#video",
    val videoId: String
)

@Serializable
data class YouTubePlaylistItemResponseDto(
    val id: String = ""
)

@Serializable
data class YouTubeSearchResponseDto(
    val items: List<YouTubeSearchItemDto> = emptyList()
)

@Serializable
data class YouTubeSearchItemDto(
    val id: YouTubeSearchItemIdDto? = null,
    val snippet: YouTubeSearchItemSnippetDto? = null
)

@Serializable
data class YouTubeSearchItemIdDto(
    val videoId: String? = null
)

@Serializable
data class YouTubeSearchItemSnippetDto(
    val title: String = "",
    val channelTitle: String = ""
)
