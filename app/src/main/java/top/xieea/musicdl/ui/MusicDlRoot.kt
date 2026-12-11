package top.xieea.musicdl.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import top.xieea.musicdl.R
import top.xieea.musicdl.ui.downloads.DownloadsScreen
import top.xieea.musicdl.ui.history.HistoryDetailScreen
import top.xieea.musicdl.ui.history.HistoryScreen
import top.xieea.musicdl.ui.search.SearchScreen
import top.xieea.musicdl.ui.settings.SettingsScreen

private data class TopDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
)

private val topDestinations = listOf(
    TopDestination("search", R.string.nav_search, Icons.Filled.Search),
    TopDestination("history", R.string.nav_history, Icons.Filled.History),
    TopDestination("downloads", R.string.nav_downloads, Icons.Filled.Download),
    TopDestination("settings", R.string.nav_settings, Icons.Filled.Settings),
)

@Composable
fun MusicDlRoot() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = topDestinations.any { it.route == currentRoute }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    topDestinations.forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(destination.icon, contentDescription = null) },
                            label = { Text(stringResource(destination.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "search",
            modifier = Modifier.padding(innerPadding),
        ) {
            composable("search") {
                SearchScreen(
                    onSearchFinished = { recordId ->
                        navController.navigate("history/$recordId")
                    },
                )
            }
            composable("history") {
                HistoryScreen(onOpenRecord = { recordId -> navController.navigate("history/$recordId") })
            }
            composable(
                route = "history/{recordId}",
                arguments = listOf(navArgument("recordId") { type = NavType.LongType }),
            ) { entry ->
                HistoryDetailScreen(
                    recordId = entry.arguments?.getLong("recordId") ?: -1L,
                    onBack = { navController.popBackStack() },
                )
            }
            composable("downloads") { DownloadsScreen() }
            composable("settings") { SettingsScreen() }
        }
    }
}
