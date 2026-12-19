package com.example.nickbar.desktop

import com.example.nickbar.*
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.prefs.Preferences

internal val settings = Preferences.userRoot().node("com/example/nickbar/desktop")
internal val dataDir: Path = Path.of(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "NickBar", "desktop")
internal data class SavedPlaylist(val id: String = UUID.randomUUID().toString(), val name: String, val paths: List<String> = emptyList(), val description:String="",val wallpaper:String="",val rules:DesktopSmartRules?=null)
internal data class SavedMix(val playlist: String, val from: String, val to: String, val plan: MixPlan, val outPhaseMs:Long?=null,val inPhaseMs:Long?=null)
internal data class DesktopData(val playlists: List<SavedPlaylist> = emptyList(), val mixes: List<SavedMix> = emptyList(),val favorites:Set<String> = emptySet(),val added:Map<String,Long> = emptyMap(),val played:Map<String,Long> = emptyMap(),val counts:Map<String,Long> = emptyMap()) {
    fun mixEntry(playlist: String?, from: Path, to: Path): SavedMix? = mixes.firstOrNull { it.playlist == playlist && it.from == from.toString() && it.to == to.toString() }
    fun mix(playlist: String?, from: Path, to: Path): MixPlan? = mixEntry(playlist,from,to)?.plan
}
private fun <T : Enum<T>> enumValue(value: String, values: Array<T>, fallback: T): T = values.firstOrNull { it.name == value } ?: fallback
internal fun loadData(): DesktopData = runCatching {
    val file = dataDir.resolve("library.json")
    if (!Files.exists(file)) return@runCatching DesktopData()
    val root = JSONObject(Files.readString(file))
    val lists = root.optJSONArray("playlists") ?: JSONArray()
    val mixes = root.optJSONArray("mixes") ?: JSONArray()
    DesktopData((0 until lists.length()).mapNotNull { i ->
        val item = lists.optJSONObject(i) ?: return@mapNotNull null
        val id = item.optString("id"); val name = item.optString("name")
        if (id.isBlank() || name.isBlank()) return@mapNotNull null
        val paths = item.optJSONArray("paths") ?: JSONArray()
        SavedPlaylist(id, name, (0 until paths.length()).map(paths::getString).distinct(),item.optString("description"),item.optString("wallpaper"),item.optJSONObject("rules")?.let{DesktopSmartRules.read(it)})
    }, (0 until mixes.length()).mapNotNull { i ->
        val m = mixes.optJSONObject(i) ?: return@mapNotNull null
        SavedMix(m.getString("playlist"), m.getString("from"), m.getString("to"), MixPlan(
            overlapMs = m.optLong("overlap", 8000), endMs = m.optLong("end").takeIf { it > 0 },
            incomingMs = m.optLong("cue"), curve = enumValue(m.optString("curve"), MixCurve.entries.toTypedArray(), MixCurve.LINEAR),
            eq = enumValue(m.optString("eq"), MixEq.entries.toTypedArray(), MixEq.NONE),
            filter = enumValue(m.optString("filter"), MixFilter.entries.toTypedArray(), MixFilter.NONE),
            outRate = m.optDouble("outRate", 1.0).toFloat(), inRate = m.optDouble("inRate", 1.0).toFloat(),
            preservePitch = m.optBoolean("pitch", true), effect = enumValue(m.optString("effect"), MixEffect.entries.toTypedArray(), MixEffect.NONE),
            loop = enumValue(m.optString("loop"), MixLoop.entries.toTypedArray(), MixLoop.NONE), outBeatMs = m.optLong("outBeat"), inBeatMs = m.optLong("inBeat")
        ),m.optLong("outPhase").takeIf{m.has("outPhase")&&!m.isNull("outPhase")},m.optLong("inPhase").takeIf{m.has("inPhase")&&!m.isNull("inPhase")})
    }, (root.optJSONArray("favorites")?:JSONArray()).let{a->(0 until a.length()).map{a.optString(it)}.toSet()},readTimes(root.optJSONObject("added")),readTimes(root.optJSONObject("played")),readTimes(root.optJSONObject("counts")))
}.getOrElse { DesktopData() }

internal fun saveData(data: DesktopData) {
    Files.createDirectories(dataDir)
    val lists = JSONArray(data.playlists.map { JSONObject().put("id", it.id).put("name", it.name).put("paths", JSONArray(it.paths)).put("description",it.description).put("wallpaper",it.wallpaper).apply{it.rules?.let{rule->put("rules",rule.json())}} })
    val mixes = JSONArray(data.mixes.map { item ->
        val p = item.plan
        JSONObject().put("playlist", item.playlist).put("from", item.from).put("to", item.to)
            .put("overlap", p.overlapMs).put("end", p.endMs ?: 0).put("cue", p.incomingMs)
            .put("curve", p.curve.name).put("eq", p.eq.name).put("filter", p.filter.name).put("effect", p.effect.name)
            .put("loop", p.loop.name).put("outRate", p.outRate.toDouble()).put("inRate", p.inRate.toDouble())
            .put("pitch", p.preservePitch).put("outBeat", p.outBeatMs).put("inBeat", p.inBeatMs)
            .apply{item.outPhaseMs?.let{put("outPhase",it)};item.inPhaseMs?.let{put("inPhase",it)}}
    })
    val dest = dataDir.resolve("library.json")
    val tmp = Files.createTempFile(dataDir, "library-", ".tmp")
    try {
        Files.writeString(tmp, JSONObject().put("playlists", lists).put("mixes", mixes).put("favorites",JSONArray(data.favorites.toList())).put("added",JSONObject(data.added)).put("played",JSONObject(data.played)).put("counts",JSONObject(data.counts)).toString())
        try { Files.move(tmp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING) }
    } finally { Files.deleteIfExists(tmp) }
}

private fun readTimes(obj:JSONObject?):Map<String,Long> = obj?.let{j->j.keys().asSequence().associateWith{j.optLong(it)}}?:emptyMap()
internal data class DesktopSmartRules(val formats:Set<String> = emptySet(),val addedDays:Int=0,val favoritesOnly:Boolean=false,val unplayedDays:Int=0){
    fun json()=JSONObject().put("formats",JSONArray(formats.toList())).put("addedDays",addedDays).put("favoritesOnly",favoritesOnly).put("unplayedDays",unplayedDays)
    companion object{
        fun read(j:JSONObject):DesktopSmartRules{val a=j.optJSONArray("formats")?:JSONArray();return DesktopSmartRules((0 until a.length()).map{a.optString(it)}.filter{it.isNotBlank()}.take(5).toSet(),j.optInt("addedDays").coerceIn(0,365),j.optBoolean("favoritesOnly"),j.optInt("unplayedDays").coerceIn(0,365))}
    }
}
internal fun SavedPlaylist.tracksFrom(tracks:List<LocalTrack>,data:DesktopData,now:Long=System.currentTimeMillis()):List<LocalTrack>{
    val rule=rules
    if(rule==null){val byPath=tracks.associateBy{it.path.toString()};return paths.mapNotNull{byPath[it]}}
    val day=86_400_000L
    return tracks.filter{t->val path=t.path.toString()
        (rule.formats.isEmpty()||t.format.uppercase() in rule.formats)&&
        (!rule.favoritesOnly||path in data.favorites)&&
        (rule.addedDays==0||(data.added[path]?:0)>=now-rule.addedDays*day)&&
        (rule.unplayedDays==0||(data.played[path]?:0)<=now-rule.unplayedDays*day)
    }.sortedBy{it.title.lowercase()}
}
