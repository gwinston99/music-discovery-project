package com.musicdiscovery.app.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Query

interface AllMusicApi {
    @GET("allmusic")
    suspend fun getRelatedArtists(
        @Query("artist") artist: String
    ): AllMusicResponseDto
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
