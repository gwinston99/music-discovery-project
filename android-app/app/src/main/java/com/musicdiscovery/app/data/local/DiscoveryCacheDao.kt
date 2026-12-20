package com.musicdiscovery.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface DiscoveryCacheDao {
    @Query("SELECT * FROM discovery_cache WHERE artistKey = :artistKey LIMIT 1")
    suspend fun getByArtistKey(artistKey: String): DiscoveryCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DiscoveryCacheEntity)

    @Query("DELETE FROM discovery_cache WHERE artistKey = :artistKey")
    suspend fun deleteByArtistKey(artistKey: String)
}
