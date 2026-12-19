package com.example.nickbar.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** Local to the immersive player; never modifies the user's saved accent. */
@Composable internal fun animatedArtworkScheme(base: ColorScheme, palette: ArtworkPalette?, motion: Boolean): ColorScheme {
    val time = if (motion) 420 else 0
    val primary by animateColorAsState(palette?.let { Color(it.primary()) } ?: base.primary, tween(time), label="art-primary")
    val secondary by animateColorAsState(palette?.let { Color(it.secondary()) } ?: base.secondary, tween(time), label="art-secondary")
    val background by animateColorAsState(palette?.let { Color(it.background()) } ?: base.background, tween(time), label="art-background")
    val surface by animateColorAsState(palette?.let { Color(it.surface()) } ?: base.surface, tween(time), label="art-surface")
    val foreground by animateColorAsState(palette?.let { Color(it.foreground()) } ?: base.onSurface, tween(time), label="art-foreground")
    val muted by animateColorAsState(palette?.let { Color(it.muted()) } ?: base.onSurfaceVariant, tween(time), label="art-muted")
    val outline by animateColorAsState(palette?.let { Color(it.outline()) } ?: base.outline, tween(time), label="art-outline")
    if (palette == null) return base
    val primaryContainer = lerp(surface, primary, .19f)
    val secondaryContainer = lerp(surface, secondary, .17f)
    val variant = lerp(surface, foreground, .07f)
    return base.copy(
        primary=primary, onPrimary=readableOn(primary), primaryContainer=primaryContainer, onPrimaryContainer=foreground,
        secondary=secondary, onSecondary=readableOn(secondary), secondaryContainer=secondaryContainer, onSecondaryContainer=foreground,
        tertiary=secondary, onTertiary=readableOn(secondary), tertiaryContainer=secondaryContainer, onTertiaryContainer=foreground,
        background=background, onBackground=foreground, surface=surface, onSurface=foreground,
        surfaceVariant=variant, onSurfaceVariant=muted, surfaceTint=primary,
        outline=outline, outlineVariant=lerp(surface,outline,.45f),
        inverseSurface=foreground, inverseOnSurface=background, inversePrimary=primaryContainer,
        surfaceBright=variant, surfaceDim=background,
        surfaceContainerLowest=background, surfaceContainerLow=lerp(background,surface,.55f),
        surfaceContainer=surface, surfaceContainerHigh=variant, surfaceContainerHighest=lerp(surface,foreground,.12f)
    )
}
