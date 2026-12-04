package ru.ruketsu.sonora.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ru.ruketsu.sonora.data.AccountStatus
import ru.ruketsu.sonora.data.Downloads
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.data.text
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.screens.AlbumScreen
import ru.ruketsu.sonora.ui.screens.ArtistScreen
import ru.ruketsu.sonora.ui.screens.ChartScreen
import ru.ruketsu.sonora.ui.screens.CollectionScreen
import ru.ruketsu.sonora.ui.screens.DownloadsScreen
import ru.ruketsu.sonora.ui.screens.HomeScreen
import ru.ruketsu.sonora.ui.screens.LoginScreen
import ru.ruketsu.sonora.ui.screens.MiniPlayer
import ru.ruketsu.sonora.ui.screens.PlayerScreen
import ru.ruketsu.sonora.ui.screens.PlaylistScreen
import ru.ruketsu.sonora.ui.screens.SearchScreen

private enum class Boot { Loading, Login, Ready, Failed }

@Composable
fun SonoraRoot() {
    var boot by remember { mutableStateOf(Boot.Loading) }
    var account by remember { mutableStateOf<AccountStatus?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(attempt) {
        boot = Boot.Loading
        try {
            account = Ym.account()
            boot = if (account == null) Boot.Login else Boot.Ready
            if (account != null) PlayerHub.loadLikes()
        } catch (e: Exception) {
            error = e.text()
            boot = Boot.Failed
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when (boot) {
            Boot.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Accent)
            Boot.Failed -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error ?: "Ошибка", color = Danger)
                Button(onClick = { attempt++ }, modifier = Modifier.padding(top = 12.dp)) { Text("Повторить") }
            }
            Boot.Login -> LoginScreen { a ->
                account = a
                boot = Boot.Ready
                PlayerHub.loadLikes()
            }
            Boot.Ready -> MainScaffold(account!!) {
                PlayerHub.stop()
                Ym.logout()
                account = null
                boot = Boot.Login
            }
        }
    }
}

/** Есть ли сеть — для офлайн-баннера и стартового экрана. */
@Composable
fun rememberOnline(): Boolean {
    val ctx = LocalContext.current
    val cm = remember { ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager }
    fun now() = cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    var online by remember { mutableStateOf(now()) }
    DisposableEffect(cm) {
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online = true }
            override fun onLost(network: Network) { online = now() }
        }
        cm.registerDefaultNetworkCallback(cb)
        onDispose { cm.unregisterNetworkCallback(cb) }
    }
    return online
}

@Composable
private fun MainScaffold(account: AccountStatus, onLogout: () -> Unit) {
    val nav = rememberNavController()
    val online = rememberOnline()
    val start = remember { if (online) Routes.HOME else Routes.DOWNLOADS }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    val current by PlayerHub.current.collectAsState()
    val error by PlayerHub.error.collectAsState()
    val dlError by Downloads.lastError.collectAsState()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route

    BackHandler(enabled = showPlayer) { showPlayer = false }

    CompositionLocalProvider(LocalNav provides nav) {
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                Column {
                    val toast = error ?: dlError?.let { "Загрузка: $it" }
                    if (toast != null) {
                        Row(
                            Modifier.fillMaxWidth().background(Danger).padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(toast, color = Color.White, modifier = Modifier.weight(1f))
                            TextButton(onClick = { PlayerHub.clearError(); Downloads.clearError() }) { Text("OK", color = Color.White) }
                        }
                    }
                    if (current != null) MiniPlayer { showPlayer = true }
                    NavigationBar(containerColor = Bg2) {
                        val colors = NavigationBarItemDefaults.colors(indicatorColor = Bg3, selectedIconColor = Accent, selectedTextColor = Accent)
                        fun go(r: String) = nav.navigate(r) {
                            popUpTo(nav.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                        NavigationBarItem(route == Routes.HOME, { go(Routes.HOME) }, { Icon(Icons.Default.Home, null) }, label = { Text("Главная") }, colors = colors)
                        NavigationBarItem(route == Routes.SEARCH, { go(Routes.SEARCH) }, { Icon(Icons.Default.Search, null) }, label = { Text("Поиск") }, colors = colors)
                        NavigationBarItem(route == Routes.COLLECTION, { go(Routes.COLLECTION) }, { Icon(Icons.Default.LibraryMusic, null) }, label = { Text("Коллекция") }, colors = colors)
                        NavigationBarItem(route == Routes.DOWNLOADS, { go(Routes.DOWNLOADS) }, { Icon(Icons.Default.Download, null) }, label = { Text("Загрузки") }, colors = colors)
                    }
                }
            },
        ) { pad ->
            Column(Modifier.padding(pad)) {
                if (!online) {
                    Row(
                        Modifier.fillMaxWidth().background(Color(0xFF3A2A10)).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Default.CloudOff, null, tint = Color(0xFFFFD27A))
                        Text("Нет интернета — доступны скачанные треки", color = Color(0xFFFFD27A))
                    }
                }
                NavHost(nav, startDestination = start, modifier = Modifier.fillMaxSize()) {
                    composable(Routes.HOME) { HomeScreen(account, onLogout) }
                    composable(Routes.SEARCH) { SearchScreen() }
                    composable(Routes.COLLECTION) { CollectionScreen() }
                    composable(Routes.DOWNLOADS) { DownloadsScreen() }
                    composable(Routes.CHART) { ChartScreen() }
                    composable(
                        "playlist/{owner}/{kind}",
                        listOf(navArgument("owner") { type = NavType.StringType }, navArgument("kind") { type = NavType.StringType }),
                    ) { e ->
                        PlaylistScreen(e.arguments!!.getString("owner")!!, e.arguments!!.getString("kind")!!, account.account.uid)
                    }
                    composable("album/{id}") { e -> AlbumScreen(e.arguments!!.getString("id")!!) }
                    composable("artist/{id}") { e -> ArtistScreen(e.arguments!!.getString("id")!!) }
                }
            }
        }

        AnimatedVisibility(showPlayer, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            PlayerScreen(onClose = { showPlayer = false })
        }
    }
}
