package com.example.nickbar

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

internal enum class DisplayLanguage(val tag: String, val displayName: String, val flag: String) {
    SYSTEM("", "", "🌐"),
    PORTUGUESE("pt-BR", "Português (Brasil)", "🇧🇷"),
    ENGLISH("en", "English", "🇺🇸"),
    SPANISH("es", "Español", "🇪🇸"),
    FRENCH("fr", "Français", "🇫🇷"),
}

internal object AppLanguage {
    private lateinit var resources: Resources
    fun choice(context: Context): String = context.getSharedPreferences("language", 0)
        .getString("tag", "").orEmpty()

    fun configure(context: Context): Context {
        val tag = choice(context)
        val localized = if (tag.isEmpty()) context else context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) })
        resources = localized.resources
        return localized
    }

    fun choose(activity: android.app.Activity, tag: String) {
        activity.getSharedPreferences("language", 0).edit().putString("tag", tag).apply()
        activity.recreate()
    }

    fun text(id: Int, vararg args: Any): String = if (args.isEmpty()) resources.getString(id)
        else resources.getString(id, *args)
}

internal fun ui(id: Int, vararg args: Any): String = AppLanguage.text(id, *args)

internal fun localizedLabel(label: String): String = when (label) {
    "Agudos" -> ui(R.string.nb_agudos)
    "Aparência" -> ui(R.string.nb_aparencia)
    "Artistas" -> ui(R.string.nb_artistas)
    "Azul" -> ui(R.string.nb_azul)
    "Barras, espectrograma e escala" -> ui(R.string.nb_barras_espectrograma_e_escala)
    "Biblioteca" -> ui(R.string.nb_biblioteca)
    "Cinza" -> ui(R.string.nb_cinza)
    "Cores, wallpaper e opacidade" -> ui(R.string.nb_cores_wallpaper_e_opacidade)
    "Crossfade, ReplayGain e temporizador de sono" -> ui(R.string.nb_crossfade_replaygain_e_temporizador_de_sono)
    "Desativada" -> ui(R.string.nb_desativada)
    "Descobrir" -> ui(R.string.nb_discover_title)
    "Desligado" -> ui(R.string.nb_desligado)
    "Estúdio" -> ui(R.string.nb_studio_title)
    "Faixa" -> ui(R.string.nb_faixa)
    "Graves" -> ui(R.string.nb_graves)
    "Gêneros" -> ui(R.string.nb_generos)
    "Importar e exportar os dados do NickBar" -> ui(R.string.nb_importar_e_exportar_os_dados_do_nickbar)
    "Laranja" -> ui(R.string.nb_laranja)
    "Músicas" -> ui(R.string.nb_musicas)
    "Pastas de músicas e atualização da lista" -> ui(R.string.nb_pastas_de_musicas_e_atualizacao_da_lista)
    "Placa" -> ui(R.string.nb_placa)
    "Plano" -> ui(R.string.nb_plano)
    "Reprodução" -> ui(R.string.nb_reproducao)
    "Rosa" -> ui(R.string.nb_rosa)
    "Roxo" -> ui(R.string.nb_roxo)
    "Sala grande" -> ui(R.string.nb_sala_grande)
    "Sala média" -> ui(R.string.nb_sala_media)
    "Sala pequena" -> ui(R.string.nb_sala_pequena)
    "Salão grande" -> ui(R.string.nb_salao_grande)
    "Salão médio" -> ui(R.string.nb_salao_medio)
    "Tema do wallpaper" -> ui(R.string.nb_tema_do_wallpaper)
    "Tocando agora" -> ui(R.string.nb_tocando_agora)
    "Turquesa" -> ui(R.string.nb_turquesa)
    "Verde" -> ui(R.string.nb_verde)
    "Vermelho" -> ui(R.string.nb_vermelho)
    "Visualizador" -> ui(R.string.nb_visualizador)
    "Voz" -> ui(R.string.nb_voz)
    "Álbum" -> ui(R.string.nb_album)
    "Álbuns" -> ui(R.string.nb_albuns)
    else -> label
}
