package com.musicdiscovery.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.musicdiscovery.app.ui.navigation.MusicDiscoveryNavHost
import com.musicdiscovery.app.ui.theme.MusicDiscoveryTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as MusicDiscoveryApplication).container

        setContent {
            MusicDiscoveryTheme {
                MusicDiscoveryNavHost(container = container)
            }
        }
    }
}
