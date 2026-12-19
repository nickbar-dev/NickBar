package com.example.nickbar.desktop

import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal var lyricsRevision by mutableIntStateOf(0)
internal data class DesktopLyric(val time:Long?,val text:String,val parts:List<Pair<Int,Long>> = emptyList())
private val stamp=Regex("\\[(\\d+):(\\d+(?:[.,]\\d+)?)\\]")
private val wordStamp=Regex("<(\\d+):(\\d+(?:[.,]\\d+)?)>")
private fun time(m:MatchResult):Long?=runCatching{m.groupValues[1].toLong()*60000+(m.groupValues[2].replace(',','.').toDouble()*1000).toLong()}.getOrNull()
internal fun parseDesktopLyrics(raw:String):List<DesktopLyric>{
    if(raw.trimStart().startsWith("<") && raw.contains("<tt")) return parseTtmlDesktop(raw)
    if(raw.contains("lines:") && raw.contains("start_ms:")) return parseYamlDesktop(raw)
    val offset=Regex("(?i)\\[offset:([+-]?\\d+)\\]").find(raw)?.groupValues?.get(1)?.toLongOrNull()?:0L
    val parsed=raw.lineSequence().flatMap{line->
        val tags=stamp.findAll(line).toList()
        val body=line.replace(stamp,"")
        val text=wordStamp.replace(body,"")
        if(text.isBlank()||text.trim().matches(Regex("\\[[^]]+:.*]")))emptySequence()
        else if(tags.isEmpty())sequenceOf(DesktopLyric(null,text.trim()))
        else tags.asSequence().mapNotNull{tag->time(tag)?.let{t->
            var removed=0
            val leading=text.length-text.trimStart().length
            val parts=wordStamp.findAll(body).mapNotNull{m->
                val index=(m.range.first-removed-leading).coerceIn(0,text.trim().length)
                removed+=m.value.length
                time(m)?.let{index to (it+offset).coerceAtLeast(0)}
            }.toList()
            DesktopLyric((t+offset).coerceAtLeast(0),text.trim(),parts.takeIf{points->points.any{it.first<text.trim().length}}.orEmpty())
        }}
    }.toList()
    return if(parsed.any{it.time!=null})parsed.filter{it.time!=null}.sortedBy{it.time} else parsed
}

private fun parseTtmlDesktop(raw:String):List<DesktopLyric> = runCatching {
    require(!raw.contains("<!DOCTYPE",true) && !raw.contains("<!ENTITY",true))
    fun millis(s:String):Long? = when {
        s.endsWith("ms")->s.dropLast(2).toDoubleOrNull()?.toLong()
        s.endsWith("s")->s.dropLast(1).toDoubleOrNull()?.let{(it*1000).toLong()}
        ':' in s -> s.split(':').map{it.toDouble()}.fold(0.0){a,b->a*60+b}.let{(it*1000).toLong()}
        else -> null
    }
    val factory=javax.xml.parsers.DocumentBuilderFactory.newInstance().apply{
        isNamespaceAware=true;isExpandEntityReferences=false
        setFeature("http://apache.org/xml/features/disallow-doctype-decl",true)
        setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD,"")
        setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA,"")
    }
    val rows=factory.newDocumentBuilder().parse(org.xml.sax.InputSource(java.io.StringReader(raw))).getElementsByTagNameNS("*","p")
    (0 until rows.length).mapNotNull{i->
        val row=rows.item(i) as org.w3c.dom.Element
        val start=millis(row.getAttribute("begin"))?:return@mapNotNull null
        val text=row.textContent
        val leading=text.length-text.trimStart().length
        val parts=mutableListOf<Pair<Int,Long>>()
        var cursor=0
        for(j in 0 until row.childNodes.length){
            val node=row.childNodes.item(j)
            if(node is org.w3c.dom.Element && node.localName=="span")millis(node.getAttribute("begin"))?.let{parts.add((cursor-leading).coerceAtLeast(0) to it)}
            cursor+=node.textContent.length
        }
        DesktopLyric(start,text.trim(),parts.filter{it.first<text.trim().length})
    }.filter{it.text.isNotBlank()}.sortedBy{it.time}
}.getOrDefault(emptyList())
private fun parseYamlDesktop(raw:String):List<DesktopLyric> = runCatching {
    val options=org.yaml.snakeyaml.LoaderOptions().apply{maxAliasesForCollections=10;codePointLimit=1_000_000}
    val root=org.yaml.snakeyaml.Yaml(org.yaml.snakeyaml.constructor.SafeConstructor(options)).load<Any>(raw) as? Map<*,*> ?: return@runCatching emptyList()
    val rows=root["lines"] as? List<*> ?: return@runCatching emptyList()
    rows.mapNotNull{item->
        val row=item as? Map<*,*> ?: return@mapNotNull null
        val start=(row["start_ms"] as? Number)?.toLong() ?: return@mapNotNull null
        val text=row["text"] as? String ?: return@mapNotNull null
        val words=(row["words"] as? List<*>).orEmpty().mapNotNull word@{w->
            val word=w as? Map<*,*> ?: return@word null
            val t=(word["start_ms"] as? Number)?.toLong() ?: return@word null
            val tx=word["text"] as? String ?: return@word null
            tx to t
        }
        var cursor=0
        val parts=if(words.joinToString(""){it.first}==text)words.map{val point=cursor to it.second;cursor+=it.first.length;point}else emptyList()
        DesktopLyric(start,text,parts)
    }.sortedBy{it.time}
}.getOrDefault(emptyList())
internal fun lyricsSyncLabel(raw:String):String {
    val lines=parseDesktopLyrics(raw)
    return when{lines.any{it.parts.isNotEmpty()}->tr("Sincronizada por palavra");lines.any{it.time!=null}->tr("Sincronizada por frase");else->tr("Letra sem sincronização")}
}

