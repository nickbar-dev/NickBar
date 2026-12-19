package com.example.nickbar.desktop

import com.example.nickbar.MixPlan
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.unit.DpSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import java.awt.Dimension
import java.nio.file.Files
import java.nio.file.Path
import java.util.prefs.Preferences
import javax.swing.JFileChooser
import javax.imageio.ImageIO
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.LinkedHashMap

private val DefaultPurple = Color(0xFFB57BFF)
private val AccentLocal = staticCompositionLocalOf { DefaultPurple }
private val Purple: Color
    @Composable get() = AccentLocal.current
private val Background = Color(0xFF121018)
private val Panel = Color(0xFF1C1825)
private val PanelHigh = Color(0xFF322740)
private val Stroke = Color(0xFF40354B)
private val Soft = Color(0xFFB2A6C0)
private val MainText = Color(0xFFF2EAFB)
private val AudioExtensions = setOf("wav","aiff","aif","au","mp3","flac","m4a","aac","ogg","opus","wma","alac")
private val prefs = Preferences.userRoot().node("com/example/nickbar/desktop")
internal var coverRevision by mutableIntStateOf(0)
private val coverDecodeSlots=kotlinx.coroutines.sync.Semaphore(2)
internal val LocalDesktopForeground=staticCompositionLocalOf{true}
private val covers = object : LinkedHashMap<Path, ImageBitmap?>(48, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Path, ImageBitmap?>?): Boolean = size > 48
}

fun main() = application {
    val engine = remember { AudioEngine().also { quietTagLogging() } }
    val discord = remember { DiscordDesktop() }
    var accent by remember { mutableStateOf(Color(settings.getInt("accent", DefaultPurple.toArgb()))) }
    var wallpaper by remember { mutableStateOf(settings.get("wallpaper","")) }
    var opacity by remember { mutableFloatStateOf(settings.getFloat("wallOpacity",.25f)) }
    var presence by remember { mutableStateOf(settings.getBoolean("discord",false)) }
    val state = rememberWindowState(size = DpSize(1180.dp, 740.dp))
    var immersive by remember { mutableStateOf(false) }
    var immersiveWasMaximized by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(ImmersiveMode.Player) }
    var presentation by remember { mutableStateOf(PresentationPrefs.load()) }
    val shortcut=remember{arrayOf<(KeyEvent)->Boolean>({false})}
    val heldKeys=remember{mutableSetOf<Key>()}
    var windowFocused by remember{mutableStateOf(true)}
    var windowKeyActivity by remember{mutableLongStateOf(0L)}
    val textEntryFocus=remember{TextEntryFocus()}
    fun expand(value:ImmersiveMode?){
        if(value != null){
            if(!immersive)immersiveWasMaximized=state.placement==WindowPlacement.Maximized
            mode=value
            immersive=true
        } else immersive=false
    }
    val icon = remember {
        runCatching {
            AudioEngine::class.java.getResourceAsStream("/nickbar-icon.png")?.use {
                BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap())
            }
        }.getOrNull()
    }
    Window(onCloseRequest = { discord.close(); engine.close(); exitApplication() }, title = "NickBar", state = state, icon = icon, undecorated = true, resizable = !immersive, onPreviewKeyEvent={
        if(immersive)windowKeyActivity=System.nanoTime()
        when {
            it.key==Key.Spacebar&&!it.isCtrlPressed&&!it.isShiftPressed&&!it.isAltPressed&&!it.isMetaPressed&&!textEntryFocus.active -> {
                if(it.type==KeyEventType.KeyDown){if(heldKeys.add(it.key))shortcut[0](it);true}
                else if(it.type==KeyEventType.KeyUp)heldKeys.remove(it.key) else false
            }
            it.key==Key.F11 -> {if(it.type==KeyEventType.KeyUp)expand(if(immersive)null else presentation.defaultMode);true}
            it.type!=KeyEventType.KeyDown -> false
            it.key==Key.Escape && immersive && !textEntryFocus.active -> {expand(null);true}
            it.isCtrlPressed && (it.key==Key.Equals || it.key==Key.Plus || it.key==Key.NumPadAdd) -> {presentation=presentation.copy(zoom=(presentation.zoom+10).coerceAtMost(140));presentation.save();true}
            it.isCtrlPressed && (it.key==Key.Minus || it.key==Key.NumPadSubtract) -> {presentation=presentation.copy(zoom=(presentation.zoom-10).coerceAtLeast(70));presentation.save();true}
            it.isCtrlPressed && (it.key==Key.Zero || it.key==Key.NumPad0) -> {presentation=presentation.copy(zoom=100);presentation.save();true}
            else -> false
        }
    },onKeyEvent={event->
        // The window bubble handler runs after focused fields and controls.
        // Only unhandled key-down events become player shortcuts.
        when(event.type){
            KeyEventType.KeyDown->if(event.key==Key.Spacebar&&textEntryFocus.active)false else if(event.key in heldKeys)true else shortcut[0](event).also{if(it)heldKeys.add(event.key)}
            KeyEventType.KeyUp->heldKeys.remove(event.key)
            else->false
        }
    }) {
        val borderless=remember(window){BorderlessPresentation(window)}
        DisposableEffect(borderless){onDispose{borderless.close()}}
        SideEffect { borderless.setImmersive(immersive,presentation.motion,immersiveWasMaximized) }
        LaunchedEffect(Unit) { window.minimumSize = Dimension(760, 500) }
        DisposableEffect(window){
            windowFocused=window.isFocused
            val listener=object:java.awt.event.WindowAdapter(){
                override fun windowLostFocus(e:java.awt.event.WindowEvent){heldKeys.clear();windowFocused=false}
                override fun windowGainedFocus(e:java.awt.event.WindowEvent){windowFocused=true}
            }
            window.addWindowFocusListener(listener)
            onDispose{window.removeWindowFocusListener(listener)}
        }
        val windowScope=this
        val density=LocalDensity.current
        val scale=presentation.zoom/100f
        CompositionLocalProvider(LocalDensity provides Density(density.density*scale,density.fontScale)) {
        // Preserve the selected RGB value. Foreground contrast is handled by onPrimary.
        val effectiveAccent=accent
        CompositionLocalProvider(AccentLocal provides effectiveAccent,LocalDialogMotion provides presentation.motion,LocalTextEntryFocus provides textEntryFocus,LocalDesktopForeground provides (windowFocused&&!state.isMinimized)) { MaterialTheme(colorScheme = darkColorScheme(primary = effectiveAccent, onPrimary = readableOn(effectiveAccent),
            surface = Panel, background = Background, onSurface = MainText, onBackground = MainText,
            onSurfaceVariant = Soft, outline = Stroke), typography = desktopTypography()) {
            // A background modifier alone does not set LocalContentColor.
            Surface(Modifier.fillMaxSize(), color = Background, contentColor = MainText) {
                Column(Modifier.fillMaxSize()){
                    if(!immersive){
                        Row(Modifier.fillMaxWidth().height(34.dp).background(Background),verticalAlignment=Alignment.CenterVertically){
                            windowScope.WindowDraggableArea(Modifier.weight(1f).fillMaxHeight()){
                                Box(Modifier.fillMaxSize().padding(start=14.dp),contentAlignment=Alignment.CenterStart){
                                    Text("NickBar",fontSize=12.sp,color=Soft,fontWeight=FontWeight.Medium)
                                }
                            }
                            IconButton(onClick={state.isMinimized=true},modifier=Modifier.size(34.dp)){Icon(Icons.Default.Remove,tr("Minimizar"),Modifier.size(16.dp))}
                            IconButton(onClick={borderless.toggleMaximized(presentation.motion)},modifier=Modifier.size(34.dp)){
                                Icon(if(state.placement==WindowPlacement.Maximized)Icons.Default.FullscreenExit else Icons.Default.Fullscreen,tr("Maximizar ou restaurar"),Modifier.size(16.dp))
                            }
                            IconButton(onClick={discord.close();engine.close();exitApplication()},modifier=Modifier.size(34.dp)){Icon(Icons.Default.Close,tr("Fechar"),Modifier.size(18.dp))}
                        }
                        HorizontalDivider(color=Stroke.copy(alpha=.5f))
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()){
                Desktop(engine,discord,immersive,mode,::expand,presentation,{presentation=it;it.save()},accent,{accent=it;settings.putInt("accent",it.toArgb())},wallpaper,{wallpaper=it;settings.put("wallpaper",it)},opacity,{opacity=it;settings.putFloat("wallOpacity",it)},presence,{presence=it;settings.putBoolean("discord",it)},registerShortcut={shortcut[0]=it},windowFocused=windowFocused,windowKeyActivity=windowKeyActivity)
                    }
                }
            }
        }
        }
        }
    }
}

