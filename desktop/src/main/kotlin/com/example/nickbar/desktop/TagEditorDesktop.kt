package com.example.nickbar.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.StandardArtwork
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

private val tagFields = linkedMapOf(
    FieldKey.TITLE to "Título", FieldKey.ARTIST to "Artista",
    FieldKey.ALBUM to "Álbum", FieldKey.ALBUM_ARTIST to "Artista do álbum",
    FieldKey.GENRE to "Gênero", FieldKey.COMPOSER to "Compositor",
    FieldKey.YEAR to "Ano / data", FieldKey.TRACK to "Número da faixa",
    FieldKey.DISC_NO to "Número do disco", FieldKey.BPM to "BPM",
    FieldKey.COMMENT to "Comentário"
)

private fun artworkJpeg(path:Path):ByteArray {
    require(Files.size(path) in 1L..15_000_000L)
    val image=javax.imageio.ImageIO.createImageInputStream(path.toFile()).use{stream->
        val reader=javax.imageio.ImageIO.getImageReaders(stream).asSequence().firstOrNull()?:error(tr("Imagem inválida"))
        try {
            reader.input=stream
            val w=reader.getWidth(0); val h=reader.getHeight(0)
            require(w in 1..16000&&h in 1..16000)
            val p=reader.defaultReadParam
            val sub=((maxOf(w,h)+1199)/1200).coerceAtLeast(1)
            p.setSourceSubsampling(sub,sub,0,0)
            reader.read(0,p)
        } finally {reader.dispose()}
    }
    val rgb=java.awt.image.BufferedImage(image.width,image.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
    val g=rgb.createGraphics()
    try{g.drawImage(image,0,0,null)}finally{g.dispose()}
    return java.io.ByteArrayOutputStream().also{require(javax.imageio.ImageIO.write(rgb,"jpeg",it))}.toByteArray()
}

private fun tagBitmap(bytes:ByteArray?):ImageBitmap? = runCatching {
    bytes?.let{org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap()}
}.getOrNull()

@Composable internal fun TagDialog(track:LocalTrack,engine:AudioEngine,onDismiss:()->Unit,onSaved:()->Unit){
    var original by remember(track.path){mutableStateOf<Map<FieldKey,String>?>(null)}
    val fields=remember(track.path){mutableStateMapOf<FieldKey,String>()}
    var artwork by remember(track.path){mutableStateOf<ByteArray?>(null)}
    var bitmap by remember(track.path){mutableStateOf<ImageBitmap?>(null)}
    var coverName by remember(track.path){mutableStateOf("")}
    var status by remember(track.path){mutableStateOf(tr("Carregando etiquetas…"))}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    LaunchedEffect(track.path){
        try{
            val loaded=withContext(Dispatchers.IO){
                val tag=AudioFileIO.read(track.path.toFile()).tag
                val values=tagFields.keys.associateWith{key->runCatching{tag?.getFirst(key).orEmpty()}.getOrDefault("")}
                values to tagBitmap(readCover(track.path))
            }
            fields.putAll(loaded.first);original=loaded.first;bitmap=loaded.second;status=""
        }catch(e:CancellationException){throw e}catch(e:Exception){status=tr("Não foi possível ler as etiquetas.")}
    }
    val ready=original!=null&&!busy
    val changed=original?.let{old->fields.filter{(key,value)->value!=old[key]}}.orEmpty()
    val bpm=fields[FieldKey.BPM].orEmpty().trim()
    val validBpm=FieldKey.BPM !in changed||bpm.isEmpty()||bpm.replace(',','.').toDoubleOrNull()?.let{it.isFinite()&&it>0&&it<=999}==true
    val validNumbers=listOf(FieldKey.TRACK,FieldKey.DISC_NO).all{key->
        val value=fields[key].orEmpty().trim()
        key !in changed||value.isEmpty()||value.matches(Regex("[0-9]+(/[0-9]+)?"))
    }
    NickDialog(onDismissRequest={if(!busy)onDismiss()},wide=true,maxDialogWidth=1080.dp,
        title={Text(tr("Editar etiquetas"))},text={
        Column(Modifier.fillMaxWidth().heightIn(max=650.dp).smoothVerticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text(track.title,fontWeight=FontWeight.SemiBold,maxLines=2)
            Text(track.audioInfo(),color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=12.sp)
            BoxWithConstraints(Modifier.fillMaxWidth()){
                val compact=maxWidth<650.dp
                val inputs:@Composable (Modifier)->Unit={m->
                    Column(m,verticalArrangement=Arrangement.spacedBy(8.dp)){
                        tagFields.entries.chunked(if(compact)1 else 2).forEach{pair->
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                pair.forEach{(key,label)->
                                    OutlinedTextField(fields[key].orEmpty(),{fields[key]=it},modifier=Modifier.weight(1f).playerTextEntry(),
                                        label={Text(tr(label))},enabled=ready,singleLine=key!=FieldKey.COMMENT,
                                        minLines=if(key==FieldKey.COMMENT)3 else 1,
                                        isError=key==FieldKey.BPM&&!validBpm)
                                }
                            }
                        }
                    }
                }
                val cover:@Composable (Modifier)->Unit={m->
                    Column(m,verticalArrangement=Arrangement.spacedBy(12.dp)){
                        Text(tr("Capa incorporada"),fontWeight=FontWeight.SemiBold)
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center){
                            val image=bitmap
                            if(image!=null)Image(image,tr("Capa da música"),Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                            else Text(tr("Sem capa"),color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(enabled=ready,onClick={
                            val picker=JFileChooser().apply{fileFilter=FileNameExtensionFilter(tr("Imagens JPEG e PNG"),"jpg","jpeg","png")}
                            if(picker.showOpenDialog(null)==JFileChooser.APPROVE_OPTION){
                                val selected=picker.selectedFile.toPath();busy=true
                                scope.launch{try{
                                    val next=withContext(Dispatchers.IO){artworkJpeg(selected)}
                                    val img=withContext(Dispatchers.IO){tagBitmap(next)}?:error(tr("Imagem inválida"))
                                    artwork=next;bitmap=img;coverName=selected.fileName.toString();status=""
                                }catch(e:CancellationException){throw e}catch(e:Exception){status=tr("Imagem inválida ou muito grande.")}finally{busy=false}}
                            }
                        },modifier=Modifier.fillMaxWidth()){Text(tr("Alterar capa"))}
                        if(coverName.isNotBlank())Text(coverName,fontSize=12.sp)
                        Text(tr("A capa só será modificada ao salvar."),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if(compact) Column(verticalArrangement=Arrangement.spacedBy(16.dp)){cover(Modifier.widthIn(max=250.dp));inputs(Modifier.fillMaxWidth())}
                else Row(horizontalArrangement=Arrangement.spacedBy(24.dp)){inputs(Modifier.weight(1f));cover(Modifier.width(238.dp))}
            }
            if(!validBpm||!validNumbers)Text(tr("Confira os valores numéricos."),color=MaterialTheme.colorScheme.error)
            Text(tr("O original só será substituído após a validação da cópia."),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(status.isNotBlank())Text(trMessage(status),fontSize=12.sp)
        }},confirmButton={Button(enabled=ready&&validBpm&&validNumbers&&(changed.isNotEmpty()||artwork!=null),onClick={
            val edits=changed.mapValues{(key,value)->if(key==FieldKey.BPM)value.trim().replace(',','.')else value.trim()}
            val cover=artwork
            busy=true;status=tr("Gravando e verificando etiquetas…")
            scope.launch{
                try{withContext(Dispatchers.IO){
                    val temp=Files.createTempFile(track.path.parent,"nickbar-tags-","."+track.format.lowercase())
                    try{
                        Files.copy(track.path,temp,StandardCopyOption.REPLACE_EXISTING)
                        val audio=AudioFileIO.read(temp.toFile());val tag=audio.getTagOrCreateAndSetDefault()
                        edits.forEach{(key,value)->if(value.isBlank())tag.deleteField(key)else tag.setField(key,value)}
                        cover?.let{bytes->
                            tag.deleteArtworkField()
                            tag.setField(StandardArtwork().apply{setBinaryData(bytes);setMimeType("image/jpeg");setPictureType(3);setDescription("")})
                        }
                        audio.commit()
                        val checked=AudioFileIO.read(temp.toFile()).tag?:error(tr("Etiqueta inválida"))
                        edits.forEach{(key,value)->
                            val actual=checked.getFirst(key).trim()
                            require(actual==value||(key==FieldKey.BPM&&value.isNotEmpty()&&actual.toDoubleOrNull()==value.toDoubleOrNull())){tr("Campo não suportado: {0}", (tagFields[key]?.let{tr(it)} ?: key.name))}
                        }
                        if(cover!=null)require(checked.firstArtwork?.binaryData?.contentEquals(cover)==true)
                        engine.replaceTaggedFile(temp,track.path)
                    }finally{Files.deleteIfExists(temp)}
                };onSaved()}catch(e:CancellationException){throw e}catch(e:Exception){
                    status=tr("Não foi possível gravar. O original foi preservado. Alguns formatos limitam os campos disponíveis.")
                }finally{busy=false}
            }
        }){Text(if(busy)tr("Aguarde…") else tr("Salvar"))}},dismissButton={OutlinedButton(onClick=onDismiss,enabled=!busy){Text(tr("Cancelar"))}})
}
