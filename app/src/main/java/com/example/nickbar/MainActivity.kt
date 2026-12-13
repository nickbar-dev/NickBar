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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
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

private enum class NavTab(val label: String, val icon: Ico) {
    SONGS("Músicas", Ico.NOTE),
    ARTISTS("Artistas", Ico.PERSON),
    ALBUMS("Álbuns", Ico.DISC),
    PLAYLISTS("Playlists", Ico.QUEUE),
    GENRES("Gêneros", Ico.GRID),
    DISCOVER("Descobrir", Ico.DISCOVER),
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

    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val searchKeyboard = searching && WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var detail by remember { mutableStateOf<Detail?>(null) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var addTarget by remember { mutableStateOf<Track?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val discovering = NavTab.entries[tabIndex] == NavTab.DISCOVER
    val libraryState = rememberSaveableStateHolder()

    // o último BackHandler declarado é o que vale primeiro
    BackHandler(enabled = discovering) { tabIndex = NavTab.SONGS.ordinal }
    BackHandler(enabled = searching) { searching = false; vm.query = "" }
    BackHandler(enabled = detail != null) { detail = null }
    BackHandler(enabled = showPlayer) { showPlayer = false }
    BackHandler(enabled = showQueue) { showQueue = false }

    AnimatedContent(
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
                                MiniPlayer(vm) { showPlayer = true }
                                NavigationBar(containerColor = Panel) {
                                    NavTab.entries.forEachIndexed { i, t ->
                                        NavigationBarItem(
                                            selected = i == tabIndex,
                                            onClick = {
                                                tabIndex = i
                                                detail = null
                                                if (t == NavTab.DISCOVER) {
                                                    searching = false
                                                    vm.query = ""
                                                }
                                            },
                                            icon = { PlayerIcon(t.icon, if (i == tabIndex) Accent else TextDim, Modifier.size(24.dp)) },
                                            label = { Text(localizedLabel(t.label), fontSize = 10.sp, maxLines = 1, softWrap = false) },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedTextColor = Accent,
                                                unselectedTextColor = TextDim,
                                                indicatorColor = PanelHi,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    },
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                        DiscoverScreen(
                            active = discovering,
                            vm = vm,
                            onLibraryChanged = { vm.load(granted, refresh = true) },
                            onOpenPlayer = { showPlayer = true },
                        )
                        if (!discovering) Column(Modifier.fillMaxSize()) {
                            TopBar(
                                searching = searching,
                                onSettings = { showSettings = true },
                                onSearch = {
                                    searching = !searching
                                    if (!searching) vm.query = ""
                                },
                            )
                            AnimatedVisibility(searching, enter = fadeIn(tween(180)), exit = fadeOut(tween(140))) { SearchField(vm) }

                            AnimatedContent(
                                targetState = detail,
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
                                    else -> AnimatedContent(
                                        targetState = NavTab.entries[tabIndex],
                                        modifier = Modifier.fillMaxSize().clipToBounds(),
                                        transitionSpec = {
                                            pageMotion(targetState.ordinal > initialState.ordinal)
                                        },
                                        label = "Troca de abas",
                                    ) { activeTab ->
                                        when (activeTab) {
                                            NavTab.DISCOVER -> Unit
                                            NavTab.SONGS ->
                                                Column(Modifier.fillMaxSize()) {
                                                    SortFilter(vm)
                                                    LibraryShortcuts(vm)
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

    addTarget?.let { AddToPlaylistDialog(vm, it) { addTarget = null } }
    vm.tagTarget?.let { track ->
        TrackTagsDialog(vm, track)
    }
}

@Composable
private fun TopBar(searching: Boolean, onSettings: () -> Unit, onSearch: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBtn(
            Ico.SETTINGS, onSettings,
            modifier = Modifier.semantics { contentDescription = ui(R.string.nb_configuracoes) },
        )
        AnimatedNickBarTitle(Modifier.weight(1f))
        IconBtn(if (searching) Ico.CLOSE else Ico.SEARCH, onSearch)
    }
}

@Composable
private fun SearchField(vm: PlayerViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        value = vm.query,
        onValueChange = { vm.query = it },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).focusRequester(focus),
        singleLine = true,
        shape = RoundedCornerShape(24.dp),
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
private fun SortFilter(vm: PlayerViewModel) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (mode in SortMode.entries) {
            FilterChip(
                shape = RoundedCornerShape(50),
                selected = vm.sort == mode,
                onClick = { vm.chooseSort(mode) },
                label = {
                    Text(when (mode) {
                        SortMode.ARTIST -> ui(R.string.nb_artista)
                        SortMode.ALBUM -> ui(R.string.nb_album)
                        SortMode.TITLE -> ui(R.string.nb_titulo)
                    }, fontSize = 12.sp)
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = PanelHi, selectedLabelColor = Accent,
                    containerColor = Panel, labelColor = TextDim,
                ),
            )
        }
        SuggestionChip(
            onClick = vm::toggleSortDirection,
            label = { Text(if (vm.descending) "Z–A" else "A–Z", fontSize = 12.sp) },
            shape = RoundedCornerShape(50),
            colors = SuggestionChipDefaults.suggestionChipColors(containerColor = Panel, labelColor = TextMain),
        )
    }
}

@Composable
internal fun SettingsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = PanelHi, contentColor = TextMain),
    ) { content() }
}
