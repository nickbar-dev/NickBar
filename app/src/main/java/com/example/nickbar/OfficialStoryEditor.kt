package com.example.nickbar

import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AtomicFile
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

private val DEFAULT_STORY_COLOR = 0xFF21152F.toInt()
private const val ART_WIDTH = 540
private const val ART_HEIGHT = 960
private const val JPEG_LIMIT = 131_000

class StoryCameraFileProvider : FileProvider()

private class StoryTakePicture : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent =
        super.createIntent(context, input).apply {
            clipData = ClipData.newRawUri("NickBar story", input)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
}

private enum class StoryFont(val label: Int, val family: FontFamily, val androidFamily: String) {
    SANS(R.string.nb_story_font_sans, FontFamily.SansSerif, "sans-serif"),
    SERIF(R.string.nb_story_font_serif, FontFamily.Serif, "serif"),
    MONO(R.string.nb_story_font_mono, FontFamily.Monospace, "monospace"),
    SCRIPT(R.string.nb_story_font_script, FontFamily.Cursive, "cursive"),
}

private enum class StorySave { DRAFT, IMAGE, PUBLISH }

private const val MAX_TEXT_LAYERS = 6
private const val MAX_IMAGE_SCALE = 4f

private data class StoryTextLayer(
    val text: String = "",
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val size: Float = 42f,
    val angle: Float = 0f,
    val font: StoryFont = StoryFont.SANS,
) {
    fun json() = JSONObject().put("text", text).put("textX", x.toDouble()).put("textY", y.toDouble())
        .put("textSize", size.toDouble()).put("textAngle", angle.toDouble()).put("textFont", font.name)

    companion object {
        fun fromJson(value: JSONObject) = StoryTextLayer(
            text = value.optString("text").take(280),
            x = value.optDouble("textX", 0.5).toFloat().coerceIn(0.15f, 0.85f),
            y = value.optDouble("textY", 0.5).toFloat().coerceIn(0.12f, 0.88f),
            size = value.optDouble("textSize", 42.0).toFloat().coerceIn(23f, 72f),
            angle = value.optDouble("textAngle", 0.0).toFloat().coerceIn(-180f, 180f),
            font = StoryFont.entries.firstOrNull { it.name == value.optString("textFont") } ?: StoryFont.SANS,
        )
    }
}

private data class StoryArtwork(
    val texts: List<StoryTextLayer> = emptyList(),
    val background: String? = null,
    val backgroundColor: Int? = null,
    val sticker: String? = null,
    val stickerX: Float = 0.5f,
    val stickerY: Float = 0.33f,
    val stickerSize: Float = 0.45f,
    val stickerAngle: Float = 0f,
) {
    val ready get() = texts.isNotEmpty() || background != null || backgroundColor != null || sticker != null

    fun json() = JSONObject()
        .put("texts", JSONArray().apply { texts.forEach { put(it.json()) } })
        .put("background", background).put("backgroundColor", backgroundColor).put("sticker", sticker)
        .put("stickerX", stickerX.toDouble()).put("stickerY", stickerY.toDouble())
        .put("stickerSize", stickerSize.toDouble()).put("stickerAngle", stickerAngle.toDouble())

    companion object {
        fun fromJson(value: JSONObject): StoryArtwork {
            val entries = value.optJSONArray("texts")
            val texts = if (entries == null) listOf(StoryTextLayer.fromJson(value)) else {
                List(entries.length().coerceAtMost(MAX_TEXT_LAYERS)) { StoryTextLayer.fromJson(entries.getJSONObject(it)) }
            }
            return StoryArtwork(
                texts = texts.filter { it.text.isNotBlank() },
                background = value.optString("background").takeIf { it.length in 1..175_000 },
                backgroundColor = (value.opt("backgroundColor") as? Number)?.toInt()?.or(0xFF000000.toInt()),
                sticker = value.optString("sticker").takeIf { it.length in 1..175_000 },
                stickerX = value.optDouble("stickerX", 0.5).toFloat().coerceIn(-1f, 2f),
                stickerY = value.optDouble("stickerY", 0.33).toFloat().coerceIn(-1f, 2f),
                stickerSize = value.optDouble("stickerSize", 0.45).toFloat().coerceIn(0.15f, MAX_IMAGE_SCALE),
                stickerAngle = value.optDouble("stickerAngle", 0.0).toFloat().coerceIn(-180f, 180f),
            )
        }
    }
}

