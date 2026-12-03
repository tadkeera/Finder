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
import androidx.compose.ui.text.style.TextAlign
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.DonutSmall
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import com.finder.smartfiles.ui.components.Ui
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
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
    data object Home : Destination("home", R.string.nav_home, Icons.Rounded.Home)
    data object Search : Destination("search", R.string.nav_search, Icons.Rounded.Search)
    data object Categories : Destination("categories", R.string.nav_categories, Icons.Rounded.GridView)
    data object Analyzer : Destination("analyzer", R.string.nav_analyzer, Icons.Rounded.DonutSmall)
    data object Settings : Destination("settings", R.string.nav_settings, Icons.Rounded.SettingsSuggest)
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
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        bottomBar.forEach { dest ->
                            val selected = currentRoute == dest.route
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        navController.navigate(dest.route.substringBefore("?")) {
                                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .background(
                                            if (selected) Ui.violet else Color.Transparent,
                                            RoundedCornerShape(13.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        dest.icon,
                                        contentDescription = null,
                                        tint = if (selected) Color.White
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    stringResource(dest.labelRes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) Ui.violet
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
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
