package com.musicdiscovery.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "discovery_cache")
data class DiscoveryCacheEntity(
    @PrimaryKey
    val artistKey: String,
    val allMusicJson: String? = null,
    val discogsJson: String? = null,
    val archiveJson: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)