@Composable internal fun LyricsCredit(){
    TextButton(onClick={openPage("https://lrclib.net/")},modifier=Modifier.fillMaxWidth()){
        Text(tr("Fornecido por LRCLIB"),fontSize=11.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private data class LyricSweepRange(val start:Int,val end:Int,val from:Long,val to:Long)
private data class LyricSweepSlice(val path:Path,val left:Float,val right:Float,val rtl:Boolean){
    val width:Float get()=right-left
}

// Match NickBar Android: real word timestamps have priority. With a plain LRC,
// estimate the sweep within the line's time interval, weighted by word length.
// This is a visual estimate, not a claim of word-perfect synchronization.
private fun sweepRanges(line:DesktopLyric,nextMs:Long):List<LyricSweepRange>{
    val start=line.time?:return emptyList()
    val end=nextMs.coerceAtLeast(start+1)
    if(line.text.isBlank())return emptyList()
    if(line.parts.isNotEmpty()){
        val points=line.parts.filter{it.first in 0..line.text.length && it.second in start..end}
            .sortedWith(compareBy<Pair<Int,Long>>{it.first}.thenBy{it.second}).distinctBy{it.first}
        if(points.any{it.first<line.text.length}){
            val ordered=buildList{
                if(points.first().first>0)add(0 to start)
                addAll(points)
                if(points.last().first<line.text.length)add(line.text.length to end)
            }
            return ordered.zipWithNext().mapNotNull{(a,b)->
                if(a.first>=b.first||a.second>=end)null
                else LyricSweepRange(a.first,b.first,a.second,(b.second.coerceAtLeast(a.second+1)).coerceAtMost(end))
            }
        }
    }
    val words=Regex("""\S+\s*""").findAll(line.text).toList()
    if(words.isEmpty())return emptyList()
    val span=((end-start).coerceAtMost(10_000L)*.94).toLong().coerceAtLeast(1)
    val total=words.sumOf{it.value.trim().length.coerceAtLeast(1)}.coerceAtLeast(1)
    var weight=0
    return words.map{word->
        val from=start+span*weight/total
        weight+=word.value.trim().length.coerceAtLeast(1)
        val to=(start+span*weight/total).coerceAtLeast(from+1).coerceAtMost(end)
        LyricSweepRange(word.range.first,word.range.last+1,from,to)
    }
}

@Composable internal fun SyncedLyrics(raw:String,position:Long,modifier:Modifier,motion:Boolean,onSeek:(Long)->Unit,large:Boolean=false,topInset:androidx.compose.ui.unit.Dp=20.dp){
    val lines=remember(raw){parseDesktopLyrics(raw)}
    val active=lines.indexOfLast{it.time!=null&&it.time<=position}
    val list=rememberLazyListState()
    LaunchedEffect(active,raw){if(active>=0){val i=(active-1).coerceAtLeast(0);if(motion)list.animateScrollToItem(i)else list.scrollToItem(i)}}
    if(lines.isEmpty()){Box(modifier,contentAlignment=Alignment.Center){Text(tr("Nenhuma letra local disponível."),color=MaterialTheme.colorScheme.onSurfaceVariant)};return}
    LazyColumn(modifier.smoothWheel(list,motion),state=list,verticalArrangement=Arrangement.spacedBy(if(large)16.dp else 8.dp),contentPadding=PaddingValues(top=topInset,bottom=topInset)){
        items(lines.size){i->
            val line=lines[i]
            val start=line.time
            val next=(lines.getOrNull(i+1)?.time ?: ((start?:0)+4000)).coerceAtLeast((start?:0)+1)
            val chosen=active==i
            val font by animateFloatAsState(if(chosen)if(large)30f else 23f else if(large)24f else 19f,tween(if(motion)200 else 0))
            val accent=MaterialTheme.colorScheme.primary
            val bright=lerp(accent,Color.White,.78f)
            val color by androidx.compose.animation.animateColorAsState(if(chosen||start==null)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,tween(if(motion)240 else 0),label="lyric-color")
            val ranges=remember(line,next){sweepRanges(line,next)}
            var layout by remember(line){mutableStateOf<TextLayoutResult?>(null)}
            val duration=(next-(start?:0)).coerceAtLeast(1)
            val target=if(chosen&&start!=null)((position-start).toDouble()/duration).toFloat().coerceIn(0f,1f)else 0f
            // The audio snapshot arrives every 80 ms; interpolate the sweep at
            // the display's frame cadence instead of stepping once per update.
            val playhead by animateFloatAsState(target,tween(if(motion&&chosen)78 else 0,easing=LinearEasing),label="lyric-glow")
            Text(line.text,color=color,fontSize=font.sp,fontWeight=if(chosen)FontWeight.Bold else FontWeight.Medium,onTextLayout={layout=it},
                modifier=Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).clickable(enabled=start!=null){start?.let(onSeek)}.padding(8.dp).drawWithCache{
                    val measured=layout
                    val slices=if(measured==null)emptyList()else ranges.map{range->
                        (0 until measured.lineCount).mapNotNull{row->
                            val first=maxOf(range.start,measured.getLineStart(row))
                            val last=minOf(range.end,measured.getLineEnd(row,visibleEnd=true))
                            if(first>=last)return@mapNotNull null
                            val path=measured.getPathForRange(first,last)
                            val bounds=path.getBounds()
                            if(bounds.width<=0f)return@mapNotNull null
                            LyricSweepSlice(path,bounds.left,bounds.right,measured.getBidiRunDirection(first)==ResolvedTextDirection.Rtl)
                        }
                    }
                    val glowWidth=13.dp.toPx()
                    onDrawWithContent{
                        drawContent()
                        if(!chosen||start==null||measured==null||ranges.isEmpty())return@onDrawWithContent
                        val now=start+(playhead*duration).toLong()
                        val index=ranges.indexOfLast{it.from<=now}
                        if(index<0)return@onDrawWithContent
                        val range=ranges[index]
                        val complete=now>=range.to
                        val filled=if(complete)range.end else range.start
                        if(filled>0)clipPath(measured.getPathForRange(0,filled)){drawText(measured,color=accent)}
                        if(!complete){
                            val fraction=((now-range.from).toFloat()/(range.to-range.from).coerceAtLeast(1)).coerceIn(0f,1f)
                            val part=slices[index]
                            var distance=fraction*part.sumOf{it.width.toDouble()}.toFloat()
                            for(slice in part){
                                if(distance>=slice.width){
                                    clipPath(slice.path){drawText(measured,color=accent)}
                                    distance-=slice.width
                                    continue
                                }
                                val tip=if(slice.rtl)slice.right-distance else slice.left+distance
                                val brush=if(slice.rtl)Brush.horizontalGradient(
                                    0f to Color.Transparent,.38f to bright,1f to accent,
                                    startX=tip-glowWidth*.45f,endX=tip+glowWidth)
                                else Brush.horizontalGradient(0f to accent,.62f to bright,1f to Color.Transparent,
                                    startX=tip-glowWidth,endX=tip+glowWidth*.45f)
                                clipPath(slice.path){drawText(measured,brush=brush)}
                                break
                            }
                        }
                    }
                })
        }
    }
}
