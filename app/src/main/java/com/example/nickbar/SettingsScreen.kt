package com.example.nickbar

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import kotlin.math.roundToInt

private enum class SettingsSection(val titleRes: Int, val summaryRes: Int, val introRes: Int? = null) {
    LIBRARY(R.string.nb_biblioteca, R.string.nb_pastas_de_musicas_e_atualizacao_da_lista, R.string.nb_settings_library_intro),
    PLAYBACK(R.string.nb_reproducao, R.string.nb_crossfade_replaygain_e_temporizador_de_sono, R.string.nb_settings_playback_intro),
    VISUALIZER(R.string.nb_visualizador, R.string.nb_barras_espectrograma_e_escala, R.string.nb_settings_visualizer_intro),
    APPEARANCE(R.string.nb_aparencia, R.string.nb_cores_wallpaper_e_opacidade, R.string.nb_settings_appearance_intro),
    LANGUAGE(R.string.nb_idioma, R.string.nb_idioma_da_interface, R.string.nb_settings_language_intro),
    BACKUP(R.string.nb_backup, R.string.nb_importar_e_exportar_os_dados_do_nickbar, R.string.nb_settings_backup_intro),
    RANKING(R.string.nb_rank_title, R.string.nb_rank_summary, R.string.nb_settings_ranking_intro),
    ABOUT(R.string.nb_about, R.string.nb_about_summary),
}

