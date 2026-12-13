package com.example.nickbar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi

@UnstableApi
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackSettings(settings: PlaybackPreferences) {
    var showTimer by remember { mutableStateOf(false) }
    val running = settings.timerDeadline.longValue > 0 || settings.timerUntilTrackEnd.value
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("ReplayGain", color = TextMain, fontSize = 16.sp)
        SettingsHint(ui(R.string.nb_settings_replaygain_help))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (mode in ReplayGainMode.entries) {
                FilterChip(
                    selected = settings.replayGainMode.value == mode,
                    onClick = { settings.setReplayGain(mode) },
                    label = { Text(localizedLabel(mode.label)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        SettingsButton(onClick = { showTimer = true }) {
            Text(if (running) ui(R.string.nb_temporizador_de_sono_ativo) else ui(R.string.nb_temporizador_de_sono))
        }
        SettingsHint(ui(R.string.nb_settings_timer_help))
    }
    if (showTimer) {
        var enabled by remember { mutableStateOf(running) }
        var untilEnd by remember { mutableStateOf(settings.timerUntilTrackEnd.value) }
        var minutes by remember { mutableStateOf(settings.timerMinutes.intValue.toString()) }
        val duration = minutes.toIntOrNull()
        val validDuration = duration != null && duration in 1..180
        NickBarDialog(
            onDismissRequest = { showTimer = false },
            title = { Text(ui(R.string.nb_temporizador_de_sono)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(ui(R.string.nb_ativar_temporizador), modifier = Modifier.weight(1f))
                        Switch(checked = enabled, onCheckedChange = { enabled = it })
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(selected = !untilEnd, onClick = { untilEnd = false },
                            label = { Text(ui(R.string.nb_em_minutos)) }, modifier = Modifier.heightIn(min = 48.dp))
                        FilterChip(selected = untilEnd, onClick = { untilEnd = true },
                            label = { Text(ui(R.string.nb_fim_da_faixa)) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                    if (!untilEnd) {
                        OutlinedTextField(
                            value = minutes,
                            onValueChange = { value -> minutes = value.filter(Char::isDigit).take(3) },
                            label = { Text(ui(R.string.nb_minutos_1_a_180)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = validDuration || untilEnd || !enabled,
                    onClick = {
                        settings.setTimer(
                            duration?.takeIf { validDuration } ?: settings.timerMinutes.intValue,
                            enabled,
                            untilEnd,
                        )
                        showTimer = false
                    },
                ) { Text(ui(R.string.nb_salvar)) }
            },
            dismissButton = { TextButton(onClick = { showTimer = false }) { Text(ui(R.string.nb_cancelar)) } },
        )
    }
}
