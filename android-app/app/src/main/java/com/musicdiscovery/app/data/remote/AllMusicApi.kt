package com.musicdiscovery.app.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

interface AllMusicApi {
    @GET("allmusic")
    suspend fun getRelatedArtists(
        @Query("artist") artist: String
    ): AllMusicResponseDto

    @POST("curate")
    suspend fun curatePlaylist(
        @Body request: CuratePlaylistRequestDto
    ): CuratePlaylistResponseDto
}

@Serializable
data class AllMusicResponseDto(
    val artist: String = "",
    val url: String = "",
    @SerialName("similar_to")
    val similarTo: List<String> = emptyList(),
    @SerialName("influenced_by")
    val influencedBy: List<String> = emptyList(),
    val followers: List<String> = emptyList(),
    @SerialName("associated_with")
    val associatedWith: List<String> = emptyList()
)

@Serializable
data class CuratePlaylistRequestDto(
    @SerialName("seed_artist")
    val seedArtist: String,
    val artists: List<String>,
    @SerialName("include_seed_artist")
    val includeSeedArtist: Boolean,
    @SerialName("target_track_count")
    val targetTrackCount: Int,
    @SerialName("track_depth")
    val trackDepth: String,
    val mood: String? = null,
    @SerialName("vocal_preference")
    val vocalPreference: String,
    @SerialName("recording_setting")
    val recordingSetting: String
)

@Serializable
data class CuratedTrackDto(
    val artist: String = "",
    val title: String = "",
    @SerialName("search_query")
    val searchQuery: String = ""
)

@Serializable
data class CuratePlaylistResponseDto(
    val tracks: List<CuratedTrackDto> = emptyList()
)
