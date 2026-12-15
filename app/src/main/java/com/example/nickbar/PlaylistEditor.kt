package com.example.nickbar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

internal object PlaylistArtwork {
    private val filename = Regex("playlist-[a-f0-9-]{36}\\.jpg")
    fun file(context: Context, name: String?): File? =
        name?.takeIf(filename::matches)?.let { File(context.filesDir, it) }

    fun delete(context: Context, name: String?) {
        file(context, name)?.delete()
    }

    fun preview(context: Context, uri: Uri): ImageBitmap = decode(context, uri, 280).asImageBitmap()

    private fun decode(context: Context, uri: Uri, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val scale = minOf(1f, maxSide.toFloat() / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1),
            )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    fun save(context: Context, uri: Uri): String {
        val bitmap = decode(context, uri, 720)
        val name = "playlist-${UUID.randomUUID()}.jpg"
        val target = checkNotNull(file(context, name))
        try {
            target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            return name
        } catch (error: Exception) {
            target.delete()
            throw error
        } finally {
            bitmap.recycle()
        }
    }
}

@Composable
internal fun PlaylistCover(playlist: Playlist, fallback: Track?, size: Dp) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, playlist.cover, size) {
        value = withContext(Dispatchers.IO) {
            PlaylistArtwork.file(context, playlist.cover)?.let {
                val options = BitmapFactory.Options().apply { inSampleSize = if (size <= 64.dp) 4 else 2 }
                BitmapFactory.decodeFile(it.path, options)?.asImageBitmap()
            }
        }
    }
    val artwork = image
    if (artwork == null) Cover(fallback, size)
    else Image(artwork, null, Modifier.size(size).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaylistEditor(
    vm: PlayerViewModel,
    playlist: Playlist? = null,
    smart: Boolean = playlist?.smartRules != null,
    initialTracks: List<Long> = emptyList(),
    fromQueue: Boolean = false,
    skippedOnline: Boolean = false,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = playlist?.id
    val oldRules = playlist?.smartRules
    val coverShape = RoundedCornerShape(18.dp)
    var name by rememberSaveable(id) { mutableStateOf(playlist?.name.orEmpty()) }
    var description by rememberSaveable(id) { mutableStateOf(playlist?.description.orEmpty()) }
    var picked by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var removeCover by rememberSaveable(id) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var preview by remember(id, picked, removeCover) { mutableStateOf<ImageBitmap?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            picked = uri.toString()
            removeCover = false
            failed = false
        }
    }
    LaunchedEffect(id, picked, removeCover) {
        val candidate = picked
        if (candidate != null) {
            try {
                preview = withContext(Dispatchers.IO) { PlaylistArtwork.preview(context, Uri.parse(candidate)) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed = true
            }
        } else if (!removeCover) {
            preview = withContext(Dispatchers.IO) {
                PlaylistArtwork.file(context, playlist?.cover)?.let {
                    BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap()
                }
            }
        }
    }

    var formats by rememberSaveable(id) { mutableStateOf(ArrayList(oldRules?.formats.orEmpty())) }
    var formatsOpen by rememberSaveable(id) { mutableStateOf(false) }
    var favorites by rememberSaveable(id) { mutableStateOf(oldRules?.favoritesOnly == true) }
    var added by rememberSaveable(id) { mutableStateOf(oldRules?.addedDays?.takeIf { it > 0 }?.toString().orEmpty()) }
    var unplayed by rememberSaveable(id) { mutableStateOf(oldRules?.unplayedDays?.takeIf { it > 0 }?.toString().orEmpty()) }
    val addedDays = added.toIntOrNull() ?: 0
    val unplayedDays = unplayed.toIntOrNull() ?: 0
    val formatOptions = remember(smart, vm.tracks) {
        if (!smart) emptyList()
        else (MusicFolders.audioExtensions + vm.tracks.map(Track::format))
            .mapNotNull(::smartFormatKey).distinct().sorted()
    }
    val title = when {
        fromQueue -> R.string.nb_queue_save_playlist
        playlist != null -> R.string.nb_editar_playlist
        smart -> R.string.nb_smart_playlist
        else -> R.string.nb_nova_playlist
    }

    NickBarDialog(
        onDismissRequest = { if (!saving) dismiss() },
        title = { Text(ui(title), Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(116.dp).clip(coverShape).background(PanelHi)
                        .border(1.dp, Accent.copy(alpha = 0.45f), coverShape),
                    contentAlignment = Alignment.Center,
                ) {
                    val image = preview
                    if (image == null) PlayerIcon(Ico.DISC, TextDim, Modifier.size(38.dp))
                    else Image(image, ui(R.string.nb_playlist_cover_preview), Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop)
                }
                OutlinedButton(enabled = !saving, onClick = { picker.launch("image/*") },
                    modifier = Modifier.fillMaxWidth()) {
                    Text(ui(R.string.nb_escolher_capa))
                }
                if (picked != null && preview != null) {
                    Text(ui(R.string.nb_imagem_escolhida), color = Accent, textAlign = TextAlign.Center)
                }
                if (picked != null || (!removeCover && playlist?.cover != null)) {
                    TextButton(enabled = !saving, onClick = {
                        picked = null
                        removeCover = true
                        failed = false
                    }) { Text(ui(R.string.nb_remover_capa)) }
                }
                if (failed) Text(ui(R.string.nb_nao_foi_possivel_ler_a_imagem_escolha_outra_capa))
                if (skippedOnline) Text(ui(R.string.nb_queue_playlist_local_only), color = TextDim)
                OutlinedTextField(name, { name = it.take(100) }, label = { Text(ui(R.string.nb_nome_da_playlist)) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = id != FAVORITES_ID && !saving)
                OutlinedTextField(description, { description = it.take(500) }, label = { Text(ui(R.string.nb_descricao)) },
                    modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4, enabled = !saving)

                if (smart) {
                    Text(ui(R.string.nb_smart_rule_help), color = TextDim)
                    OutlinedButton(onClick = { formatsOpen = !formatsOpen }, enabled = !saving,
                        modifier = Modifier.fillMaxWidth()) {
                        Text(ui(R.string.nb_smart_formats))
                    }
                    if (formats.isNotEmpty()) {
                        Text(formats.joinToString(" · "), color = Accent, textAlign = TextAlign.Center)
                    }
                    if (formatsOpen) {
                        Text(ui(R.string.nb_smart_formats_limit, SMART_FORMAT_LIMIT), color = TextDim)
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = formats.isEmpty(), enabled = !saving,
                                onClick = { formats = arrayListOf() }, label = { Text(ui(R.string.nb_smart_any_format)) })
                            (formatOptions + formats).distinct().sorted().forEach { option ->
                                val chosen = option in formats
                                FilterChip(
                                    selected = chosen, enabled = !saving && (chosen || formats.size < SMART_FORMAT_LIMIT),
                                    onClick = { formats = ArrayList(if (chosen) formats - option else formats + option) },
                                    label = { Text(option) },
                                )
                            }
                        }
                    }
                    OutlinedTextField(added, { added = it.filter { c -> c in '0'..'9' }.take(3) },
                        modifier = Modifier.fillMaxWidth(), label = { Text(ui(R.string.nb_smart_added_days)) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = addedDays > 365, enabled = !saving)
                    OutlinedTextField(unplayed, { unplayed = it.filter { c -> c in '0'..'9' }.take(3) },
                        modifier = Modifier.fillMaxWidth(), label = { Text(ui(R.string.nb_smart_unplayed_days)) },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = unplayedDays > 365, enabled = !saving)
                    Row(Modifier.fillMaxWidth().padding(bottom = 3.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(ui(R.string.nb_smart_favorites), Modifier.weight(1f))
                        Switch(checked = favorites, onCheckedChange = { favorites = it }, enabled = !saving)
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(
                enabled = !saving && name.isNotBlank() && (picked == null || preview != null) &&
                    addedDays <= 365 && unplayedDays <= 365,
                onClick = {
                    saving = true
                    failed = false
                    val uri = picked
                    val rules = if (smart) SmartRules(formats.toList(), addedDays, favorites, unplayedDays) else null
                    scope.launch {
                        var newCover: String? = null
                        var committed = false
                        try {
                            if (uri != null) withContext(Dispatchers.IO) {
                                newCover = PlaylistArtwork.save(context, Uri.parse(uri))
                            }
                            val cover = newCover ?: playlist?.cover.takeUnless { removeCover }
                            vm.savePlaylist(id, name, description, cover, rules, initialTracks)
                            committed = true
                            dismiss()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            if (!committed && newCover != null) withContext(NonCancellable + Dispatchers.IO) {
                                PlaylistArtwork.delete(context, newCover)
                            }
                            saving = false
                        }
                    }
                },
            ) {
                Text(ui(if (saving) R.string.nb_salvando else if (id == null) R.string.nb_criar else R.string.nb_salvar))
            }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = dismiss) { Text(ui(R.string.nb_cancelar)) } },
    )
}
