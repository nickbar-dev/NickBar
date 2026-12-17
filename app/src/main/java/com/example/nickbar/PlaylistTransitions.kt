package com.example.nickbar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import kotlin.math.roundToInt

@UnstableApi
@Composable
internal fun PlaylistTransitions(
    playlist: Playlist,
    tracks: List<Track>,
    settings: PlaybackPreferences,
    onEdit: (Track, Track) -> Unit,
    close: () -> Unit,
) {
    val revision = settings.mixRevision.intValue
    val transitions = remember(playlist.id, tracks, revision) {
        tracks.zipWithNext().map { (from, to) ->
            Triple(from, to, settings.savedPlaylistMix(playlist.id, from.id, to.id))
        }
    }
    NickBarDialog(
        onDismissRequest = close,
        title = { Text(ui(R.string.nb_transicoes_1_s, playlist.name), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(transitions) { (from, to, custom) ->
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(from.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text("→ ${to.title}", maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextDim)
                        NbTextButton(onClick = { onEdit(from, to) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            Text(when {
                                custom?.overlapMs == 0L -> ui(R.string.nb_mix_no_mix)
                                custom != null -> ui(R.string.nb_mix_custom, mixTime(custom.overlapMs))
                                else -> ui(R.string.nb_ajuste_global_editar)
                            })
                        }
                    }
                    HorizontalDivider(color = PanelHi)
                }
            }
        },
        confirmButton = { NbTextButton(onClick = close) { Text(ui(R.string.nb_fechar)) } },
    )
}

@Composable
internal fun CrossfadeSlider(seconds: Int, enabled: Boolean = true, onChange: (Int) -> Unit) {
    Slider(
        value = seconds.toFloat(),
        onValueChange = { onChange(it.roundToInt()) },
        enabled = enabled,
        valueRange = 0f..20f,
        steps = 19,
    )
}

@UnstableApi
@Composable
internal fun CrossfadeSettings(settings: PlaybackPreferences, close: () -> Unit) {
    var enabled by remember { mutableStateOf(settings.crossfadeEnabled.value) }
    var seconds by remember { mutableIntStateOf(settings.crossfadeSeconds.intValue) }
    NickBarDialog(
        onDismissRequest = close,
        title = { Text(ui(R.string.nb_configuracoes_de_reproducao)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.foundation.layout.Row(
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Text("Crossfade", modifier = Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Text(ui(R.string.nb_sobreposicao_entre_faixas_1_ss, seconds), color = TextDim)
                CrossfadeSlider(seconds, enabled) { seconds = it }
            }
        },
        confirmButton = {
            NbTextButton(onClick = { settings.setCrossfade(enabled, seconds); close() }) { Text(ui(R.string.nb_salvar)) }
        },
        dismissButton = { NbTextButton(onClick = close) { Text(ui(R.string.nb_cancelar)) } },
    )
}
