package com.musicdiscovery.app.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

interface DiscogsApi {
    @GET("database/search")
    suspend fun searchDatabase(
        @Query("q") query: String,
        @Query("type") type: String? = null,
        @Query("per_page") perPage: Int = 25,
        @Header("Authorization") authorization: String,
        @Header("User-Agent") userAgent: String = USER_AGENT
    ): DiscogsSearchResponseDto

    companion object {
        const val USER_AGENT = "MusicDiscoveryAndroid/1.0"
    }
}

@Serializable
data class DiscogsSearchResponseDto(
    val results: List<DiscogsSearchResultDto> = emptyList()
)

@Serializable
data class DiscogsSearchResultDto(
    val id: Long = 0L,
    val title: String = "",
    val type: String = "release",
    val year: JsonElement? = null,
    val country: String? = null,
    val format: List<String> = emptyList(),
    val label: List<String> = emptyList(),
    val genre: List<String> = emptyList(),
    val style: List<String> = emptyList(),
    @SerialName("resource_url")
    val resourceUrl: String? = null
)
