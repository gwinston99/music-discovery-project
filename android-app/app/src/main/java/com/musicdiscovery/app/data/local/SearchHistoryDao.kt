package com.musicdiscovery.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY lastSearchedAt DESC LIMIT 30")
    fun observeRecentSearches(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: SearchHistoryEntity)

    @Query("UPDATE search_history SET tagsPreview = :tagsPreview WHERE artistKey = :artistKey")
    suspend fun updateTagsPreview(artistKey: String, tagsPreview: String)

    @Query("DELETE FROM search_history WHERE artistKey = :artistKey")
    suspend fun deleteByKey(artistKey: String)

    @Query("DELETE FROM search_history")
    suspend fun clearAll()
}
