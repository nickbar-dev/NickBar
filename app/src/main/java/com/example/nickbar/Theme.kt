package com.example.nickbar

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

enum class NickTheme(val label: String, val accent: Color) {
    PURPLE("Roxo", Color(0xFFB57BFF)), GREEN("Verde", Color(0xFF66D99A)),
    BLUE("Azul", Color(0xFF75B9FF)), RED("Vermelho", Color(0xFFFF3535)),
    PINK("Rosa", Color(0xFFFF90C8)), ORANGE("Laranja", Color(0xFFFFB36B)),
    TEAL("Turquesa", Color(0xFF62DCD5)), GRAY("Cinza", Color(0xFFC6CAD2)),
    CUSTOM("Personalizado", Color(0xFFB57BFF)),
    WALLPAPER("Tema do wallpaper", Color(0xFFB57BFF))
}
object NickThemeStore {
    private const val MAX_WALLPAPER_OPACITY = 0.35f

    val selected = mutableStateOf(NickTheme.PURPLE)
    internal val customAccent = mutableStateOf(NickTheme.PURPLE.accent)
    internal val wallpaper = mutableStateOf<WallpaperTheme?>(null)
    internal val backdropAnimated = mutableStateOf(true)
    val wallpaperOpacity = mutableFloatStateOf(0.18f)

    private fun preferences(context: Context) =
        context.getSharedPreferences("nickbar_appearance", Context.MODE_PRIVATE)

    fun restore(context: Context) {
        val preferences = preferences(context)
        val name = preferences.getString("theme", "PURPLE")
        customAccent.value = Color(preferences.getInt("custom_accent", NickTheme.PURPLE.accent.toArgb()) or 0xFF000000.toInt())
        selected.value = NickTheme.entries.firstOrNull { it.name == name } ?: NickTheme.PURPLE
        setWallpaperOpacity(preferences.getFloat("wallpaper_opacity", 0.18f))
        backdropAnimated.value = preferences.getBoolean("backdrop_animated", true)
    }

    suspend fun restoreWallpaper(context: Context) {
        if (wallpaper.value != null) return
        val saved = withContext(Dispatchers.IO) {
            try {
                WallpaperTheme.restore(context)
            } catch (_: IOException) {
                null
            }
        }
        if (wallpaper.value == null) wallpaper.value = saved
    }

    fun choose(context: Context, theme: NickTheme) {
        selected.value = theme
        preferences(context).edit().putString("theme", theme.name).apply()
    }

    fun chooseCustom(context: Context, color: Color) {
        val opaque = color.copy(alpha = 1f)
        customAccent.value = opaque
        val mode = if (opaque.toArgb() == NickTheme.PURPLE.accent.toArgb()) NickTheme.PURPLE else NickTheme.CUSTOM
        selected.value = mode
        preferences(context).edit().putInt("custom_accent", opaque.toArgb())
            .putString("theme", mode.name).apply()
    }

    fun saveBackdropAnimation(context: Context, enabled: Boolean) {
        backdropAnimated.value = enabled
        preferences(context).edit().putBoolean("backdrop_animated", enabled).apply()
    }

    fun setWallpaperOpacity(value: Float) {
        wallpaperOpacity.floatValue = value.coerceIn(0f, MAX_WALLPAPER_OPACITY)
    }

    fun saveWallpaperOpacity(context: Context) {
        preferences(context).edit().putFloat("wallpaper_opacity", wallpaperOpacity.floatValue).apply()
    }
}
// Maintain a dark identity for every hue. Very dark accents are lifted just
// enough to remain readable on panels; the stored picker color stays exact.
internal fun contrastRatio(a: Color, b: Color): Float {
    val x = a.luminance()
    val y = b.luminance()
    return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
}

internal fun readableAccent(raw: Color): Color {
    val darkSurface = lerp(Color.Black, raw, .21f)
    if (contrastRatio(raw, darkSurface) >= 4.5f) return raw
    var lo = 0f
    var hi = 1f
    repeat(15) {
        val mid = (lo + hi) / 2f
        if (contrastRatio(lerp(raw, Color.White, mid), darkSurface) >= 4.5f) hi = mid else lo = mid
    }
    return lerp(raw, Color.White, hi)
}

internal fun accentForeground(color: Color): Color =
    if (contrastRatio(color, Color.Black) >= contrastRatio(color, Color.White)) Color.Black else Color.White

internal val RawAccent: Color
    get() = when (val theme = NickThemeStore.selected.value) {
        NickTheme.CUSTOM -> NickThemeStore.customAccent.value
        NickTheme.WALLPAPER -> NickThemeStore.wallpaper.value?.accent ?: theme.accent
        else -> theme.accent
    }

private fun tone(original: Long, base: Color, amount: Float): Color =
    if (NickThemeStore.selected.value == NickTheme.PURPLE) Color(original) else lerp(base, RawAccent, amount)
val Accent: Color get() = if (NickThemeStore.selected.value == NickTheme.PURPLE) NickTheme.PURPLE.accent else readableAccent(RawAccent)
val Bg: Color get() = tone(0xFF0B0612, Color.Black, .055f)
val Panel: Color get() = tone(0xFF150C21, Color.Black, .11f)
val PanelHi: Color get() = tone(0xFF241238, Color.Black, .21f)
val TextMain: Color get() = tone(0xFFEDE3FF, Color.White, .10f)
val TextDim: Color get() = tone(0xFF9A88B8, Color(0xFFB7B7B7), .12f)
val OnAccentColor: Color get() = if (NickThemeStore.selected.value == NickTheme.PURPLE) Color(0xFF1A0733) else accentForeground(Accent)

internal object NickDesign {
    val compact = 8.dp
    val gap = 12.dp
    val page = 16.dp
    val card = RoundedCornerShape(20.dp)
    val control = RoundedCornerShape(14.dp)
    val dialog = RoundedCornerShape(24.dp)
    val touch = 48.dp
}

private val nickTypography = Typography().let { base ->
    base.copy(
        headlineSmall = base.headlineSmall.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 23.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = base.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
        labelLarge = base.labelLarge.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun PurpleTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    remember(context) { NickThemeStore.restore(context) }
    LaunchedEffect(context) { NickThemeStore.restoreWallpaper(context) }
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Accent, onPrimary = OnAccentColor, background = Bg, surface = Panel,
        onBackground = TextMain, onSurface = TextMain, surfaceVariant = PanelHi,
        onSurfaceVariant = TextDim, surfaceContainer = PanelHi, surfaceContainerHigh = PanelHi,
        surfaceContainerLow = Panel, surfaceContainerLowest = Bg, surfaceContainerHighest = PanelHi,
        primaryContainer = PanelHi, onPrimaryContainer = TextMain, secondary = Accent, onSecondary = OnAccentColor,
        secondaryContainer = PanelHi, onSecondaryContainer = TextMain,
        tertiary = Accent, onTertiary = OnAccentColor, tertiaryContainer = PanelHi, onTertiaryContainer = TextMain,
        outline = TextDim, outlineVariant = PanelHi,
    ), shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp), small = NickDesign.control,
        medium = NickDesign.card, large = NickDesign.dialog, extraLarge = RoundedCornerShape(28.dp),
    ), typography = nickTypography, content = content)
}