private fun storyHex(color: Int): String = String.format(Locale.ROOT, "%06X", color and 0xFFFFFF)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoryColorDialog(current: Int?, onClose: () -> Unit, onColor: (Int) -> Unit) {
    var hex by rememberSaveable { mutableStateOf(storyHex(current ?: DEFAULT_STORY_COLOR)) }
    val selected = hex.takeIf { it.length == 6 }?.toIntOrNull(16)?.or(0xFF000000.toInt())
    val presets = remember {
        listOf(DEFAULT_STORY_COLOR, 0xFF6F3BB3.toInt(), 0xFF24625A.toInt(), 0xFF234C93.toInt(),
            0xFF952F50.toInt(), 0xFFC6863C.toInt(), 0xFFF1E9DE.toInt(), 0xFF121216.toInt())
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(ui(R.string.nb_story_background_color)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(10.dp))
                    .background(Color(selected ?: current ?: DEFAULT_STORY_COLOR)).border(1.dp, TextDim,
                        RoundedCornerShape(10.dp)))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    presets.forEach { color ->
                        val label = "#" + storyHex(color)
                        Box(Modifier.size(44.dp).selectable(selected == color, role = Role.RadioButton,
                            onClick = { hex = storyHex(color) }).semantics { contentDescription = label },
                            contentAlignment = Alignment.Center) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(Color(color))
                                .border(if (selected == color) 3.dp else 1.dp,
                                    if (selected == color) Accent else TextDim, CircleShape))
                        }
                    }
                }
                OutlinedTextField(
                    value = hex,
                    onValueChange = { input ->
                        val value = input.trim().removePrefix("#").uppercase(Locale.ROOT)
                        if (value.length <= 6 && value.all { it in "0123456789ABCDEF" }) hex = value
                    },
                    label = { Text(ui(R.string.nb_story_color_hex)) },
                    prefix = { Text("#") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(ui(R.string.nb_cancelar)) } },
        confirmButton = { FilledTonalButton(enabled = selected != null,
            onClick = { selected?.let(onColor) }) { Text(ui(R.string.nb_story_done_text)) } },
    )
}

internal fun decodeStoryImage(encoded: String?): Bitmap? {
    if (encoded.isNullOrBlank() || encoded.length > 175_000) return null
    return runCatching {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth in 1..ART_HEIGHT && bounds.outHeight in 1..ART_HEIGHT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()
}

private fun encodeStoryJpeg(bitmap: Bitmap): String {
    val stream = ByteArrayOutputStream()
    for (quality in listOf(88, 76, 63, 48, 32, 18)) {
        stream.reset()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream))
        if (stream.size() <= JPEG_LIMIT) return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }
    error("Image exceeds story size limit")
}

private fun importStoryImage(resolver: ContentResolver, uri: Uri): String {
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        val scale = (850f / maxOf(info.size.width, info.size.height)).coerceAtMost(1f)
        decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1),
            (info.size.height * scale).roundToInt().coerceAtLeast(1))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
    }
    return try { encodeStoryJpeg(bitmap) } finally { bitmap.recycle() }
}

private fun drawArtwork(canvas: android.graphics.Canvas, artwork: StoryArtwork, background: Bitmap?, sticker: Bitmap?) {
    canvas.drawColor(artwork.backgroundColor ?: DEFAULT_STORY_COLOR)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    if (background != null) {
        val scale = maxOf(ART_WIDTH.toFloat() / background.width, ART_HEIGHT.toFloat() / background.height)
        val width = background.width * scale
        val height = background.height * scale
        val left = (ART_WIDTH - width) / 2
        val top = (ART_HEIGHT - height) / 2
        canvas.drawBitmap(background, null, RectF(left, top, left + width, top + height), paint)
    }
    if (sticker != null) {
        val scale = minOf(ART_WIDTH.toFloat() / sticker.width, ART_HEIGHT.toFloat() / sticker.height) * artwork.stickerSize
        val width = sticker.width * scale
        val height = sticker.height * scale
        val left = artwork.stickerX * ART_WIDTH - width / 2
        val top = artwork.stickerY * ART_HEIGHT - height / 2
        canvas.save()
        canvas.rotate(artwork.stickerAngle, left + width / 2, top + height / 2)
        canvas.drawBitmap(sticker, null, RectF(left, top, left + width, top + height), paint)
        canvas.restore()
    }
    artwork.texts.forEach { drawStoryText(canvas, it) }
}

