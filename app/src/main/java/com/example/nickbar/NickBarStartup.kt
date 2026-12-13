package com.example.nickbar

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import java.io.File

@Composable
internal fun NickBarStartup(
    updates: NickBarUpdateModel,
    showLaunchIntro: Boolean,
    updateRun: Int,
    screen: @Composable (ready: Boolean) -> Unit,
) {
    var introFinished by remember { mutableStateOf(false) }
    val showIntro = showLaunchIntro && !introFinished
    LaunchedEffect(showIntro) {
        if (showIntro) {
            // Dismiss even if the animation's frame clock pauses.
            delay(850)
            introFinished = true
        }
    }
    LaunchedEffect(showIntro, updateRun) {
        if (!showIntro && BuildConfig.GITHUB_UPDATES) {
            delay(950)
            updates.checkOnOpen(reopened = updateRun > 0)
        }
    }

    Box(Modifier.fillMaxSize()) {
        screen(!showIntro)
        if (showIntro) {
            BackHandler { introFinished = true }
            Intro()
        } else if (BuildConfig.GITHUB_UPDATES) {
            UpdateOverlay(updates, Modifier.align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun Intro() {
    val rise = remember { Animatable(0f) }
    val shine = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        rise.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
        shine.animateTo(1f, tween(410, easing = LinearEasing))
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Bg).safeDrawingPadding().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent().changes.forEach { it.consume() }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val titleSize = (maxWidth.value * 0.17f / fontScale).coerceIn(18f, 72f).sp
        NickBarTitle(
            progress = shine.asState(),
            fontSize = titleSize,
            lineHeight = 150.dp,
            modifier = Modifier.fillMaxWidth().graphicsLayer {
                translationY = 40.dp.toPx() * (1f - rise.value)
                alpha = rise.value
            },
        )
    }
}

@Composable
private fun UpdateOverlay(updates: NickBarUpdateModel, modifier: Modifier) {
    val state by updates.state.collectAsState()
    val context = LocalContext.current
    fun install(apk: File) {
        try {
            check(apk.isFile)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
            context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            updates.dismiss()
        } catch (_: ActivityNotFoundException) {
            updates.installationFailed()
        } catch (_: SecurityException) {
            updates.installationFailed()
        } catch (_: IllegalStateException) {
            updates.installationFailed()
        } catch (_: IllegalArgumentException) {
            updates.installationFailed()
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val ready = updates.state.value as? UpdateState.Ready
        if (ready != null && context.packageManager.canRequestPackageInstalls()) install(ready.apk)
    }

    val banner = when (val now = state) {
        UpdateState.Checking, is UpdateState.Notice, is UpdateState.Downloading -> now
        else -> null
    }
    AnimatedContent(
        targetState = banner,
        modifier = modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter,
        contentKey = { if (it is UpdateState.Downloading) UpdateState.Downloading::class else it },
        transitionSpec = {
            val motion = when {
                initialState == null -> (fadeIn(tween(220)) +
                    slideInVertically(tween(290, easing = LinearOutSlowInEasing)) { -it / 2 }) togetherWith
                    ExitTransition.None
                targetState == null -> EnterTransition.None togetherWith (fadeOut(tween(170)) +
                    slideOutVertically(tween(210, easing = FastOutSlowInEasing)) { -it / 3 })
                else -> fadeIn(tween(220, delayMillis = 45)) togetherWith fadeOut(tween(140))
            }
            motion.using(SizeTransform(clip = false) { _, _ -> tween(240, easing = FastOutSlowInEasing) })
        },
        label = "Update banner",
    ) { visibleState ->
        val status = when (visibleState) {
            UpdateState.Checking -> ui(R.string.nb_update_checking)
            is UpdateState.Notice -> ui(visibleState.message)
            is UpdateState.Downloading -> ui(R.string.nb_update_progress, visibleState.progress)
            else -> return@AnimatedContent
        }
        Surface(
            modifier = Modifier.semantics {
                if (visibleState !is UpdateState.Downloading) liveRegion = LiveRegionMode.Polite
            },
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            color = PanelHi,
            contentColor = TextMain,
            shadowElevation = 4.dp,
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (visibleState == UpdateState.Checking) {
                    CircularProgressIndicator(Modifier.size(15.dp), color = Accent, strokeWidth = 2.dp)
                }
                Text(status)
            }
        }
    }

    when (val now = state) {
        is UpdateState.Available -> ReleaseUpdateDialog(
            update = now.update,
            onDismiss = updates::dismiss,
            onDownload = { updates.download(now.update) },
        )
        is UpdateState.Ready -> NickBarDialog(
            onDismissRequest = updates::dismiss,
            title = { Text(ui(R.string.nb_update_ready)) },
            text = { Text(ui(R.string.nb_update_installer)) },
            confirmButton = {
                TextButton(onClick = {
                    if (context.packageManager.canRequestPackageInstalls()) install(now.apk)
                    else try {
                        permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}")))
                    } catch (_: ActivityNotFoundException) {
                        updates.installationFailed()
                    }
                }) { Text(ui(R.string.nb_update_install)) }
            },
            dismissButton = { TextButton(onClick = updates::dismiss) { Text(ui(R.string.nb_update_later)) } },
            containerColor = PanelHi,
        )
        else -> Unit
    }
}
