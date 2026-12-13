package com.example.nickbar

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class AboutPage(val title: Int) {
    GUIDE(R.string.nb_about_guide),
    PRIVACY(R.string.nb_about_privacy),
}

@Composable
internal fun AboutNickBar(onCheckUpdate: () -> Unit) {
    val context = LocalContext.current
    val repositoryUrl = "https://github.com/$NICKBAR_REPOSITORY"
    var page by rememberSaveable { mutableStateOf<AboutPage?>(null) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Panel,
        border = BorderStroke(1.dp, PanelHi),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AnimatedNickBarTitle(Modifier.fillMaxWidth())
            Text(ui(R.string.nb_about_description), color = TextMain, fontSize = 14.sp, textAlign = TextAlign.Center)
            Text(ui(R.string.nb_app_version, BuildConfig.VERSION_NAME), color = TextDim,
                fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }

    if (BuildConfig.GITHUB_UPDATES) {
        SettingsButton(onClick = onCheckUpdate, modifier = Modifier.fillMaxWidth()) {
            Text(ui(R.string.nb_update_check))
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Panel,
        border = BorderStroke(1.dp, PanelHi),
    ) {
        Column {
            AboutLink(ui(R.string.nb_about_repository), NICKBAR_REPOSITORY, repositoryUrl)
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PanelHi)
            AboutLink(ui(R.string.nb_about_website), "nickbar-dev.github.io", "https://nickbar-dev.github.io/")
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PanelHi)
            AboutLink(ui(R.string.nb_about_releases), ui(R.string.nb_about_releases_hint), "$repositoryUrl/releases")
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PanelHi)
            AboutLink(ui(R.string.nb_about_issues), ui(R.string.nb_about_issues_hint), "$repositoryUrl/issues")
        }
    }

    if (BuildConfig.USE_EXTERNAL_LYRICS) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Panel,
            border = BorderStroke(1.dp, PanelHi),
        ) {
            Column {
                AboutLink("LRCLIB", ui(R.string.nb_about_lrclib_summary), "https://lrclib.net/")
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PanelHi)
                AboutLink(
                    ui(R.string.nb_about_lrclib_authorization),
                    ui(R.string.nb_about_lrclib_authorization_hint),
                    OnlineLyrics.LRCLIB_AUTHORIZATION_URL,
                )
            }
        }
    }

    AboutMusicProvider(
        name = "Audius",
        website = "https://audius.co/",
        terms = "https://audius.co/documents/ApiTerms.pdf",
        privacy = "https://audius.co/legal/privacy-policy",
    )
    if (SoundCloudCatalog.enabled) {
        AboutMusicProvider(
            name = "SoundCloud",
            website = "https://soundcloud.com/",
            terms = "https://developers.soundcloud.com/docs/api/terms-of-use",
            privacy = "https://soundcloud.com/pages/privacy",
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Panel,
        border = BorderStroke(1.dp, PanelHi),
    ) {
        Column {
            AboutAction(ui(R.string.nb_about_guide), ui(R.string.nb_about_guide_hint), "›") {
                page = AboutPage.GUIDE
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PanelHi)
            AboutAction(ui(R.string.nb_about_privacy), ui(R.string.nb_about_privacy_hint), "›") {
                page = AboutPage.PRIVACY
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PanelHi)
            AboutAction(ui(R.string.nb_about_copy_info), ui(R.string.nb_about_copy_info_hint), "") {
                val details = listOf(
                    ui(R.string.nb_about_diagnostic_app, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    ui(R.string.nb_about_diagnostic_android, Build.VERSION.RELEASE, Build.VERSION.SDK_INT),
                ).joinToString("\n")
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText(ui(R.string.nb_about_copy_info), details))
                    if (Build.VERSION.SDK_INT < 33) {
                        Toast.makeText(context, ui(R.string.nb_about_info_copied), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
    page?.let { AboutInformation(it) { page = null } }
}

@Composable
private fun AboutMusicProvider(name: String, website: String, terms: String, privacy: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Panel,
        border = BorderStroke(1.dp, PanelHi),
    ) {
        Column {
            AboutLink(name, ui(R.string.nb_about_music_provider), website)
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PanelHi)
            AboutLink(ui(R.string.nb_about_api_terms), name, terms)
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = PanelHi)
            AboutLink(ui(R.string.nb_about_privacy), name, privacy)
        }
    }
}

@Composable
private fun AboutLink(label: String, summary: String, url: String) {
    val context = LocalContext.current
    AboutAction(label, summary, "↗") {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, ui(R.string.nb_nenhum_navegador_disponivel), Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun AboutAction(label: String, summary: String, indicator: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Panel, contentColor = TextMain) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(summary, color = TextDim, fontSize = 13.sp)
            }
            if (indicator.isNotEmpty()) Text(indicator, color = Accent, fontSize = 20.sp)
        }
    }
}

@Composable
private fun AboutInformation(page: AboutPage, close: () -> Unit) {
    NickBarDialog(
        onDismissRequest = close,
        title = { Text(ui(page.title)) },
        containerColor = Panel,
        titleContentColor = TextMain,
        textContentColor = TextMain,
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (page) {
                    AboutPage.GUIDE -> {
                        AboutParagraph(R.string.nb_biblioteca, R.string.nb_about_guide_library)
                        AboutParagraph(R.string.nb_letra, R.string.nb_about_guide_lyrics)
                        AboutParagraph(R.string.nb_editar_etiquetas, R.string.nb_about_guide_tags)
                        AboutParagraph(R.string.nb_fila_de_reproducao, R.string.nb_about_guide_queue)
                        AboutParagraph(R.string.nb_backup, R.string.nb_about_guide_backup)
                    }
                    AboutPage.PRIVACY -> {
                        AboutParagraph(R.string.nb_about_privacy_local, R.string.nb_about_privacy_local_text)
                        if (BuildConfig.USE_EXTERNAL_LYRICS) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(ui(R.string.nb_about_privacy_online_lyrics), fontWeight = FontWeight.SemiBold)
                                Text(ui(R.string.nb_about_privacy_lyrics_text), color = TextDim, fontSize = 14.sp)
                                Text(ui(R.string.nb_about_privacy_external_lyrics), color = TextDim, fontSize = 14.sp)
                            }
                        }
                        AboutParagraph(R.string.nb_about_privacy_links, R.string.nb_about_privacy_links_text)
                        AboutParagraph(R.string.nb_discover_title, R.string.nb_discover_privacy)
                        if (SoundCloudCatalog.enabled) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("SoundCloud", fontWeight = FontWeight.SemiBold)
                                Text(ui(R.string.nb_discover_soundcloud_privacy), color = TextDim, fontSize = 14.sp)
                            }
                        }
                        if (BuildConfig.GITHUB_UPDATES) {
                            AboutParagraph(R.string.nb_update_check, R.string.nb_about_privacy_updates_text)
                        }
                        AboutParagraph(R.string.nb_about_privacy_discord, R.string.nb_about_privacy_discord_text)
                        AboutParagraph(R.string.nb_backup, R.string.nb_about_privacy_backup_text)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(ui(R.string.nb_fechar)) } },
    )
}

@Composable
private fun AboutParagraph(title: Int, message: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(ui(title), fontWeight = FontWeight.SemiBold)
        Text(ui(message), color = TextDim, fontSize = 14.sp)
    }
}
