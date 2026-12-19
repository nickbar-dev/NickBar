package com.example.nickbar.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

internal enum class DesktopLanguageOption(val id:String,val nativeName:String) {
    System("system",""),
    Portuguese("pt","Português (Brasil)"),
    English("en","English (US)"),
    Spanish("es","Español"),
    French("fr","Français");

    companion object {
        fun fromId(id:String)=entries.firstOrNull{it.id==id}?:System
    }
}

internal object DesktopLanguage {
    private const val KEY="languageDesktop"
    var selection by mutableStateOf(DesktopLanguageOption.fromId(
        runCatching{settings.get(KEY,"system")}.getOrDefault("system")
    ))
        private set

    fun select(option:DesktopLanguageOption){
        if(selection==option)return
        selection=option
        runCatching{settings.put(KEY,option.id);settings.flush()}
    }
    val code:String get()=DesktopStrings.languageCode(selection.id,Locale.getDefault(Locale.Category.DISPLAY))
}

internal fun desktopLocale():Locale=DesktopStrings.locale(DesktopLanguage.code)
internal fun tr(key:String,vararg arguments:Any?):String=DesktopStrings.text(DesktopLanguage.code,key,*arguments)
internal fun trMessage(value:String):String=DesktopStrings.message(DesktopLanguage.code,value)
internal fun displayUnknownMetadata(value:String):String=when(value){
    "Artista desconhecido","Álbum desconhecido","Gênero desconhecido"->tr(value)
    else->value
}

internal fun songCount(count:Int):String=tr(if(count==1)"{0} música" else "{0} músicas",count)
internal fun trackCount(count:Int):String=tr(if(count==1)"{0} faixa" else "{0} faixas",count)