@UnstableApi
@Composable
internal fun SettingsScreen(
    vm: PlayerViewModel,
    active: Boolean,
    importingWallpaper: Boolean,
    onPickWallpaper: () -> Unit,
    onPickFolder: () -> Unit,
    onPickLyricsFolder: () -> Unit,
    onRequestAudio: () -> Unit,
    audioGranted: Boolean,
    backupBusy: Boolean,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onCheckUpdate: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var section by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    var showPlaybackConfig by rememberSaveable { mutableStateOf(false) }
    val back: () -> Unit = { if (section == null) onClose() else section = null }
    BackHandler(enabled = active, onBack = back)
    if (showPlaybackConfig && section == SettingsSection.PLAYBACK) {
        CrossfadeSettings(vm.playbackSettings) { showPlaybackConfig = false }
    }
    CompositionLocalProvider(LocalContentColor provides TextMain) {
        Column(Modifier.fillMaxSize().background(Bg).themeBackdrop(visible = active).safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBtn(Ico.BACK, back, boxSize = 48.dp)
                Text(
                    ui(section?.titleRes ?: R.string.nb_configuracoes),
                    modifier = Modifier.padding(start = 8.dp),
                    color = TextMain, fontWeight = FontWeight.Bold, fontSize = 24.sp,
                )
            }
            HorizontalDivider(color = PanelHi)
            AnimatedContent(
                targetState = section,
                modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds(),
                transitionSpec = { pageMotion(targetState != null) },
                label = "Settings section",
            ) { currentSection ->
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    currentSection?.introRes?.let { SettingsHint(ui(it)) }
                    when (currentSection) {
                        null -> for (entry in SettingsSection.entries) {
                            Row(
                                Modifier.fillMaxWidth().clickable { section = entry }.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(ui(entry.titleRes), color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                    Text(ui(entry.summaryRes), color = TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                                }
                                Text("›", color = Accent, fontSize = 22.sp, modifier = Modifier.padding(start = 12.dp))
                            }
                            HorizontalDivider(color = PanelHi)
                        }
                        SettingsSection.LIBRARY -> LibrarySettings(
                            vm, audioGranted, onPickFolder, onPickLyricsFolder, onRequestAudio,
                        )
                        SettingsSection.PLAYBACK -> {
                            SettingsButton(
                                onClick = { showPlaybackConfig = true },
                            ) { Text("Crossfade") }
                            SettingsHint(ui(R.string.nb_settings_crossfade_help))
                            SettingsDivider()
                            PlaybackSettings(vm.playbackSettings)
                            SettingsDivider()
                            Row(Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(ui(R.string.nb_resume_setting), color = TextMain, modifier = Modifier.weight(1f))
                                Switch(checked = vm.playbackSettings.resumeEnabled.value,
                                    onCheckedChange = vm.playbackSettings::setResumeEnabled)
                            }
                            SettingsHint(ui(R.string.nb_settings_resume_help))
                            SettingsDivider()
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(ui(R.string.nb_discover_discord_cover), modifier = Modifier.weight(1f))
                                Switch(checked = DiscordPresence.showCover,
                                    onCheckedChange = { DiscordPresence.setShowCover(context, it) })
                            }
                            SettingsHint(ui(R.string.nb_discover_discord_cover_help))
                        }
                        SettingsSection.VISUALIZER -> {
                            Row(Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(ui(R.string.nb_show_visualizer), modifier = Modifier.weight(1f))
                                Switch(checked = vm.visualizerEnabled, onCheckedChange = vm::changeVisualizerEnabled)
                            }
                            SettingsHint(ui(R.string.nb_settings_visualizer_toggle_help))
                            SettingsDivider()
                            SettingsChoice(ui(R.string.nb_barras), vm.visualizer == Viz.BARS) { vm.changeVisualizer(Viz.BARS) }
                            SettingsHint(ui(R.string.nb_settings_bars_help))
                            SettingsChoice(ui(R.string.nb_espectrograma), vm.visualizer == Viz.SPECTROGRAM) {
                                vm.changeVisualizer(Viz.SPECTROGRAM)
                            }
                            SettingsHint(ui(R.string.nb_settings_spectrogram_help))

                            SettingsDivider()
                            SettingsLabel(ui(R.string.nb_escala_do_espectrograma))
                            SettingsHint(ui(R.string.nb_settings_scale_help))
                            SettingsChoice(ui(R.string.nb_logaritmica), vm.logScale) { vm.changeLogScale(true) }
                            SettingsChoice("Linear", !vm.logScale) { vm.changeLogScale(false) }
                        }
                        SettingsSection.APPEARANCE -> {
                            NickTheme.entries.filter { it != NickTheme.WALLPAPER }.chunked(2).forEach { pair ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { theme ->
                                        FilterChip(selected = NickThemeStore.selected.value == theme,
                                            onClick = { NickThemeStore.choose(context, theme) },
                                            label = { Text(localizedLabel(theme.label), color = theme.accent) },
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = PanelHi, containerColor = Panel))
                                    }
                                }
                            }
                            SettingsDivider()
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(ui(R.string.nb_theme_background_motion), modifier = Modifier.weight(1f))
                                Switch(
                                    checked = NickThemeStore.backdropAnimated.value,
                                    onCheckedChange = { NickThemeStore.saveBackdropAnimation(context, it) },
                                )
                            }
                            SettingsDivider()
                            val wallpaper = NickThemeStore.wallpaper.value
                            val wallpaperSelected = NickThemeStore.selected.value == NickTheme.WALLPAPER
                            if (wallpaper != null) {
                                SettingsChoice(localizedLabel(NickTheme.WALLPAPER.label), wallpaperSelected) {
                                    NickThemeStore.choose(context, NickTheme.WALLPAPER)
                                }
                            }
                            SettingsButton(
                                onClick = onPickWallpaper,
                                enabled = !importingWallpaper,
                            ) {
                                Text(
                                    when {
                                        importingWallpaper -> ui(R.string.nb_carregando_imagem)
                                        wallpaper == null -> ui(R.string.nb_escolher_wallpaper)
                                        else -> ui(R.string.nb_trocar_wallpaper)
                                    },
                                )
                            }
                            if (wallpaperSelected && wallpaper != null) {
                                val opacity = NickThemeStore.wallpaperOpacity.floatValue
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(ui(R.string.nb_opacidade_do_fundo_1_s, (opacity * 100f).roundToInt()), color = TextDim, fontSize = 13.sp)
                                    Slider(
                                        value = opacity,
                                        onValueChange = NickThemeStore::setWallpaperOpacity,
                                        valueRange = 0f..0.35f,
                                        onValueChangeFinished = { NickThemeStore.saveWallpaperOpacity(context) },
                                    )
                                }
                            }
                        }
                        SettingsSection.LANGUAGE -> {
                            val activity = context as? android.app.Activity
                            val selectedTag = AppLanguage.choice(context)
                            Column(
                                Modifier.fillMaxWidth().selectableGroup(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                for (option in DisplayLanguage.entries) {
                                    val selected = selectedTag == option.tag
                                    val name = if (option == DisplayLanguage.SYSTEM) {
                                        ui(R.string.nb_idioma_do_sistema)
                                    } else option.displayName
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .selectable(selected, role = Role.RadioButton) {
                                                if (activity != null && !selected) {
                                                    AppLanguage.choose(activity, option.tag)
                                                }
                                            }
                                            .heightIn(min = 56.dp)
                                            .padding(vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(option.flag, fontSize = 22.sp)
                                        Text(name, color = TextMain, modifier = Modifier.weight(1f))
                                        RadioButton(
                                            selected = selected,
                                            onClick = null,
                                            colors = RadioButtonDefaults.colors(selectedColor = Accent),
                                        )
                                    }
                                    HorizontalDivider(color = PanelHi)
                                }
                            }
                        }
                        SettingsSection.RANKING -> RankingAccountSettings(active && section == SettingsSection.RANKING)
                        SettingsSection.ABOUT -> AboutNickBar(onCheckUpdate)
                        SettingsSection.BACKUP -> {
                            SettingsButton(enabled = !backupBusy, onClick = onExportBackup) {
                                Text(ui(R.string.nb_exportar_backup))
                            }
                            SettingsHint(ui(R.string.nb_settings_export_help))
                            SettingsDivider()
                            SettingsButton(enabled = !backupBusy, onClick = onImportBackup) {
                                Text(ui(R.string.nb_importar_backup))
                            }
                            SettingsHint(ui(R.string.nb_settings_import_help))
                        }
                    }
                }
            }
        }
    }
}

