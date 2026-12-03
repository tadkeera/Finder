package com.finder.smartfiles.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Category
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.finder.smartfiles.R
import com.finder.smartfiles.ui.analyzer.AnalyzerScreen
import com.finder.smartfiles.ui.categories.CategoriesScreen
import com.finder.smartfiles.ui.explorer.ExplorerScreen
import com.finder.smartfiles.ui.viewer.ImageViewerScreen
import com.finder.smartfiles.ui.trash.TrashScreen
import com.finder.smartfiles.ui.home.HomeScreen
import com.finder.smartfiles.ui.search.SearchScreen
import com.finder.smartfiles.ui.settings.SettingsScreen

sealed class Destination(val route: String, val labelRes: Int, val icon: ImageVector) {
    data object Home : Destination("home", R.string.nav_home, Icons.Filled.Home)
    data object Search : Destination("search", R.string.nav_search, Icons.Filled.Search)
    data object Categories : Destination("categories", R.string.nav_categories, Icons.Filled.Category)
    data object Analyzer : Destination("analyzer", R.string.nav_analyzer, Icons.Filled.Analytics)
    data object Settings : Destination("settings", R.string.nav_settings, Icons.Filled.Settings)
    data object Explorer : Destination("explorer?path={path}", R.string.nav_explorer, Icons.Filled.Folder)
}

private val bottomBar = listOf(
    Destination.Home, Destination.Search, Destination.Categories,
    Destination.Analyzer, Destination.Settings
)

@Composable
fun FinderNavHost() {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    /** Open the in-app explorer at a real folder path. */
    fun openFolderInApp(path: String) {
        navController.navigate("explorer?path=${Uri.encode(path)}")
    }

    /** Open the in-app image viewer. */
    fun openImageInApp(path: String) {
        navController.navigate("viewer?path=${Uri.encode(path)}")
    }

    Scaffold(
        bottomBar = {
            if (currentRoute?.startsWith("explorer") != true && currentRoute?.startsWith("viewer") != true) {
                NavigationBar {
                    bottomBar.forEach { dest ->
                        NavigationBarItem(
                            selected = currentRoute == dest.route,
                            onClick = {
                                navController.navigate(dest.route.substringBefore("?")) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(dest.icon, contentDescription = null) },
                            label = { Text(stringResource(dest.labelRes)) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Destination.Home.route,
            modifier = Modifier.padding(padding)
        ) {
            composable(Destination.Home.route) {
                HomeScreen(
                    onOpenExplorer = { openFolderInApp("") },
                    onOpenImage = ::openImageInApp,
                    onOpenCategory = { cat ->
                        if (cat.isBlank()) navController.navigate("categories")
                        else navController.navigate("categories?cat=$cat")
                    },
                    onOpenTrash = { navController.navigate("trash") }
                )
            }
            composable(Destination.Search.route) {
                SearchScreen(onOpenFolder = ::openFolderInApp, onOpenImage = ::openImageInApp)
            }
            composable(Destination.Categories.route) {
                CategoriesScreen(onOpenFolder = ::openFolderInApp, onOpenImage = ::openImageInApp)
            }
            composable(
                route = "categories?cat={cat}",
                arguments = listOf(navArgument("cat") { type = NavType.StringType; defaultValue = "" })
            ) { entry ->
                CategoriesScreen(
                    initialCategory = entry.arguments?.getString("cat")?.ifBlank { null },
                    onOpenFolder = ::openFolderInApp,
                    onOpenImage = ::openImageInApp
                )
            }
            composable(Destination.Analyzer.route) { AnalyzerScreen() }
            composable(Destination.Settings.route) { SettingsScreen(onOpenTrash = { navController.navigate("trash") }) }
            composable(
                route = Destination.Explorer.route,
                arguments = listOf(navArgument("path") { type = NavType.StringType; defaultValue = "" })
            ) { entry ->
                ExplorerScreen(
                    initialPath = entry.arguments?.getString("path"),
                    onBack = { navController.popBackStack() },
                    onOpenImage = ::openImageInApp
                )
            }
            composable(
                route = "viewer?path={path}",
                arguments = listOf(navArgument("path") { type = NavType.StringType; defaultValue = "" })
            ) { entry ->
                ImageViewerScreen(
                    path = entry.arguments?.getString("path"),
                    onBack = { navController.popBackStack() }
                )
            }
            composable("trash") {
                TrashScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}
