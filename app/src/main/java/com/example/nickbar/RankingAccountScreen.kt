package com.example.nickbar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlin.math.cos
import kotlin.math.sin

private val DiscordBlue = Color(0xFF5865F2)
private val AccountShape = RoundedCornerShape(24.dp)

@Composable
internal fun RankingAccountSettings(active: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    val signedIn = RankingAccount.signedIn
    LaunchedEffect(active, signedIn) {
        if (active && signedIn) RankingAccount.restoreProfile()
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val profile = RankingAccount.profile
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (signedIn && maxWidth >= 540.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    RankingDiscordHero(active, Modifier.weight(1f))
                    RankingProfileCard(profile, Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    RankingDiscordHero(active, Modifier.fillMaxWidth())
                    if (signedIn) RankingProfileCard(profile, Modifier.fillMaxWidth())
                }
            }
        }

        Text(ui(R.string.nb_rank_explanation), color = TextDim, style = MaterialTheme.typography.bodyMedium)
        if (!RankingAccount.configured) {
            RankingNotice(ui(R.string.nb_rank_unconfigured))
        } else if (signedIn) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = AccountShape,
                color = Panel.copy(alpha = 0.9f),
                border = androidx.compose.foundation.BorderStroke(1.dp, Accent.copy(alpha = 0.22f)),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(ui(R.string.nb_rank_share), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        Switch(
                            checked = RankingAccount.enabled,
                            onCheckedChange = RankingAccount::setParticipationEnabled,
                            enabled = !busy && !RankingAccount.deletionPending,
                        )
                    }
                    val last = RankingAccount.lastRecorded
                    Text(
                        if (last == null) ui(R.string.nb_rank_no_submission)
                        else ui(R.string.nb_rank_last_submission, DateFormat.getDateTimeInstance().format(Date(last))),
                        color = TextDim,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (RankingAccount.deletionPending) RankingNotice(ui(R.string.nb_rank_pending_delete))
                }
            }
            NbTextButton(onClick = { RankingAccount.signOut(); message = null }, enabled = !busy) {
                Text(ui(R.string.nb_rank_sign_out))
            }
            NbTextButton(onClick = { confirmation = true }, enabled = !busy) {
                Text(ui(R.string.nb_rank_delete), color = MaterialTheme.colorScheme.error)
            }
        } else {
            NbButton(
                onClick = { message = null; RankingAccount.beginSignIn(context) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !RankingAccount.signingIn && !busy,
                shape = NickDesign.control,
                colors = ButtonDefaults.buttonColors(containerColor = DiscordBlue, contentColor = Color.White),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Image(painterResource(R.drawable.ranking_discord_logo), null, Modifier.size(21.dp))
                    Text(ui(R.string.nb_rank_discord), Modifier.padding(vertical = 5.dp), fontWeight = FontWeight.SemiBold)
                }
            }
            RankingAccount.signInError?.let { error ->
                val status = RankingAccount.signInHttpStatus
                RankingNotice(if (status == null) ui(error) else "${ui(error)} (HTTP $status)")
            }
        }
        if (busy || RankingAccount.signingIn) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(ui(R.string.nb_rank_working), color = TextDim)
        }
        message?.let { RankingNotice(ui(it)) }
    }

    if (confirmation) {
        NickBarDialog(
            onDismissRequest = { confirmation = false },
            title = { Text(ui(R.string.nb_rank_delete)) },
            text = { Text(ui(R.string.nb_rank_delete_confirm)) },
            confirmButton = {
                NbTextButton(onClick = {
                    confirmation = false
                    busy = true
                    message = null
                    scope.launch {
                        try {
                            RankingAccount.deleteAccount()
                            message = R.string.nb_rank_deleted
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: IOException) {
                            message = R.string.nb_rank_error
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(ui(R.string.nb_rank_delete)) }
            },
            dismissButton = {
                NbTextButton(onClick = { confirmation = false }) { Text(ui(R.string.nb_rank_cancel)) }
            },
        )
    }
}

@Composable
private fun RankingNotice(text: String) {
    Surface(shape = NickDesign.card, color = PanelHi) {
        Text(text, Modifier.fillMaxWidth().padding(14.dp), color = TextMain, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RankingDiscordHero(active: Boolean, modifier: Modifier = Modifier) {
    val phase = rememberBackdropPhase(active && NickThemeStore.backdropAnimated.value, duration = 7400)
    val accent = Accent
    Box(
        modifier.height(208.dp).clip(AccountShape)
            .background(Brush.linearGradient(listOf(Panel, Bg, DiscordBlue.copy(alpha = 0.23f))))
            .border(1.dp, accent.copy(alpha = 0.25f), AccountShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val width = size.minDimension * 0.96f
            val height = size.minDimension * 0.52f
            val orbitSize = Size(width, height)
            val topLeft = center - Offset(width / 2, height / 2)
            val angle = phase.value
            for (index in 0..1) {
                val tilt = if (index == 0) -24f else 24f
                rotate(tilt) {
                    drawOval(accent.copy(alpha = 0.32f), topLeft, orbitSize, style = Stroke(0.8.dp.toPx()))
                    val position = angle + index * FULL_TURN / 2
                    val dot = center + Offset(cos(position) * width / 2, sin(position) * height / 2)
                    drawCircle(accent.copy(alpha = 0.20f), 6.dp.toPx(), dot)
                    drawCircle(accent, 2.dp.toPx(), dot)
                }
            }
        }
        val tile = RoundedCornerShape(30.dp)
        Box(
            Modifier.size(114.dp).graphicsLayer {
                translationY = sin(phase.value) * 10.dp.toPx()
                rotationZ = cos(phase.value) * 4f
            }.shadow(16.dp, tile).clip(tile)
                .background(Brush.linearGradient(listOf(accent, DiscordBlue, Color(0xFF26175D))))
                .border(1.dp, Color.White.copy(alpha = 0.25f), tile),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.ranking_discord_logo), null, Modifier.size(70.dp))
        }
    }
}

@Composable
private fun RankingProfileCard(profile: RankingProfile?, modifier: Modifier) {
    val url = profile?.avatar
    val avatar by produceState<ImageBitmap?>(null, url) {
        value = null
        if (url != null) value = withContext(Dispatchers.IO) { loadRankingAvatar(url)?.asImageBitmap() }
    }
    val handle = profile?.username?.let { "@${it.removePrefix("@")}" }
    val displayName = profile?.name ?: handle ?: ui(R.string.nb_rank_discord_account)
    Box(
        modifier.clip(AccountShape)
            .background(Panel)
            .border(1.dp, Accent.copy(alpha = 0.24f), AccountShape),
    ) {
        Box(
            Modifier.fillMaxWidth().height(58.dp).background(
                Brush.horizontalGradient(listOf(DiscordBlue.copy(alpha = 0.85f), Accent.copy(alpha = 0.66f), PanelHi)),
            ),
        )
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 30.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(58.dp).border(3.dp, Panel, CircleShape).clip(CircleShape)
                .background(PanelHi), contentAlignment = Alignment.Center) {
                val picture = avatar
                if (picture != null) Image(picture, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                else Image(painterResource(R.drawable.ranking_discord_logo), null, Modifier.size(28.dp))
            }
            Text(displayName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (profile?.name != null && handle != null) {
                Text(handle, color = TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(ui(R.string.nb_rank_discord_linked), color = Accent, textAlign = TextAlign.Start,
                style = MaterialTheme.typography.labelMedium)
        }
    }
}
