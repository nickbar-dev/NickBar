package com.example.nickbar

import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal data class StoryCatalogData(
    val stories: List<OfficialStorySummary> = emptyList(),
    val mode: String = "off",
    val loading: Boolean = true,
    val failed: Boolean = false,
)

internal data class StoryAccess(val accountKey: String, val admin: Boolean, val canPublish: Boolean, val ownStories: Set<String>)
internal class StoryReview(val story: OfficialStory, val token: String)
internal data class StoryReport(val id: String, val author: String, val reason: StoryReportReason, val count: Int)

internal enum class StoryReportReason(val apiValue: String, val title: Int) {
    HARMFUL("harmful", R.string.nb_story_reason_harmful),
    HARASSMENT("harassment", R.string.nb_story_reason_harassment),
    SPAM("spam", R.string.nb_story_reason_spam),
    PRIVACY("privacy", R.string.nb_story_reason_privacy),
    OTHER("other", R.string.nb_story_reason_other),
}

@Composable
internal fun rememberStoryAccess(active: Boolean, revision: Int): StoryAccess? {
    val lifecycle = LocalView.current.findViewTreeLifecycleOwner()?.lifecycle
    val signedIn = RankingAccount.signedIn && !RankingAccount.deletionPending
    var access by remember(signedIn) { mutableStateOf<StoryAccess?>(null) }
    LaunchedEffect(active, lifecycle, signedIn, revision) {
        if (!active || lifecycle == null || !signedIn || BuildConfig.STORIES_URL.isBlank()) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    access = RankingAccount.storyAccess()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    access = null
                }
                delay(60_000)
            }
        }
    }
    return access
}

private val combiningMarks = Regex("\\p{M}+")

private fun storySearchKey(value: String) = Normalizer.normalize(value, Normalizer.Form.NFD)
    .replace(combiningMarks, "").trim().lowercase(Locale.ROOT)

@Composable
internal fun StoryCatalogScreen(
    catalog: StoryCatalogData,
    access: StoryAccess?,
    seen: Set<String>,
    onClose: () -> Unit,
    onPublish: () -> Unit,
    onModerate: () -> Unit,
    onRetry: () -> Unit,
    onOpen: (OfficialStorySummary) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val matching = remember(catalog.stories, query, locale) {
        val key = storySearchKey(query)
        val localeOrder = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
        catalog.stories.filter { key in storySearchKey(it.authorName) }
            .sortedWith { first, second ->
                val byName = localeOrder.compare(first.authorName, second.authorName)
                if (byName != 0) byName else first.publishedAtMs.compareTo(second.publishedAtMs)
            }
    }

    StoryScreenBackground {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            CenteredNickBarHeader(
                title = ui(R.string.nb_story_catalog),
                start = {
                    val close = ui(R.string.nb_fechar)
                    IconBtn(Ico.BACK, onClose, modifier = Modifier.semantics { contentDescription = close })
                },
                end = {
                    if (access?.canPublish == true) {
                        val publish = ui(R.string.nb_story_publish)
                        IconBtn(Ico.PLUS, onPublish, modifier = Modifier.semantics { contentDescription = publish })
                    }
                },
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(96) },
                label = { Text(ui(R.string.nb_story_search_author)) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
                singleLine = true,
            )
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (access?.admin == true) item {
                    OutlinedButton(onClick = onModerate, modifier = Modifier.fillMaxWidth()) {
                        Text(ui(R.string.nb_story_moderation))
                    }
                }
                if (catalog.mode != "off" && !RankingAccount.signedIn && RankingAccount.configured) item {
                    OutlinedButton(onClick = { RankingAccount.beginSignIn(context) },
                        enabled = !RankingAccount.signingIn, modifier = Modifier.fillMaxWidth()) {
                        Text(ui(R.string.nb_story_discord_signin))
                    }
                    RankingAccount.signInError?.let { Text(ui(it), color = TextDim, fontSize = 12.sp) }
                }
                if (catalog.failed) item {
                    Text(ui(R.string.nb_story_load_error), color = TextMain)
                    TextButton(onClick = onRetry) { Text(ui(R.string.nb_story_likes_retry)) }
                }
                if (catalog.loading) item { Text(ui(R.string.nb_story_catalog_loading), color = TextDim) }

                val official = matching.filter { it.official }
                val community = matching.filterNot { it.official }
                if (!catalog.loading) {
                    item { StorySectionTitle(R.string.nb_story_dev_section) }
                    val devStory = official.firstOrNull { it.id !in seen } ?: official.firstOrNull()
                    if (devStory == null) item {
                        Text(ui(R.string.nb_story_catalog_empty), color = TextDim)
                    } else item(key = "developer") {
                        CatalogStoryRow(devStory, official.all { it.id in seen }, onOpen)
                    }
                    if (catalog.mode != "off" || community.isNotEmpty()) {
                        item { StorySectionTitle(R.string.nb_story_community_section) }
                        if (community.isEmpty()) item {
                            Text(ui(R.string.nb_story_catalog_empty), color = TextDim)
                        }
                        val authors = community.groupBy { it.catalogGroup }.values.toList()
                        items(authors, key = { it.first().catalogGroup }) { authorStories ->
                            val ordered = authorStories.sortedBy { it.publishedAtMs }
                            val story = ordered.firstOrNull { it.id !in seen } ?: ordered.first()
                            CatalogStoryRow(story, ordered.all { it.id in seen }, onOpen)
                        }
                    }
                    if (catalog.mode == "invited" && RankingAccount.signedIn && access?.canPublish == false) item {
                        Text(ui(R.string.nb_story_invited_only), color = TextDim, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun StoryScreenBackground(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Bg)) {
        val wallpaper = NickThemeStore.wallpaper.value
        if (NickThemeStore.selected.value == NickTheme.WALLPAPER && wallpaper != null) {
            Image(
                bitmap = remember(wallpaper) { wallpaper.image.asImageBitmap() },
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                alpha = NickThemeStore.wallpaperOpacity.floatValue,
            )
        }
        Box(Modifier.matchParentSize().themeBackdrop())
        content()
    }
}

@Composable
private fun StorySectionTitle(title: Int) {
    Text(ui(title), Modifier.padding(top = 8.dp), color = Accent, fontWeight = FontWeight.Bold)
}

@Composable
private fun CatalogStoryRow(story: OfficialStorySummary, seen: Boolean, onOpen: (OfficialStorySummary) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (seen) Panel else PanelHi)
            .clickable(role = Role.Button) { onOpen(story) }.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OfficialStoryAvatar(story, Modifier.size(38.dp))
        Text(story.authorName, Modifier.weight(1f), color = TextMain,
            fontWeight = if (seen) FontWeight.Normal else FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        PlayerIcon(Ico.PLAY, Accent, Modifier.size(18.dp))
    }
}

@Composable
internal fun StoryReportDialog(id: String, onClose: () -> Unit, onReported: () -> Unit) {
    val scope = rememberCoroutineScope()
    var selected by remember(id) { mutableStateOf<StoryReportReason?>(null) }
    var sending by remember(id) { mutableStateOf(false) }
    var failed by remember(id) { mutableStateOf(false) }
    var sent by remember(id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!sending) onClose() },
        title = { Text(ui(R.string.nb_story_report)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 290.dp)) {
                if (sent) item { Text(ui(R.string.nb_story_reported)) }
                if (!sent) items(StoryReportReason.entries) { reason ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected == reason, enabled = !sending,
                            role = Role.RadioButton, onClick = { selected = reason }).padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RadioButton(selected == reason, onClick = null)
                        Text(ui(reason.title))
                    }
                }
                if (failed) item { Text(ui(R.string.nb_story_report_error)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onClose, enabled = !sending) {
                Text(ui(if (sent) R.string.nb_fechar else R.string.nb_cancelar))
            }
        },
        confirmButton = {
            if (!sent) FilledTonalButton(enabled = selected != null && !sending, onClick = {
                val reason = selected ?: return@FilledTonalButton
                sending = true
                failed = false
                scope.launch {
                    try {
                        RankingAccount.reportStory(id, reason)
                        sent = true
                        onReported()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        sending = false
                    }
                }
            }) { Text(ui(R.string.nb_story_send_report)) }
        },
    )
}

