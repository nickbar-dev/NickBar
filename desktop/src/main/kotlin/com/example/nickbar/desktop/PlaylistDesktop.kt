package com.example.nickbar.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import javax.swing.JFileChooser

internal val LocalDialogMotion=staticCompositionLocalOf{true}
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun NickDialog(onDismissRequest:()->Unit,title:@Composable ()->Unit,text:@Composable ()->Unit,
    confirmButton:@Composable ()->Unit,dismissButton:@Composable ()->Unit={},wide:Boolean=false,maxDialogWidth:androidx.compose.ui.unit.Dp=if(wide)790.dp else 620.dp){
    val motion=LocalDialogMotion.current
    val phase=remember{Animatable(if(motion)0f else 1f)}
    LaunchedEffect(motion){phase.snapTo(if(motion)0f else 1f);phase.animateTo(1f,tween(if(motion)220 else 0))}
    // The platform default caps desktop dialogs before widthIn can expand them.
    // Opt out for wide editors; keep ordinary dialogs at their existing size.
    Dialog(onDismissRequest=onDismissRequest,properties=DialogProperties(usePlatformDefaultWidth=!wide)){
        val dialogModifier=if(wide)Modifier.padding(horizontal=20.dp,vertical=16.dp) else Modifier
        Surface(dialogModifier.widthIn(min=260.dp,max=maxDialogWidth).fillMaxWidth().graphicsLayer{
            alpha=phase.value;scaleX=.97f+.03f*phase.value;scaleY=scaleX
        },shape=RoundedCornerShape(24.dp),tonalElevation=5.dp){
            Column(Modifier.padding(22.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
                ProvideTextStyle(MaterialTheme.typography.headlineSmall){title()}
                Box(Modifier.weight(1f,fill=false)){text()}
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.End),verticalArrangement=Arrangement.spacedBy(6.dp)){dismissButton();confirmButton()}
            }
        }
    }
}

@Composable internal fun PlaylistEditorDialog(initial:SavedPlaylist?,smart:Boolean,formats:List<String>,onDismiss:()->Unit,onSave:(SavedPlaylist)->Unit){
    var name by remember{mutableStateOf(initial?.name.orEmpty())}
    var desc by remember{mutableStateOf(initial?.description.orEmpty())}
    var wallpaper by remember{mutableStateOf(initial?.wallpaper.orEmpty())}
    var selected by remember{mutableStateOf(initial?.rules?.formats.orEmpty())}
    var added by remember{mutableStateOf(initial?.rules?.addedDays?.takeIf{it>0}?.toString().orEmpty())}
    var unplayed by remember{mutableStateOf(initial?.rules?.unplayedDays?.takeIf{it>0}?.toString().orEmpty())}
    var favorite by remember{mutableStateOf(initial?.rules?.favoritesOnly?:false)}
    NickDialog(onDismissRequest=onDismiss,title={Text(if(initial!=null)tr("Editar playlist") else if(smart)tr("Playlist inteligente") else tr("Nova playlist"))},text={
        Column(Modifier.heightIn(max=420.dp).smoothVerticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            OutlinedTextField(name,{name=it.take(100)},Modifier.fillMaxWidth(),label={Text(tr("Nome"))},singleLine=true)
            OutlinedTextField(desc,{desc=it.take(500)},Modifier.fillMaxWidth(),label={Text(tr("Descrição"))},minLines=2,maxLines=4)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedButton(onClick={val picker=JFileChooser();picker.fileFilter=javax.swing.filechooser.FileNameExtensionFilter(tr("Imagens"),"png","jpg","jpeg","webp");if(picker.showOpenDialog(null)==JFileChooser.APPROVE_OPTION)wallpaper=picker.selectedFile.absolutePath}){Text(tr("Wallpaper"))}
                OutlinedButton(onClick={wallpaper=""},enabled=wallpaper.isNotBlank()){Text(tr("Remover"))}
            }
            if(wallpaper.isNotBlank())Text(java.io.File(wallpaper).name,fontSize=12.sp)
            if(smart){
                Text(tr("Formatos (até 5; nenhum = todos)"))
                formats.chunked(3).forEach{row->Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    row.forEach{format->FilterChip(selected=format in selected,onClick={if(format in selected)selected=selected-format else if(selected.size<5)selected=selected+format},label={Text(format)})}
                }}
                OutlinedTextField(added,{added=it.filter(Char::isDigit).take(3)},Modifier.fillMaxWidth(),label={Text(tr("Adicionadas nos últimos dias (0 = todas)"))},singleLine=true)
                OutlinedTextField(unplayed,{unplayed=it.filter(Char::isDigit).take(3)},Modifier.fillMaxWidth(),label={Text(tr("Não ouvidas há dias (0 = todas)"))},singleLine=true)
                Row(verticalAlignment=Alignment.CenterVertically){Text(tr("Apenas favoritas"),Modifier.weight(1f));Switch(favorite,{favorite=it})}
            }
        }
    },confirmButton={Button(enabled=name.isNotBlank(),onClick={onSave((initial?:SavedPlaylist(name=name.trim())).copy(name=name.trim(),description=desc.trim(),wallpaper=wallpaper,rules=if(smart)DesktopSmartRules(selected,(added.toIntOrNull()?:0).coerceIn(0,365),favorite,(unplayed.toIntOrNull()?:0).coerceIn(0,365)) else null))}){Text(tr("Salvar"))}},dismissButton={OutlinedButton(onClick=onDismiss){Text(tr("Cancelar"))}})
}

@Composable internal fun PlaylistTrackPicker(playlist:SavedPlaylist,tracks:List<LocalTrack>,onDismiss:()->Unit,onSave:(List<String>)->Unit){
    var search by remember{mutableStateOf("")}
    var selected by remember{mutableStateOf(emptySet<String>())}
    val candidates=remember(tracks,playlist.paths,search){tracks.filter{it.path.toString() !in playlist.paths&&listOf(it.title,it.artist,it.album).any{s->s.contains(search,true)}}}
    NickDialog(onDismissRequest=onDismiss,title={Text(tr("Adicionar músicas"))},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),label={Text(tr("Pesquisar músicas"))},singleLine=true)
            Row(verticalAlignment=Alignment.CenterVertically){Text(tr("{0} selecionadas", (selected.size)),Modifier.weight(1f));OutlinedButton(onClick={selected=selected+candidates.map{it.path.toString()}},enabled=candidates.isNotEmpty()){Text(tr("Selecionar todas"))}}
            val scroll=androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=320.dp).smoothWheel(scroll),state=scroll){
                items(candidates,key={it.path.toString()}){t->val path=t.path.toString();val checked=path in selected
                    Row(Modifier.fillMaxWidth().clickable{selected=if(checked)selected-path else selected+path},verticalAlignment=Alignment.CenterVertically){Checkbox(checked,onCheckedChange=null);Spacer(Modifier.width(8.dp));Column(Modifier.weight(1f)){Text(t.title,maxLines=1);Text(displayUnknownMetadata(t.artist),fontSize=12.sp,maxLines=1)}}
                }
                if(candidates.isEmpty())item{Text(tr("Nenhuma música disponível para adicionar."))}
            }
        }
    },confirmButton={Button(enabled=selected.isNotEmpty(),onClick={onSave(selected.toList())}){Text(tr("Adicionar"))}},dismissButton={OutlinedButton(onClick=onDismiss){Text(tr("Cancelar"))}})
}
