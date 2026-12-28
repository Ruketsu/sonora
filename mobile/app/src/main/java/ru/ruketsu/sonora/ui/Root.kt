package ru.ruketsu.sonora.ui

import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PhoneAndroid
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ru.ruketsu.sonora.data.Downloads
import ru.ruketsu.sonora.data.YandexSession
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.screens.AlbumScreen
import ru.ruketsu.sonora.ui.screens.ArtistScreen
import ru.ruketsu.sonora.ui.screens.ChartScreen
import ru.ruketsu.sonora.ui.screens.LikesScreen
import ru.ruketsu.sonora.ui.screens.LocalScreen
import ru.ruketsu.sonora.ui.screens.MiniPlayer
import ru.ruketsu.sonora.ui.screens.PlayerScreen
import ru.ruketsu.sonora.ui.screens.PlaylistScreen
import ru.ruketsu.sonora.ui.screens.SettingsScreen
import ru.ruketsu.sonora.ui.screens.VkScreen
import ru.ruketsu.sonora.ui.screens.VkPlaylistScreen
import ru.ruketsu.sonora.ui.screens.YandexGate
import ru.ruketsu.sonora.ui.screens.YandexScreen
import ru.ruketsu.sonora.ui.screens.*
import androidx.compose.material.icons.filled.GridView

/**
 * Корень приложения. Экрана входа на старте нет: приложение открывается сразу,
 * «Локально» работает без аккаунтов, а вход в сервис — внутри его раздела.
 */
@Composable
fun SonoraRoot() {
    LaunchedEffect(Unit) {
        YandexSession.check()
        ru.ruketsu.sonora.data.Vk.check()
    }
    // Лайки с других устройств: обновляем при возвращении в приложение и раз в 2 минуты.
    val account by YandexSession.account.collectAsState()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(account != null) {
        if (account == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                PlayerHub.loadLikes()
                kotlinx.coroutines.delay(120_000)
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Bg)) { MainScaffold() }
}

/** Есть ли сеть — для офлайн-баннера и стартового раздела. */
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

/** Раздел нижней панели для текущего маршрута. */
private fun sectionOf(route: String?): String = when (route) {
    Routes.HOME, Routes.STATIONS -> Routes.HOME
    Routes.LIBRARY, Routes.LIKES, Routes.LOCAL, Routes.LOCAL_TAB, Routes.STATS, Routes.HISTORY -> Routes.LIBRARY
    Routes.SETTINGS, Routes.SETTINGS + "?sec={sec}", Routes.SEARCH, Routes.SEARCH + "?q={q}", Routes.EQ -> ""
    else -> Routes.COLLECTION
}

private data class Section(val route: String, val label: String, val icon: ImageVector)

private val SECTIONS = listOf(
    Section(Routes.HOME, "Главная", Icons.Default.GraphicEq),
    Section(Routes.COLLECTION, "Коллекция", Icons.Default.GridView),
    Section(Routes.LIBRARY, "Медиатека", Icons.Default.LibraryMusic),
)

