package com.musicdiscovery.app.data.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface ArchiveOrgApi {
    @GET("advancedsearch.php")
    suspend fun searchLiveRecordings(
        @Query("q") query: String,
        @Query("fl[]") fields: List<String> = listOf(
            "identifier",
            "title",
            "creator",
            "date",
            "venue"
        ),
        @Query("sort[]") sort: List<String> = listOf("downloads desc"),
        @Query("rows") rows: Int = 8,
        @Query("page") page: Int = 1,
        @Query("output") output: String = "json"
    ): ArchiveSearchResponseDto

    @GET("metadata/{identifier}")
    suspend fun getMetadata(
        @Path("identifier") identifier: String
    ): ArchiveMetadataResponseDto
}

@Serializable
data class ArchiveSearchResponseDto(
    val response: ArchiveSearchDocsWrapperDto? = null
)

@Serializable
data class ArchiveSearchDocsWrapperDto(
    val docs: List<ArchiveSearchDocDto> = emptyList()
)

@Serializable
data class ArchiveSearchDocDto(
    val identifier: String = "",
    val title: JsonElement? = null,
    val creator: JsonElement? = null,
    val date: JsonElement? = null,
    val venue: JsonElement? = null
)

@Serializable
data class ArchiveMetadataResponseDto(
    val metadata: ArchiveItemMetadataDto? = null,
    val files: List<ArchiveFileDto> = emptyList()
)

@Serializable
data class ArchiveItemMetadataDto(
    val identifier: String? = null,
    val title: JsonElement? = null,
    val creator: JsonElement? = null,
    val date: JsonElement? = null,
    val venue: JsonElement? = null
)

@Serializable
data class ArchiveFileDto(
    val name: String? = null,
    val format: String? = null,
    val title: JsonElement? = null,
    val creator: JsonElement? = null,
    val track: JsonElement? = null,
    val length: JsonElement? = null
)

fun JsonElement?.asDisplayString(): String? {
    return when (this) {
        is JsonPrimitive -> contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        is JsonArray -> mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(", ")
            .takeIf { it.isNotEmpty() }
        else -> null
    }
}
