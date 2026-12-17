package com.example.nickbar

import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.datasource.DefaultHttpDataSource
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class StoryAudioInfo(val title: String, val artist: String, val durationMs: Long) {
    val label: String get() = if (artist.isBlank()) title else "$title · $artist"
}

internal data class OfficialStorySummary(
    val id: String,
    val publishedAtMs: Long,
    val ageAtFetchMs: Long,
    val fetchedAtMs: Long,
    val deadlineMs: Long,
    val audio: StoryAudioInfo?,
    val hasAvatar: Boolean,
    val authorName: String,
    val official: Boolean,
    val cardCount: Int,
    val authorGroup: String,
) {
    val catalogGroup: String get() = if (official) "official" else authorGroup
}

internal data class OfficialStory(val summary: OfficialStorySummary, val cards: List<StoryCard>) {
    val id get() = summary.id
}

internal class OfficialStoryLimitException : java.io.IOException()

internal data class StoryCard(val text: String, val image: String?)

@Composable
internal fun rememberStoryCatalog(active: Boolean, catalogOpen: Boolean, revision: Int): StoryCatalogData {
    val lifecycle = LocalView.current.findViewTreeLifecycleOwner()?.lifecycle
    var catalog by remember { mutableStateOf(StoryCatalogData()) }
    LaunchedEffect(active, lifecycle, catalogOpen, revision) {
        if (!active || BuildConfig.STORIES_URL.isBlank() || lifecycle == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    catalog = withContext(Dispatchers.IO) { readStoryCatalog(catalogOpen) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    catalog = catalog.copy(loading = false, failed = true)
                }
                delay(60_000)
            }
        }
    }
    LaunchedEffect(catalog.stories.map { it.id to it.deadlineMs }) {
        val next = catalog.stories.minOfOrNull { it.deadlineMs } ?: return@LaunchedEffect
        delay((next - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        catalog = catalog.copy(stories = catalog.stories.filter { it.deadlineMs > SystemClock.elapsedRealtime() })
    }
    return catalog
}

private fun readStoryCatalog(includeCommunity: Boolean): StoryCatalogData {
    val path = if (includeCommunity) "/api/community/stories" else "/api/stories"
    val response = storyJson(path, 65_536)
    val time = response.getLong("serverTime")
    val received = SystemClock.elapsedRealtime()
    val entries = response.getJSONArray("stories")
    val stories = (0 until entries.length().coerceAtMost(35)).mapNotNull { index ->
        parseStorySummary(entries.getJSONObject(index), time, received)
    }
    return StoryCatalogData(stories, response.optString("communityMode"), loading = false)
}

internal fun parseStorySummary(story: JSONObject, serverTime: Long, received: Long): OfficialStorySummary? {
    val id = story.getString("id")
    val remaining = story.getLong("expiresAt") - serverTime
    if (!id.matches(Regex("[a-f0-9-]{36}")) || remaining !in 1L..86_400_000L) return null
    val audio = story.optJSONObject("audio")?.let {
        val duration = it.getLong("durationMs")
        if (duration in 15_000L..30_000L) StoryAudioInfo(it.getString("title"), it.getString("artist"), duration)
        else null
    }
    val publishedAt = story.getLong("publishedAt")
    return OfficialStorySummary(id, publishedAt, (serverTime - publishedAt).coerceAtLeast(0),
        received, received + remaining, audio, story.optBoolean("hasAvatar"),
        story.optString("authorName", "Nick").take(96), story.optBoolean("official", true),
        story.optInt("cardCount", 1).coerceIn(1, 4), story.optString("authorGroup", id))
}

internal suspend fun loadOfficialStory(summary: OfficialStorySummary): OfficialStory? = withContext(Dispatchers.IO) {
    val data = storyJson("/api/stories/${summary.id}", 720_000).optJSONObject("story")
        ?: return@withContext null
    parseStoryCards(summary, data)
}

internal fun parseStoryCards(summary: OfficialStorySummary, data: JSONObject): OfficialStory? {
    val items = data.getJSONArray("cards")
    if (items.length() !in 1..4) return null
    return OfficialStory(summary, List(items.length()) { index ->
        val card = items.getJSONObject(index)
        StoryCard(card.getString("text").take(280),
            if (card.isNull("image")) null else card.getString("image").takeIf { it.length <= 175_000 })
    })
}

private fun storyJson(path: String, limit: Int): JSONObject {
    val connection = URL(BuildConfig.STORIES_URL + path).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 5_000
        connection.readTimeout = 8_000
        connection.instanceFollowRedirects = false
        check(connection.responseCode == 200)
        val bytes = ByteArrayOutputStream()
        connection.inputStream.use { input ->
            val chunk = ByteArray(8192)
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                require(bytes.size() + count <= limit)
                bytes.write(chunk, 0, count)
            }
        }
        return JSONObject(bytes.toString(Charsets.UTF_8.name()))
    } finally {
        connection.disconnect()
    }
}

