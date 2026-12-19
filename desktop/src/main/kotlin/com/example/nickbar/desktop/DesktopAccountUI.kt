package com.example.nickbar.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import javax.imageio.ImageIO
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

private fun readDiscordAvatar(url:String):ImageBitmap?=runCatching{
    val uri=URI(url)
    require(uri.scheme=="https"&&uri.host in setOf("cdn.discordapp.com","media.discordapp.net")&&uri.userInfo==null&&uri.port==-1)
    val c=uri.toURL().openConnection() as HttpsURLConnection
    val data=try{
        c.instanceFollowRedirects=false;c.connectTimeout=6000;c.readTimeout=8000
        require(c.responseCode==200)
        c.inputStream.use{it.readNBytes(1_000_001)}.also{require(it.size<=1_000_000)}
    }finally{c.disconnect()}
    ImageIO.createImageInputStream(ByteArrayInputStream(data)).use{stream->
        val reader=ImageIO.getImageReaders(stream).asSequence().firstOrNull()?:return@use null
        try{
            reader.input=stream;require(reader.getWidth(0) in 1..1024&&reader.getHeight(0) in 1..1024)
            val image=reader.read(0)
            val png=ByteArrayOutputStream().also{ImageIO.write(image,"png",it)}.toByteArray()
            org.jetbrains.skia.Image.makeFromEncoded(png).toComposeImageBitmap()
        }finally{reader.dispose()}
    }
}.getOrNull()

@Composable internal fun accountAvatar(account:DesktopRankingAccount):ImageBitmap?{
    val url=if(account.signedIn)account.avatarUrl else ""
    val result by produceState<ImageBitmap?>(null,url){
        value=null
        if(url.isNotBlank())value=withContext(Dispatchers.IO){readDiscordAvatar(url)}
    }
    return result
}

@Composable internal fun AccountAvatar(bitmap:ImageBitmap?,signedIn:Boolean,size:Dp,motion:Boolean){
    val scheme=MaterialTheme.colorScheme
    Box(Modifier.size(size).clip(CircleShape).background(scheme.surfaceVariant).border(1.dp,scheme.outline,CircleShape),contentAlignment=Alignment.Center){
        Crossfade(if(signedIn)bitmap else null,Modifier.fillMaxSize(),animationSpec=tween(if(motion)240 else 0),label="discord-avatar"){image->
            if(image!=null)Image(image,tr("Foto de perfil do Discord"),Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Icon(Icons.Default.Person,tr("Perfil"),Modifier.size(size*.52f),tint=scheme.onSurfaceVariant)}
        }
    }
}

@Composable internal fun AccountButton(account:DesktopRankingAccount,avatar:ImageBitmap?,motion:Boolean,onClick:()->Unit){
    OutlinedIconButton(onClick=onClick,modifier=Modifier.size(42.dp),shape=CircleShape){
        AccountAvatar(avatar,account.signedIn,36.dp,motion)
    }
}

@Composable internal fun DesktopAccountPanel(account:DesktopRankingAccount,avatar:ImageBitmap?,motion:Boolean,modifier:Modifier=Modifier){
    val scheme=MaterialTheme.colorScheme
    Column(modifier.smoothVerticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)){
        Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(24.dp),color=scheme.surface.copy(alpha=.65f)){
            Row(Modifier.fillMaxWidth().padding(22.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(18.dp)){
                AccountAvatar(avatar,account.signedIn,76.dp,motion)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    Text(if(account.signedIn)account.name else tr("Visitante"),fontSize=26.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    if(account.signedIn&&account.username.isNotBlank())Text("@"+account.username,fontSize=13.sp,color=scheme.onSurfaceVariant)
                    Text(if(account.signedIn)tr("Conectado pelo Discord") else tr("Você pode ouvir músicas sem uma conta."),color=scheme.primary,fontSize=13.sp)
                }
            }
        }
        if(account.signedIn){
            Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),color=scheme.surface.copy(alpha=.65f)){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(tr("Participação no ranking"),fontSize=19.sp,fontWeight=FontWeight.SemiBold)
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        Column(Modifier.weight(1f)){
                            Text(tr("Contribuir para o ranking online"))
                            Text(tr("Envia título, artista e álbum das novas escutas qualificadas. Seu histórico local não é enviado."),color=scheme.onSurfaceVariant,fontSize=12.sp)
                        }
                        Switch(account.enabled,{account.participate(it)},enabled=account.canParticipate)
                    }
                }
            }
            OutlinedButton(onClick=account::logout){Text(tr("Sair da conta"))}
        }else{
            if(account.busy)OutlinedButton(onClick=account::cancel){Text(tr("Cancelar login"))}
            else Button(onClick=account::login,enabled=account.configured){Text(tr("Entrar com Discord"))}
            if(!account.configured)Text(tr("Login não configurado nesta compilação."),color=scheme.onSurfaceVariant,fontSize=12.sp)
        }
        if(account.status.isNotBlank())Text(trMessage(account.status),fontSize=12.sp,color=scheme.onSurfaceVariant)
        Text(tr("Sua biblioteca e as configurações de reprodução permanecem disponíveis mesmo sem login."),color=scheme.onSurfaceVariant,fontSize=12.sp)
    }
}