private fun drawStoryText(canvas: android.graphics.Canvas, layer: StoryTextLayer) {
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        typeface = Typeface.create(layer.font.androidFamily, Typeface.BOLD)
        textSize = layer.size
        setShadowLayer(5f, 0f, 2f, android.graphics.Color.BLACK)
    }
    val width = (layer.text.lineSequence().maxOf { textPaint.measureText(it) } + 12f)
        .roundToInt().coerceIn(20, (ART_WIDTH * 0.86f).toInt())
    val text = StaticLayout.Builder.obtain(layer.text, 0, layer.text.length, textPaint, width)
        .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(true)
        .setMaxLines((ART_HEIGHT * 0.82f / (layer.size * 1.32f)).toInt())
        .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
    val left = (layer.x * ART_WIDTH - width / 2).coerceIn(0f, (ART_WIDTH - width).toFloat())
    val top = (layer.y * ART_HEIGHT - text.height / 2).coerceIn(0f, (ART_HEIGHT - text.height).coerceAtLeast(0).toFloat())
    canvas.save()
    canvas.rotate(layer.angle, left + width / 2f, top + text.height / 2f)
    canvas.translate(left, top)
    text.draw(canvas)
    canvas.restore()
}

private fun renderStoryBitmap(artwork: StoryArtwork): Bitmap {
    val output = Bitmap.createBitmap(ART_WIDTH, ART_HEIGHT, Bitmap.Config.ARGB_8888)
    val background = decodeStoryImage(artwork.background)
    val sticker = decodeStoryImage(artwork.sticker)
    try {
        drawArtwork(android.graphics.Canvas(output), artwork, background, sticker)
        return output
    } catch (error: Exception) {
        output.recycle()
        throw error
    } finally {
        background?.recycle()
        sticker?.recycle()
    }
}

private fun renderStoryCard(artwork: StoryArtwork): StoryCard {
    val bitmap = renderStoryBitmap(artwork)
    return try { StoryCard(artwork.texts.joinToString("\n") { it.text.trim() }.take(280), encodeStoryJpeg(bitmap)) } finally { bitmap.recycle() }
}

private fun saveStoryImage(resolver: ContentResolver, artwork: StoryArtwork) {
    val bitmap = renderStoryBitmap(artwork)
    try {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "NickBar-Story-${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NickBar")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val image = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(image, "w")).use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, output))
            }
            val published = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            check(resolver.update(image, published, null, null) == 1)
        } catch (error: Exception) {
            runCatching { resolver.delete(image, null, null) }
            throw error
        }
    } finally {
        bitmap.recycle()
    }
}

private fun StoryArtwork.withCenteredImage(image: String) =
    copy(sticker = image, stickerX = 0.5f, stickerY = 0.5f, stickerSize = 0.45f, stickerAngle = 0f)

