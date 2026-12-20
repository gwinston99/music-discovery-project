package com.musicdiscovery.app.data.repository

import com.musicdiscovery.app.BuildConfig
import com.musicdiscovery.app.data.local.DiscoveryCacheDao
import com.musicdiscovery.app.data.local.DiscoveryCacheEntity
import com.musicdiscovery.app.data.model.DiscogsCreditItem
import com.musicdiscovery.app.data.remote.DiscogsApi
import com.musicdiscovery.app.data.remote.asDisplayString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class DiscogsRepository(
    private val discogsApi: DiscogsApi,
    private val cacheDao: DiscoveryCacheDao,
    private val json: Json
) {
    suspend fun searchCredits(
        artist: String,
        forceRefresh: Boolean = false
    ): List<DiscogsCreditItem> {
        val key = SearchHistoryRepository.normalizeArtistKey(artist)
        val existingCache = cacheDao.getByArtistKey(key)
        val now = System.currentTimeMillis()

        if (!forceRefresh &&
            existingCache?.discogsJson != null &&
            now - existingCache.updatedAt < SearchHistoryRepository.CACHE_TTL_MS
        ) {
            runCatching {
                json.decodeFromString<List<DiscogsCreditItem>>(existingCache.discogsJson)
            }.getOrNull()?.let { return it }
        }

        val token = BuildConfig.DISCOGS_TOKEN.trim()
        if (token.isEmpty() || token.contains("YOUR_DISCOGS", ignoreCase = true)) {
            throw IllegalStateException(
                "DISCOGS_TOKEN is not configured in local.properties."
            )
        }

        val response = discogsApi.searchDatabase(
            query = artist.trim(),
            authorization = "Discogs token=$token"
        )

        val items = response.results
            .filter { it.title.isNotBlank() }
            .map { dto ->
                DiscogsCreditItem(
                    id = dto.id,
                    title = dto.title.trim(),
                    type = dto.type.ifBlank { "release" },
                    year = dto.year.asDisplayString(),
                    country = dto.country?.takeIf { it.isNotBlank() },
                    formats = dto.format.filter { it.isNotBlank() }.distinct(),
                    labels = dto.label.filter { it.isNotBlank() }.distinct().take(3),
                    genres = dto.genre.filter { it.isNotBlank() }.distinct(),
                    styles = dto.style.filter { it.isNotBlank() }.distinct().take(3)
                )
            }

        val latest = cacheDao.getByArtistKey(key) ?: DiscoveryCacheEntity(artistKey = key)
        cacheDao.upsert(
            latest.copy(
                discogsJson = json.encodeToString(items),
                updatedAt = now
            )
        )

        return items
    }
}
