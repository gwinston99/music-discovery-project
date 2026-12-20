package com.musicdiscovery.app

import android.app.Application
import com.musicdiscovery.app.di.AppContainer

class MusicDiscoveryApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