@Composable
private fun StoryArtworkPreview(
    artwork: StoryArtwork,
    editingImage: Boolean,
    selectedText: StoryTextLayer?,
    modifier: Modifier = Modifier,
    onStartTransform: () -> Unit,
    onTransform: (Offset, Float, Float) -> Unit,
) {
    var background by remember(artwork.background) { mutableStateOf<Bitmap?>(null) }
    var sticker by remember(artwork.sticker) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(artwork.background) {
        background = withContext(Dispatchers.Default) { decodeStoryImage(artwork.background) }
    }
    LaunchedEffect(artwork.sticker) {
        sticker = withContext(Dispatchers.Default) { decodeStoryImage(artwork.sticker) }
    }

    val startTransform by rememberUpdatedState(onStartTransform)
    val transform by rememberUpdatedState(onTransform)
    var movement by remember { mutableIntStateOf(0) }
    var showGuides by remember { mutableStateOf(false) }
    LaunchedEffect(movement) {
        if (movement != 0) {
            showGuides = true
            delay(450)
            showGuides = false
        }
    }

    val guide = Accent
    Canvas(
        modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)).pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                startTransform()
            }
        }.pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, rotation ->
                movement++
                transform(Offset(pan.x / size.width, pan.y / size.height), zoom, rotation)
            }
        },
    ) {
        val canvas = drawContext.canvas.nativeCanvas
        canvas.save()
        canvas.scale(size.width / ART_WIDTH, size.height / ART_HEIGHT)
        drawArtwork(canvas, artwork, background, sticker)
        canvas.restore()

        if (showGuides && (if (editingImage) sticker != null else selectedText != null)) {
            val x = if (editingImage) artwork.stickerX else selectedText?.x
            val y = if (editingImage) artwork.stickerY else selectedText?.y
            val angle = if (editingImage) artwork.stickerAngle else selectedText?.angle
            if (x != null && y != null && angle != null && angle % 90f == 0f) {
                val center = Offset(size.width * x, size.height * y)
                val reach = if (angle % 180f == 0f) Offset(40.dp.toPx(), 0f) else Offset(0f, 40.dp.toPx())
                drawLine(
                    guide, center - reach, center + reach, 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                )
            }
            if (x != null && abs(x - 0.5f) < 0.022f) {
                drawLine(guide, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.dp.toPx())
            }
            if (y != null && abs(y - 0.5f) < 0.022f) {
                drawLine(guide, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx())
            }
        }
    }
}

private fun PointerInputScope.storyTextSizeAt(y: Float): Float =
    23f + (1f - y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f) * 49f

