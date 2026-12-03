package com.xrotune.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import com.xrotune.app.data.local.AppDataBackup
import com.xrotune.app.data.update.UpdateController
import com.xrotune.app.data.update.UpdateNotifier
import com.xrotune.app.ui.components.UpdateDialog
import kotlinx.coroutines.launch
import com.xrotune.app.data.model.SearchResultItem
import com.xrotune.app.ui.components.AddToPlaylistDialog
import com.xrotune.app.ui.components.DownloadQualityPickerSheet
import com.xrotune.app.ui.components.FormatInspectorSheet
import com.xrotune.app.ui.components.IosMotionTokens
import com.xrotune.app.ui.components.CrashReportDialog
import com.xrotune.app.ui.components.MiniPlayer
import com.xrotune.app.ui.components.PlayerSheetState
import com.xrotune.app.ui.components.rememberPlayerSheetState
import com.xrotune.app.ui.components.MusicCollectionSheet
import com.xrotune.app.ui.components.TrackOptionsSheet
import com.xrotune.app.ui.screens.DownloadsScreen
import com.xrotune.app.ui.screens.HomeScreen
import com.xrotune.app.ui.screens.NowPlayingScreen
import com.xrotune.app.ui.screens.PlaylistsScreen
import com.xrotune.app.ui.screens.SearchScreen
import com.xrotune.app.ui.screens.SettingsScreen
import com.xrotune.app.ui.splash.SplashView
import com.xrotune.app.ui.theme.Encore
import com.xrotune.app.ui.theme.XroTuneTheme
import com.xrotune.app.ui.viewmodel.MusicViewModel
import com.xrotune.app.ui.components.XroIcons

class MainActivity : ComponentActivity() {

    private var openPlayerFromIntent by mutableStateOf(false)
    private lateinit var splashView: SplashView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        // Read before handleIntent() consumes it: a notification tap is a warm
        // launch and must not replay the 2.8s intro.
        val launchedFromNotification = intent?.getBooleanExtra(EXTRA_OPEN_NOW_PLAYING, false) == true
        val openUpdatesFromNotification =
            intent?.getBooleanExtra(UpdateNotifier.EXTRA_OPEN_UPDATES, false) == true
        handleIntent(intent)

        findViewById<ComposeView>(R.id.compose_root).setContent {
            val appViewModel: MusicViewModel = viewModel()
            val appSettings by appViewModel.userSettings.collectAsStateWithLifecycle()
            XroTuneTheme(darkTheme = true, amoledBlack = true) {
                MainAppScreen(
                    openPlayerTrigger = openPlayerFromIntent,
                    onConsumeOpenPlayerTrigger = { openPlayerFromIntent = false },
                    viewModel = appViewModel
                )

                val updateContext = LocalContext.current
                val updateScope = rememberCoroutineScope()
                val updateState by UpdateController.state.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) {
                    if (openUpdatesFromNotification) {
                        UpdateController.check(updateContext, force = true)
                    } else {
                        UpdateController.check(updateContext)
                    }
                }

                UpdateDialog(
                    state = updateState,
                    onDownload = { updateScope.launch { UpdateController.download(updateContext) } },
                    onInstall = { UpdateController.install(updateContext) },
                    onSkip = { UpdateController.skipCurrent(updateContext) },
                    onRetry = { updateScope.launch { UpdateController.check(updateContext, force = true) } },
                    onDismiss = { UpdateController.dismiss() }
                )

                var crashReport by remember { mutableStateOf(XroTuneApp.lastCrash(updateContext)) }
                crashReport?.let { report ->
                    CrashReportDialog(
                        report = report,
                        onDismiss = {
                            XroTuneApp.clearLastCrash(updateContext)
                            crashReport = null
                        }
                    )
                }
            }
        }

        splashView = findViewById(R.id.splash_view)
        if (savedInstanceState == null && !splashPlayed && !launchedFromNotification) {
            splashPlayed = true
            splashView.play { dismissSplash() }
        } else {
            splashView.visibility = View.GONE
        }
    }

    private fun dismissSplash() {
        (splashView.parent as? ViewGroup)?.removeView(splashView)
    }

    override fun onStop() {
        super.onStop()
        val appContext = applicationContext
        Thread { runCatching { AppDataBackup.backupDatabase(appContext) } }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_NOW_PLAYING, false) == true) {
            openPlayerFromIntent = true
            intent.removeExtra(EXTRA_OPEN_NOW_PLAYING)
        }
    }

    companion object {
        const val EXTRA_OPEN_NOW_PLAYING = "extra_open_now_playing"

        /** Process-wide so a recreated activity never replays the intro. */
        private var splashPlayed = false
    }
}

sealed class Screen(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    data object Home : Screen("home", R.string.nav_home, XroIcons.Home, XroIcons.HomeOutlined)
    data object Search : Screen("search", R.string.nav_search, XroIcons.Search, XroIcons.SearchOutlined)
    data object Playlists : Screen("playlists", R.string.nav_playlists, XroIcons.LibraryMusic, XroIcons.LibraryMusicOutlined)
    data object Downloads : Screen("downloads", R.string.nav_downloads, XroIcons.Download, XroIcons.DownloadOutlined)
    data object Settings : Screen("settings", R.string.nav_settings, XroIcons.Settings, XroIcons.SettingsOutlined)
}

