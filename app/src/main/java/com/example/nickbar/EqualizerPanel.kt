package com.example.nickbar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import java.util.Locale
import kotlin.math.roundToInt

@UnstableApi
@Composable
internal fun EqualizerPanel(eq: NickEqualizer, close: () -> Unit) {
    val bands = eq.bands.value
    val enabled = eq.enabled.value
    var reverbMenu by remember { mutableStateOf(false) }
    var selectedPreset by remember(eq.output.value, eq.automaticProfiles.value) { mutableStateOf<EqPreset?>(null) }

    NickBarDialog(
        onDismissRequest = { eq.saveBands(); close() },
        title = { Text(ui(R.string.nb_equalizador)) },
        containerColor = Panel,
        titleContentColor = TextMain,
        textContentColor = TextMain,
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(ui(R.string.nb_ajuste_de_frequencias), Modifier.weight(1f), color = TextMain)
                    Switch(checked = enabled, enabled = bands.isNotEmpty(), onCheckedChange = eq::setEnabled)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(ui(R.string.nb_output_profiles), color = TextMain)
                        Text(ui(eq.output.value.label), color = TextDim, fontSize = 12.sp)
                    }
                    Switch(checked = eq.automaticProfiles.value, onCheckedChange = eq::setAutomaticProfiles)
                }
                if (bands.isEmpty()) {
                    Text(ui(R.string.nb_equalizador_indisponivel_nesta_sessao_inicie_uma_faixa_e_tente_novamen), color = TextDim)
                } else {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (preset in EqPreset.entries) {
                            FilterChip(
                                selected = preset == selectedPreset,
                                enabled = enabled,
                                onClick = { eq.preset(preset); selectedPreset = preset },
                                label = { Text(localizedLabel(preset.label)) },
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        bands.forEachIndexed { index, band ->
                            EqBandSlider(band, eq.limits.value, enabled, finish = eq::saveBands) {
                                selectedPreset = null
                                eq.adjust(index, it)
                            }
                        }
                    }
                }
                Box {
                    SettingsButton(onClick = { reverbMenu = true }) {
                        Text(ui(R.string.nb_reverberacao_1_s, localizedLabel(reverbLabels[eq.reverbIndex.intValue])))
                    }
                    NickBarMenu(expanded = reverbMenu, onDismissRequest = { reverbMenu = false }) {
                        reverbLabels.forEachIndexed { index, label ->
                            DropdownMenuItem(
                                text = { Text(localizedLabel(label), color = if (index == eq.reverbIndex.intValue) Accent else TextMain) },
                                onClick = { eq.useReverb(index); reverbMenu = false },
                            )
                        }
                    }
                }
                if (eq.reverbFailed.value) Text(ui(R.string.nb_reverberacao_indisponivel_neste_aparelho), color = TextDim)
            }
        },
        confirmButton = { NbTextButton(onClick = { eq.saveBands(); close() }) { Text(ui(R.string.nb_concluir)) } },
    )
}

@Composable
private fun EqBandSlider(band: EqBand, range: IntRange, enabled: Boolean, finish: () -> Unit, change: (Int) -> Unit) {
    val onChange by rememberUpdatedState(change)
    val onFinish by rememberUpdatedState(finish)
    val span = (range.last - range.first).coerceAtLeast(1)
    val frequency = if (band.frequency < 1000) "${band.frequency} Hz"
        else "${"%.1f".format(Locale.ROOT, band.frequency / 1000f).removeSuffix(".0")} kHz"
    val accent = if (enabled) Accent else TextDim
    val rail = TextMain.copy(alpha = if (enabled) 0.58f else 0.40f)

    Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("%+.1f dB".format(Locale.ROOT, band.millibels / 100f), color = accent, fontSize = 10.sp)
        val gesture = if (!enabled) Modifier else Modifier.pointerInput(range) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val inset = 10.dp.toPx()
                fun adjust(y: Float) {
                    val fraction = ((y - inset) / (size.height - 2f * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    onChange(((range.last - fraction * span) / 50f).roundToInt() * 50)
                }
                down.consume()
                adjust(down.position.y)
                try {
                    while (true) {
                        val event = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!event.pressed) break
                        if (event.position.y != event.previousPosition.y) {
                            adjust(event.position.y)
                            event.consume()
                        }
                    }
                } finally {
                    onFinish()
                }
            }
        }
        Canvas(
            Modifier.fillMaxWidth().height(164.dp).then(gesture).semantics {
                contentDescription = frequency
                progressBarRangeInfo = ProgressBarRangeInfo(band.millibels / 100f, range.first / 100f..range.last / 100f)
                if (enabled) setProgress {
                    change((it * 100).roundToInt())
                    finish()
                    true
                }
            },
        ) {
            val x = size.width / 2f
            val top = 10.dp.toPx()
            val bottom = size.height - top
            val y = top + (bottom - top) * (range.last - band.millibels) / span
            val zero = top + (bottom - top) * range.last / span
            drawLine(rail, Offset(x, top), Offset(x, bottom), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            drawLine(rail, Offset(x - 7.dp.toPx(), zero), Offset(x + 7.dp.toPx(), zero),
                strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round)
            if (enabled && y != zero) {
                drawLine(accent, Offset(x, zero), Offset(x, y),
                    strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
            }
            drawCircle(accent, 6.dp.toPx(), Offset(x, y))
        }
        Text(frequency, color = TextDim, fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp))
    }
}
