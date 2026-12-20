package com.musicdiscovery.app.data.repository

import com.musicdiscovery.app.data.local.DiscoveryCacheDao
import com.musicdiscovery.app.data.local.DiscoveryCacheEntity
import com.musicdiscovery.app.data.model.AllMusicLineage
import com.musicdiscovery.app.data.remote.AllMusicApi
import com.musicdiscovery.app.data.remote.NetworkModule
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AllMusicRepository(
    private val allMusicApi: AllMusicApi,
    private val cacheDao: DiscoveryCacheDao,
    private val json: Json
) {
    suspend fun getLineage(artist: String, forceRefresh: Boolean = false): AllMusicLineage {
        val key = SearchHistoryRepository.normalizeArtistKey(artist)
        val existingCache = cacheDao.getByArtistKey(key)
        val now = System.currentTimeMillis()

        if (!forceRefresh &&
            existingCache?.allMusicJson != null &&
            now - existingCache.updatedAt < SearchHistoryRepository.CACHE_TTL_MS
        ) {
            runCatching {
                json.decodeFromString<AllMusicLineage>(existingCache.allMusicJson)
            }.getOrNull()?.let { return it }
        }

        if (!NetworkModule.isAllMusicConfigured()) {
            throw IllegalStateException(
                "ALLMUSIC_CLOUD_RUN_URL is not configured in local.properties."
            )
        }

        val dto = allMusicApi.getRelatedArtists(artist.trim())
        val lineage = AllMusicLineage(
            artist = dto.artist.ifBlank { artist.trim() },
            url = dto.url,
            similarTo = dto.similarTo,
            influencedBy = dto.influencedBy,
            followers = dto.followers,
            associatedWith = dto.associatedWith
        )

        val latest = cacheDao.getByArtistKey(key) ?: DiscoveryCacheEntity(artistKey = key)
        cacheDao.upsert(
            latest.copy(
                allMusicJson = json.encodeToString(lineage),
                updatedAt = now
            )
        )

        return lineage
    }
}
