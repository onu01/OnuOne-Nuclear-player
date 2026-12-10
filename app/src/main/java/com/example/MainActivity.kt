package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.firestore.LibraryRepository
import com.example.data.preferences.AppSettings
import com.example.data.preferences.SourcePreferencesRepository
import com.example.data.source.MusicSourceApi
import com.example.model.Track
import com.example.player.PlayerManager
import com.example.ui.NuclearViewModel
import com.example.ui.UiState
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOutUser
import com.example.ui.components.AddToPlaylistSheet
import com.example.ui.components.CreatePlaylistDialog
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.PodcastEpisodesSheet
import com.example.ui.screens.DiscoverScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingSheet
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SourcesScreen
import com.example.ui.theme.NuclearTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.serialization.Serializable

@Serializable data object DiscoverRoute
@Serializable data object SearchRoute
@Serializable data object LibraryRoute
@Serializable data object SourcesRoute

private data class NavTab(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NuclearAppRoot()
        }
    }
}

@Composable
fun NuclearAppRoot() {
    val context = LocalContext.current
    val prefsRepository = remember(context) { SourcePreferencesRepository(context.applicationContext) }
    val settings by prefsRepository.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    NuclearTheme(darkTheme = settings.darkTheme) {
        val user = currentUser
        if (user == null) {
            AuthScreen(
                onAuthSuccess = { currentUser = Firebase.auth.currentUser }
            )
        } else {
            key(user.uid) {
                NuclearAuthenticatedShell(
                    currentUserId = user.uid,
                    userEmail = user.email,
                    userDisplayName = user.displayName,
                    prefsRepository = prefsRepository
                )
            }
        }
    }
}