private enum class Section(val sourceLabel: String, val icon: ImageVector) {
    Songs("Músicas", Icons.Default.MusicNote), Artists("Artistas", Icons.Default.Person), Albums("Álbuns", Icons.Default.Album),
    Genres("Gêneros",Icons.Default.Category), Playlists("Playlists",Icons.Default.QueueMusic),
    Studio("Estúdio",Icons.Default.Tune), Discover("Descobrir",Icons.Default.Explore),
    Ranking("Ranking",Icons.Default.Leaderboard), Stories("Stories",Icons.Default.AutoStories), Settings("Configurações",Icons.Default.Settings), Account("Conta",Icons.Default.Person);
    val label: String get() = tr(sourceLabel)
}

@Composable
private fun Desktop(engine: AudioEngine,discord:DiscordDesktop,immersive:Boolean,mode:ImmersiveMode,expand:(ImmersiveMode?)->Unit,presentation:PresentationPrefs,onPresentation:(PresentationPrefs)->Unit,accent:Color,onAccent:(Color)->Unit,wallpaper:String,onWallpaper:(String)->Unit,opacity:Float,onOpacity:(Float)->Unit,presence:Boolean,onPresence:(Boolean)->Unit,registerShortcut:((KeyEvent)->Boolean)->Unit,windowFocused:Boolean,windowKeyActivity:Long) {
    var folder by remember { mutableStateOf(runCatching { prefs.get("musicFolder", "") }.getOrDefault("")) }
    var tracks by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var volume by remember { mutableFloatStateOf(runCatching { prefs.getFloat("volume", .75f) }.getOrDefault(.75f).coerceIn(0f, 1f)) }
    var snapshot by remember { mutableStateOf(engine.snapshot()) }
    var playbackRate by remember{mutableFloatStateOf(settings.getFloat("playbackRateDesktop",1f).takeIf{it.isFinite()}?.coerceIn(.5f,2f)?:1f)}
    var pitchFollowsRate by remember{mutableStateOf(settings.getBoolean("pitchFollowsRateDesktop",false))}
    val foreground=LocalDesktopForeground.current
    val currentForeground by rememberUpdatedState(foreground)
    var liveFx by remember{mutableStateOf(PhyControls())}
    val liveProfile=liveFx.copy(speed=playbackRate,vinyl=pitchFollowsRate)
    val liveEffects=liveProfile.hasAdditionalEffects()
    fun applyPlaybackProfile(profile:PhyControls){
        val native=profile.native().takeIf{profile.hasAdditionalEffects()}
        engine.setPlaybackProfile(profile.speed,profile.vinyl,native)
        settings.putFloat("playbackRateDesktop",profile.speed)
        settings.putBoolean("pitchFollowsRateDesktop",profile.vinyl)
    }
    fun changeRate(value:Float,followPitch:Boolean){
        if(!value.isFinite())return
        val next=value.coerceIn(.5f,2f)
        if(playbackRate==next&&pitchFollowsRate==followPitch)return
        if(playbackRate!=next)engine.clearScheduledTransition()
        playbackRate=next;pitchFollowsRate=followPitch
        applyPlaybackProfile(liveFx.copy(speed=next,vinyl=followPitch))
    }
    fun changeLiveFx(profile:PhyControls){
        if(profile==liveProfile)return
        if(profile.hasAdditionalEffects()||profile.speed!=1f)engine.clearScheduledTransition()
        playbackRate=profile.speed;pitchFollowsRate=profile.vinyl
        liveFx=profile.copy(speed=1f,vinyl=true)
    }
    // Coalesce dragging and preset updates; a single restart preserves source time.
    LaunchedEffect(engine,liveProfile){delay(160);applyPlaybackProfile(liveProfile)}
    var section by remember { mutableStateOf(Section.Songs) }
    val studioKeys=remember{arrayOf<(KeyEvent)->Boolean>({false})}
    val stopStudio=remember{arrayOf<()->Unit>({})}
    var group by remember { mutableStateOf<String?>(null) }
    var ascending by remember { mutableStateOf(true) }
    var queue by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    var dock by remember { mutableStateOf<ListeningPanel?>(null) }
    var data by remember { mutableStateOf(loadData()) }
    val scope=rememberCoroutineScope()
    val focusManager=androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(immersive){if(immersive)focusManager.clearFocus(force=true)}
    val account=remember{DesktopRankingAccount(scope)}
    val avatar=accountAvatar(account)
    var previousSection by remember{mutableStateOf(Section.Songs)}
    var previousGroup by remember{mutableStateOf<String?>(null)}
    var previousSearch by remember{mutableStateOf("")}
    fun openAccount(){
        if(section!=Section.Account){previousSection=section;previousGroup=group;previousSearch=search;section=Section.Account;group=null;search=""}
    }
    fun closeAccount(){section=previousSection;group=previousGroup;search=previousSearch}
    var playbackPrefs by remember{mutableStateOf(DesktopPlaybackPrefs.load())}
    var sleepDeadline by remember{mutableLongStateOf(0L)}
    var editLyrics by remember{mutableStateOf<LocalTrack?>(null)}
    fun setPlaybackPrefs(value:DesktopPlaybackPrefs){playbackPrefs=value;value.save()}
    LaunchedEffect(sleepDeadline){
        val deadline=sleepDeadline
        if(deadline>0){delay((deadline-System.currentTimeMillis()).coerceAtLeast(0));val now=engine.snapshot();if(now.playing()&&!now.paused())engine.togglePause();sleepDeadline=0}
    }
    var queuePlaylist by remember { mutableStateOf<String?>(null) }
    var createPlaylist by remember { mutableStateOf(false) }
    var createSmart by remember { mutableStateOf(false) }
    var pickTracks by remember { mutableStateOf<SavedPlaylist?>(null) }
    var renamePlaylist by remember { mutableStateOf<SavedPlaylist?>(null) }
    var deletePlaylist by remember { mutableStateOf<SavedPlaylist?>(null) }
    var newName by remember { mutableStateOf("") }
    var addTrack by remember { mutableStateOf<LocalTrack?>(null) }
    var editTag by remember { mutableStateOf<LocalTrack?>(null) }
    var mixPair by remember { mutableStateOf<Pair<LocalTrack,LocalTrack>?>(null) }
    var mixStatus by remember { mutableStateOf("") }
    var specMode by remember { mutableStateOf(false) }
    var shuffle by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableStateOf(RepeatMode.Off) }
    var naturalQueue by remember{mutableStateOf<List<LocalTrack>>(emptyList())}
    var prepared by remember { mutableStateOf<AudioEngine.Transition?>(null) }
    var savingError by remember { mutableStateOf("") }
    fun save(next:DesktopData){try{saveData(next);data=next;savingError=""}catch(e:Exception){savingError=tr("Não foi possível salvar os dados locais.")}}
    val activePlaylist=data.playlists.firstOrNull{it.id==group&&section==Section.Playlists}
    val currentWallpaper=activePlaylist?.wallpaper?.takeIf{it.isNotBlank()}?:wallpaper
    val wallpaperImage by produceState<ImageBitmap?>(null,currentWallpaper){
        value=if(currentWallpaper.isBlank())null else withContext(Dispatchers.IO){runCatching{
            val f=Path.of(currentWallpaper)
            if(Files.size(f)>25_000_000)return@runCatching null
            ImageIO.createImageInputStream(f.toFile()).use{stream->
                val reader=ImageIO.getImageReaders(stream).asSequence().firstOrNull()?:return@use null
                try{reader.input=stream;val w=reader.getWidth(0);val h=reader.getHeight(0);if(w>20000||h>20000)return@use null
                    val p=reader.defaultReadParam;val scale=((maxOf(w,h)+1799)/1800).coerceAtLeast(1);p.setSourceSubsampling(scale,scale,0,0)
                    val bytes=ByteArrayOutputStream().also{ImageIO.write(reader.read(0,p),"png",it)}.toByteArray()
                    org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
                }finally{reader.dispose()}
            }
        }.getOrNull()}
    }
    var seekPreview by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(engine) {
        engine.setVolume(volume)
        engine.setPlaybackProfile(playbackRate,pitchFollowsRate,liveProfile.native().takeIf{liveEffects})
        engine.setEq(settings.getFloat("eqBass",0f),settings.getFloat("eqMid",0f),settings.getFloat("eqTreble",0f))
        var previousId=-1L
        var previousGeneration=-1L
        var listened=0L
        var counted=false
        var mark:Any?=null
        var lastResumeSave=0L
        while (true) {
            val now = engine.snapshot()
            val id=engine.playbackId()
            val generation=engine.streamGeneration()
            if(id!=previousId || now.path()!=snapshot.path()){previousId=id;listened=0;counted=false;mark=account.mark()}
            if(!counted && now.path()!=null && now.path()==snapshot.path() && generation==previousGeneration && now.playing()&&!now.paused()&&snapshot.playing()&&!snapshot.paused()){
                val delta=now.positionMs()-snapshot.positionMs()
                if(delta in 1..1500)listened+=(delta/engine.playbackRate().toDouble()).toLong()
                val track=(queue.firstOrNull{it.path==now.path()}?:tracks.firstOrNull{it.path==now.path()})
                if(track!=null&&listened>=minOf(30_000L,if(track.durationMs>0)(track.durationMs/2).coerceAtLeast(1)else 30_000L)){
                    val path=track.path.toString()
                    if(playbackPrefs.localRanking)save(data.copy(counts=data.counts+(path to ((data.counts[path]?:0)+1))))
                    account.submit(mark,track);counted=true
                }
            }
            previousGeneration=generation
            if(playbackPrefs.resume && now.path()!=null && System.currentTimeMillis()-lastResumeSave>=3000){
                prefs.put("lastPath",now.path().toString());prefs.putLong("lastPosition",now.positionMs());lastResumeSave=System.currentTimeMillis()
            }
            if (now.ended() && !snapshot.ended()) {
                val index = queue.indexOfFirst { it.path == now.path() }
                if (index >= 0) { val next=if(repeatMode==RepeatMode.One)queue.getOrNull(index) else queue.getOrNull(index+1) ?: if(repeatMode==RepeatMode.All)queue.firstOrNull() else null;next?.let{engine.play(it.path)} }
            }
            snapshot = now
            delay(if(now.playing()&&!now.paused()){if(currentForeground)80L else 160L}else 300L)
        }
    }
    LaunchedEffect(folder, refresh) {
        tracks = emptyList(); scanError = null; synchronized(covers){covers.clear()}
        if (folder.isNotBlank()) {
            loading = true
            try {
                tracks = withContext(Dispatchers.IO) {
                    val paths = Files.walk(Path.of(folder)).use { stream ->
                        stream.filter { Files.isRegularFile(it) && it.fileName.toString().substringAfterLast('.', "").lowercase() in AudioExtensions }
                            .limit(100000).toList()
                    }
                    paths.map { currentCoroutineContext().ensureActive(); readTrack(it) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { scanError = tr("Não foi possível abrir a pasta de músicas.") }
            finally { loading = false }
        }
    }

    var restored by remember{mutableStateOf(false)}
    LaunchedEffect(tracks){
        if(tracks.isNotEmpty()&&!restored){
            restored=true
            if(playbackPrefs.resume&&engine.snapshot().path()==null){
                val path=prefs.get("lastPath","")
                tracks.firstOrNull{it.path.toString()==path}?.let{t->
                    queue=tracks;naturalQueue=tracks;engine.restorePaused(t.path,prefs.getLong("lastPosition",0).coerceIn(0,(t.durationMs-100).coerceAtLeast(0)))
                }
            }
        }
        val now=System.currentTimeMillis()
        val fresh=tracks.map{it.path.toString()}.filter{it !in data.added}
        if(fresh.isNotEmpty())save(data.copy(added=data.added+fresh.associateWith{now}))
    }
    LaunchedEffect(snapshot.path(),snapshot.playing()){
        val path=snapshot.path()?.toString()
        if(path!=null&&snapshot.playing())save(data.copy(played=data.played+(path to System.currentTimeMillis())))
    }
    fun toggleFavorite(t:LocalTrack){val path=t.path.toString();save(data.copy(favorites=if(path in data.favorites)data.favorites-path else data.favorites+path))}
    var ruleClock by remember{mutableLongStateOf(System.currentTimeMillis())}
    LaunchedEffect(Unit){while(true){delay(60_000);ruleClock=System.currentTimeMillis()}}
    val matching = remember(tracks, search, section, group, ascending,data,ruleClock) {
        val playlistTracks=activePlaylist?.tracksFrom(tracks,data,ruleClock)
        val base = (playlistTracks?:tracks).filter { t ->
            (group == null || when(section){Section.Artists->t.artist==group;Section.Albums->t.album==group;Section.Genres->t.genre==group;Section.Playlists->playlistTracks!=null;else->true}) &&
                (search.isBlank() || listOf(t.title, t.artist, t.album, t.path.fileName.toString()).any { it.contains(search, true) })
        }.sortedBy { it.title.lowercase() }
        if(section==Section.Playlists && group!=null && activePlaylist?.rules==null) {
            val order=data.playlists.firstOrNull{it.id==group}?.paths.orEmpty();base.sortedBy{order.indexOf(it.path.toString())}
        } else if (ascending) base else base.reversed()
    }
    val groups = remember(matching, section) {
        matching.groupBy { when(section){Section.Artists->it.artist;Section.Genres->it.genre;else->it.album} }
    }
    val playingPath=snapshot.path()
    val selected=remember(tracks,queue,playingPath){tracks.firstOrNull{it.path==playingPath}?:queue.firstOrNull{it.path==playingPath}}
    val activeIndex=remember(queue,playingPath){queue.indexOfFirst{it.path==playingPath}}
    val queuePaths=remember(queue){queue.map{it.path}}
    var discordStatus by remember { mutableStateOf(discord.status) }
    LaunchedEffect(presence,selected,snapshot.playing(),snapshot.paused(),playbackRate){
        while(true){
            val now=engine.snapshot()
            val current=selected?.takeIf{it.path==now.path()}
            discord.update(presence,current,now.positionMs(),now.playing()&&!now.paused(),settings.getBoolean("discordOnlineCover",true),engine.playbackRate())
            discordStatus=discord.status
            delay(if(presence)500L else 1500L)
        }
    }
    LaunchedEffect(playingPath,snapshot.playing(),queuePlaylist,data.mixes,queuePaths,playbackPrefs.crossfade,shuffle,repeatMode,playbackRate,liveEffects){

        prepared=null;mixStatus="";engine.clearScheduledTransition()
        if(!snapshot.playing()||playbackRate!=1f||liveEffects)return@LaunchedEffect
        val a=queue.getOrNull(activeIndex);val b=queue.getOrNull(activeIndex+1)
        if(a!=null&&b!=null&&repeatMode!=RepeatMode.One){val plan=(if(shuffle)null else data.mix(queuePlaylist,a.path,b.path))?:playbackPrefs.crossfade.takeIf{it>0&&a.durationMs>it*1000L&&b.durationMs>it*1000L}?.let{MixPlan(overlapMs=it*1000L)}
            if(plan!=null){
                val start=plan.bounds(a.durationMs,b.durationMs,1f)?.start?:return@LaunchedEffect
                // Don't decode two extra tracks as soon as the user starts a long song
                // or restores a paused session. Keep a generous preparation window.
                while(true){
                    val now=engine.snapshot()
                    if(now.path()!=a.path||!now.playing())return@LaunchedEffect
                    if(!now.paused()&&start-now.positionMs() in 1L..45_000L)break
                    delay(300)
                }
                mixStatus=tr("Preparando transição…")
                try{
                    val t=renderMix(engine,a,b,plan)
                    currentCoroutineContext().ensureActive()
                    if(engine.playbackRate()==1f&&!engine.hasLiveEffects()&&engine.snapshot().path()==a.path&&engine.snapshot().positionMs()<t.startMs()){
                        prepared=t;engine.schedule(t);mixStatus=tr("Transição preparada")
                    }else mixStatus=tr("Transição fora do trecho atual; reprodução normal.")
                }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){mixStatus=tr("Transição indisponível; reprodução normal.")}
            }
        }
    }
    val isPlaying = snapshot.playing() && !snapshot.paused()
    fun play(t: LocalTrack) {
        stopStudio[0]()
        naturalQueue=matching.takeIf{list->list.any{it.path==t.path}}?:listOf(t)
        queue=if(shuffle)listOf(t)+naturalQueue.filterNot{it.path==t.path}.shuffled() else naturalQueue
        queuePlaylist=if(section==Section.Playlists&&activePlaylist?.rules==null)group else null
        seekPreview=null;engine.play(t.path)
    }
    fun toggleShuffle(){
        shuffle=!shuffle
        if(queue.isNotEmpty()){
            val current=queue.indexOfFirst{it.path==engine.snapshot().path()}
            val prefix=queue.take(current+1)
            val upcoming=queue.drop(current+1)
            val order=naturalQueue.mapIndexed{i,t->t.path to i}.toMap()
            queue=prefix+if(shuffle)upcoming.shuffled() else upcoming.sortedBy{order[it.path]?:Int.MAX_VALUE}
            engine.clearScheduledTransition();prepared=null
        }
    }
    fun toggleRepeat(){repeatMode=RepeatMode.entries[(repeatMode.ordinal+1)%RepeatMode.entries.size]}
    fun playQueued(index:Int){queue.getOrNull(index)?.let{stopStudio[0]();seekPreview=null;engine.play(it.path)}}
    fun move(delta: Int) = playQueued(activeIndex+delta)
    fun enqueue(t:LocalTrack,next:Boolean){
        if(t.path==selected?.path)return
        val copy=queue.filterNot{it.path==t.path}.toMutableList()
        val current=copy.indexOfFirst{it.path==selected?.path}
        if(next)copy.add((current+1).coerceIn(0,copy.size),t)else copy.add(t)
        engine.clearScheduledTransition();prepared=null;queue=copy;naturalQueue=naturalQueue.filterNot{it.path==t.path}+t;dock=ListeningPanel.Queue
    }
    fun removeQueued(index:Int){if(index>activeIndex&&index in queue.indices){engine.clearScheduledTransition();prepared=null;val removed=queue[index].path;queue=queue.filterIndexed{i,_->i!=index};naturalQueue=naturalQueue.filterNot{it.path==removed}}}
    fun toggleDock(panel:ListeningPanel){dock=if(dock==panel)null else panel}

    val navigationMotion=remember{Animatable(1f)}
    LaunchedEffect(section,group,presentation.motion){
        focusManager.clearFocus(force=true)
        if(presentation.motion){navigationMotion.snapTo(0f);navigationMotion.animateTo(1f,tween(280))}
        else navigationMotion.snapTo(1f)
    }
    fun togglePlay(){
        stopStudio[0]()
        if(engine.snapshot().playing())engine.togglePause()
        else if(selected!=null && queue.any{it.path==selected.path}){engine.play(selected.path);prepared?.let{engine.schedule(it)}}
        else if(queue.isNotEmpty())playQueued(0)
        else matching.firstOrNull()?.let{play(it)}
    }
    fun changeVolume(v:Float){volume=v;engine.setVolume(v)}
    fun saveVolume(){runCatching{prefs.putFloat("volume",volume)}}
    val duration=(selected?.durationMs?:0L).coerceAtLeast(0)
    val progress=seekPreview?:if(duration>0)(snapshot.positionMs().toFloat()/duration).coerceIn(0f,1f) else 0f
    fun seekTo(ms:Long){if(duration>0&&engine.snapshot().path()==selected?.path){seekPreview=null;engine.seek(ms.coerceIn(0,duration));prepared?.let{engine.schedule(it)}}}
    val controls=PlayerControls(
        playing=isPlaying, shuffle=shuffle, repeat=repeatMode!=RepeatMode.Off,repeatOne=repeatMode==RepeatMode.One, canPlay=selected!=null||queue.isNotEmpty()||matching.isNotEmpty(),
        canPrev=activeIndex>0,canNext=activeIndex in 0 until queue.lastIndex,canStop=snapshot.playing(),
        toggleShuffle=::toggleShuffle,toggleRepeat=::toggleRepeat,previous={move(-1)},next={move(1)},
        togglePlay=::togglePlay,stop={engine.stop();seekPreview=null},
        volume=volume,onVolume=::changeVolume,onVolumeFinish=::saveVolume,rate=playbackRate,pitchFollowsRate=pitchFollowsRate,onRate=::changeRate,liveFx=liveProfile,onLiveFx=::changeLiveFx,
        progress=progress,position=if(selected==null)0 else (seekPreview?.let{(it*duration).toLong()}?:snapshot.positionMs()).coerceIn(0,duration.coerceAtLeast(0)),duration=duration,
        onSeek={seekPreview=it},onSeekFinish={
            seekPreview?.let{engine.seek((it*duration).toLong().coerceAtMost((duration-100).coerceAtLeast(0)))}
            prepared?.let{engine.schedule(it)};seekPreview=null
        }
    )
    SideEffect{
        registerShortcut{event->
            if(event.isAltPressed||event.isMetaPressed)false else if(section==Section.Studio&&!immersive&&studioKeys[0](event))true else when{
                event.key==Key.Spacebar&&!event.isCtrlPressed&&!event.isShiftPressed->{if(controls.canPlay)togglePlay();true}
                event.isCtrlPressed&&event.isShiftPressed&&event.key==Key.S->{toggleShuffle();true}
                event.isCtrlPressed&&event.isShiftPressed&&event.key==Key.R->{toggleRepeat();true}
                event.isCtrlPressed&&event.key==Key.DirectionRight->{move(1);true}
                event.isCtrlPressed&&event.key==Key.DirectionLeft->{move(-1);true}
                event.isCtrlPressed&&event.key==Key.DirectionUp->{changeVolume((volume+.05f).coerceAtMost(1f));saveVolume();true}
                event.isCtrlPressed&&event.key==Key.DirectionDown->{changeVolume((volume-.05f).coerceAtLeast(0f));saveVolume();true}
                else->false
            }
        }
    }
    Box(Modifier.fillMaxSize()){
        wallpaperImage?.let { Image(it,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,alpha=opacity) }
        Box(Modifier.matchParentSize().desktopBackdrop(Purple,presentation.motion&&presentation.backdropAnimated&&foreground,visible=!immersive))
    Column(Modifier.fillMaxSize()) {
        ListeningDock(dock,presentation.motion,Modifier.weight(1f).fillMaxWidth(),dock={panel->
            DockFrame(panel.label,{dock=null},onExpand=if(panel==ListeningPanel.Lyrics)({expand(ImmersiveMode.Lyrics)}) else null){
                when(panel){
                    ListeningPanel.Lyrics->AnimatedContent(targetState=selected,transitionSpec={fadeIn(tween(if(presentation.motion)180 else 0)) togetherWith fadeOut(tween(if(presentation.motion)140 else 0))},label="dock-lyrics"){shown->key(shown?.path){LyricsPanel(shown,if(shown?.path==selected?.path)controls.position else 0L,Modifier.fillMaxSize(),onSeek={if(shown?.path==selected?.path)seekTo(it)},motion=presentation.motion)}}
                    ListeningPanel.Queue->QueueContents(queue,activeIndex,::playQueued,::removeQueued)
                }
            }
        }){
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(182.dp).fillMaxHeight().background(Panel.copy(alpha=.94f)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NickBarWordmark("NickBar", Purple, presentation.motion&&foreground&&!immersive, Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Text(tr("Biblioteca"), color = Soft, fontSize = 12.sp)
                Column(Modifier.weight(1f).smoothVerticalScroll(androidx.compose.foundation.rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)) { Section.entries.filter{it!=Section.Account}.forEach { item ->
                    val active = section == item
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(if (active) PanelHigh else Color.Transparent)
                        .border(1.dp, if (active) Stroke else Color.Transparent, RoundedCornerShape(16.dp))
                        .clickable { section = item; group = null; search = "" }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(item.icon, null, Modifier.size(20.dp), tint = if (active) Purple else Soft)
                        Text(item.label, color = if (active) Purple else MainText, fontWeight = FontWeight.Medium, modifier=Modifier.weight(1f), maxLines=1, overflow=TextOverflow.Ellipsis, fontSize=13.sp)
                    }
                }
                }
                HorizontalDivider(color = Stroke)
                Text(trackCount(tracks.size), color = Soft, fontSize = 12.sp)
            }
            Column(Modifier.weight(1f).fillMaxHeight().clipToBounds().graphicsLayer { alpha=.35f+.65f*navigationMotion.value; translationX=(1f-navigationMotion.value)*14.dp.toPx() }.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BoxWithConstraints(Modifier.fillMaxWidth()){
                val compactHeader=maxWidth<510.dp
                Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if(section==Section.Account)OutlinedIconButton(onClick=::closeAccount,shape=androidx.compose.foundation.shape.CircleShape){Icon(Icons.Default.ArrowBack,tr("Voltar"))}
                    else if (group != null) OutlinedIconButton(onClick = { group = null },shape=androidx.compose.foundation.shape.CircleShape) { Icon(Icons.Default.ArrowBack, tr("Voltar")) }
                    Column(Modifier.weight(1f)) {
                        Text(activePlaylist?.name ?: group?.let(::displayUnknownMetadata) ?: section.label,color=MainText,fontSize=26.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    if(section in listOf(Section.Songs,Section.Artists,Section.Albums,Section.Genres,Section.Playlists)) { OutlinedButton(onClick = { refresh++ }, enabled = folder.isNotBlank() && !loading) { Icon(Icons.Default.Refresh, tr("Atualizar"), Modifier.size(18.dp)) }
                    val pickFolder:()->Unit={
                        val picker = JFileChooser().apply { if (folder.isNotBlank()) currentDirectory = java.io.File(folder) }
                        picker.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                        picker.isAcceptAllFileFilterUsed = false
                        if (picker.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                            folder = picker.selectedFile.absolutePath
                            group = null
                            runCatching { prefs.put("musicFolder", folder) }
                        }
                    }
                    if(compactHeader)OutlinedIconButton(onClick=pickFolder){Icon(Icons.Default.FolderOpen,tr("Abrir pasta"))}
                    else Button(onClick=pickFolder) { Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(7.dp)); Text(tr("Abrir pasta")) } }
                    AccountButton(account,avatar,presentation.motion,::openAccount)
                }}
                when(section){
                    Section.Settings->SettingsPanel(accent,onAccent,wallpaper,onWallpaper,opacity,onOpacity,presence,onPresence,presentation,onPresentation,discordStatus,Modifier.weight(1f).fillMaxWidth(),folder=folder,playback=playbackPrefs,onPlayback=::setPlaybackPrefs,sleepDeadline=sleepDeadline,onSleep={minutes->sleepDeadline=if(minutes>0)System.currentTimeMillis()+minutes*60_000L else 0},onAccount=::openAccount)
                    Section.Studio->StudioPanel(selected,engine,Modifier.weight(1f).fillMaxWidth(),motion=presentation.motion,active=!immersive,masterVolume=volume,registerBindings={keys,stop->studioKeys[0]=keys;stopStudio[0]=stop})
                    Section.Account->DesktopAccountPanel(account,avatar,presentation.motion,Modifier.weight(1f).fillMaxWidth())
                    Section.Ranking->RankingPanel(tracks,data,account,::play,Modifier.weight(1f).fillMaxWidth(),onAccount=::openAccount)
                    Section.Stories->DesktopStoriesPanel(Modifier.weight(1f).fillMaxWidth(),presentation.motion)
                    Section.Discover->key(section){OnlinePanel(section.sourceLabel,Modifier.weight(1f).fillMaxWidth())}
                    else->{
                if(activePlaylist!=null){
                    if(activePlaylist.description.isNotBlank())Text(activePlaylist.description,color=Soft,maxLines=3,overflow=TextOverflow.Ellipsis)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Button(onClick={matching.firstOrNull()?.let{play(it)}},enabled=matching.isNotEmpty()){Icon(Icons.Default.PlayArrow,tr("Reproduzir"));Text(tr("Reproduzir"))}
                        if(activePlaylist.rules==null)OutlinedIconButton(onClick={pickTracks=activePlaylist}){Icon(Icons.Default.Add,tr("Adicionar músicas"))}
                        OutlinedIconButton(onClick={renamePlaylist=activePlaylist}){Icon(Icons.Default.Edit,tr("Editar playlist"))}
                        OutlinedIconButton(onClick={deletePlaylist=activePlaylist}){Icon(Icons.Default.Delete,tr("Excluir playlist"))}
                    }
                    if(activePlaylist.rules==null)TextButton(onClick={pickTracks=activePlaylist}){Text(tr("Adicionar músicas à playlist"))}
                    else Text(tr("Playlist inteligente · atualizada pelas regras"),color=Soft,fontSize=12.sp)
                }
                if(section==Section.Playlists && group==null){
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Button(onClick={createSmart=false;createPlaylist=true}){Icon(Icons.Default.Add,null);Text(tr(" Criar playlist"))}
                    OutlinedButton(onClick={createSmart=true;createPlaylist=true}){Text(tr("Inteligente"))}
                    }
                    val playlistScroll=rememberLazyListState()
                    LazyColumn(Modifier.weight(1f).smoothWheel(playlistScroll),state=playlistScroll,verticalArrangement=Arrangement.spacedBy(8.dp)){items(data.playlists,key={it.id}){list->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Panel.copy(alpha=.65f)).clickable{group=list.id;search=""}.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                            Icon(Icons.Default.QueueMusic,null,tint=Purple);Spacer(Modifier.width(10.dp));Column(Modifier.weight(1f)){Text(list.name);Text((if(list.rules!=null)tr("Inteligente · ") else "")+songCount(list.tracksFrom(tracks,data).size),color=Soft,fontSize=12.sp);if(list.description.isNotBlank())Text(list.description,color=Soft,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)}
                            OutlinedButton(onClick={group=list.id}){Text(tr("Abrir"))}
                        }
                    }}
                }else{
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = search, onValueChange = { search = it }, placeholder = { Text(tr("Pesquisar na biblioteca"), color = Soft) },
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = Soft) }, modifier = Modifier.weight(1f).playerTextEntry(), singleLine = true, shape = RoundedCornerShape(12.dp))
                    OutlinedButton(onClick = { ascending = !ascending }) { Text(if (ascending) "A–Z" else "Z–A") }
                }
                when {
                    loading -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(tr("Lendo arquivos e etiquetas…"), color = Soft) }
                    scanError != null -> Text(trMessage(scanError!!), color = MaterialTheme.colorScheme.error)
                    folder.isBlank() -> Text(tr("Escolha uma pasta para adicionar suas músicas."), color = Soft)
                    tracks.isEmpty() -> Text(tr("Nenhum arquivo de áudio encontrado na pasta."), color = Soft)
                    section in listOf(Section.Artists,Section.Albums,Section.Genres) && group == null -> {
                        val groupScroll=rememberLazyListState()
                        LazyColumn(Modifier.fillMaxWidth().weight(1f).smoothWheel(groupScroll),state=groupScroll, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            val entries = groups.entries.sortedBy { it.key.lowercase() }.let { if (ascending) it else it.reversed() }
                            items(entries, key = { it.key }) { entry ->
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Panel.copy(alpha=.65f))
                                    .clickable { group = entry.key; search = "" }.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Cover(entry.value.first().path, 44)
                                    Column(Modifier.weight(1f)) {
                                        Text(displayUnknownMetadata(entry.key), color = MainText, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(songCount(entry.value.size), color = Soft, fontSize = 12.sp)
                                    }
                                    Icon(Icons.Default.ChevronRight, null, tint = Soft)
                                }
                            }
                        }
                    }
                    else -> {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(songCount(matching.size), color = Soft, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Text(tr("Duração"), color = Soft, fontSize = 12.sp)
                            Spacer(Modifier.width(50.dp))
                        }
                        val musicScroll=rememberLazyListState()
                        Box(Modifier.fillMaxWidth().weight(1f)){
                        LazyColumn(Modifier.fillMaxSize().padding(end=12.dp).smoothWheel(musicScroll),state=musicScroll, verticalArrangement = Arrangement.spacedBy(3.dp), contentPadding = PaddingValues(bottom = 6.dp)) {
                            items(matching, key = { it.path.toString() }) { track ->
                                val current = snapshot.path() == track.path
                                val color = if (current) PanelHigh else Panel.copy(alpha=.65f)
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(color)
                                    .border(1.dp, if (current) Purple.copy(alpha = .55f) else Color.Transparent, RoundedCornerShape(10.dp))
                                    .clickable { play(track) }.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Cover(track.path, 42)
                                    Column(Modifier.weight(1f)) {
                                        Text(track.title, color = if (current) Purple else MainText, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                        Text("${displayUnknownMetadata(track.artist)} · ${displayUnknownMetadata(track.album)}", color = Soft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(track.format, color = Soft, fontSize = 11.sp,modifier=Modifier.widthIn(min=40.dp))
                                    Text(if (track.durationMs > 0) formatTime(track.durationMs) else "–:–", color = Soft, fontSize = 12.sp)
                                    IconButton(onClick = { if (current && snapshot.playing()) engine.togglePause() else play(track) }, modifier = Modifier.size(34.dp)) {
                                        Icon(if (current && isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, tr("Reproduzir"), tint = Purple)
                                    }
                                    var menu by remember { mutableStateOf(false) }
                                    Box{IconButton(onClick={menu=true}){Icon(Icons.Default.MoreVert,tr("Opções"))}
                                        DropdownMenu(menu,{menu=false}){
                                            DropdownMenuItem(text={Text(tr("Editar etiquetas"))},onClick={menu=false;editTag=track})
                                            DropdownMenuItem(text={Text(tr("Adicionar à playlist"))},onClick={menu=false;addTrack=track})
                                            DropdownMenuItem(text={Text(if(track.path.toString() in data.favorites)tr("Remover dos favoritos") else tr("Adicionar aos favoritos"))},onClick={menu=false;toggleFavorite(track)})
                                            DropdownMenuItem(text={Text(tr("Tocar a seguir"))},enabled=track.path!=selected?.path,onClick={menu=false;enqueue(track,true)})
                                            DropdownMenuItem(text={Text(tr("Adicionar à fila"))},enabled=track.path!=selected?.path,onClick={menu=false;enqueue(track,false)})
                                            if(activePlaylist!=null&&activePlaylist.rules==null){
                                                fun shift(delta:Int){val paths=activePlaylist.paths.toMutableList();val i=paths.indexOf(track.path.toString());val j=i+delta;if(i>=0&&j in paths.indices){val v=paths.removeAt(i);paths.add(j,v);save(data.copy(playlists=data.playlists.map{if(it.id==activePlaylist.id)it.copy(paths=paths)else it}))}}
                                                DropdownMenuItem(text={Text(tr("Mover para cima"))},onClick={menu=false;shift(-1)})
                                                DropdownMenuItem(text={Text(tr("Mover para baixo"))},onClick={menu=false;shift(1)})
                                            }
                                            if(activePlaylist!=null&&activePlaylist.rules==null)DropdownMenuItem(text={Text(tr("Remover da playlist"))},onClick={menu=false;save(data.copy(playlists=data.playlists.map{if(it.id==activePlaylist.id)it.copy(paths=it.paths.filterNot{p->p==track.path.toString()})else it}))})
                                        }
                                    }
                                }
                                if(activePlaylist!=null && activePlaylist.rules==null && search.isBlank()){
                                    val idx=matching.indexOf(track);val next=matching.getOrNull(idx+1)
                                    if(next!=null)Row(Modifier.fillMaxWidth().padding(start=52.dp),verticalAlignment=Alignment.CenterVertically){
                                        val custom=data.mix(activePlaylist.id,track.path,next.path)!=null
                                        OutlinedButton(onClick={mixPair=track to next}){Icon(Icons.Default.GraphicEq,null,Modifier.size(16.dp));Spacer(Modifier.width(6.dp));Text(if(custom)tr("Transição personalizada") else tr("Editar transição"))}
                                    }
                                }
                            }
                        }
                        VerticalScrollbar(rememberScrollbarAdapter(musicScroll),Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }
                }
                }
                }
            }
        }
        }
        HorizontalDivider(color = Stroke)
        if(mixStatus.isNotBlank())Text(trMessage(mixStatus),color=Soft,fontSize=11.sp,modifier=Modifier.padding(horizontal=16.dp))
        if(savingError.isNotBlank())Text(trMessage(savingError),color=MaterialTheme.colorScheme.error)
        snapshot.error()?.let { Text(trMessage(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp), fontSize = 12.sp) }
        PlayerFooter(selected,controls,presentation.copy(motion=presentation.motion&&foreground&&!immersive),dock,::toggleDock,onExpand={expand(if(dock==ListeningPanel.Lyrics)ImmersiveMode.Lyrics else presentation.defaultMode)},onTool={expand(it)})
    }
    AnimatedVisibility(immersive,enter=fadeIn(tween(if(presentation.motion)250 else 0)),exit=fadeOut(tween(if(presentation.motion)180 else 0))) {
        ImmersivePlayer(mode,selected,controls,engine,specMode,{specMode=!specMode},presentation.copy(motion=presentation.motion&&foreground),expand,
            queueOpen=dock==ListeningPanel.Queue,onQueue={toggleDock(ListeningPanel.Queue)},queueContent={
                DockFrame(tr("Fila"),{dock=null}){QueueContents(queue,activeIndex,::playQueued,::removeQueued)}
            },onTags={editTag=selected},onEditLyrics={editLyrics=selected},onAddPlaylist={addTrack=selected},onFavorite={selected?.let{toggleFavorite(it)}},
            isFavorite=selected?.let{it.path.toString() in data.favorites}==true,onLyricSeek=::seekTo,
            canHide=immersive&&windowFocused&&editTag==null&&editLyrics==null&&addTrack==null&&!createPlaylist&&mixPair==null,
            keyActivity=windowKeyActivity)
    }
    }
    val formats=remember(tracks){tracks.map{it.format.uppercase()}.filter{it.isNotBlank()}.distinct().sorted()}
    if(createPlaylist)PlaylistEditorDialog(null,createSmart,formats,{createPlaylist=false}){list->
        val pendingTrack=addTrack
        val saved=if(pendingTrack!=null&&list.rules==null)list.copy(paths=listOf(pendingTrack.path.toString()))else list
        save(data.copy(playlists=data.playlists+saved));createPlaylist=false;addTrack=null;section=Section.Playlists;group=saved.id;search=""
    }
    renamePlaylist?.let{list->PlaylistEditorDialog(list,list.rules!=null,formats,{renamePlaylist=null}){updated->save(data.copy(playlists=data.playlists.map{if(it.id==updated.id)updated else it}));renamePlaylist=null}}
    pickTracks?.let{list->PlaylistTrackPicker(list,tracks,{pickTracks=null}){paths->save(data.copy(playlists=data.playlists.map{if(it.id==list.id)it.copy(paths=(it.paths+paths).distinct())else it}));pickTracks=null}}
    deletePlaylist?.let{list->NickDialog(onDismissRequest={deletePlaylist=null},title={Text(tr("Excluir playlist?"))},text={Text(tr("Apenas a playlist e suas transições serão removidas. Os arquivos de música não serão alterados."))},confirmButton={Button(onClick={save(data.copy(playlists=data.playlists.filterNot{it.id==list.id},mixes=data.mixes.filterNot{it.playlist==list.id}));deletePlaylist=null;group=null}){Text(tr("Excluir"))}},dismissButton={OutlinedButton(onClick={deletePlaylist=null}){Text(tr("Cancelar"))}})}
    if(!createPlaylist)addTrack?.let{track->NickDialog(onDismissRequest={addTrack=null},title={Text(tr("Adicionar à playlist"))},text={
        Column(Modifier.heightIn(max=320.dp).smoothVerticalScroll(androidx.compose.foundation.rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
            OutlinedButton(onClick={createSmart=false;createPlaylist=true},modifier=Modifier.fillMaxWidth()){Text(tr("Criar nova playlist"))}
            data.playlists.filter{it.rules==null}.forEach{list->val exists=track.path.toString() in list.paths
                OutlinedButton(onClick={save(data.copy(playlists=data.playlists.map{if(it.id==list.id)it.copy(paths=(it.paths+track.path.toString()).distinct())else it}));addTrack=null},enabled=!exists,modifier=Modifier.fillMaxWidth()){Text(list.name+if(exists)tr(" · já adicionada") else "")}
            }
        }
    },confirmButton={TextButton(onClick={addTrack=null}){Text(tr("Fechar"))}})}
    editLyrics?.let{t->NickDialog(onDismissRequest={editLyrics=null},wide=true,maxDialogWidth=940.dp,title={Text(tr("Editar letra"))},text={
        key(t.path){ LyricsPanel(t,if(t.path==selected?.path)controls.position else 0L,Modifier.fillMaxWidth().heightIn(max=650.dp).smoothVerticalScroll(androidx.compose.foundation.rememberScrollState()),onSeek={if(t.path==selected?.path)seekTo(it)},motion=presentation.motion,initialEditing=true) }
    },confirmButton={OutlinedButton(onClick={editLyrics=null}){Text(tr("Fechar"))}})}
    editTag?.let{t->TagDialog(t,engine,{editTag=null},{
        val updated=readTrack(t.path)
        synchronized(covers){covers.remove(t.path)};coverRevision++
        tracks=tracks.map{if(it.path==t.path)updated else it};queue=queue.map{if(it.path==t.path)updated else it};editTag=null
    })}
    mixPair?.let{(a,b)->activePlaylist?.let{list->MixDialog(a,b,data.mixEntry(list.id,a.path,b.path),engine,{mixPair=null},{plan,outPhase,inPhase->save(data.copy(mixes=data.mixes.filterNot{it.playlist==list.id&&it.from==a.path.toString()&&it.to==b.path.toString()}+SavedMix(list.id,a.path.toString(),b.path.toString(),plan,outPhase,inPhase)));mixPair=null})}}
}

