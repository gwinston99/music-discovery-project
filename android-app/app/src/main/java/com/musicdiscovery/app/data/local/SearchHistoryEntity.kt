package com.musicdiscovery.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey
    val artistKey: String,
    val displayName: String,
    val lastSearchedAt: Long,
    val tagsPreview: String = ""
)
