package com.example.nickbar.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import javax.swing.JFileChooser
import java.nio.file.Path
import java.nio.file.Files
import java.util.Locale
import kotlin.math.*

internal data class DesktopPlaybackPrefs(val resume:Boolean=false,val crossfade:Int=0,val localRanking:Boolean=true){
    fun save(){settings.putBoolean("resumeDesktop",resume);settings.putInt("crossfadeDesktop",crossfade);settings.putBoolean("rankLocal",localRanking)}
    companion object{fun load()=DesktopPlaybackPrefs(settings.getBoolean("resumeDesktop",false),settings.getInt("crossfadeDesktop",0).coerceIn(0,20),settings.getBoolean("rankLocal",true))}
}
private fun normalizeSettingSearch(value:String)=java.text.Normalizer.normalize(value,java.text.Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"),"").lowercase(Locale.ROOT)

@Composable private fun SettingsBlock(visible:Boolean,motion:Boolean,content:@Composable ColumnScope.()->Unit){
    AnimatedVisibility(visible=visible,enter=fadeIn(tween(if(motion)160 else 0))+expandVertically(tween(if(motion)180 else 0)),exit=fadeOut(tween(if(motion)120 else 0))+shrinkVertically(tween(if(motion)180 else 0))){
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
            content()
            HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.65f))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun SettingsPanel(accent:Color,onAccent:(Color)->Unit,wallpaper:String,onWallpaper:(String)->Unit,opacity:Float,onOpacity:(Float)->Unit,presence:Boolean,onPresence:(Boolean)->Unit,presentation:PresentationPrefs,onPresentation:(PresentationPrefs)->Unit,discordStatus:String,modifier:Modifier=Modifier,folder:String,playback:DesktopPlaybackPrefs,onPlayback:(DesktopPlaybackPrefs)->Unit,sleepDeadline:Long,onSleep:(Int)->Unit,onAccount:()->Unit){
    var update by remember{mutableStateOf("")};var link by remember{mutableStateOf("")};val scope=rememberCoroutineScope()
    var backupStatus by remember{mutableStateOf("")}
    var crossfadeDraft by remember(playback.crossfade){mutableFloatStateOf(playback.crossfade.toFloat())}
    var query by remember{mutableStateOf("")}
    var discordOnlineCover by remember{mutableStateOf(settings.getBoolean("discordOnlineCover",true))}
    val scroll=rememberScrollState()
    val keywords=listOf(
        tr("Aparência cor de destaque matiz saturação brilho HEX roxo tema paleta vermelho"),
        tr("Interface reprodução escala zoom tamanho fonte Ctrl + Ctrl - Ctrl 0 restaurar animações barra de progresso ondulada"),
        tr("Player tela cheia controles tecla esconder ocultar automaticamente inatividade tempo capa letras visualizador equalizador cores fundo abrir F11 tema completo adaptativo dinâmico paleta destaque álbum"),
        tr("Visualizador espectro espectrograma marcadores pico barras brancas expandir"),
        tr("Wallpaper fundo imagem partículas opacidade remover animação"),
        tr("Biblioteca pasta backup exportar músicas"),
        tr("Reprodução tempo retomar última faixa posição crossfade transições playlist timer descanso pausa"),
        tr("Ranking privacidade histórico local conta participação online"),
        tr("Integrações Discord Rich Presence compartilhar título artista capa online álbum música"),
        tr("Atualizações verificar GitHub release versão"),
        tr("Atalhos teclado espaço play pausar Ctrl Shift S R volume faixa anterior próxima aleatória repetição F11 Esc tela cheia"),
        tr("Idioma linguagem tradução português inglês espanhol francês automático sistema")
    )
    val terms=normalizeSettingSearch(query).split(Regex("\\s+")).filter{it.isNotBlank()&&it !in setOf("configuracao","configuracoes")}
    val results=keywords.map{words->terms.all{normalizeSettingSearch(words).contains(it)}}
    fun matches(index:Int)=results[index]
    LaunchedEffect(query){scroll.scrollTo(0)}
    Column(modifier,verticalArrangement=Arrangement.spacedBy(12.dp)){
        OutlinedTextField(value=query,onValueChange={query=it},singleLine=true,
            placeholder={Text(tr("Pesquisar configurações"))},leadingIcon={Icon(Icons.Default.Search,null)},
            trailingIcon={if(query.isNotEmpty())IconButton(onClick={query=""}){Icon(Icons.Default.Close,tr("Limpar pesquisa"))}},
            modifier=Modifier.fillMaxWidth().playerTextEntry(),shape=RoundedCornerShape(12.dp))
        Column(Modifier.weight(1f).fillMaxWidth().smoothVerticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(12.dp)){
            if(results.none{it})Text(tr("Nenhuma configuração encontrada."),color=MaterialTheme.colorScheme.onSurfaceVariant)
            SettingsBlock(matches(11),presentation.motion){
                Text(tr("Idioma"),fontSize=20.sp)
                Text(tr("Idioma da interface"),fontSize=13.sp)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    DesktopLanguageOption.entries.forEach{option->
                        val label=if(option==DesktopLanguageOption.System)tr("Automático (idioma do sistema)") else option.nativeName
                        if(DesktopLanguage.selection==option)Button(onClick={DesktopLanguage.select(option);query=""}){Text(label)}
                        else OutlinedButton(onClick={DesktopLanguage.select(option);query=""}){Text(label)}
                    }
                }
                Text(tr("O idioma muda sem interromper a reprodução."),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SettingsBlock(matches(0),presentation.motion){
                Text(tr("Aparência"),fontSize=20.sp)
                AccentPalette(accent,onAccent)
                OutlinedButton(onClick={onAccent(Color(0xFFB57BFF))}){Text(tr("Restaurar roxo padrão"))}
            }
            SettingsBlock(matches(1),presentation.motion){
                Text(tr("Interface e reprodução"),fontSize=20.sp)
                Text(tr("Escala da interface"))
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                    OutlinedButton(onClick={onPresentation(presentation.copy(zoom=(presentation.zoom-10).coerceAtLeast(70)))},enabled=presentation.zoom>70){Text("−")}
                    OutlinedButton(onClick={onPresentation(presentation.copy(zoom=100))},modifier=Modifier.widthIn(min=82.dp)){Text("${presentation.zoom}%")}
                    OutlinedButton(onClick={onPresentation(presentation.copy(zoom=(presentation.zoom+10).coerceAtMost(140)))},enabled=presentation.zoom<140){Text("+")}
                }
                Text(tr("Clique no valor para restaurar a escala padrão."),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                SettingToggle(tr("Animações da interface"),tr("Transições entre abas, brilho do NickBar e mudanças de tela."),presentation.motion){onPresentation(presentation.copy(motion=it))}
                SettingToggle(tr("Barra de progresso ondulada"),tr("A onda acompanha o estado de reprodução."),presentation.wave){onPresentation(presentation.copy(wave=it))}
            }
            SettingsBlock(matches(2),presentation.motion){
                Text(tr("Player em tela cheia"),fontSize=20.sp)
                SettingToggle(tr("Ocultar controles automaticamente"),tr("Oculta os controles e o cursor; mova o mouse para exibir novamente."),presentation.autoHide){onPresentation(presentation.copy(autoHide=it))}
                if(presentation.autoHide){
                    Text(tr("Tempo até ocultar · {0} s", (presentation.hideSeconds)))
                    Slider(presentation.hideSeconds.toFloat(),{onPresentation(presentation.copy(hideSeconds=it.roundToInt()))},valueRange=2f..10f,steps=7)
                }
                SettingToggle(tr("Cores da capa no fundo"),tr("Personaliza apenas o fundo quando o tema completo está desativado."),presentation.artworkColors){onPresentation(presentation.copy(artworkColors=it))}
                SettingToggle(tr("Tema completo pela capa"),tr("Adapta fundo, letras, controles, visualizador e equalizador à paleta do álbum. Somente no player em tela cheia."),presentation.artworkTheme){onPresentation(presentation.copy(artworkTheme=it))}
                Text(tr("Abrir tela cheia em"))
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    standardImmersiveModes.forEach{mode->
                        if(mode==presentation.defaultMode)Button(onClick={onPresentation(presentation.copy(defaultMode=mode))}){Text(mode.label)}
                        else OutlinedButton(onClick={onPresentation(presentation.copy(defaultMode=mode))}){Text(mode.label)}
            }
        }
            }
            SettingsBlock(matches(3),presentation.motion){
                Text(tr("Visualizador"),fontSize=20.sp)
                SettingToggle(tr("Marcadores de pico"),tr("Mostra as linhas brancas que permanecem acima das barras."),presentation.peakMarkers){onPresentation(presentation.copy(peakMarkers=it))}
                SettingToggle(tr("Expandir visualizador ao abrir"),tr("Na tela cheia, começa sem a capa ao lado."),presentation.spectrumExpanded){onPresentation(presentation.copy(spectrumExpanded=it))}
            }
            SettingsBlock(matches(4),presentation.motion){
                Text(tr("Wallpaper"),fontSize=20.sp)
                SettingToggle(tr("Fundo animado"),tr("Movimento suave das partículas do wallpaper. Desative para manter o efeito estático."),presentation.backdropAnimated){onPresentation(presentation.copy(backdropAnimated=it))}
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick={val picker=JFileChooser();if(picker.showOpenDialog(null)==JFileChooser.APPROVE_OPTION)onWallpaper(picker.selectedFile.absolutePath)}){Text(tr("Escolher imagem"))};OutlinedButton(onClick={onWallpaper("")}){Text(tr("Remover"))}}
                if(wallpaper.isNotBlank()){Text(tr("Opacidade"));Slider(opacity,onOpacity,valueRange=.05f.. .65f)}
            }
            SettingsBlock(matches(5),presentation.motion){
                Text(tr("Biblioteca"),fontSize=20.sp)
                Text(folder.ifBlank{tr("Nenhuma pasta selecionada")},fontSize=12.sp)
                OutlinedButton(onClick={
                    val picker=JFileChooser().apply{selectedFile=java.io.File("NickBar-biblioteca.json")}
                    if(picker.showSaveDialog(null)==JFileChooser.APPROVE_OPTION){
                        val dest=picker.selectedFile.toPath()
                        scope.launch{backupStatus=try{withContext(Dispatchers.IO){Files.copy(dataDir.resolve("library.json"),dest)};tr("Backup exportado.")}catch(e:Exception){tr("Não foi possível exportar. Escolha um nome de arquivo novo.")}}
            }
        }){Text(tr("Exportar backup da biblioteca"))}
        if(backupStatus.isNotBlank())Text(trMessage(backupStatus),fontSize=12.sp)
            }
            SettingsBlock(matches(6),presentation.motion){
                Text(tr("Reprodução"),fontSize=20.sp)
                SettingToggle(tr("Retomar última faixa"),tr("Abre a última música pausada na posição salva."),playback.resume){onPlayback(playback.copy(resume=it))}
                Text(if(crossfadeDraft.roundToInt()==0)tr("Crossfade geral · desativado") else tr("Crossfade geral · {0} s", (crossfadeDraft.roundToInt())))
                Slider(crossfadeDraft,{crossfadeDraft=it},valueRange=0f..20f,steps=19,onValueChangeFinished={onPlayback(playback.copy(crossfade=crossfadeDraft.roundToInt()))})
                Text(tr("As transições personalizadas da playlist têm prioridade."),fontSize=12.sp)
                Text(tr("Timer de descanso"))
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf(15,30,60).forEach{minutes->OutlinedButton(onClick={onSleep(minutes)}){Text("${minutes} min")}}
                    if(sleepDeadline>0)OutlinedButton(onClick={onSleep(0)}){Text(tr("Cancelar"))}
                }
                if(sleepDeadline>0)Text(tr("Pausa programada às ")+java.time.Instant.ofEpochMilli(sleepDeadline).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withSecond(0).withNano(0),fontSize=12.sp)
            }
            SettingsBlock(matches(7),presentation.motion){
                Text(tr("Ranking e privacidade"),fontSize=20.sp)
                SettingToggle(tr("Histórico do ranking local"),tr("Registra novas escutas apenas neste computador."),playback.localRanking){onPlayback(playback.copy(localRanking=it))}
                OutlinedButton(onClick=onAccount){Text(tr("Gerenciar conta e participação online"))}
            }
            SettingsBlock(matches(8),presentation.motion){
                Text(tr("Integrações"),fontSize=20.sp)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){Switch(presence,onPresence);Column{Text(tr("Discord Rich Presence"));Text(tr("Compartilha título, artista e dados técnicos com o Discord local."),fontSize=12.sp);Text(if(presence)trMessage(discordStatus) else tr("Desativado"),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)}}
                SettingToggle(tr("Buscar capas online"),tr("Com o Rich Presence ativo, consulta título, artista e álbum no MusicBrainz e TheAudioDB. Não envia o arquivo de áudio ou a capa local."),discordOnlineCover){discordOnlineCover=it;settings.putBoolean("discordOnlineCover",it)}
            }
            SettingsBlock(matches(9),presentation.motion){
                Text(tr("Atualizações"),fontSize=20.sp)
                OutlinedButton(onClick={update=tr("Verificando…");scope.launch{try{val json=withContext(Dispatchers.IO){Services.get("https://api.github.com/repos/nickbar-dev/NickBar/releases/latest")};update=tr("Última release: ")+json.optString("tag_name");link=json.optString("html_url")}catch(e:Exception){update=tr("Não foi possível verificar.")}}}){Text(tr("Verificar no GitHub"))}
                Text(trMessage(update));if(link.isNotBlank())OutlinedButton(onClick={openPage(link)}){Text(tr("Abrir release"))}
            }
            SettingsBlock(matches(10),presentation.motion){
                Text(tr("Atalhos de reprodução"),fontSize=17.sp)
                listOf(tr("Barra de espaço") to tr("Reproduzir / pausar"),"Ctrl + ← / →" to tr("Faixa anterior / próxima"),"Ctrl + ↑ / ↓" to tr("Aumentar / diminuir o volume"),"Ctrl + Shift + S" to tr("Alternar ordem aleatória"),"Ctrl + Shift + R" to tr("Alternar repetição: desligada, fila, faixa"),"F11 / Esc" to tr("Entrar / sair da tela cheia")).forEach{(shortcut,action)->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){Text(shortcut,Modifier.weight(1f),color=MaterialTheme.colorScheme.primary);Text(action,Modifier.weight(1f),fontSize=12.sp)}
                }
                Text(tr("Ctrl + / Ctrl − · Ctrl 0 restaura a escala"),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
