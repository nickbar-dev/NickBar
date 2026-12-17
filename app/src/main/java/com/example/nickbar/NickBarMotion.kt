package com.example.nickbar

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

internal fun pageEnter(direction: Int) = fadeIn(tween(230)) +
    slideInHorizontally(tween(300, easing = LinearOutSlowInEasing)) { direction * it / 7 }

internal fun pageExit(direction: Int) = fadeOut(tween(190)) +
    slideOutHorizontally(tween(230, easing = FastOutLinearInEasing)) { direction * it / 10 }

internal fun pageMotion(forward: Boolean) =
    if (forward) pageEnter(1) togetherWith pageExit(-1)
    else pageEnter(-1) togetherWith pageExit(1)

internal val overlayEnter = fadeIn(tween(230)) +
    slideInVertically(tween(320, easing = LinearOutSlowInEasing)) { it / 7 }

internal val overlayExit = fadeOut(tween(190)) +
    slideOutVertically(tween(250, easing = FastOutLinearInEasing)) { it / 9 }

@Composable
internal fun NickBarDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    containerColor: Color = Panel,
    titleContentColor: Color = TextMain,
    textContentColor: Color = TextMain,
) {
    var appeared by remember { mutableStateOf(false) }
    val transition = updateTransition(appeared, label = "Dialog entrance")
    val opacity by transition.animateFloat(transitionSpec = { tween(200) }, label = "Opacity") {
        if (it) 1f else 0f
    }
    val scale by transition.animateFloat(
        transitionSpec = { tween(250, easing = LinearOutSlowInEasing) },
        label = "Scale",
    ) { if (it) 1f else 0.96f }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = Modifier.graphicsLayer {
            alpha = opacity
            scaleX = scale
            scaleY = scale
        },
        title = {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            LaunchedEffect(window) {
                window?.setWindowAnimations(R.style.NickBarDialogWindowMotion)
                appeared = true
            }
            title()
        },
        text = text,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        shape = NickDesign.dialog,
        containerColor = containerColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
    )
}

@Composable
internal fun NickBarMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest) {
        var appeared by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { appeared = true }
        val opacity by animateFloatAsState(
            targetValue = if (appeared && expanded) 1f else 0.8f,
            animationSpec = tween(160),
            label = "Menu content",
        )
        Column(Modifier.graphicsLayer { alpha = opacity }, content = content)
    }
}