@UnstableApi
@Composable
private fun LibrarySettings(
    vm: PlayerViewModel,
    audioGranted: Boolean,
    onPickFolder: () -> Unit,
    onPickLyricsFolder: () -> Unit,
    onRequestAudio: () -> Unit,
) {
    val folders = vm.musicFolders
    SettingsLabel(ui(R.string.nb_pastas_de_musicas))
    Text(
        if (folders.isEmpty()) ui(R.string.nb_biblioteca_do_aparelho)
        else ui(R.string.nb_1_s_de_2_s_pastas, folders.size, MAX_MUSIC_FOLDERS),
        color = TextDim, fontSize = 14.sp,
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((index, folder) in folders.withIndex()) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    musicFolderLabel(folder),
                    modifier = Modifier.weight(1f),
                    color = TextMain,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    maxLines = 3,
                    fontSize = 15.sp,
                )
                SettingsButton(
                    onClick = { vm.removeMusicFolder(folder) },
                    modifier = Modifier.weight(1f),
                ) { Text(ui(R.string.nb_remover), textAlign = TextAlign.Center) }
            }
            if (index < folders.lastIndex) HorizontalDivider(color = PanelHi)
        }
    }
    SettingsDivider()
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsButton(
            enabled = folders.size < MAX_MUSIC_FOLDERS,
            onClick = onPickFolder,
            modifier = Modifier.weight(1f),
        ) { Text(ui(R.string.nb_adicionar_pasta), textAlign = TextAlign.Center) }
        SettingsButton(
            enabled = !vm.libraryLoading && (audioGranted || folders.isNotEmpty()),
            onClick = { vm.load(audioGranted, refresh = true) },
            modifier = Modifier.weight(1f),
        ) { Text(ui(R.string.nb_atualizar_biblioteca), textAlign = TextAlign.Center) }
    }
    if (!audioGranted && folders.isEmpty()) {
        SettingsButton(
            onClick = onRequestAudio,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(ui(R.string.nb_permitir_acesso_ao_audio), textAlign = TextAlign.Center) }
    }
    SettingsDivider()
    SettingsLabel(ui(R.string.nb_lyrics_folder))
    Text(ui(R.string.nb_lyrics_folder_help), color = TextDim, fontSize = 14.sp)
    val lyricsFolder = vm.lyricsFolder
    if (lyricsFolder != null) {
        Text(musicFolderLabel(lyricsFolder), color = TextMain, fontSize = 15.sp)
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsButton(onClick = onPickLyricsFolder, modifier = Modifier.weight(1f)) {
            Text(ui(if (lyricsFolder == null) R.string.nb_adicionar_pasta else R.string.nb_lyrics_folder_change),
                textAlign = TextAlign.Center)
        }
        if (lyricsFolder != null) {
            SettingsButton(onClick = { vm.setLyricsFolder(null) }, modifier = Modifier.weight(1f)) {
                Text(ui(R.string.nb_remover), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun SettingsHint(text: String) {
    Text(text, color = TextDim, fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = PanelHi)
}

@Composable
private fun SettingsLabel(title: String) {
    Text(
        title, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun SettingsChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}
