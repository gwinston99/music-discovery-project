package com.musicdiscovery.app.di

import android.content.Context
import com.musicdiscovery.app.data.local.MusicDiscoveryDatabase
import com.musicdiscovery.app.data.remote.NetworkModule
import com.musicdiscovery.app.data.repository.AllMusicRepository
import com.musicdiscovery.app.data.repository.ArchiveOrgRepository
import com.musicdiscovery.app.data.repository.DiscogsRepository
import com.musicdiscovery.app.data.repository.PlaylistDraftStore
import com.musicdiscovery.app.data.repository.SearchHistoryRepository
import com.musicdiscovery.app.data.repository.YouTubeRepository
import com.musicdiscovery.app.player.LiveAudioPlayer

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    private val database: MusicDiscoveryDatabase = MusicDiscoveryDatabase.create(appContext)
    private val okHttpClient = NetworkModule.createOkHttpClient()
    private val json = NetworkModule.json

    private val allMusicApi = NetworkModule.createAllMusicApi(okHttpClient)
    private val discogsApi = NetworkModule.createDiscogsApi(okHttpClient)
    private val archiveOrgApi = NetworkModule.createArchiveOrgApi(okHttpClient)
    private val youTubeApi = NetworkModule.createYouTubeApi(okHttpClient)

    val searchHistoryRepository = SearchHistoryRepository(database.searchHistoryDao())

    val allMusicRepository = AllMusicRepository(
        allMusicApi = allMusicApi,
        cacheDao = database.discoveryCacheDao(),
        json = json
    )

    val discogsRepository = DiscogsRepository(
        discogsApi = discogsApi,
        cacheDao = database.discoveryCacheDao(),
        json = json
    )

    val archiveOrgRepository = ArchiveOrgRepository(
        archiveOrgApi = archiveOrgApi,
        cacheDao = database.discoveryCacheDao(),
        json = json
    )

    val youTubeRepository = YouTubeRepository(
        youTubeApi = youTubeApi,
        allMusicApi = allMusicApi
    )

    val playlistDraftStore = PlaylistDraftStore()

    fun createLiveAudioPlayer(): LiveAudioPlayer = LiveAudioPlayer(appContext)
}
