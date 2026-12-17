package com.example.nickbar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@UnstableApi
class MainActivity : ComponentActivity() {
    private val updates by viewModels<NickBarUpdateModel>()
    private val playerModel by viewModels<PlayerViewModel>()
    private var showLaunchIntro by mutableStateOf(false)
    private var updateRun by mutableIntStateOf(0)
    private var returningFromAppAction = false

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(AppLanguage.configure(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showLaunchIntro = savedInstanceState == null
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        DiscordPresence.init(this)
        RankingAccount.restore(this)
        RankingAccount.handleCallback(intent?.data)
        setContent {
            PurpleTheme {
                NickBarStartup(updates, showLaunchIntro, updateRun) { ready ->
                    App(vm = playerModel, ready = ready, onCheckUpdate = updates::check)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        RankingAccount.handleCallback(intent.data)
    }

    override fun onStart() {
        super.onStart()
        PlaybackService.onAppOpened()
        PlayerHolder.player(this)
        playerModel.syncPlayer()
        PlayerHolder.playbackPreferences.enforceTimer()
        // o visualizador só roda se a tela "Tocando agora" estiver aberta
        PlayerHolder.uiActive = true
        PlayerHolder.spectrum.enabled = PlayerHolder.visualizerShown
    }

    override fun onRestart() {
        super.onRestart()
        if (!returningFromAppAction) updateRun++
    }

    override fun onResume() {
        super.onResume()
        returningFromAppAction = false
    }

    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        returningFromAppAction = true
        try {
            super.startActivityForResult(intent, requestCode, options)
        } catch (failure: RuntimeException) {
            returningFromAppAction = false
            throw failure
        }
    }

    override fun onStop() {
        showLaunchIntro = false
        PlayerHolder.playbackPreferences.save()
        PlayerHolder.uiActive = false
        PlayerHolder.spectrum.enabled = false
        super.onStop()
    }
}

private enum class DuplicateCheck { CLOSED, CONFIRM, RESULTS }

private enum class NavTab(val label: String, val icon: Ico) {
    SONGS("Músicas", Ico.NOTE),
    ARTISTS("Artistas", Ico.PERSON),
    ALBUMS("Álbuns", Ico.DISC),
    DISCOVER("Descobrir", Ico.DISCOVER),
    PLAYLISTS("Playlists", Ico.QUEUE),
    GENRES("Gêneros", Ico.GRID),
    STUDIO("Estúdio", Ico.STUDIO),
}

@UnstableApi
@Composable
fun App(
    vm: PlayerViewModel = viewModel(),
    ready: Boolean = true,
    onCheckUpdate: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val permission = if (Build.VERSION.SDK_INT >= 33)
        Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED)
    }
    DeleteTracks(vm, granted)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val extraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        CoverLoader.clearMissing()   // com a permissão de imagens, capas de pasta passam a funcionar
    }
    LaunchedEffect(granted, vm.musicFolders) {
        vm.load(granted)
    }
    LaunchedEffect(granted, ready) {
        if (!ready) return@LaunchedEffect
        if (granted) {
            // Android 13+: notificação (controles) e imagens (capas na pasta)
            if (Build.VERSION.SDK_INT >= 33) {
                val missing = arrayOf(
                    Manifest.permission.POST_NOTIFICATIONS,
                    Manifest.permission.READ_MEDIA_IMAGES,
                ).filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
                if (missing.isNotEmpty()) extraLauncher.launch(missing.toTypedArray())
            }
        } else if (vm.musicFolders.isEmpty()) {
            launcher.launch(permission)
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && !vm.addMusicFolder(uri)) {
            Toast.makeText(ctx, ui(R.string.nb_nao_foi_possivel_salvar_o_acesso_a_pasta), Toast.LENGTH_SHORT).show()
        }
    }
    val lyricsFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && !vm.setLyricsFolder(uri)) {
            Toast.makeText(ctx, ui(R.string.nb_nao_foi_possivel_salvar_o_acesso_a_pasta), Toast.LENGTH_SHORT).show()
        }
    }
    val scope = rememberCoroutineScope()
    var backupBusy by remember { mutableStateOf(false) }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && !backupBusy) {
            backupBusy = true
            val playlists = vm.playlists
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { NickBarBackup.export(ctx, uri, playlists) }
                    Toast.makeText(ctx, ui(R.string.nb_backup_exportado), Toast.LENGTH_SHORT).show()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    Toast.makeText(ctx, ui(R.string.nb_nao_foi_possivel_exportar_o_backup), Toast.LENGTH_SHORT).show()
                } finally {
                    backupBusy = false
                }
            }
        }
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !backupBusy) {
            backupBusy = true
            scope.launch {
                try {
                    val playlists = withContext(Dispatchers.IO) { NickBarBackup.importBackup(ctx, uri) }
                    vm.mergePlaylists(playlists)
                    vm.refreshImportedTags()
                    Toast.makeText(ctx, ui(R.string.nb_backup_importado), Toast.LENGTH_SHORT).show()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    Toast.makeText(ctx, ui(R.string.nb_nao_foi_possivel_importar_o_backup), Toast.LENGTH_SHORT).show()
                } finally {
                    backupBusy = false
                }
            }
        }
    }
    var importingWallpaper by remember { mutableStateOf(false) }
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && !importingWallpaper) {
            importingWallpaper = true
            scope.launch {
                try {
                    val wallpaper = withContext(Dispatchers.IO) { WallpaperTheme.saveFromUri(ctx, uri) }
                    NickThemeStore.wallpaper.value = wallpaper
                    NickThemeStore.choose(ctx, NickTheme.WALLPAPER)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    Toast.makeText(ctx, ui(R.string.nb_nao_foi_possivel_abrir_essa_imagem), Toast.LENGTH_SHORT).show()
                } finally {
                    importingWallpaper = false
                }
            }
        }
    }

    var tab by rememberSaveable { mutableStateOf(NavTab.SONGS) }
    var studioReturn by rememberSaveable { mutableStateOf(NavTab.SONGS) }
    var searching by rememberSaveable { mutableStateOf(false) }
    // Playlist detail must survive rotation while a transition is being edited.
    // Keep only identifiers in the saved state, never an entire track library.
    var detail by rememberSaveable(stateSaver = Saver<Detail?, Bundle>(
        save = { current ->
            current?.takeIf { it.playlistId != null || it.mostPlayed }?.let {
                Bundle().apply {
                    putString("title", it.title)
                    putString("subtitle", it.subtitle)
                    putString("playlistId", it.playlistId)
                    putBoolean("mostPlayed", it.mostPlayed)
                }
            }
        },
        restore = { saved ->
            Detail(saved.getString("title").orEmpty(), saved.getString("subtitle").orEmpty(),
                emptyList(), saved.getString("playlistId"), saved.getBoolean("mostPlayed"))
        },
    )) { mutableStateOf<Detail?>(null) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchKeyboard = searching && !showPlayer && WindowInsets.ime.getBottom(LocalDensity.current) > 0
    fun openPlayer() {
        // Clear the library search before opening Now Playing. Otherwise a
        // restored SearchField requests focus when the activity rotates.
        searching = false
        vm.query = ""
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        showPlayer = true
    }
    LaunchedEffect(showPlayer) {
        if (showPlayer) {
            searching = false
            vm.query = ""
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var addTarget by remember { mutableStateOf<Track?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var duplicateCheck by rememberSaveable { mutableStateOf(DuplicateCheck.CLOSED) }
    val libraryState = rememberSaveableStateHolder()
    val tabState = rememberSaveableStateHolder()
    val discoverSession = remember(scope) { DiscoverSession(scope) }
    var storyRevision by remember { mutableIntStateOf(0) }
    var storyNotice by remember { mutableStateOf(false) }
    var storyNoticeText by remember { mutableIntStateOf(R.string.nb_story_published) }
    var catalogOpen by rememberSaveable { mutableStateOf(false) }
    var showModeration by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<StoryReview?>(null) }
    var editingStory by rememberSaveable { mutableStateOf(false) }
    var editorAdmin by rememberSaveable { mutableStateOf(false) }
    var editorAccount by rememberSaveable { mutableStateOf("") }
    val catalog = rememberStoryCatalog(ready, catalogOpen, storyRevision)
    val storyAccess = rememberStoryAccess(ready && catalogOpen, storyRevision)
    val stories = catalog.stories
    val storyAdmin = storyAccess?.admin == true
    val storyPrefs = remember(ctx) { ctx.getSharedPreferences("nickbar_stories", android.content.Context.MODE_PRIVATE) }
    var seenStories by remember(storyPrefs) {
        mutableStateOf(storyPrefs.getStringSet("seen_stories", emptySet()).orEmpty().toSet() +
            listOfNotNull(storyPrefs.getString("seen", null)))
    }
    var openStoryId by remember { mutableStateOf<String?>(null) }
    var loadedStory by remember { mutableStateOf<OfficialStory?>(null) }
    var storyOrigin by remember { mutableStateOf(Offset.Zero) }
    var storyStartAtEnd by remember { mutableStateOf(false) }
    val currentStory = stories.firstOrNull { it.id == openStoryId }
    val storyAvatar = stories.firstOrNull { it.official && it.id !in seenStories }
        ?: stories.firstOrNull { it.official }
    val signedIn = RankingAccount.signedIn && !RankingAccount.deletionPending
    LaunchedEffect(signedIn) {
        if (!signedIn) {
            review = null
            showModeration = false
            editingStory = false
        }
    }

    LaunchedEffect(storyNotice, storyNoticeText) {
        if (storyNotice) {
            kotlinx.coroutines.delay(3000)
            storyNotice = false
        }
    }

    LaunchedEffect(currentStory?.id) {
        val summary = currentStory
        if (summary == null) {
            loadedStory = null
            openStoryId = null
            return@LaunchedEffect
        }
        val result = try {
            loadOfficialStory(summary)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        if (result == null) {
            loadedStory = null
            openStoryId = null
            storyNoticeText = R.string.nb_story_load_error
            storyNotice = true
        } else {
            loadedStory = result
            seenStories = (seenStories + summary.id).intersect(stories.map { it.id }.toSet())
            storyPrefs.edit().putStringSet("seen_stories", seenStories).apply()
        }
    }

    fun selectTab(next: NavTab) {
        if (next == NavTab.STUDIO && tab != NavTab.STUDIO) {
            studioReturn = tab
            vm.pauseForStudio()
        }
        if (next == NavTab.DISCOVER || next == NavTab.STUDIO) {
            searching = false
            vm.query = ""
        }
        if (tab == NavTab.DISCOVER && next != tab) discoverSession.cancelOpening()
        detail = null
        tab = next
    }

    // o último BackHandler declarado é o que vale primeiro
    BackHandler(enabled = tab == NavTab.DISCOVER) { selectTab(NavTab.SONGS) }
    BackHandler(enabled = searching) { searching = false; vm.query = "" }
    BackHandler(enabled = detail != null) { detail = null }
    BackHandler(enabled = showPlayer) { showPlayer = false }
    BackHandler(enabled = showQueue) { showQueue = false }
    BackHandler(enabled = tab == NavTab.STUDIO) { selectTab(studioReturn) }

    BackHandler(enabled = catalogOpen) { catalogOpen = false }

    // This independent screen precedes any animated/scaffold branch. The
    // ViewModel retains the pair and draft across activity recreation.
    val mixSession = vm.mixEditorSession
    if (mixSession != null) {
        fun returnToPlaylist() {
            // Recover the destination even if the OS discarded its animated
            // container or the library was reloaded while editing.
            val playlist = vm.playlists.firstOrNull { it.id == mixSession.playlistId }
            if (playlist != null) {
                tab = NavTab.PLAYLISTS
                if (detail?.playlistId != playlist.id) {
                    detail = Detail(playlist.name, "", emptyList(), playlist.id)
                }
            }
        }
        MixEditor(mixSession, pauseMain = { vm.player.pause() },
            onSave = { plan -> returnToPlaylist(); vm.saveMixEditor(plan) },
            close = { returnToPlaylist(); vm.closeMixEditor() })
        return
    }

    val storyPage = when {
        signedIn && editingStory && editorAccount.isNotBlank() -> 2
        catalogOpen -> 1
        else -> 0
    }
    AnimatedContent(
        targetState = storyPage,
        modifier = Modifier.fillMaxSize().background(Bg).clipToBounds(),
        transitionSpec = { pageMotion(targetState > initialState) },
        label = "Stories navigation",
    ) { page ->
        if (page == 2) {
            OfficialStoryEditor(
                activeStories = if (editorAdmin) stories.count { it.official } else storyAccess?.ownStories?.size ?: 0,
                admin = editorAdmin,
                accountKey = editorAccount,
                active = storyPage == 2,
                onDismiss = { editingStory = false },
                onPublished = {
                    editingStory = false
                    storyRevision++
                    storyNoticeText = R.string.nb_story_published
                    storyNotice = true
                },
            )
        } else if (page == 1) {
            tabState.SaveableStateProvider("stories") {
                StoryCatalogScreen(
                    catalog, storyAccess, seenStories,
                    onClose = { catalogOpen = false },
                    onPublish = {
                        storyAccess?.takeIf { it.canPublish }?.let {
                            editorAccount = it.accountKey
                            editorAdmin = it.admin
                            editingStory = true
                        }
                    },
                    onModerate = { showModeration = true },
                    onRetry = { storyRevision++ },
                    onOpen = { story ->
                        storyStartAtEnd = false
                        openStoryId = story.id
                    },
                )
            }
        } else AnimatedContent(
            targetState = showSettings,
            modifier = Modifier.fillMaxSize().background(Bg).clipToBounds(),
            transitionSpec = { pageMotion(targetState) },
            label = "Settings navigation",
        ) { settingsVisible ->
            if (settingsVisible) {
                SettingsScreen(
                    vm,
                    active = showSettings,
                    importingWallpaper = importingWallpaper,
                    onPickWallpaper = { wallpaperPicker.launch("image/*") },
                    onPickFolder = { folderPicker.launch(null) },
                    onPickLyricsFolder = { lyricsFolderPicker.launch(null) },
                    onRequestAudio = { launcher.launch(permission) },
                    audioGranted = granted,
                    backupBusy = backupBusy,
                    onExportBackup = { exportBackup.launch("nickbar-backup.json") },
                    onImportBackup = { importBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    onCheckUpdate = onCheckUpdate,
                    onClose = { showSettings = false },
                )
            } else libraryState.SaveableStateProvider("library") {
                Box(Modifier.fillMaxSize()) {
                    val wallpaper = NickThemeStore.wallpaper.value
                    val showWallpaper = detail == null && !showPlayer && !showQueue &&
                        NickThemeStore.selected.value == NickTheme.WALLPAPER
                    AnimatedVisibility(
                        visible = showWallpaper && wallpaper != null,
                        modifier = Modifier.matchParentSize(),
                        enter = fadeIn(tween(260)),
                        exit = fadeOut(tween(200)),
                    ) {
                        wallpaper ?: return@AnimatedVisibility
                        Image(
                            bitmap = remember(wallpaper) { wallpaper.image.asImageBitmap() },
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alpha = NickThemeStore.wallpaperOpacity.floatValue,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(Modifier.matchParentSize().themeBackdrop(visible = !showSettings && !showPlayer && !showQueue))
                    Scaffold(
                        containerColor = Color.Transparent,
                        bottomBar = {
                            if (!searchKeyboard) {
                                Column {
                                    if (tab != NavTab.STUDIO) MiniPlayer(vm) { openPlayer() }
                                    MainNavigation(tab, ::selectTab)
                                }
                            }
                        },
                    ) { padding ->
                        AnimatedContent(
                            targetState = tab,
                            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
                                .imePadding().clipToBounds(),
                            contentAlignment = Alignment.TopStart,
                            transitionSpec = {
                                // Restore the horizontal tab motion for Studio while
                                // disabling the size interpolation during its viewport resize.
                                val motion = pageMotion(targetState.ordinal > initialState.ordinal)
                                if (targetState == NavTab.STUDIO || initialState == NavTab.STUDIO) motion.using(null)
                                else motion
                            },
                            label = "Troca de abas",
                        ) { visibleTab ->
                            when (visibleTab) {
                                NavTab.DISCOVER -> tabState.SaveableStateProvider(visibleTab.name) {
                                    DiscoverScreen(
                                        active = tab == NavTab.DISCOVER,
                                        vm = vm,
                                        session = discoverSession,
                                        onLibraryChanged = { vm.load(granted, refresh = true) },
                                        onOpenPlayer = ::openPlayer,
                                    )
                                }
                                NavTab.STUDIO -> StudioScreen(
                                    active = tab == NavTab.STUDIO,
                                    onClose = { selectTab(studioReturn) },
                                    onExported = { vm.load(granted, refresh = true) },
                                )
                                else -> tabState.SaveableStateProvider(visibleTab.name) {
                                    Column(Modifier.fillMaxSize()) {
                                        val showSearch = visibleTab == tab && searching && !showPlayer
                                        TopBar(
                                            searching = showSearch,
                                            onSettings = { showSettings = true },
                                            storySeen = stories.all { it.id in seenStories },
                                            storyAvatar = storyAvatar,
                                            onStory = if (visibleTab == NavTab.SONGS && BuildConfig.STORIES_URL.isNotBlank()) {
                                                { origin ->
                                                    storyOrigin = origin
                                                    catalogOpen = true
                                                }
                                            } else null,
                                            onDuplicates = if (visibleTab == NavTab.SONGS) {
                                                { duplicateCheck = DuplicateCheck.CONFIRM }
                                            } else null,
                                            onSearch = {
                                                searching = !searching
                                                if (!searching) vm.query = ""
                                            },
                                        )
                                        AnimatedVisibility(showSearch, enter = fadeIn(tween(180)), exit = fadeOut(tween(140))) {
                                            SearchField(vm)
                                        }
                                        AnimatedContent(
                                            targetState = detail.takeIf { visibleTab == tab },
                                            modifier = Modifier.fillMaxSize().clipToBounds(),
                                            transitionSpec = { pageMotion(targetState != null) },
                                            label = "Library details",
                                        ) { d ->
                                            when {
                                                vm.libraryLoading -> Hint(ui(R.string.nb_buscando_musicas))
                                                vm.libraryError != null -> Hint(vm.libraryError.orEmpty())
                                                !granted && vm.musicFolders.isEmpty() && vm.tracks.isEmpty() ->
                                                    Hint(ui(R.string.nb_permita_o_acesso_ao_audio_ou_escolha_uma_pasta_nas_configuracoes))
                                                vm.tracks.isEmpty() -> Hint(
                                                    if (vm.musicFolders.isEmpty()) ui(R.string.nb_nenhuma_musica_encontrada_no_aparelho)
                                                    else ui(R.string.nb_nenhuma_musica_encontrada_nas_pastas_selecionadas),
                                                )
                                                d != null -> DetailScreen(vm, d, onBack = { detail = null }, onAdd = { addTarget = it })
                                                else -> when (visibleTab) {
                                                    NavTab.SONGS -> Column(Modifier.fillMaxSize()) {
                                                        LibrarySortButton(vm)
                                                        if (vm.visible.isEmpty()) {
                                                            Hint("Nada encontrado pra \"${vm.query}\".")
                                                        } else {
                                                            TrackListView(
                                                                vm, vm.visible, Modifier.weight(1f),
                                                                onAddToPlaylist = { addTarget = it },
                                                                showScrollbar = true,
                                                            )
                                                        }
                                                    }
                                                    NavTab.ARTISTS -> GroupList(filterGroups(vm.artists, vm.query)) {
                                                        detail = Detail(it.title, it.subtitle, it.tracks)
                                                    }
                                                    NavTab.ALBUMS -> GroupList(filterGroups(vm.albums, vm.query)) {
                                                        detail = Detail(it.title, it.subtitle, it.tracks)
                                                    }
                                                    NavTab.GENRES -> GroupList(filterGroups(vm.genres, vm.query)) {
                                                        detail = Detail(it.title, it.subtitle, it.tracks)
                                                    }
                                                    NavTab.PLAYLISTS -> PlaylistsScreen(
                                                        vm = vm,
                                                        onOpenMostPlayed = {
                                                            detail = Detail(ui(R.string.nb_most_played), "", emptyList(),
                                                                mostPlayed = true)
                                                        },
                                                        onOpen = { p -> detail = Detail(p.name, "", emptyList(), p.id) },
                                                    )
                                                    NavTab.DISCOVER, NavTab.STUDIO -> Unit
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(showPlayer, enter = overlayEnter, exit = overlayExit) {
                        NowPlayingScreen(
                            vm,
                            onClose = { showPlayer = false },
                            onQueue = { showQueue = true },
                            onAddToPlaylist = { addTarget = it },
                        )
                    }
                    if (showQueue) {
                        QueueScreen(vm) { showQueue = false }
                    }
                }
            }
        }

    }

    AnimatedVisibility(
        visible = storyNotice,
        modifier = Modifier.fillMaxWidth().statusBarsPadding(),
        enter = androidx.compose.animation.slideInVertically { -it } + fadeIn(),
        exit = androidx.compose.animation.slideOutVertically { -it } + fadeOut(),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.TopCenter) {
            Text(ui(storyNoticeText), Modifier.background(PanelHi, RoundedCornerShape(16.dp)).padding(12.dp),
                color = TextMain)
        }
    }

    loadedStory?.takeIf { currentStory != null && catalogOpen }?.let { story ->
        val group = stories.firstOrNull { it.id == story.id }?.catalogGroup ?: story.summary.catalogGroup
        val playlist = stories.filter { it.catalogGroup == group }
        val position = playlist.indexOfFirst { it.id == story.id }
        val next = if (position >= 0) playlist.getOrNull(position + 1) else null
        val previous = playlist.getOrNull(position - 1)
        val ownsStory = story.id in storyAccess?.ownStories.orEmpty()
        OfficialStoryViewer(
            story, storyOrigin,
            feed = playlist,
            switching = story.id != openStoryId,
            startAtEnd = storyStartAtEnd,
            canReport = signedIn && !story.summary.official && !ownsStory,
            admin = storyAdmin,
            onRemoved = if (storyAdmin || ownsStory) {
                {
                    storyStartAtEnd = false
                    openStoryId = next?.id
                    storyRevision++
                    storyNoticeText = R.string.nb_story_removed
                    storyNotice = true
                }
            } else null,
            onPrevious = previous?.let { item ->
                {
                    storyStartAtEnd = true
                    openStoryId = item.id
                }
            },
            onFinished = {
                storyStartAtEnd = false
                openStoryId = next?.id
            },
            onClose = { openStoryId = null },
        )
    }

    if (catalogOpen && storyAdmin && showModeration) {
        val openedReview = review
        if (openedReview == null) {
            StoryModerationDialog(storyRevision, onClose = { showModeration = false }, onReview = { review = it })
        } else {
            OfficialStoryViewer(
                openedReview.story, storyOrigin,
                feed = listOf(openedReview.story.summary),
                switching = false,
                startAtEnd = false,
                canReport = false,
                admin = true,
                onRemoved = { review = null; storyRevision++ },
                reviewToken = openedReview.token,
                onPrevious = null,
                onFinished = { review = null },
                onClose = { review = null },
            )
        }
    }

    when (duplicateCheck) {
        DuplicateCheck.CONFIRM -> DuplicateCheckConfirmation(
            onVerify = { duplicateCheck = DuplicateCheck.RESULTS },
            onClose = { duplicateCheck = DuplicateCheck.CLOSED },
        )
        DuplicateCheck.RESULTS -> DuplicatesDialog(vm) { duplicateCheck = DuplicateCheck.CLOSED }
        DuplicateCheck.CLOSED -> Unit
    }

    addTarget?.let { AddToPlaylistDialog(vm, it) { addTarget = null } }
    vm.tagTarget?.let { track ->
        TrackTagsDialog(vm, track)
    }
}

@Composable
private fun MainNavigation(selected: NavTab, onSelect: (NavTab) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(Panel).navigationBarsPadding()) {
        val labelSize = if (maxWidth < 375.dp) 9.sp else 10.sp
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            for (tab in NavTab.entries) {
                val active = tab == selected
                val color = if (active) Accent else TextDim
                Column(
                    Modifier.weight(1f).heightIn(min = 60.dp)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(tab) })
                        .padding(horizontal = 1.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.widthIn(max = 60.dp).fillMaxWidth(.83f).height(29.dp)
                            .background(if (active) PanelHi else Color.Transparent, RoundedCornerShape(50)),
                        contentAlignment = Alignment.Center,
                    ) {
                        PlayerIcon(tab.icon, color, Modifier.size(22.dp))
                    }
                    Text(
                        localizedLabel(tab.label),
                        color = color,
                        fontSize = labelSize,
                        lineHeight = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun TopBar(
    searching: Boolean,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
    onDuplicates: (() -> Unit)?,
    storySeen: Boolean,
    storyAvatar: OfficialStorySummary?,
    onStory: ((Offset) -> Unit)?,
) {
    CenteredNickBarHeader(
        sideSpace = if (onDuplicates == null && onStory == null) 52.dp else 100.dp,
        start = {
            val settingsLabel = ui(R.string.nb_configuracoes)
            Row {
                IconBtn(Ico.SETTINGS, onSettings, modifier = Modifier.semantics { contentDescription = settingsLabel })
                if (onStory != null) OfficialStoryButton(storySeen, storyAvatar, onStory)
            }
        },
        end = {
            Row {
                if (onDuplicates != null) {
                    val label = ui(R.string.nb_duplicates)
                    IconBtn(Ico.DUPLICATES, onDuplicates, modifier = Modifier.semantics { contentDescription = label })
                }
                val searchLabel = ui(if (searching) R.string.nb_fechar else R.string.nb_buscar)
                IconBtn(
                    if (searching) Ico.CLOSE else Ico.SEARCH, onSearch,
                    modifier = Modifier.semantics { contentDescription = searchLabel },
                )
            }
        },
    )
}

@Composable
private fun SearchField(vm: PlayerViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    NbField(
        value = vm.query,
        onValueChange = { vm.query = it },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).focusRequester(focus),
        singleLine = true,
        shape = NickDesign.control,
        placeholder = { Text(ui(R.string.nb_buscar_nesta_aba), fontSize = 14.sp) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextMain,
            unfocusedTextColor = TextMain,
            focusedBorderColor = Accent,
            unfocusedBorderColor = PanelHi,
            cursorColor = Accent,
            focusedPlaceholderColor = TextDim,
            unfocusedPlaceholderColor = TextDim,
        ),
    )
}

@Composable
internal fun SettingsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    NbTonalButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = PanelHi, contentColor = TextMain),
    ) { content() }
}
