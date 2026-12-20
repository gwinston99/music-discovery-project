package com.musicdiscovery.app.data.repository

import com.musicdiscovery.app.data.local.SearchHistoryDao
import com.musicdiscovery.app.data.local.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow

class SearchHistoryRepository(
    private val searchHistoryDao: SearchHistoryDao
) {
    fun observeRecentSearches(): Flow<List<SearchHistoryEntity>> =
        searchHistoryDao.observeRecentSearches()

    suspend fun recordSearch(artist: String) {
        val cleaned = artist.trim()
        if (cleaned.isEmpty()) return
        searchHistoryDao.upsert(
            SearchHistoryEntity(
                artistKey = normalizeArtistKey(cleaned),
                displayName = cleaned,
                lastSearchedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateTagsPreview(artist: String, tags: List<String>) {
        if (tags.isEmpty()) return
        val preview = tags.take(4).joinToString(" • ")
        searchHistoryDao.updateTagsPreview(
            artistKey = normalizeArtistKey(artist),
            tagsPreview = preview
        )
    }

    suspend fun deleteSearch(artistKey: String) {
        searchHistoryDao.deleteByKey(artistKey)
    }

    suspend fun clearHistory() {
        searchHistoryDao.clearAll()
    }

    companion object {
        const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L

        fun normalizeArtistKey(artist: String): String =
            artist.trim().lowercase()
    }
}