@Composable
private fun StoryTextSizeSlider(value: Float, onValueChange: (Float) -> Unit) {
    val update by rememberUpdatedState(onValueChange)
    val label = ui(R.string.nb_story_text_size)
    val track = PanelHi
    val thumb = Accent
    Canvas(
        Modifier.size(width = 48.dp, height = 150.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value, 23f..72f)
                setProgress { requested -> update(requested.coerceIn(23f, 72f)); true }
            }
            .pointerInput(Unit) { detectTapGestures { update(storyTextSizeAt(it.y)) } }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { update(storyTextSizeAt(it.y)) },
                ) { change, _ ->
                    change.consume()
                    update(storyTextSizeAt(change.position.y))
                }
            },
    ) {
        val fraction = (value - 23f) / 49f
        drawLine(track, Offset(center.x, 0f), Offset(center.x, size.height), 3.dp.toPx())
        drawCircle(thumb, radius = 7.dp.toPx(), center = Offset(center.x, size.height * (1f - fraction)))
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun StoryTextEditor(artwork: StoryTextLayer, onChange: (StoryTextLayer) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(
            Modifier.weight(1f).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StoryTextSizeSlider(artwork.size) { onChange(artwork.copy(size = it)) }
            OutlinedTextField(
                value = artwork.text,
                onValueChange = { onChange(artwork.copy(text = it.take(280))) },
                modifier = Modifier.weight(1f).focusRequester(focus),
                placeholder = { Text(ui(R.string.nb_story_write_text)) },
                textStyle = TextStyle(
                    fontFamily = artwork.font.family,
                    fontWeight = FontWeight.Bold,
                    fontSize = (artwork.size * 0.44f).sp,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 5,
                supportingText = { Text("${artwork.text.length}/280") },
            )
        }
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            StoryFont.entries.forEach { font ->
                FilterChip(
                    selected = font == artwork.font,
                    onClick = { onChange(artwork.copy(font = font)) },
                    label = { Text(ui(font.label), fontFamily = font.family) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfficialStoryEditor(
    activeStories: Int,
    admin: Boolean,
    accountKey: String,
    active: Boolean,
    onDismiss: () -> Unit,
    onPublished: () -> Unit,
) {
    val context = LocalContext.current
    val draft = remember(context, admin, accountKey) {
        val name = if (admin) "official_story_draft.json" else "community_story_${accountKey}.json"
        AtomicFile(File(context.noBackupFilesDir, name))
    }
    val limit = if (admin) 5 else 3
    val limitLabel = if (admin) R.string.nb_story_active_limit else R.string.nb_story_community_limit
    val scope = rememberCoroutineScope()
    val cameraDirectory = remember(context) { File(context.cacheDir, "story-camera") }
    var pendingCameraFile by rememberSaveable { mutableStateOf<String?>(null) }
    var capturedCameraFile by rememberSaveable { mutableStateOf<String?>(null) }
    var choosingColor by rememberSaveable { mutableStateOf(false) }
    var choosingImage by rememberSaveable { mutableStateOf(false) }
    var cards by remember { mutableStateOf(listOf(StoryArtwork())) }
    var editSticker by remember { mutableStateOf(false) }
    var textDraft by remember { mutableStateOf<StoryTextLayer?>(null) }
    var textIndex by remember { mutableIntStateOf(0) }
    var newText by remember { mutableStateOf(false) }
    var audio by remember { mutableStateOf<StoryLocalAudio?>(null) }
    var audioDraft by remember { mutableStateOf<StoryLocalAudio?>(null) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableIntStateOf(0) }
    val card = cards.first()
    val selectedText = card.texts.getOrNull(textIndex)
    val editingImage = card.sticker != null && (editSticker || selectedText == null)
    val snapX = remember(editingImage, textIndex) { StoryCenterSnap(0.024f, 0.059f) }
    val snapAngle = remember(editingImage, textIndex) { StoryAngleSnap() }
    val snapY = remember(editingImage, textIndex) { StoryCenterSnap(0.0135f, 0.033f) }
    fun update(change: (StoryArtwork) -> StoryArtwork) {
        cards = listOf(change(cards.first())) + cards.drop(1)
        status = 0
    }

    LaunchedEffect(draft) {
        val saved = withContext(Dispatchers.IO) {
            runCatching {
                val raw = draft.readFully().toString(Charsets.UTF_8)
                val state = if (raw.trimStart().startsWith("{")) JSONObject(raw) else null
                val data = state?.getJSONArray("cards") ?: JSONArray(raw)
                val artwork = List(data.length().coerceIn(0, 4)) { StoryArtwork.fromJson(data.getJSONObject(it)) }
                    .filter { it.ready }.ifEmpty { listOf(StoryArtwork()) }
                val clip = state?.optJSONObject("audio")?.let { StoryLocalAudio.fromJson(it) }
                artwork to clip
            }.getOrElse { listOf(StoryArtwork()) to null }
        }
        cards = saved.first
        audio = saved.second
        ready = true
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            busy = true
            scope.launch {
                try {
                    audioDraft = inspectStoryAudio(context, uri)
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    status = 0
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    status = R.string.nb_story_audio_error
                } finally {
                    busy = false
                }
            }
        }
    }

    LaunchedEffect(status) {
        if (status != 0) {
            delay(3500)
            status = 0
        }
    }

    fun loadImage(uri: Uri?, sticker: Boolean) {
        if (uri == null || busy) return
        busy = true
        scope.launch {
            try {
                val image = withContext(Dispatchers.IO) { importStoryImage(context.contentResolver, uri) }
                update {
                    if (sticker) it.withCenteredImage(image) else it.copy(background = image)
                }
                editSticker = sticker
                status = R.string.nb_story_image_added
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                status = R.string.nb_story_image_error
            } finally {
                busy = false
            }
        }
    }

    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { loadImage(it, false) }
    val stickerPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { loadImage(it, true) }
    val cameraAuthority = "${context.packageName}.story-camera"
    val camera = rememberLauncherForActivityResult(StoryTakePicture()) { taken ->
        pendingCameraFile?.let { filename ->
            if (taken) capturedCameraFile = filename else File(cameraDirectory, filename).delete()
        }
        pendingCameraFile = null
    }

    LaunchedEffect(ready, capturedCameraFile) {
        if (!ready) return@LaunchedEffect
        val filename = capturedCameraFile ?: return@LaunchedEffect
        val file = File(cameraDirectory, filename)
        busy = true
        try {
            val image = withContext(Dispatchers.IO) {
                val uri = FileProvider.getUriForFile(context, cameraAuthority, file)
                importStoryImage(context.contentResolver, uri)
            }
            editSticker = true
            update { it.withCenteredImage(image) }
            status = R.string.nb_story_image_added
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            status = R.string.nb_story_image_error
        } finally {
            file.delete()
            capturedCameraFile = null
            busy = false
        }
    }

    fun openCamera() {
        if (!ready || busy || pendingCameraFile != null) return
        var file: File? = null
        try {
            check(cameraDirectory.isDirectory || cameraDirectory.mkdirs())
            val photo = File.createTempFile("story_", ".jpg", cameraDirectory)
            file = photo
            val uri = FileProvider.getUriForFile(context, cameraAuthority, photo)
            pendingCameraFile = photo.name
            camera.launch(uri)
        } catch (_: Exception) {
            file?.delete()
            pendingCameraFile = null
            status = R.string.nb_story_camera_error
        }
    }


    fun writeDraft(artwork: List<StoryArtwork>, clip: StoryLocalAudio?) {
        val items = JSONArray().apply { artwork.forEach { put(it.json()) } }
        val data = JSONObject().put("cards", items).put("audio", clip?.json())
        val output = draft.startWrite()
        try {
            output.write(data.toString().toByteArray(Charsets.UTF_8))
            draft.finishWrite(output)
        } catch (error: Exception) {
            draft.failWrite(output)
            throw error
        }
    }

    fun save(action: StorySave) {
        if (!ready || busy) return
        val snapshot = cards
        val selection = audio
        val selected = card
        busy = true
        status = 0
        scope.launch {
            try {
                when (action) {
                    StorySave.PUBLISH -> {
                        val rendered = withContext(Dispatchers.Default) { renderStoryCard(selected) }
                        val clip = selection?.let { exportStoryAudio(context, it) }
                        RankingAccount.publishOfficialStory(listOf(rendered), clip)
                        withContext(Dispatchers.IO) {
                            // Older drafts can contain several cards. Keep the unpublished cards for the next editing session.
                            val remaining = snapshot.drop(1).filter { it.ready }
                            runCatching {
                                if (remaining.isEmpty()) draft.delete() else writeDraft(remaining, selection)
                            }
                        }
                        onPublished()
                    }
                    StorySave.IMAGE -> {
                        withContext(Dispatchers.IO) { saveStoryImage(context.contentResolver, selected) }
                        status = R.string.nb_story_export_saved
                    }
                    StorySave.DRAFT -> {
                        withContext(Dispatchers.IO) {
                            writeDraft(snapshot, selection)
                        }
                        status = R.string.nb_story_draft_saved
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: OfficialStoryLimitException) {
                status = limitLabel
            } catch (_: Exception) {
                status = when (action) {
                    StorySave.PUBLISH -> R.string.nb_story_publish_error
                    StorySave.DRAFT -> R.string.nb_story_draft_error
                    StorySave.IMAGE -> R.string.nb_story_export_error
                }
            } finally {
                busy = false
            }
        }
    }

    val back = {
        when {
            choosingColor -> choosingColor = false
            choosingImage -> choosingImage = false
            audioDraft != null -> audioDraft = null
            textDraft != null -> textDraft = null
            !busy -> onDismiss()
        }
    }
    BackHandler(enabled = active, onBack = back)
    audioDraft?.let { clip ->
        StoryAudioEditor(clip, onDone = { audio = it; audioDraft = null; status = 0 },
            onRemove = { audio = null; audioDraft = null }, onClose = { audioDraft = null })
    }
    if (choosingColor) {
        StoryColorDialog(
            current = card.backgroundColor,
            onClose = { choosingColor = false },
            onColor = { color ->
                choosingColor = false
                update { it.copy(background = null, backgroundColor = color) }
            },
        )
    }
    if (choosingImage) {
        AlertDialog(
            onDismissRequest = { choosingImage = false },
            title = { Text(ui(R.string.nb_story_image)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = {
                        choosingImage = false
                        openCamera()
                    }, modifier = Modifier.fillMaxWidth()) { Text(ui(R.string.nb_story_camera)) }
                    TextButton(onClick = {
                        choosingImage = false
                        stickerPicker.launch("image/*")
                    }, modifier = Modifier.fillMaxWidth()) { Text(ui(R.string.nb_story_gallery)) }
                }
            },
            confirmButton = {
                TextButton(onClick = { choosingImage = false }) { Text(ui(R.string.nb_cancelar)) }
            },
        )
    }
    StoryScreenBackground {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            val editingText = textDraft
            Box(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 12.dp)) {
                val closeLabel = ui(if (editingText != null) R.string.nb_cancelar else R.string.nb_fechar)
                Box(Modifier.align(Alignment.CenterStart)) {
                    IconBtn(Ico.BACK, back, modifier = Modifier.semantics { contentDescription = closeLabel })
                }
                AnimatedNickBarTitle(
                    Modifier.align(Alignment.Center).fillMaxWidth()
                        .padding(horizontal = if (editingText != null) 108.dp else 52.dp),
                    title = ui(if (editingText != null) R.string.nb_story_tool_text else R.string.nb_story_editor),
                )
                if (editingText != null) {
                    FilledTonalButton(onClick = {
                        editSticker = false
                        update { old ->
                            if (newText) {
                                if (editingText.text.isBlank()) old
                                else {
                                    textIndex = old.texts.size
                                    old.copy(texts = old.texts + editingText)
                                }
                            } else {
                                val texts = old.texts.mapIndexedNotNull { index, layer ->
                                    if (index == textIndex) editingText.takeIf { it.text.isNotBlank() } else layer
                                }
                                textIndex = textIndex.coerceAtMost(texts.lastIndex.coerceAtLeast(0))
                                old.copy(texts = texts)
                            }
                        }
                        textDraft = null
                    }, modifier = Modifier.align(Alignment.CenterEnd)) { Text(ui(R.string.nb_story_done_text)) }
                }
            }
            if (editingText == null) {
                AnimatedVisibility(
                    visible = status != 0, enter = slideInVertically { -it } + fadeIn(),
                    exit = slideOutVertically { -it } + fadeOut(),
                ) {
                    if (status != 0) {
                        Text(ui(status), modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp)
                            .clip(RoundedCornerShape(16.dp)).background(PanelHi).padding(10.dp),
                            textAlign = TextAlign.Center, color = TextMain)
                    }
                }
                Text(
                    ui(when {
                        activeStories >= limit -> limitLabel
                        admin -> R.string.nb_story_expiry
                        else -> R.string.nb_story_community_public
                    }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                    textAlign = TextAlign.Center, color = TextMain, fontSize = 12.sp,
                )
            }
            if (editingText != null) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    StoryTextEditor(editingText) { textDraft = it }
                }
            } else {
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    BoxWithConstraints(
                        Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val width = minOf(maxWidth, maxHeight * (9f / 16f))
                        if (width > 0.dp) {
                            StoryArtworkPreview(
                                card, editingImage = editingImage, selectedText = selectedText,
                                modifier = Modifier.size(width, width * (16f / 9f)),
                                onStartTransform = {
                                    snapX.begin(if (editingImage) card.stickerX else selectedText?.x ?: 0.5f)
                                    snapY.begin(if (editingImage) card.stickerY else selectedText?.y ?: 0.5f)
                                    snapAngle.begin(if (editingImage) card.stickerAngle else selectedText?.angle ?: 0f)
                                },
                            ) { delta, zoom, rotation ->
                                if (ready && !busy) update { old ->
                                    if (editingImage && old.sticker != null) old.copy(
                                        stickerX = snapX.move(delta.x, -1f..2f),
                                        stickerY = snapY.move(delta.y, -1f..2f),
                                        stickerSize = (old.stickerSize * zoom).coerceIn(0.15f, MAX_IMAGE_SCALE),
                                        stickerAngle = snapAngle.move(rotation),
                                    ) else if (selectedText != null) old.copy(texts = old.texts.mapIndexed { index, layer ->
                                        if (index == textIndex) layer.copy(
                                            x = snapX.move(delta.x, 0.15f..0.85f),
                                            y = snapY.move(delta.y, 0.12f..0.88f),
                                            size = (layer.size * zoom).coerceIn(23f, 72f),
                                            angle = snapAngle.move(rotation),
                                        ) else layer
                                    }) else old
                                }
                            }
                        }
                        val toolEnabled = ready && !busy
                        Column(
                            Modifier.align(Alignment.CenterEnd).width(54.dp).fillMaxHeight()
                                .verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
                        ) {
                            StoryEditorTool(Ico.STORY_TEXT, ui(R.string.nb_story_add_text),
                                enabled = toolEnabled && card.texts.size < MAX_TEXT_LAYERS) {
                                newText = true
                                textDraft = StoryTextLayer()
                            }
                            StoryEditorTool(Ico.DISC, ui(R.string.nb_story_background_color), toolEnabled,
                                swatch = Color(card.backgroundColor ?: DEFAULT_STORY_COLOR)) { choosingColor = true }
                            StoryEditorTool(Ico.STORY_BACKGROUND, ui(R.string.nb_story_background), toolEnabled) {
                                backgroundPicker.launch("image/*")
                            }
                            StoryEditorTool(Ico.STORY_IMAGE, ui(R.string.nb_story_image),
                                toolEnabled && pendingCameraFile == null) { choosingImage = true }
                            StoryEditorTool(Ico.NOTE, ui(R.string.nb_story_audio), toolEnabled) {
                                audio?.let { audioDraft = it } ?: audioPicker.launch(arrayOf("audio/*"))
                            }
                            StoryEditorTool(Ico.DOWNLOAD, ui(R.string.nb_story_export_image), toolEnabled && card.ready) {
                                save(StorySave.IMAGE)
                            }
                        }
                    }
                    audio?.let {
                        TextButton(onClick = { audioPicker.launch(arrayOf("audio/*")) },
                            enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Text(ui(R.string.nb_story_audio_change, it.title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (card.ready) {
                        FlowRow(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        ) {
                            card.texts.indices.forEach { index ->
                                FilterChip(selected = !editSticker && textIndex == index, onClick = {
                                    if (!editSticker && textIndex == index) {
                                        newText = false
                                        textDraft = card.texts[index]
                                    } else { editSticker = false; textIndex = index }
                                }, enabled = !busy, label = { Text(ui(R.string.nb_story_text_layer, index + 1)) })
                            }
                            if (card.texts.isNotEmpty() && card.sticker != null) {
                                FilterChip(selected = editSticker, onClick = { editSticker = true }, enabled = !busy,
                                    label = { Text(ui(R.string.nb_story_move_image)) })
                            }
                            if (card.background != null || card.backgroundColor != null) TextButton(
                                onClick = { update { it.copy(background = null, backgroundColor = null) } }, enabled = !busy,
                            ) { Text(ui(R.string.nb_story_clear_background)) }
                            if (card.sticker != null) TextButton(onClick = {
                                editSticker = false
                                update { it.copy(sticker = null, stickerAngle = 0f) }
                            }, enabled = !busy) { Text(ui(R.string.nb_story_clear_image)) }
                        }
                    }
                }
                HorizontalDivider(color = PanelHi)
                Column(
                    Modifier.fillMaxWidth().background(Bg.copy(alpha = 0.8f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { save(StorySave.DRAFT) }, enabled = ready && !busy, modifier = Modifier.weight(1f)) {
                            Text(ui(R.string.nb_story_save_draft), textAlign = TextAlign.Center)
                        }
                        FilledTonalButton(
                            onClick = { save(StorySave.PUBLISH) },
                            enabled = ready && !busy && activeStories < limit && card.ready,
                            modifier = Modifier.weight(1f),
                        ) { Text(ui(R.string.nb_story_publish), textAlign = TextAlign.Center) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryEditorTool(
    icon: Ico,
    label: String,
    enabled: Boolean,
    swatch: Color? = null,
    onClick: () -> Unit,
) {
    val foreground = if (enabled) TextMain else TextDim.copy(alpha = 0.6f)
    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .background(Panel.copy(alpha = 0.94f)).border(1.dp, Accent.copy(alpha = 0.34f), CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (swatch == null) {
            PlayerIcon(icon, foreground, Modifier.size(20.dp))
        } else {
            Box(Modifier.size(23.dp).clip(CircleShape).background(swatch).border(1.dp, foreground, CircleShape))
        }
    }
}