@Composable
internal fun StoryModerationDialog(revision: Int, onClose: () -> Unit, onReview: (StoryReview) -> Unit) {
    val scope = rememberCoroutineScope()
    var groups by remember { mutableStateOf(emptyList<List<StoryReport>>()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var actionFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(revision, attempt) {
        loading = true
        failed = false
        try {
            groups = RankingAccount.storyReports().groupBy { it.id }.values.toList()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    AlertDialog(
        onDismissRequest = { if (pending == null) onClose() },
        title = { Text(ui(R.string.nb_story_moderation)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (loading) item { Text(ui(R.string.nb_story_catalog_loading)) }
                if (failed || actionFailed) item { Text(ui(R.string.nb_story_moderation_error)) }
                if (!loading && !failed && groups.isEmpty()) item { Text(ui(R.string.nb_story_reports_empty)) }
                items(groups, key = { it.first().id }) { reasons ->
                    val story = reasons.first()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(story.author, fontWeight = FontWeight.Bold)
                        reasons.forEach { report -> Text(ui(R.string.nb_story_report_count, ui(report.reason.title), report.count)) }
                        FilledTonalButton(enabled = pending == null, onClick = {
                            pending = story.id
                            actionFailed = false
                            scope.launch {
                                try {
                                    val review = RankingAccount.loadStoryForReview(story.id)
                                    if (review.story.summary.deadlineMs > SystemClock.elapsedRealtime()) onReview(review)
                                    else attempt++
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (_: Exception) {
                                    actionFailed = true
                                } finally {
                                    pending = null
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text(ui(R.string.nb_story_review)) }
                        TextButton(enabled = pending == null, onClick = {
                            pending = story.id
                            actionFailed = false
                            scope.launch {
                                try {
                                    RankingAccount.dismissStoryReports(story.id)
                                    groups = groups.filterNot { it.first().id == story.id }
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (_: Exception) {
                                    actionFailed = true
                                } finally {
                                    pending = null
                                }
                            }
                        }) { Text(ui(R.string.nb_story_dismiss_reports)) }
                        HorizontalDivider()
                    }
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !loading && pending == null, onClick = { attempt++ }) {
                Text(ui(R.string.nb_story_refresh))
            }
        },
        confirmButton = { TextButton(enabled = pending == null, onClick = onClose) { Text(ui(R.string.nb_fechar)) } },
    )
}
