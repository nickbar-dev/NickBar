package com.example.nickbar

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi

private val gold = Color(0xFFF6CE72)
private val silver = Color(0xFFCDD9E9)
private val bronze = Color(0xFFE9AD88)
private const val COMMUNITY_RANKING_URL = "https://nickbar-dev.github.io/ranking.html"

@UnstableApi
@Composable
internal fun MostPlayedScreen(vm: PlayerViewModel, onBack: () -> Unit, onAdd: (Track) -> Unit) {
    val context = LocalContext.current
    val ranking = vm.mostPlayed
    val entrance = rememberLibraryEntrance(ranking.isNotEmpty())
    val tracks = remember(ranking) { ranking.map(PlayedTrack::track) }
    val leaderPlays = ranking.firstOrNull()?.plays ?: 1L
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(
                Ico.BACK, onBack,
                modifier = Modifier.semantics { contentDescription = ui(R.string.nb_voltar) },
            )
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(ui(R.string.nb_most_played), color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(ui(R.string.nb_1_s_musicas, tracks.size), color = TextDim, fontSize = 12.sp)
            }
            if (tracks.isNotEmpty()) {
                NbTextButton(onClick = { vm.playFrom(tracks, tracks.first()) }) { Text(ui(R.string.nb_tocar_tudo), color = Accent) }
            }
        }
        NbOutlinedButton(
            modifier = Modifier.align(Alignment.CenterHorizontally)
                .widthIn(max = 580.dp).fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp).heightIn(min = 48.dp),
            border = BorderStroke(1.dp, Accent.copy(alpha = 0.6f)),
            onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(COMMUNITY_RANKING_URL)))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, ui(R.string.nb_nenhum_navegador_disponivel), Toast.LENGTH_SHORT).show()
                }
            },
        ) {
            Text(ui(R.string.nb_open_community_ranking), color = Accent, textAlign = TextAlign.Center)
        }
        if (ranking.isEmpty()) {
            Hint(ui(R.string.nb_most_played_empty))
        } else {
            LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                item(key = "podium") {
                    Row(
                        Modifier.libraryEntrance(entrance, 0).widthIn(max = 580.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        for (index in listOf(1, 0, 2)) {
                            val entry = ranking.getOrNull(index)
                            val column = Modifier.weight(if (index == 0) 1.15f else 1f)
                            if (entry == null) Spacer(column)
                            else PodiumPlace(entry, index, leaderPlays, column) { vm.playFrom(tracks, entry.track) }
                        }
                    }
                }
                itemsIndexed(ranking.drop(3), key = { _, entry -> entry.track.id }) { index, entry ->
                    Column(Modifier.libraryEntrance(entrance, index + 1).widthIn(max = 660.dp).fillMaxWidth().padding(horizontal = 12.dp)) {
                        HorizontalDivider(color = PanelHi)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "#${index + 4}", color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                                modifier = Modifier.widthIn(min = 40.dp).padding(end = 4.dp),
                            )
                            Column(Modifier.weight(1f).padding(vertical = 3.dp)) {
                                TrackRow(
                                    track = entry.track,
                                    active = entry.track.id == vm.current?.id,
                                    onClick = { vm.playFrom(tracks, entry.track) },
                                    extraInfo = playCount(entry.plays),
                                ) { dismiss -> TrackActions(vm, entry.track, onAdd, dismiss) }
                                PlayCountBar(
                                    plays = entry.plays, leader = leaderPlays, tint = Accent,
                                    modifier = Modifier.padding(start = 80.dp, end = 50.dp, bottom = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@UnstableApi
@Composable
private fun PodiumPlace(entry: PlayedTrack, index: Int, leaderPlays: Long, modifier: Modifier, onClick: () -> Unit) {
    val tint = when (index) { 0 -> gold; 1 -> silver; else -> bronze }
    val step = when (index) { 0 -> 26.dp; 1 -> 15.dp; else -> 7.dp }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (index == 0) AnimatedCrown(Modifier.size(width = 48.dp, height = 34.dp).padding(bottom = 5.dp))
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            color = Panel,
            contentColor = TextMain,
            border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 8.dp)) {
                val art = maxWidth.coerceIn(1.dp, if (index == 0) 86.dp else 70.dp)
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("#${index + 1}", color = tint, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Cover(entry.track, art, cornerRadius = 10.dp)
                    Text(
                        entry.track.title, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(entry.track.artist, color = TextDim, fontSize = 11.sp, textAlign = TextAlign.Center,
                        maxLines = 1, minLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(playCount(entry.plays), color = tint, fontSize = 11.sp, textAlign = TextAlign.Center,
                        fontWeight = FontWeight.SemiBold)
                    PlayCountBar(entry.plays, leaderPlays, tint)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(step).background(Brush.verticalGradient(
            listOf(tint.copy(alpha = 0.35f), tint.copy(alpha = 0.09f)),
        )))
    }
}

private fun playCount(plays: Long): String =
    ui(if (plays == 1L) R.string.nb_play_count_one else R.string.nb_play_count_many, plays)

@Composable
private fun PlayCountBar(plays: Long, leader: Long, tint: Color, modifier: Modifier = Modifier) {
    val fraction = (plays.toDouble() / leader.coerceAtLeast(1L)).toFloat().coerceIn(0f, 1f)
    Box(modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)).background(tint.copy(alpha = 0.15f))) {
        Box(Modifier.fillMaxWidth(fraction).height(4.dp).clip(RoundedCornerShape(4.dp)).background(tint))
    }
}

@Composable
private fun AnimatedCrown(modifier: Modifier) {
    val motion = rememberInfiniteTransition(label = "Crown motion")
    val tilt = motion.animateFloat(
        initialValue = -10f, targetValue = 10f,
        animationSpec = infiniteRepeatable(tween(4900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "Crown tilt",
    )
    val sweep = motion.animateFloat(
        initialValue = -0.24f, targetValue = 1.24f,
        animationSpec = infiniteRepeatable(tween(7600, easing = LinearEasing)),
        label = "Crown shine",
    )
    Canvas(
        modifier.graphicsLayer {
            rotationZ = tilt.value
            translationY = tilt.value * size.height * 0.006f
        }.drawWithCache {
            val w = size.width
            val h = size.height
            val crown = Path().apply {
                moveTo(0.08f * w, 0.28f * h)
                quadraticBezierTo(0.25f * w, 0.70f * h, 0.30f * w, 0.31f * h)
                quadraticBezierTo(0.47f * w, 0.70f * h, 0.50f * w, 0.10f * h)
                quadraticBezierTo(0.55f * w, 0.70f * h, 0.70f * w, 0.31f * h)
                quadraticBezierTo(0.76f * w, 0.70f * h, 0.92f * w, 0.28f * h)
                lineTo(0.81f * w, 0.89f * h)
                lineTo(0.19f * w, 0.89f * h)
                close()
            }
            val metal = Brush.verticalGradient(listOf(Color(0xFFFFE8A9), gold, Color(0xFFC58A38)), endY = h)
            val sheen = Brush.horizontalGradient(
                listOf(Color.Transparent, Color.White.copy(alpha = 0.88f), Color.Transparent),
                startX = -w * 0.17f, endX = w * 0.17f,
            )
            onDrawBehind {
                drawPath(crown, metal)
                clipPath(crown) {
                    translate(left = w * sweep.value) {
                        drawRect(sheen, topLeft = Offset(-w * 0.17f, 0f),
                            size = androidx.compose.ui.geometry.Size(w * 0.34f, h))
                    }
                }
            }
        },
    ) {}
}
