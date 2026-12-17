package com.example.nickbar

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@UnstableApi
@Composable
internal fun TrackTagsDialog(vm: PlayerViewModel, track: Track) {
    val context = LocalContext.current
    var title by rememberSaveable(track.id) { mutableStateOf(track.title) }
    var artist by rememberSaveable(track.id) { mutableStateOf(track.artist) }
    var album by rememberSaveable(track.id) { mutableStateOf(track.album) }
    var genre by rememberSaveable(track.id) { mutableStateOf(track.genre) }
    var artwork by rememberSaveable(track.id) { mutableStateOf<Uri?>(null) }
    var awaitingPermission by rememberSaveable(track.id) { mutableStateOf(false) }
    val image by produceState<ImageBitmap?>(null, artwork) {
        value = artwork?.let { uri ->
            withContext(Dispatchers.IO) {
                runCatching { AudioTagWriter.decodeCover(context, uri, 256).asImageBitmap() }.getOrNull()
            }
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) artwork = uri
    }
    var showExtra by rememberSaveable(track.id) { mutableStateOf(false) }
    var extraDraft by rememberSaveable(track.id) { mutableStateOf(hashMapOf<String, String>()) }
    var loadExtra by rememberSaveable(track.id) { mutableStateOf(false) }
    val extraResult by produceState<Result<Map<ExtraAudioTag, String>>?>(null, track, loadExtra) {
        if (loadExtra) {
            value = withContext(Dispatchers.IO) {
                runCatching { AudioTagWriter.readExtraTags(context, track) }
            }
        }
    }
    val extraValues = extraResult?.getOrNull()
    val extraTags = extraValues.orEmpty().mapNotNull { (field, original) ->
        val value = extraDraft[field.name]?.trim() ?: return@mapNotNull null
        if (value == original) null
        else field to if (field == ExtraAudioTag.BPM) value.replace(',', '.') else value
    }.toMap()
    val invalidNumbers = extraTags.any { (field, value) ->
        field != ExtraAudioTag.BPM && field.numeric && value.isNotEmpty() && (value.toIntOrNull() ?: 0) <= 0
    }
    val invalidBpm = extraTags[ExtraAudioTag.BPM]?.let { !AudioTagWriter.validTempoEdit(track, it) } ?: false
    val edit = AudioTagEdit(title.trim(), artist.trim(), album.trim(), genre.trim(), artwork, extraTags)
    val editsAudio = edit.title != track.title || edit.artist != track.artist ||
        edit.album != track.album || edit.genre != track.genre || artwork != null || extraTags.isNotEmpty()
    fun save() = vm.saveTags(track, edit)
    val alternativePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        awaitingPermission = false
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { vm.saveTags(track, edit, it) }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        awaitingPermission = false
        if (it.resultCode == Activity.RESULT_OK) save()
        else vm.tagError = ui(R.string.nb_tag_no_access)
    }
    val idle = !vm.savingTags && !awaitingPermission
    val enabled = idle && AudioTagWriter.supports(track)
    val canSave = enabled && !invalidNumbers && !invalidBpm && (extraDraft.isEmpty() || extraValues != null) && editsAudio && title.isNotBlank() && (artwork == null || image != null)
    val close = { if (!vm.savingTags && !awaitingPermission) vm.closeTagEditor() }

    NickBarDialog(
        onDismissRequest = close,
        title = { Text(ui(R.string.nb_editar_etiquetas)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    ui(if (AudioTagWriter.supports(track)) R.string.nb_tag_edit_file else R.string.nb_tag_unsupported),
                    color = TextDim, fontSize = 12.sp,
                )
                if (image != null) {
                    Image(image!!, contentDescription = ui(R.string.nb_escolher_capa), modifier = Modifier.size(72.dp))
                } else {
                    Cover(track, 72.dp)
                }
                NbTonalButton(onClick = { imagePicker.launch("image/*") }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                    Text(ui(R.string.nb_escolher_capa))
                }
                if (artwork != null && image == null) Text(ui(R.string.nb_tag_image_unavailable), color = TextDim)
                NbField(title, { title = it }, label = { Text(ui(R.string.nb_titulo)) }, singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
                NbField(artist, { artist = it }, label = { Text(ui(R.string.nb_artista)) }, singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
                NbField(album, { album = it }, label = { Text(ui(R.string.nb_album)) }, singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
                NbField(genre, { genre = it }, label = { Text(ui(R.string.nb_genero)) }, singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
                NbTextButton(enabled = enabled, onClick = {
                    showExtra = !showExtra
                    if (showExtra) loadExtra = true
                }) {
                    Text(ui(if (showExtra) R.string.nb_tag_hide_extra else R.string.nb_tag_show_extra))
                }
                if (showExtra) {
                    if (extraValues == null) {
                        Text(ui(if (extraResult == null) R.string.nb_tag_loading_extra else R.string.nb_tag_read_extra_failed), color = TextDim)
                    } else for ((field, original) in extraValues) {
                        val value = extraDraft[field.name] ?: original
                        NbField(
                            value = value,
                            onValueChange = { next ->
                                extraDraft = HashMap(extraDraft).apply { put(field.name, next) }
                            },
                            label = { Text(ui(field.label)) },
                            singleLine = field != ExtraAudioTag.COMMENT,
                            minLines = if (field == ExtraAudioTag.COMMENT) 2 else 1,
                            keyboardOptions = KeyboardOptions(keyboardType = when {
                                field == ExtraAudioTag.BPM && AudioTagWriter.allowsFractionalTempo(track) -> KeyboardType.Decimal
                                field.numeric -> KeyboardType.Number
                                else -> KeyboardType.Text
                            }),
                            isError = field == ExtraAudioTag.BPM && invalidBpm,
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (invalidNumbers) Text(ui(R.string.nb_tag_invalid_number), color = TextDim)
                    if (invalidBpm) Text(ui(
                        if (AudioTagWriter.allowsFractionalTempo(track)) R.string.nb_tag_invalid_bpm
                        else R.string.nb_tag_invalid_bpm_integer,
                    ), color = TextDim)
                }
                vm.tagError?.let { Text(it, color = TextMain) }
                if (AudioTagWriter.supports(track)) {
                    Text(ui(R.string.nb_tag_alternative_hint), color = TextDim, fontSize = 12.sp)
                    NbOutlinedButton(enabled = canSave, modifier = Modifier.fillMaxWidth(), onClick = {
                        vm.tagError = null
                        awaitingPermission = true
                        try {
                            alternativePicker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "*/*"
                                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "application/ogg", "application/octet-stream"))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                            })
                        } catch (_: Exception) {
                            awaitingPermission = false
                            vm.tagError = ui(R.string.nb_tag_no_access)
                        }
                    }) { Text(ui(R.string.nb_tag_alternative)) }
                }
            }
        },
        confirmButton = {
            NbButton(enabled = canSave, onClick = {
                vm.tagError = null
                if (track.uri.authority == MediaStore.AUTHORITY) {
                    try {
                        val request = MediaStore.createWriteRequest(context.contentResolver, listOf(track.uri))
                        awaitingPermission = true
                        permission.launch(IntentSenderRequest.Builder(request.intentSender).build())
                    } catch (_: Exception) {
                        awaitingPermission = false
                        vm.tagError = ui(R.string.nb_tag_no_access)
                    }
                } else save()
            }) {
                Text(ui(if (vm.savingTags) R.string.nb_salvando else R.string.nb_salvar))
            }
        },
        dismissButton = {
            NbTextButton(onClick = close, enabled = !vm.savingTags && !awaitingPermission) { Text(ui(R.string.nb_cancelar)) }
        },
    )
}
