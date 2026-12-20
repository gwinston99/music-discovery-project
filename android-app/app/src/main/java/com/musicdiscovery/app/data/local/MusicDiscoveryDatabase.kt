package com.musicdiscovery.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SearchHistoryEntity::class,
        DiscoveryCacheEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class MusicDiscoveryDatabase : RoomDatabase() {
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun discoveryCacheDao(): DiscoveryCacheDao

    companion object {
        private const val DATABASE_NAME = "music_discovery.db"

        fun create(context: Context): MusicDiscoveryDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                MusicDiscoveryDatabase::class.java,
                DATABASE_NAME
            ).fallbackToDestructiveMigration().build()
        }
    }
}
