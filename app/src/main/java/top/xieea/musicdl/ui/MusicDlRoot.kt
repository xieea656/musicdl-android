package top.xieea.musicdl.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.flow.flowOf
import top.xieea.musicdl.R
import top.xieea.musicdl.core.ServiceLocator
import top.xieea.musicdl.ui.common.StartupPermissionRequest
import top.xieea.musicdl.ui.downloads.DownloadsScreen
import top.xieea.musicdl.ui.history.HistoryDetailScreen
import top.xieea.musicdl.ui.history.HistoryScreen
import top.xieea.musicdl.ui.search.SearchScreen
import top.xieea.musicdl.ui.settings.SettingsScreen

private const val ROUTE_SEARCH = "search"
private const val ROUTE_HISTORY = "history"
private const val ROUTE_HISTORY_DETAIL = "history/{recordId}"
private const val ROUTE_DOWNLOADS = "downloads"
private const val ROUTE_SETTINGS = "settings"
private const val ARG_RECORD_ID = "recordId"

private data class TopDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
)

private val topDestinations = listOf(
    TopDestination(ROUTE_SEARCH, R.string.nav_search, Icons.Filled.Search),
    TopDestination(ROUTE_HISTORY, R.string.nav_history, Icons.Filled.History),
    TopDestination(ROUTE_DOWNLOADS, R.string.nav_downloads, Icons.Filled.Download),
    TopDestination(ROUTE_SETTINGS, R.string.nav_settings, Icons.Filled.Settings),
)

@Composable
fun MusicDlRoot() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = topDestinations.any { it.route == currentRoute }

    // Live badge with the number of queued/running downloads.
    val activeDownloadsFlow = remember {
        runCatching { ServiceLocator.downloads.activeTaskCount }.getOrElse { flowOf(0) }
    }
    val activeDownloads by activeDownloadsFlow.collectAsStateWithLifecycle(initialValue = 0)

    StartupPermissionRequest()

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    topDestinations.forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                if (destination.route == ROUTE_DOWNLOADS && activeDownloads > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge {
                                                Text(activeDownloads.toString())
                                            }
                                        },
                                    ) {
                                        Icon(imageVector = destination.icon, contentDescription = null)
                                    }
                                } else {
                                    Icon(imageVector = destination.icon, contentDescription = null)
                                }
                            },
                            label = { Text(stringResource(destination.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = ROUTE_SEARCH,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(ROUTE_SEARCH) {
                SearchScreen()
            }
            composable(ROUTE_HISTORY) {
                HistoryScreen(
                    onOpenRecord = { recordId ->
                        navController.navigate("history/$recordId")
                    },
                )
            }
            composable(
                route = ROUTE_HISTORY_DETAIL,
                arguments = listOf(navArgument(ARG_RECORD_ID) { type = NavType.LongType }),
            ) { entry ->
                HistoryDetailScreen(
                    recordId = entry.arguments?.getLong(ARG_RECORD_ID) ?: -1L,
                    onBack = {
                        navController.popBackStack()
                    },
                )
            }
            composable(ROUTE_DOWNLOADS) {
                DownloadsScreen()
            }
            composable(ROUTE_SETTINGS) {
                SettingsScreen()
            }
        }
    }
}