@Composable
internal fun Cover(path: Path, size: Int) {
    val bitmap by produceState<ImageBitmap?>(null, path,coverRevision) {
        value = withContext(Dispatchers.IO) {
            coverDecodeSlots.withPermit {
            synchronized(covers) { if (covers.containsKey(path)) return@withPermit covers[path] }
            val result = runCatching {
                val bytes = readCover(path) ?: return@runCatching null
                ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { stream ->
                    val reader = ImageIO.getImageReaders(stream).asSequence().firstOrNull() ?: return@use null
                    try {
                        reader.input = stream
                        val width = reader.getWidth(0); val height = reader.getHeight(0)
                        if (width <= 0 || height <= 0 || width > 20000 || height > 20000) return@use null
                        val sample = ((maxOf(width, height) + 159) / 160).coerceAtLeast(1)
                        val params = reader.defaultReadParam
                        params.setSourceSubsampling(sample, sample, 0, 0)
                        val thumb = reader.read(0, params)
                        val png = ByteArrayOutputStream().also { ImageIO.write(thumb, "png", it) }.toByteArray()
                        org.jetbrains.skia.Image.makeFromEncoded(png).toComposeImageBitmap()
                    } finally { reader.dispose() }
                }
            }.getOrNull()
            synchronized(covers) { covers[path] = result }
            result
            }
        }
    }
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).background(PanelHigh), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap!!, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Default.MusicNote, null, tint = Purple)
    }
}

internal fun formatTime(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return "%02d:%02d".format(s / 60, s % 60)
}
