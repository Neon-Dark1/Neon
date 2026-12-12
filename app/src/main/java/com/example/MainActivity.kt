package com.example

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.ClipsScreen
import com.example.ui.ClipsViewModel
import com.example.ui.HomeScreen
import com.example.ui.StudioScreen
import com.example.ui.StudioViewModel
import com.example.ui.theme.RyzenDvStudioTheme
import kotlinx.serialization.Serializable

@Serializable
object HomeRoute

@Serializable
data class StudioRoute(val videoUriString: String)

@Serializable
object ClipsRoute

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RyzenDvStudioTheme {
                RyzenDvStudioNavHost()
            }
        }
    }
}

@Composable
private fun RyzenDvStudioNavHost() {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = HomeRoute
    ) {
        composable<HomeRoute> {
            HomeScreen(
                onVideoPicked = { uri ->
                    navController.navigate(StudioRoute(videoUriString = uri.toString()))
                },
                onOpenClips = {
                    navController.navigate(ClipsRoute)
                }
            )
        }

        composable<StudioRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<StudioRoute>()
            val studioViewModel: StudioViewModel = viewModel()
            StudioScreen(
                videoUri = Uri.parse(route.videoUriString),
                viewModel = studioViewModel,
                onBack = { navController.popBackStack() },
                onViewClips = {
                    navController.navigate(ClipsRoute) {
                        launchSingleTop = true
                    }
                }
            )
        }

        composable<ClipsRoute> {
            val clipsViewModel: ClipsViewModel = viewModel()
            ClipsScreen(
                viewModel = clipsViewModel,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
