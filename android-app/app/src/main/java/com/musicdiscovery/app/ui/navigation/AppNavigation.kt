package com.musicdiscovery.app.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.musicdiscovery.app.di.AppContainer
import com.musicdiscovery.app.ui.screens.DiscoveryScreen
import com.musicdiscovery.app.ui.screens.PlaylistBuilderScreen
import com.musicdiscovery.app.ui.screens.SeedSearchScreen
import com.musicdiscovery.app.ui.viewmodel.DiscoveryViewModel
import com.musicdiscovery.app.ui.viewmodel.PlaylistBuilderViewModel
import com.musicdiscovery.app.ui.viewmodel.SeedSearchViewModel

private object Routes {
    const val SEED_SEARCH = "seed_search"
    const val DISCOVERY = "discovery/{artist}"
    const val PLAYLIST_BUILDER = "playlist_builder"

    fun discovery(artist: String): String = "discovery/${Uri.encode(artist)}"
}

@Composable
fun MusicDiscoveryNavHost(container: AppContainer) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = Routes.SEED_SEARCH
    ) {
        composable(Routes.SEED_SEARCH) {
            val viewModel: SeedSearchViewModel = viewModel(
                factory = SeedSearchViewModel.factory(container.searchHistoryRepository)
            )
            SeedSearchScreen(
                viewModel = viewModel,
                onArtistSelected = { artist ->
                    navController.navigate(Routes.discovery(artist))
                }
            )
        }

        composable(
            route = Routes.DISCOVERY,
            arguments = listOf(
                navArgument("artist") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val encodedArtist = backStackEntry.arguments?.getString("artist").orEmpty()
            val artist = Uri.decode(encodedArtist)
            val viewModel: DiscoveryViewModel = viewModel(
                key = "discovery_$artist",
                factory = DiscoveryViewModel.factory(artist, container)
            )
            DiscoveryScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() },
                onPivotToArtist = { nextArtist ->
                    navController.navigate(Routes.discovery(nextArtist))
                },
                onOpenPlaylistBuilder = {
                    navController.navigate(Routes.PLAYLIST_BUILDER)
                }
            )
        }

        composable(Routes.PLAYLIST_BUILDER) {
            val viewModel: PlaylistBuilderViewModel = viewModel(
                factory = PlaylistBuilderViewModel.factory(container)
            )
            PlaylistBuilderScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
