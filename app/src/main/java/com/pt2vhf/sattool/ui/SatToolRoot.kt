package com.pt2vhf.sattool.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.pt2vhf.sattool.R
import com.pt2vhf.sattool.ui.screens.LogScreen
import com.pt2vhf.sattool.ui.screens.MapScreen
import com.pt2vhf.sattool.ui.screens.OnboardingScreen
import com.pt2vhf.sattool.ui.screens.SplashScreen
import com.pt2vhf.sattool.ui.screens.SatelliteDetailScreen
import com.pt2vhf.sattool.ui.screens.SdrScreen
import com.pt2vhf.sattool.ui.screens.SstvScreen
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.pt2vhf.sattool.ui.screens.PassesScreen
import com.pt2vhf.sattool.ui.screens.PointingScreen
import com.pt2vhf.sattool.ui.screens.SatellitesScreen
import com.pt2vhf.sattool.ui.screens.SettingsScreen
import com.pt2vhf.sattool.ui.screens.TrackScreen

private data class Tab(val route: String, @StringRes val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab("passes", R.string.tab_passes, Icons.Filled.Schedule),
    Tab("sats", R.string.tab_sats, Icons.Filled.SatelliteAlt),
    Tab("map", R.string.tab_map, Icons.Filled.Map),
    Tab("log", R.string.tab_log, Icons.Filled.Book),
    Tab("settings", R.string.tab_settings, Icons.Filled.Settings),
)

@Composable
fun SatToolRoot(vm: MainViewModel, trackRequest: Int, onTrackHandled: () -> Unit) {
    var splashDone by rememberSaveable { mutableStateOf(false) }
    if (!splashDone) {
        SplashScreen { splashDone = true }
        return
    }
    val stored by vm.storedSettings.collectAsStateWithLifecycle()
    val current = stored ?: return // still reading settings
    // Users of earlier versions already have a callsign and are asked only for the e-mail.
    if (current.callsign.isBlank() || current.email.isBlank()) {
        OnboardingScreen(current.callsign) { call, email -> vm.updateSettings { it.copy(callsign = call, email = email) } }
        return
    }
    MainNav(vm, trackRequest, onTrackHandled)
}

@Composable
private fun MainNav(vm: MainViewModel, trackRequest: Int, onTrackHandled: () -> Unit) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val message by vm.message.collectAsStateWithLifecycle()
    val errorPrefix = stringResource(R.string.update_failed)

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar("$errorPrefix: $it")
            vm.consumeMessage()
        }
    }
    LaunchedEffect(trackRequest) {
        if (trackRequest != 0) {
            nav.navigate("track/$trackRequest")
            onTrackHandled()
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    // Back on the first screen: ask, then close for good (Android would only send the app to the background).
    var askExit by remember { mutableStateOf(false) }
    val activity = LocalContext.current as? Activity
    BackHandler(enabled = backStack != null && nav.previousBackStackEntry == null) { askExit = true }
    if (askExit) {
        AlertDialog(
            onDismissRequest = { askExit = false },
            title = { Text(stringResource(R.string.exit_title)) },
            text = { Text(stringResource(R.string.exit_message)) },
            confirmButton = { TextButton({ askExit = false; activity?.finishAndRemoveTask() }) { Text(stringResource(R.string.exit_confirm)) } },
            dismissButton = { TextButton({ askExit = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(stringResource(tab.label)) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = "passes", modifier = Modifier.padding(padding)) {
            composable("passes") {
                PassesScreen(vm, onOpen = { nav.navigate("track/$it") }, onSearch = {
                    nav.navigate("sats") {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                })
            }
            composable("sats") { SatellitesScreen(vm, onOpen = { nav.navigate("satinfo/$it") }) }
            composable("satinfo/{norad}", arguments = listOf(navArgument("norad") { type = NavType.IntType })) {
                val norad = it.arguments?.getInt("norad") ?: 0
                SatelliteDetailScreen(vm, norad, onBack = { nav.popBackStack() }, onTrack = { nav.navigate("track/$norad") },
                    onSstv = { nav.navigate("sstv/$norad") })
            }
            composable("map") { MapScreen(vm, onOpen = { nav.navigate("track/$it") }) }
            composable("log") { LogScreen(vm) }
            composable("settings") { SettingsScreen(vm) }
            composable("track/{norad}", arguments = listOf(navArgument("norad") { type = NavType.IntType })) {
                val norad = it.arguments?.getInt("norad") ?: 0
                TrackScreen(vm, norad, onBack = { nav.popBackStack() }, onPoint = { nav.navigate("point/$norad") }, onSstv = { nav.navigate("sstv/$norad") },
                    onSdr = { nav.navigate("sdr/$norad") }, onRecordings = { nav.navigate("recordings") })
            }
            composable("sdr/{norad}", arguments = listOf(navArgument("norad") { type = NavType.IntType })) {
                val norad = it.arguments?.getInt("norad") ?: 0
                SdrScreen(vm, norad, onBack = { nav.popBackStack() }, onSstv = { nav.navigate("sstv/$norad") },
                    onRecordings = { nav.navigate("recordings") })
            }
            composable("recordings") { com.pt2vhf.sattool.ui.screens.RecordingsScreen(onBack = { nav.popBackStack() }) }
            composable("sstv/{norad}", arguments = listOf(navArgument("norad") { type = NavType.IntType })) {
                SstvScreen(vm, it.arguments?.getInt("norad") ?: 0, onBack = { nav.popBackStack() })
            }
            composable("point/{norad}", arguments = listOf(navArgument("norad") { type = NavType.IntType })) {
                val norad = it.arguments?.getInt("norad") ?: 0
                PointingScreen(vm, norad, onBack = { nav.popBackStack() })
            }
        }
    }
}