@Composable
private fun MainScaffold() {
    val nav = rememberNavController()
    val online = rememberOnline()
    val start = remember { if (online) Routes.HOME else Routes.LIBRARY }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var lastTabTap by remember { mutableLongStateOf(0L) }
    val current by PlayerHub.current.collectAsState()
    val error by PlayerHub.error.collectAsState()
    val dlError by Downloads.lastError.collectAsState()
    val account by YandexSession.account.collectAsState()
    val backStack by nav.currentBackStackEntryAsState()
    val section = sectionOf(backStack?.destination?.route)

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
                    HatToast()
                    SaveToast { nav.navigate(Routes.SETTINGS + "?sec=downloads") }
                    UpdateToast()
                    if (current != null) MiniPlayer { showPlayer = true }
                    PillBar(section) { route ->
                        // Быстрые нажатия подряд: пропускаем, пока не закончился прошлый переход.
                        val now = android.os.SystemClock.uptimeMillis()
                        if (now - lastTabTap < 300) return@PillBar
                        lastTabTap = now
                        // Раздел уже в стеке (поверх открыты настройки, плейлист…) — просто возвращаемся к нему.
                        val inStack = runCatching { nav.getBackStackEntry(route) }.isSuccess
                        if (inStack) {
                            nav.popBackStack(route, inclusive = false)
                        } else {
                            nav.navigate(route) {
                                popUpTo(nav.graph.startDestinationId) { saveState = false }
                                launchSingleTop = true
                            }
                        }
                    }
                }
            },
        ) { pad ->
            // consumeWindowInsets: внутренние statusBarsPadding не добавляют отступ второй раз.
            Column(Modifier.padding(pad).consumeWindowInsets(pad)) {
                if (!online) {
                    Row(
                        Modifier.fillMaxWidth().background(Color(0xFF3A2A10)).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Default.CloudOff, null, tint = Color(0xFFFFD27A))
                        Text("Нет интернета — доступны скачанные и свои треки", color = Color(0xFFFFD27A))
                    }
                }
                // Короткое затухание: мягче, чем мгновенная смена, и прошлый экран не «залипает» поверх
                // нового, если переход прервали (так бывало без анимации).
                NavHost(
                    nav,
                    startDestination = start,
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)) },
                    exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(110)) },
                    popEnterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)) },
                    popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(110)) },
                ) {
                    composable(Routes.HOME) { WaveHomeScreen() }
                    composable(Routes.COLLECTION) { CollectionHubScreen() }
                    composable(Routes.LIBRARY) { LibraryScreen() }
                    composable(Routes.STATIONS) { YandexGate { StationsScreen() } }
                    composable(Routes.SEARCH + "?q={q}", arguments = listOf(androidx.navigation.navArgument("q") { defaultValue = "" })) { e -> GlobalSearchScreen(e.arguments?.getString("q").orEmpty()) }
                    composable(Routes.EQ) { EqualizerScreen() }
                    composable(Routes.STATS) { StatsScreen() }
                    composable(Routes.HISTORY) { HistoryScreen() }
                    composable(Routes.YA_COLL, listOf(navArgument("tab") { type = NavType.IntType })) { e ->
                        YandexGate { Column { BackHeader("Коллекция Яндекса"); CollectionScreen(e.arguments!!.getInt("tab")) } }
                    }
                    composable(Routes.VK_TAB, listOf(navArgument("tab") { type = NavType.IntType })) { e -> VkScreen(e.arguments!!.getInt("tab")) }
                    composable(Routes.LOCAL_TAB, listOf(navArgument("tab") { type = NavType.IntType })) { e -> LocalScreen(e.arguments!!.getInt("tab")) }
                    composable(Routes.LIKES) { LikesScreen() }
                    composable(Routes.YANDEX) { YandexScreen() }
                    composable(Routes.VK) { VkScreen() }
                    composable(Routes.LOCAL) { LocalScreen() }
                    composable(Routes.SETTINGS + "?sec={sec}", arguments = listOf(androidx.navigation.navArgument("sec") { defaultValue = "" })) { e -> SettingsScreen(e.arguments?.getString("sec").orEmpty()) }
                    composable(
                        Routes.VK_PLAYLIST,
                        listOf(
                            navArgument("owner") { type = NavType.LongType },
                            navArgument("id") { type = NavType.LongType },
                            navArgument("key") { type = NavType.StringType; defaultValue = "" },
                            navArgument("title") { type = NavType.StringType; defaultValue = "" },
                            navArgument("cover") { type = NavType.StringType; defaultValue = "" },
                        ),
                    ) { e ->
                        val a = e.arguments!!
                        VkPlaylistScreen(a.getLong("owner"), a.getLong("id"), a.getString("key").orEmpty().ifEmpty { null }, a.getString("title").orEmpty(), a.getString("cover").orEmpty().ifEmpty { null })
                    }
                    composable(Routes.SC_TAB, listOf(navArgument("tab") { type = NavType.IntType })) { e -> ScScreen(e.arguments!!.getInt("tab")) }
                    composable(Routes.SC_PLAYLIST, listOf(navArgument("id") { type = NavType.LongType })) { e -> ScPlaylistScreen(e.arguments!!.getLong("id")) }
                    composable(Routes.SP_TAB, listOf(navArgument("tab") { type = NavType.IntType })) { e -> SpScreen(e.arguments!!.getInt("tab")) }
                    composable(Routes.SP_LIST) { e -> SpListScreen(e.arguments!!.getString("uri")!!) }
                    composable(Routes.LISTS) { ListsScreen() }
                    composable(Routes.REPEAT) { RepeatScreen() }
                    composable("mylist/{id}") { e -> MyListScreen(e.arguments!!.getString("id")!!) }
                    composable(Routes.CHART) { YandexGate { ChartScreen() } }
                    composable(
                        "playlist/{owner}/{kind}",
                        listOf(navArgument("owner") { type = NavType.StringType }, navArgument("kind") { type = NavType.StringType }),
                    ) { e ->
                        YandexGate {
                            PlaylistScreen(
                                e.arguments!!.getString("owner")!!,
                                e.arguments!!.getString("kind")!!,
                                account?.account?.uid.orEmpty(),
                            )
                        }
                    }
                    composable("album/{id}") { e -> YandexGate { AlbumScreen(e.arguments!!.getString("id")!!) } }
                    composable("artist/{id}") { e -> YandexGate { ArtistScreen(e.arguments!!.getString("id")!!) } }
                }
            }
        }

        AnimatedVisibility(showPlayer, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            PlayerScreen(onClose = { showPlayer = false })
        }
    }
}

/**
 * Плавающая нижняя панель: скруглённая «таблетка» над контентом,
 * по два раздела по бокам и питомец в центре (нажатие — эмоция и шапка).
 */
@Composable
private fun PillBar(section: String, go: (String) -> Unit) {
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxWidth().background(Bg).navigationBarsPadding().padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(62.dp)
                .shadow(12.dp, rounded(31.dp))
                .clip(rounded(31.dp))
                .background(Bg3)
                .themeLine(rounded(31.dp))
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SECTIONS.forEach { s -> PillItem(s, section == s.route, Modifier.weight(1f)) { go(s.route) } }
        }
    }
}

@Composable
private fun PillItem(s: Section, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(rounded(20.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(s.icon, s.label, tint = if (on) Accent else Muted, modifier = Modifier.size(24.dp))
        Text(s.label, fontSize = 11.sp, maxLines = 1, softWrap = false, color = if (on) Accent else Muted, fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.SemiBold else null)
    }
}