@Composable
private fun NuclearAuthenticatedShell(
    currentUserId: String,
    userEmail: String?,
    userDisplayName: String?,
    prefsRepository: SourcePreferencesRepository
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: NuclearViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val libraryRepository = LibraryRepository(db)
                val sourceApi = MusicSourceApi()
                lateinit var vmRef: NuclearViewModel
                val playerManager = PlayerManager(
                    context = app,
                    api = sourceApi,
                    onTrackStarted = { track ->
                        vmRef.recordHistory(track)
                    }
                )
                vmRef = NuclearViewModel(
                    libraryRepository = libraryRepository,
                    sourceApi = sourceApi,
                    prefsRepository = prefsRepository,
                    playerManager = playerManager,
                    currentUserId = currentUserId
                )
                vmRef
            }
        }
    )

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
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

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val discoverState by viewModel.discoverState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val favoritesState by viewModel.favoritesState.collectAsStateWithLifecycle()
    val favoriteKeys by viewModel.favoriteKeys.collectAsStateWithLifecycle()
    val playlistsState by viewModel.playlistsState.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()
    val selectedPlaylistTracks by viewModel.selectedPlaylistTracks.collectAsStateWithLifecycle()
    val podcastEpisodesState by viewModel.podcastEpisodesState.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var pendingPlaylistTrack by remember { mutableStateOf<Track?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    LaunchedEffect(playbackState.errorMessage) {
        val err = playbackState.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(err)
        viewModel.clearPlaybackError()
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val tabs = remember {
        listOf(
            NavTab(
                route = DiscoverRoute,
                labelRes = R.string.nav_discover,
                selectedIcon = Icons.Rounded.Explore,
                unselectedIcon = Icons.Outlined.Explore,
                testTag = "nav_discover"
            ),
            NavTab(
                route = SearchRoute,
                labelRes = R.string.nav_search,
                selectedIcon = Icons.Rounded.Search,
                unselectedIcon = Icons.Outlined.Search,
                testTag = "nav_search"
            ),
            NavTab(
                route = LibraryRoute,
                labelRes = R.string.nav_library,
                selectedIcon = Icons.Rounded.LibraryMusic,
                unselectedIcon = Icons.Outlined.LibraryMusic,
                testTag = "nav_library"
            ),
            NavTab(
                route = SourcesRoute,
                labelRes = R.string.nav_sources,
                selectedIcon = Icons.Rounded.Hub,
                unselectedIcon = Icons.Outlined.Hub,
                testTag = "nav_sources"
            )
        )
    }

    val navigateToTab: (Any) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val playlistsList = (playlistsState as? UiState.Success)?.data.orEmpty()
    val selectedPlaylist = playlistsList.firstOrNull { it.id == selectedPlaylistId }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!useRail) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        if (playbackState.currentTrack != null) {
                            MiniPlayerBar(
                                playbackState = playbackState,
                                isFavorite = playbackState.currentTrack?.trackKey in favoriteKeys,
                                onOpenNowPlaying = { showNowPlaying = true },
                                onTogglePlayPause = viewModel::togglePlayPause,
                                onSkipNext = viewModel::skipNext,
                                onToggleFavorite = {
                                    playbackState.currentTrack?.let(viewModel::toggleFavorite)
                                }
                            )
                        }
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            windowInsets = WindowInsets(0, 0, 0, 0)
                        ) {
                            tabs.forEach { tab ->
                                val selected = currentDestination?.hasRoute(tab.route::class) == true
                                val label = stringResource(tab.labelRes)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = label
                                        )
                                    },
                                    label = { Text(label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    ),
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .windowInsetsPadding(WindowInsets.statusBars)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxHeight()
                            .navigationBarsPadding()
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentDestination?.hasRoute(tab.route::class) == true
                            val label = stringResource(tab.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = DiscoverRoute,
                            modifier = Modifier
                                .widthIn(max = 900.dp)
                                .fillMaxSize()
                        ) {
                            composable<DiscoverRoute> {
                                DiscoverScreen(
                                    discoverState = discoverState,
                                    playbackState = playbackState,
                                    favoriteKeys = favoriteKeys,
                                    enabledSources = settings.enabledSources,
                                    onSelectGenre = viewModel::selectGenre,
                                    onSelectRegionalFocus = viewModel::selectRegionalFocus,
                                    onOpenPodcastShow = viewModel::openPodcastShow,
                                    onRefresh = { viewModel.refreshDiscover() },
                                    onPlayTrack = viewModel::playTrack,
                                    onPlayMix = { mix -> viewModel.playMix(mix.tracks, 0) },
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onPlayNext = viewModel::playNext,
                                    onAddToQueue = viewModel::addToQueue,
                                    onAddToPlaylist = { pendingPlaylistTrack = it }
                                )
                            }
                            composable<SearchRoute> {
                                SearchScreen(
                                    searchState = searchState,
                                    playbackState = playbackState,
                                    favoriteKeys = favoriteKeys,
                                    enabledSources = settings.enabledSources,
                                    onQueryChange = viewModel::updateSearchQuery,
                                    onSelectSourceFilter = viewModel::selectSearchSourceFilter,
                                    onSubmitSearch = viewModel::submitSearch,
                                    onPlayTrack = viewModel::playTrack,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onPlayNext = viewModel::playNext,
                                    onAddToQueue = viewModel::addToQueue,
                                    onAddToPlaylist = { pendingPlaylistTrack = it },
                                    onBrowsePodcastShow = viewModel::openPodcastShow
                                )
                            }
                            composable<LibraryRoute> {
                                LibraryScreen(
                                    favoritesState = favoritesState,
                                    playlistsState = playlistsState,
                                    historyState = historyState,
                                    selectedPlaylist = selectedPlaylist,
                                    selectedPlaylistTracks = selectedPlaylistTracks,
                                    playbackState = playbackState,
                                    favoriteKeys = favoriteKeys,
                                    onOpenPlaylist = { id ->
                                        selectedPlaylistId = id
                                        viewModel.openPlaylist(id)
                                    },
                                    onCreatePlaylistClicked = { showCreatePlaylistDialog = true },
                                    onDeletePlaylist = { id ->
                                        if (selectedPlaylistId == id) selectedPlaylistId = null
                                        viewModel.deletePlaylist(id)
                                    },
                                    onRemovePlaylistTrack = viewModel::removeTrackFromPlaylist,
                                    onPlayTrack = viewModel::playTrack,
                                    onPlayQueueShuffled = { list ->
                                        if (list.isNotEmpty()) {
                                            viewModel.playMix(list.shuffled(), 0)
                                        }
                                    },
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onPlayNext = viewModel::playNext,
                                    onAddToQueue = viewModel::addToQueue,
                                    onAddToPlaylist = { pendingPlaylistTrack = it }
                                )
                            }
                            composable<SourcesRoute> {
                                SourcesScreen(
                                    settings = settings,
                                    userEmail = userEmail,
                                    userDisplayName = userDisplayName,
                                    onToggleSource = viewModel::toggleSource,
                                    onToggleDarkTheme = viewModel::setDarkTheme,
                                    onSignOut = {
                                        signOutUser(
                                            credentialManager = credentialManager,
                                            scope = scope
                                        )
                                    }
                                )
                            }
                        }
                    }

                    if (useRail && playbackState.currentTrack != null) {
                        Box(modifier = Modifier.navigationBarsPadding()) {
                            MiniPlayerBar(
                                playbackState = playbackState,
                                isFavorite = playbackState.currentTrack?.trackKey in favoriteKeys,
                                onOpenNowPlaying = { showNowPlaying = true },
                                onTogglePlayPause = viewModel::togglePlayPause,
                                onSkipNext = viewModel::skipNext,
                                onToggleFavorite = {
                                    playbackState.currentTrack?.let(viewModel::toggleFavorite)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showNowPlaying && playbackState.currentTrack != null) {
        NowPlayingSheet(
            playbackState = playbackState,
            isFavorite = playbackState.currentTrack?.trackKey in favoriteKeys,
            onDismiss = { showNowPlaying = false },
            onTogglePlayPause = viewModel::togglePlayPause,
            onSkipNext = viewModel::skipNext,
            onSkipPrevious = viewModel::skipPrevious,
            onSeekTo = viewModel::seekTo,
            onToggleShuffle = viewModel::toggleShuffle,
            onCycleRepeat = viewModel::cycleRepeatMode,
            onToggleFavorite = viewModel::toggleFavorite,
            onAddToPlaylist = { pendingPlaylistTrack = it },
            onJumpToQueueIndex = viewModel::jumpToQueueIndex,
            onRemoveFromQueue = viewModel::removeFromQueue
        )
    }

    if (podcastEpisodesState.show != null) {
        PodcastEpisodesSheet(
            state = podcastEpisodesState,
            playbackState = playbackState,
            favoriteKeys = favoriteKeys,
            onDismiss = viewModel::dismissPodcastShow,
            onPlayEpisode = { episode, list ->
                viewModel.playTrack(episode, list)
            },
            onToggleFavorite = viewModel::toggleFavorite,
            onPlayNext = viewModel::playNext,
            onAddToQueue = viewModel::addToQueue,
            onAddToPlaylist = { pendingPlaylistTrack = it }
        )
    }

    val trackToSave = pendingPlaylistTrack
    if (trackToSave != null) {
        AddToPlaylistSheet(
            track = trackToSave,
            playlists = playlistsList,
            onSelectPlaylist = { playlist ->
                viewModel.addTrackToPlaylist(playlist, trackToSave)
                pendingPlaylistTrack = null
            },
            onCreatePlaylistRequested = {
                showCreatePlaylistDialog = true
            },
            onDismiss = { pendingPlaylistTrack = null }
        )
    }

    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onConfirm = { name, desc ->
                viewModel.createPlaylist(name, desc)
                showCreatePlaylistDialog = false
            },
            onDismiss = { showCreatePlaylistDialog = false }
        )
    }
}