@Composable
fun MainAppScreen(
    openPlayerTrigger: Boolean = false,
    onConsumeOpenPlayerTrigger: () -> Unit = {},
    viewModel: MusicViewModel = viewModel()
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val screens = listOf(Screen.Home, Screen.Search, Screen.Playlists, Screen.Downloads)
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val snackbarHostState = remember { SnackbarHostState() }
    val playlists by viewModel.playlistSummaries.collectAsStateWithLifecycle()
    val favoriteSongs by viewModel.favoriteSongs.collectAsStateWithLifecycle()
    val downloadedSongs by viewModel.downloadedSongs.collectAsStateWithLifecycle()
    val favoriteIds = remember(favoriteSongs) { favoriteSongs.map { it.videoId }.toSet() }
    val downloadedIds = remember(downloadedSongs) { downloadedSongs.map { it.videoId }.toSet() }

    var pendingPlaylistAddSong by remember { mutableStateOf<SearchResultItem?>(null) }
    var collectionOptionsTrack by remember { mutableStateOf<SearchResultItem?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        // Offline audio lives in Music/XroTune, so the app needs the matching grant on
        // every version: WRITE up to Android 9, READ up to 12, READ_MEDIA_AUDIO on 13+.
        val permission = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Manifest.permission.READ_MEDIA_AUDIO
            Build.VERSION.SDK_INT <= Build.VERSION_CODES.P -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            else -> Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val granted = ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) storagePermissionLauncher.launch(permission)
    }

    LaunchedEffect(viewModel.shouldRequestNotificationPermission) {
        if (viewModel.shouldRequestNotificationPermission) {
            viewModel.shouldRequestNotificationPermission = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    LaunchedEffect(openPlayerTrigger) {
        if (openPlayerTrigger) {
            if (viewModel.playerManager.currentSong != null) {
                viewModel.showNowPlayingSheet = true
            }
            onConsumeOpenPlayerTrigger()
        }
    }

    LaunchedEffect(viewModel.statusMessage) {
        val msg = viewModel.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    fun navigateTo(route: String) {
        if (currentRoute != route) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val isNowPlayingPopupVisible = viewModel.showNowPlayingSheet && viewModel.playerManager.currentSong != null

    // One collapse value drives the sheet, the scrim and the mini player, so
    // open/close/drag are a single motion instead of three competing ones.
    val hostDensity = LocalDensity.current
    val collapseDistancePx = with(hostDensity) {
        LocalConfiguration.current.screenHeightDp.dp.toPx()
    }
    val sheetState = rememberPlayerSheetState(collapseDistancePx)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val isWideScreen = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (isWideScreen) {
                Surface(
                    color = Encore.colors.base,
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp
                ) {
                    NavigationRail(
                        containerColor = Encore.colors.base,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
                    ) {
                        Spacer(modifier = Modifier.height(12.dp))
                        screens.forEach { screen ->
                            val selected = currentRoute == screen.route
                            val label = stringResource(screen.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(screen.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) screen.selectedIcon else screen.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                bottomBar = {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = Encore.colors.base,
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AnimatedVisibility(
                                visible = viewModel.playerManager.currentSong != null,
                                enter = slideInVertically(
                                    animationSpec = spring<IntOffset>(dampingRatio = 0.80f, stiffness = 360f),
                                    initialOffsetY = { it }
                                ) + fadeIn(tween(200)),
                                exit = slideOutVertically(
                                    animationSpec = spring<IntOffset>(dampingRatio = 0.85f, stiffness = 380f),
                                    targetOffsetY = { it }
                                ) + fadeOut(tween(160))
                            ) {
                                Box(
                                    modifier = Modifier.graphicsLayer {
                                        // Mirror of the sheet: the mini player grows out of
                                        // the collapsing sheet instead of popping in after it.
                                        val p = sheetState.progress
                                        alpha = p
                                        val s = 0.94f + 0.06f * p
                                        scaleX = s
                                        scaleY = s
                                        translationY = (1f - p) * 18.dp.toPx()
                                    }
                                ) {
                                    MiniPlayer(viewModel = viewModel)
                                }
                            }
                            if (!isWideScreen) {
                                NavigationBar(
                                    containerColor = Encore.colors.base,
                                    tonalElevation = 0.dp,
                                    windowInsets = WindowInsets.navigationBars
                                ) {
                                    screens.forEach { screen ->
                                        val selected = currentRoute == screen.route
                                        val label = stringResource(screen.labelRes)
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { navigateTo(screen.route) },
                                            icon = {
                                                val iconScale by animateFloatAsState(
                                                    targetValue = if (selected) 1f else 0.9f,
                                                    animationSpec = spring(
                                                        dampingRatio = 0.55f,
                                                        stiffness = 720f
                                                    ),
                                                    label = "navIconScale"
                                                )
                                                Icon(
                                                    imageVector = if (selected) screen.selectedIcon else screen.unselectedIcon,
                                                    contentDescription = label,
                                                    modifier = Modifier.graphicsLayer {
                                                        scaleX = iconScale
                                                        scaleY = iconScale
                                                    }
                                                )
                                            },
                                            label = { Text(label) }
                                        )
                                    }
                                }
                            } else {
                                Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                            }
                        }
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = Screen.Home.route,
                    enterTransition = {
                        fadeIn(tween(240)) + slideInVertically(
                            animationSpec = spring(dampingRatio = 0.95f, stiffness = 380f),
                            initialOffsetY = { it / 24 }
                        )
                    },
                    exitTransition = { fadeOut(tween(160)) },
                    popEnterTransition = {
                        fadeIn(tween(220)) + slideInVertically(
                            animationSpec = spring(dampingRatio = 0.95f, stiffness = 420f),
                            initialOffsetY = { -it / 24 }
                        )
                    },
                    popExitTransition = { fadeOut(tween(160)) },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    composable(Screen.Home.route) {
                        HomeScreen(
                            viewModel = viewModel,
                            onNavigateToSearch = { navigateTo(Screen.Search.route) },
                            onNavigateToPlaylists = { navigateTo(Screen.Playlists.route) },
                            onOpenSettings = { navigateTo(Screen.Settings.route) }
                        )
                    }
                    composable(Screen.Search.route) {
                        SearchScreen(viewModel = viewModel)
                    }
                    composable(Screen.Playlists.route) {
                        PlaylistsScreen(
                            viewModel = viewModel,
                            onNavigateToSearch = { navigateTo(Screen.Search.route) }
                        )
                    }
                    composable(Screen.Downloads.route) {
                        DownloadsScreen(viewModel = viewModel)
                    }
                    composable(Screen.Settings.route) {
                        SettingsScreen(viewModel = viewModel)
                    }
                }
            }
        }

        // 0 -> 1 while the player opens: the cover grows out of the mini player.
        val playerHeroProgress by animateFloatAsState(
            targetValue = if (sheetState.visible) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 250f),
            label = "playerHeroProgress"
        )

        LaunchedEffect(isNowPlayingPopupVisible) {
            if (isNowPlayingPopupVisible) sheetState.open() else sheetState.close()
        }

        if (sheetState.visible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(9f)
                    .graphicsLayer { alpha = 0.62f * (1f - sheetState.progress) }
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { viewModel.showNowPlayingSheet = false }
                    )
            )
        }

        if (sheetState.visible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(10f)
                    .graphicsLayer {
                        val p = sheetState.progress
                        translationY = sheetState.offset.floatValue
                        val scale = 1f - 0.06f * p
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        // Opaque until the sheet is nearly gone, then fade out so the mini
                        // player underneath takes over instead of the sheet hard-cutting.
                        alpha = 1f - ((p - 0.72f) / 0.28f).coerceIn(0f, 1f)
                    }
            ) {
                NowPlayingScreen(
                    viewModel = viewModel,
                    sheetState = sheetState,
                    heroProgress = playerHeroProgress
                )
            }
        }

        MusicCollectionSheet(
            viewModel = viewModel,
            onRequestTrackOptions = { collectionOptionsTrack = it }
        )

        collectionOptionsTrack?.let { song ->
            val vid = song.videoId ?: ""
            TrackOptionsSheet(
                song = song,
                isFavorite = vid in favoriteIds,
                isDownloaded = vid in downloadedIds,
                onDismiss = { collectionOptionsTrack = null },
                onPlayNow = {
                    viewModel.closeCollectionSheet()
                    viewModel.playTrack(song, openPlayerSheet = true)
                },
                onToggleFavorite = { viewModel.toggleFavorite(song) },
                onAddToPlaylist = { pendingPlaylistAddSong = song },
                onInspectFormats = { if (vid.isNotBlank()) viewModel.openFormatInspector(vid) },
                onDownloadToggle = {
                    if (vid in downloadedIds) viewModel.removeOfflineDownload(vid)
                    else viewModel.requestDownloadTrack(song)
                }
            )
        }

        FormatInspectorSheet(
            viewModel = viewModel,
            onAddToPlaylist = { song ->
                viewModel.closeFormatInspector()
                pendingPlaylistAddSong = song
            }
        )

        DownloadQualityPickerSheet(viewModel = viewModel)

        pendingPlaylistAddSong?.let { song ->
            AddToPlaylistDialog(
                playlists = playlists,
                onDismiss = { pendingPlaylistAddSong = null },
                onSelectPlaylist = { plId ->
                    viewModel.addSongToPlaylist(plId, song)
                    pendingPlaylistAddSong = null
                },
                onCreateAndAdd = { newName ->
                    viewModel.createPlaylistAndAddSong(newName, song)
                    pendingPlaylistAddSong = null
                }
            )
        }
    }
}