private val storyAvatarCache = LruCache<String, ImageBitmap>(10)

private fun fetchStoryAvatar(id: String): ImageBitmap? {
    storyAvatarCache.get(id)?.let { return it }
    val connection = URL("${BuildConfig.STORIES_URL}/api/stories/$id/avatar").openConnection() as HttpURLConnection
    return try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 4000
        connection.readTimeout = 5000
        if (connection.responseCode != 200) return null
        val data = ByteArrayOutputStream()
        val chunk = ByteArray(4096)
        connection.inputStream.use { input ->
            while (true) {
                val read = input.read(chunk)
                if (read < 0) break
                if (data.size() + read > 128_000) return null
                data.write(chunk, 0, read)
            }
        }
        val bytes = data.toByteArray()
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..512 || options.outHeight !in 1..512) return null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()?.also { storyAvatarCache.put(id, it) }
    } finally {
        connection.disconnect()
    }
}

@Composable
internal fun OfficialStoryAvatar(summary: OfficialStorySummary?, modifier: Modifier) {
    val id = summary?.takeIf { it.hasAvatar }?.id
    var avatar by remember(id) { mutableStateOf(id?.let(storyAvatarCache::get)) }
    LaunchedEffect(id) {
        if (id != null && avatar == null) {
            avatar = withContext(Dispatchers.IO) { runCatching { fetchStoryAvatar(id) }.getOrNull() }
        }
    }
    Box(modifier.clip(CircleShape).background(PanelHi), contentAlignment = Alignment.Center) {
        val loaded = avatar
        if (loaded == null) {
            Image(painterResource(R.drawable.ic_launcher_background), null,
                Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Image(painterResource(R.drawable.ic_launcher_foreground), null,
                Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Image(loaded, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
internal fun OfficialStoryButton(seen: Boolean, summary: OfficialStorySummary?, onOpen: (Offset) -> Unit) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(seen) {
        pulse.snapTo(1f)
        if (!seen) {
            while (true) {
                pulse.animateTo(1.17f, tween(240))
                pulse.animateTo(1f, tween(280))
                delay(10_000)
            }
        }
    }
    val label = ui(R.string.nb_story_catalog)
    Box(
        modifier = Modifier.size(44.dp).onGloballyPositioned { coordinates ->
            var root = coordinates
            while (root.parentLayoutCoordinates != null) root = root.parentLayoutCoordinates!!
            val center = coordinates.boundsInRoot().center
            if (root.size.width > 0 && root.size.height > 0) {
                origin = Offset(center.x / root.size.width, center.y / root.size.height)
            }
        }.clip(CircleShape).clickable(role = Role.Button) { onOpen(origin) }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(34.dp).graphicsLayer { scaleX = pulse.value; scaleY = pulse.value }
                .border(2.dp, if (seen) TextDim else Accent, CircleShape),
        )
        OfficialStoryAvatar(summary, Modifier.size(28.dp))
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun OfficialStoryViewer(
    story: OfficialStory,
    origin: Offset,
    feed: List<OfficialStorySummary>,
    switching: Boolean,
    startAtEnd: Boolean,
    canReport: Boolean,
    admin: Boolean,
    onRemoved: (() -> Unit)?,
    reviewToken: String? = null,
    onPrevious: (() -> Unit)?,
    onFinished: () -> Unit,
    onClose: () -> Unit,
) {
    var index by remember(story.id) { mutableIntStateOf(if (startAtEnd) story.cards.lastIndex else 0) }
    var elapsed by remember(story.id, index) { mutableFloatStateOf(0f) }
    val publicationTime = remember(story.summary.publishedAtMs) {
        DateTimeFormatter.ofPattern("HH:mm")
            .withZone(ZoneId.of("America/Sao_Paulo"))
            .format(Instant.ofEpochMilli(story.summary.publishedAtMs))
    }
    var ageMs by remember(story.id) { mutableStateOf(story.summary.ageAtFetchMs) }
    val audio = story.summary.audio
    val cardDuration = audio?.let { it.durationMs.toFloat() / story.cards.size } ?: 8_000f
    val context = LocalContext.current
    var audioPlayer by remember(story.id) { mutableStateOf<ExoPlayer?>(null) }
    val lifecycle = LocalView.current.findViewTreeLifecycleOwner()?.lifecycle
    DisposableEffect(story.id, audio, reviewToken) {
        val player = audio?.let {
            val builder = ExoPlayer.Builder(context)
            val path = if (reviewToken == null) "/api/stories/${story.id}/audio" else {
                val factory = DefaultHttpDataSource.Factory().setDefaultRequestProperties(
                    mapOf("Authorization" to "Bearer $reviewToken"),
                )
                builder.setMediaSourceFactory(DefaultMediaSourceFactory(factory))
                "/api/admin/community/reports/${story.id}/audio"
            }
            builder.build().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).build(), true)
                val uri = BuildConfig.STORIES_URL + path
                setMediaItem(MediaItem.Builder().setUri(uri).setMimeType("audio/mp4").build())
                prepare()
            }
        }
        audioPlayer = player
        onDispose { player?.release() }
    }
    LaunchedEffect(audioPlayer, index) {
        audioPlayer?.seekTo((index * cardDuration).toLong())
    }
    var held by remember(story.id, index) { mutableStateOf(false) }
    var hideControls by remember(story.id, index) { mutableStateOf(false) }
    val signedIn = reviewToken == null && RankingAccount.signedIn && !RankingAccount.deletionPending
    var liked by remember(story.id, signedIn) { mutableStateOf(false) }
    var liking by remember(story.id, signedIn) { mutableStateOf(false) }
    var likeError by remember(story.id, signedIn) { mutableStateOf(false) }
    var showLikes by remember(story.id) { mutableStateOf(false) }
    var showReport by remember(story.id) { mutableStateOf(false) }
    var reported by remember(story.id) { mutableStateOf(false) }
    var paused by remember(story.id) { mutableStateOf(reviewToken != null) }
    var muted by remember { mutableStateOf(false) }
    var menu by remember(story.id) { mutableStateOf(false) }
    var confirmRemove by remember(story.id) { mutableStateOf(false) }
    var removing by remember(story.id) { mutableStateOf(false) }
    var failedRemoval by remember(story.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val transition = remember { Animatable(0f) }
    val card = story.cards[index]
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(card.image) {
        image = withContext(Dispatchers.Default) { decodeStoryImage(card.image)?.asImageBitmap() }
    }
    LaunchedEffect(story.id, signedIn) {
        if (signedIn) {
            liking = true
            try {
                liked = RankingAccount.officialStoryLiked(story.id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // A pessoa pode tentar curtir de novo depois.
            } finally {
                liking = false
            }
        }
    }
    LaunchedEffect(Unit) { transition.animateTo(1f, tween(240)) }
    val currentFinish by rememberUpdatedState(onFinished)
    val currentPrevious by rememberUpdatedState(onPrevious)
    val changing by rememberUpdatedState(switching)
    val readingLikes by rememberUpdatedState(showLikes || showReport)

    fun backtrack() {
        if (changing) return
        if (index > 0) index--
        else currentPrevious?.invoke() ?: run {
            elapsed = 0f
            audioPlayer?.seekTo(0)
        }
    }

    LaunchedEffect(audioPlayer, muted) {
        audioPlayer?.volume = if (muted) 0f else 1f
    }

    fun advance() {
        if (changing) return
        if (index == story.cards.lastIndex) currentFinish() else index++
    }

    Dialog(
        onDismissRequest = { if (!removing) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        val bars = remember(window, view) { window?.let { WindowInsetsControllerCompat(it, view) } }
        DisposableEffect(window, bars) {
            if (window != null) {
                @Suppress("DEPRECATION")
                run {
                    window.statusBarColor = android.graphics.Color.TRANSPARENT
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                }
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            bars?.apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
            onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
        }
        LaunchedEffect(bars, hideControls) {
            if (hideControls) bars?.hide(WindowInsetsCompat.Type.systemBars())
            else bars?.show(WindowInsetsCompat.Type.systemBars())
        }
        LaunchedEffect(story.id, index, lifecycle) {
            var previous = SystemClock.elapsedRealtime()
            while (true) {
                delay(40)
                val now = SystemClock.elapsedRealtime()
                ageMs = story.summary.ageAtFetchMs + now - story.summary.fetchedAtMs
                val playing = !held && !paused && !menu && !confirmRemove && !removing && !changing && !readingLikes && view.hasWindowFocus() && lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true
                audioPlayer?.let { if (it.playWhenReady != playing) it.playWhenReady = playing }
                if (playing) elapsed += (now - previous).coerceAtMost(100).toFloat()
                previous = now
                if (playing && elapsed >= cardDuration) {
                    advance()
                    break
                }
            }
        }
        val backLabel = ui(R.string.nb_story_previous)
        val nextLabel = ui(R.string.nb_story_next)
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val progress = transition.value
                transformOrigin = TransformOrigin(origin.x.coerceIn(0f, 1f), origin.y.coerceIn(0f, 1f))
                scaleX = 0.09f + progress * 0.91f
                scaleY = scaleX
                alpha = progress
                shape = RoundedCornerShape((28f * (1f - progress)).dp)
                clip = true
            }.background(Bg).semantics {
                customActions = listOf(
                    CustomAccessibilityAction(backLabel) {
                        if (removing || menu || confirmRemove || changing || readingLikes) false else { backtrack(); true }
                    },
                    CustomAccessibilityAction(nextLabel) {
                        if (removing || menu || confirmRemove || changing || readingLikes) false else { advance(); true }
                    },
                )
            }.pointerInput(story.id, index) {
                detectTapGestures(
                    onPress = {
                        held = true
                        try { tryAwaitRelease() } finally {
                            held = false
                            hideControls = false
                        }
                    },
                    onLongPress = { hideControls = true },
                    onTap = { point ->
                        if (menu || confirmRemove || removing || changing || readingLikes) return@detectTapGestures
                        if (point.x < size.width / 2) backtrack() else advance()
                    },
                )
            },
        ) {
            val artwork = image
            if (artwork != null) {
                Image(artwork, null, Modifier.fillMaxSize().blur(36.dp), contentScale = ContentScale.Crop)
                Image(artwork, card.text.takeIf { it.isNotBlank() }, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else if (card.text.isNotBlank()) {
                Text(
                    card.text, Modifier.align(Alignment.Center).safeDrawingPadding().padding(horizontal = 24.dp),
                    color = TextMain, textAlign = TextAlign.Center, fontSize = 21.sp,
                )
            }
            AnimatedVisibility(
                visible = !hideControls,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = fadeIn(tween(140)), exit = fadeOut(tween(110)),
            ) {
                Column(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.56f), Color.Transparent)))
                        .safeDrawingPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 20.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        val position = feed.indexOfFirst { it.id == story.id }
                        val entries = if (position >= 0) feed else listOf(story.summary)
                        entries.forEachIndexed { storyIndex, entry ->
                            val count = if (entry.id == story.id) story.cards.size else entry.cardCount
                            repeat(count) { part ->
                                val fraction = when {
                                    entry.id == story.id && part == index -> (elapsed / cardDuration).coerceIn(0f, 1f)
                                    entry.id == story.id && part < index -> 1f
                                    storyIndex < position -> 1f
                                    else -> 0f
                                }
                                Box(Modifier.weight(1f).height(3.dp).clip(CircleShape)
                                    .background(TextMain.copy(alpha = 0.4f))) {
                                    Box(Modifier.fillMaxWidth(fraction).height(3.dp).background(Accent))
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OfficialStoryAvatar(story.summary, Modifier.size(32.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(story.summary.authorName, color = TextMain, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false))
                                if (story.summary.official) {
                                    Text("DEV", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.background(PanelHi, RoundedCornerShape(5.dp))
                                            .padding(horizontal = 4.dp, vertical = 1.dp))
                                }
                            }
                            val seconds = (ageMs / 1000).toInt().coerceAtLeast(0)
                            val resources = LocalView.current.resources
                            val age = when {
                                seconds < 60 -> resources.getQuantityString(R.plurals.nb_story_seconds, seconds, seconds)
                                seconds < 3600 -> resources.getQuantityString(R.plurals.nb_story_minutes, seconds / 60, seconds / 60)
                                else -> resources.getQuantityString(R.plurals.nb_story_hours, seconds / 3600, seconds / 3600)
                            }
                            Text("$publicationTime · $age", color = TextMain.copy(alpha = 0.82f), fontSize = 12.sp)
                            if (audio != null) {
                                Text(audio.label, color = Accent, fontSize = 12.sp, maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                        if (audio != null) {
                            val soundLabel = ui(if (muted) R.string.nb_story_unmute else R.string.nb_story_mute)
                            IconBtn(if (muted) Ico.SOUND_OFF else Ico.SOUND, { muted = !muted },
                                modifier = Modifier.semantics { contentDescription = soundLabel },
                                boxSize = 44.dp, iconSize = 20.dp)
                        }
                        val playbackLabel = ui(if (paused) R.string.nb_story_resume else R.string.nb_story_pause)
                        IconBtn(if (paused) Ico.PLAY else Ico.PAUSE, { paused = !paused },
                            modifier = Modifier.semantics { contentDescription = playbackLabel },
                            boxSize = 44.dp, iconSize = 18.dp)
                        if (canReport || onRemoved != null) Box {
                            val more = ui(R.string.nb_story_options)
                            IconBtn(Ico.MORE, { if (!removing) menu = true },
                                modifier = Modifier.semantics { contentDescription = more })
                            NickBarMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (canReport) DropdownMenuItem(
                                    text = { Text(ui(if (reported) R.string.nb_story_reported else R.string.nb_story_report)) },
                                    enabled = !reported,
                                    onClick = { menu = false; showReport = true },
                                )
                                if (onRemoved != null) DropdownMenuItem(
                                    text = { Text(ui(R.string.nb_story_remove)) },
                                    onClick = { menu = false; failedRemoval = false; confirmRemove = true },
                                )
                            }
                        }
                        val close = ui(R.string.nb_fechar)
                        IconBtn(Ico.CLOSE, { if (!removing) onClose() },
                            modifier = Modifier.semantics { contentDescription = close })
                    }
                }
            }
            AnimatedVisibility(
                visible = !hideControls && signedIn,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(140)), exit = fadeOut(tween(110)),
            ) {
                val density = LocalDensity.current
                val composeBottom = WindowInsets.navigationBarsIgnoringVisibility
                    .union(WindowInsets.systemGestures).asPaddingValues().calculateBottomPadding()
                val rootInsets = androidx.core.view.ViewCompat.getRootWindowInsets(view)
                val nativeBottom = rootInsets?.getInsetsIgnoringVisibility(
                    WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.systemGestures(),
                )?.bottom ?: 0
                val nativeDp = with(density) { nativeBottom.toDp() }
                // Dialogs can report zero Compose insets during the bar transition.
                val bottom = maxOf(composeBottom, nativeDp, if (rootInsets == null) 48.dp else 24.dp)
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = bottom + 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (onRemoved != null && reviewToken == null) {
                        val likesLabel = ui(R.string.nb_story_view_likes)
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.46f))
                                .clickable(enabled = !switching && !removing, role = Role.Button, onClickLabel = likesLabel) {
                                    showLikes = true
                                }.semantics { contentDescription = likesLabel },
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(Modifier.size(24.dp)) {
                                val w = size.width
                                val h = size.height
                                val eye = Path().apply {
                                    moveTo(w * .08f, h * .5f)
                                    quadraticBezierTo(w * .5f, h * .02f, w * .92f, h * .5f)
                                    quadraticBezierTo(w * .5f, h * .98f, w * .08f, h * .5f)
                                    close()
                                }
                                drawPath(eye, Color.White, style = Stroke(width = 1.8.dp.toPx()))
                                drawCircle(Color.White, radius = w * .12f, style = Stroke(width = 1.6.dp.toPx()))
                            }
                        }
                    }
                    if (!likeError) Box(Modifier.weight(1f))
                    if (likeError) {
                        Text(ui(R.string.nb_story_likes_error), color = Color.White, fontSize = 12.sp,
                            modifier = Modifier.weight(1f).background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                    val label = ui(if (liked) R.string.nb_story_unlike else R.string.nb_story_like)
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.46f))
                            .clickable(enabled = !liking && !switching, role = Role.Button, onClickLabel = label) {
                                liking = true
                                likeError = false
                                scope.launch {
                                    try {
                                        liked = RankingAccount.officialStoryLiked(story.id, !liked)
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (_: Exception) {
                                        likeError = true
                                    } finally {
                                        liking = false
                                    }
                                }
                            }.semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        PlayerIcon(if (liked) Ico.HEART_FILLED else Ico.HEART,
                            if (liked) Color(0xFFFF829D) else Color.White, Modifier.size(22.dp))
                    }
                }
            }
        }
    }
    if (showReport && canReport) {
        StoryReportDialog(story.id, onClose = { showReport = false }, onReported = { reported = true })
    }
    if (showLikes && onRemoved != null) {
        StoryLikesDialog(story.id) { showLikes = false }
    }
    if (confirmRemove && onRemoved != null) {
        NickBarDialog(
            onDismissRequest = { if (!removing) confirmRemove = false },
            title = { Text(ui(R.string.nb_story_remove)) },
            text = { Text(ui(if (failedRemoval) R.string.nb_story_remove_error else R.string.nb_story_remove_confirm)) },
            dismissButton = {
                NbTextButton(onClick = { confirmRemove = false }, enabled = !removing) { Text(ui(R.string.nb_cancelar)) }
            },
            confirmButton = {
                NbTonalButton(onClick = {
                    removing = true
                    failedRemoval = false
                    scope.launch {
                        try {
                            RankingAccount.removeOfficialStory(story.id, admin)
                            confirmRemove = false
                            onRemoved()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            failedRemoval = true
                        } finally {
                            removing = false
                        }
                    }
                }, enabled = !removing) { Text(ui(R.string.nb_story_remove_action)) }
            },
        )
    }
}

@Composable
private fun StoryLikesDialog(id: String, onClose: () -> Unit) {
    var names by remember(id) { mutableStateOf(emptyList<String>()) }
    var more by remember(id) { mutableStateOf(false) }
    var loading by remember(id) { mutableStateOf(true) }
    var failed by remember(id) { mutableStateOf(false) }
    var request by remember(id) { mutableIntStateOf(0) }
    LaunchedEffect(id, request) {
        loading = true
        failed = false
        try {
            val (page, hasMore) = RankingAccount.officialStoryLikes(id, names.size)
            names += page
            more = hasMore
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    NickBarDialog(
        onDismissRequest = onClose,
        title = { Text(ui(R.string.nb_story_view_likes)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(names) { name -> Text(name) }
                if (loading) item { Text(ui(R.string.nb_story_likes_loading)) }
                if (!loading && !failed && names.isEmpty()) item { Text(ui(R.string.nb_story_likes_empty)) }
                if (failed) item { Text(ui(R.string.nb_story_likes_error)) }
                if (!loading && (failed || more)) item {
                    NbTextButton(onClick = { request++ }) {
                        Text(ui(if (failed) R.string.nb_story_likes_retry else R.string.nb_story_likes_more))
                    }
                }
            }
        },
        confirmButton = { NbTextButton(onClick = onClose) { Text(ui(R.string.nb_fechar)) } },
    )
}
