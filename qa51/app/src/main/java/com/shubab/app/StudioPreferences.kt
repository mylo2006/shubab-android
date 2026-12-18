package com.shubab.app

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

internal data class WorkspaceLayout(val order: List<WorkTab> = WorkTab.entries,
                                    val favorites: Set<WorkTab> = emptySet(),
                                    val hidden: Set<WorkTab> = emptySet()) {
    fun visible(): List<WorkTab> = order.filterNot { it in hidden }.sortedBy { it !in favorites }.ifEmpty { WorkTab.entries }
    fun save(prefs: SharedPreferences) {
        prefs.edit().putString("layout-order",order.joinToString(",") { it.name })
            .putStringSet("layout-favorites",favorites.map { it.name }.toSet())
            .putStringSet("layout-hidden",hidden.map { it.name }.toSet()).apply()
    }
    companion object {
        fun load(prefs: SharedPreferences): WorkspaceLayout {
            fun tabs(ids: Collection<String>) = ids.mapNotNull { id -> WorkTab.entries.find { it.name == id } }
            val order = tabs(prefs.getString("layout-order",null).orEmpty().split(","))
            return WorkspaceLayout((order+WorkTab.entries).distinct(),
                tabs(prefs.getStringSet("layout-favorites",null).orEmpty()).toSet(),
                tabs(prefs.getStringSet("layout-hidden",null).orEmpty()).toSet())
        }
    }
}

@Composable
internal fun WorkspacePanel(value: WorkspaceLayout, change: (WorkspaceLayout)->Unit) {
    StudioSection("전문가 메뉴 배치",reset={ change(WorkspaceLayout()) }) {
        for (tab in value.order) {
            val index=value.order.indexOf(tab)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(tab.label,Modifier.weight(1f),maxLines=1,style=MaterialTheme.typography.labelSmall)
                TextButton({
                    if (index > 0) change(value.copy(order=value.order.toMutableList().also {
                        it[index]=it[index-1]; it[index-1]=tab
                    }))
                }, enabled=index>0, contentPadding=PaddingValues(horizontal=4.dp)) { Text("↑") }
                TextButton({
                    val next=if (tab in value.favorites) value.favorites-tab else value.favorites+tab
                    change(value.copy(favorites=next))
                },contentPadding=PaddingValues(horizontal=4.dp)) { Text(if(tab in value.favorites) "★" else "☆") }
                TextButton({
                    val next=if(tab in value.hidden) value.hidden-tab else value.hidden+tab
                    if (next.size < WorkTab.entries.size) change(value.copy(hidden=next))
                },contentPadding=PaddingValues(horizontal=4.dp)) { Text(if(tab in value.hidden) "표시" else "숨김") }
            }
        }
    }
}

@Composable
internal fun NamedPreset(scope: String, prefs: SharedPreferences, save: ()->String, load: (String)->Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val prefix="preset-$scope:"
    var names by remember(scope) { mutableStateOf(prefs.all.keys.filter { it.startsWith(prefix) }.sorted()) }
    TextButton({ open=!open }) { Text(if(open) "프리셋 접기" else "사용자 프리셋") }
    if(open) {
        OutlinedTextField(name,{ name=it.take(50) },label={ Text("프리셋 이름") },singleLine=true)
        TextButton({
            val key=prefix+name.trim()
            prefs.edit().putString(key,save()).apply()
            names=prefs.all.keys.filter { it.startsWith(prefix) }.sorted()
        },enabled=name.isNotBlank()) { Text("현재 설정 저장") }
        names.forEach { key ->
            TextButton({ prefs.getString(key,null)?.let(load) }) { Text(key.removePrefix(prefix)) }
        }
    }
}

internal fun encodeTrack(p: TrackSettings): String =
    JSONObject().put("eq",JSONArray(p.eq)).put("hp",p.highPass).put("lp",p.lowPass).toString()

internal fun decodeTrack(json: String): TrackSettings {
    val o=JSONObject(json)
    val eq=o.getJSONArray("eq")
    return TrackSettings(List(10) { eq.optDouble(it,0.0).toFloat().coerceIn(-12f,12f) },
        o.optDouble("hp",0.0).toFloat().coerceIn(0f,2000f),
        o.optDouble("lp",0.0).toFloat().coerceIn(0f,20000f))
}

internal fun encodeRhythm(settings: RhythmSettings): String = JSONObject().apply {
    put("bassBus",settings.bass.bus.json());put("beatBus",settings.beat.bus.json())
    with(settings.bass){put("sustain",sustain);put("decay",decay);put("glide",glide);put("drive",drive);put("long808",long808)}
    put("bassMode",settings.bass.mode.name)
    put("bassGainDb",settings.bass.gainDb)
    put("beatMode",settings.beat.mode.name)
    put("beatGainDb",settings.beat.gainDb)
    put("bpm",settings.bpm); put("startSeconds",settings.startSeconds)
    with(settings.bass) {
        put("kind",kind.name); put("bassPattern",pattern.name); put("wave",wave?.name)
        put("note",note)
        put("bass",JSONArray(listOf(strength,depth,punch,brightness,length,attack,release,harmonics,filter)))
        custom?.let { put("bassSteps",JSONArray(it)) }
    }
    with(settings.beat) {
        put("beatPattern",pattern.name); put("period",repeatSteps)
        put("beat",JSONArray(listOf(strength,punch,clarity,volume,kick,snare,hat,swing)))
        kickSteps?.let { put("kickSteps",JSONArray(it)) }
        snareSteps?.let { put("snareSteps",JSONArray(it)) }
        hatSteps?.let { put("hatSteps",JSONArray(it)) }
        put("offset",JSONArray(offsetMs))
    }
}.toString()

internal fun decodeRhythm(text: String): RhythmSettings {
    val p=JSONObject(text)
    val b=p.getJSONArray("bass")
    val d=p.getJSONArray("beat")
    fun JSONArray.level(i:Int)=getDouble(i).toFloat().coerceIn(0f,1f)
    fun steps(name:String) = p.optJSONArray(name)?.let { seq -> List(16) { seq.optInt(it).coerceIn(0,3) } }
    val bass=BassSettings(BassKind.valueOf(p.getString("kind")),BassPattern.valueOf(p.getString("bassPattern")),
        b.level(0),b.level(1),b.level(2),b.level(3),
        p.optString("wave").takeIf { it.isNotEmpty() }?.let(ExternalCarrier::valueOf),p.optInt("note",36).coerceIn(24,72),
        b.level(4),b.level(5),b.level(6),b.level(7),b.level(8),steps("bassSteps"),
        p.optDouble("bassGainDb",0.0).toFloat().coerceIn(0f,18f),
        FollowMode.entries.firstOrNull { it.name==p.optString("bassMode") } ?: FollowMode.FREE,p.bus("bassBus"),
        p.amount("sustain",.75f),p.amount("decay",.55f),p.amount("glide",.12f),p.amount("drive",.5f),p.optBoolean("long808",true))
    val beat=BeatSettings(BeatPattern.valueOf(p.getString("beatPattern")),d.level(0),d.level(1),d.level(2),
        d.level(3),d.level(4),d.level(5),d.level(6),d.level(7),p.optInt("period",16).coerceIn(4,16),
        steps("kickSteps"),steps("snareSteps"),steps("hatSteps"),
        List(16) { p.optJSONArray("offset")?.optInt(it)?.coerceIn(-24,24) ?: 0 },
        p.optDouble("beatGainDb",0.0).toFloat().coerceIn(0f,18f),
        FollowMode.entries.firstOrNull { it.name==p.optString("beatMode") && (it==FollowMode.FREE || it==FollowMode.SOURCE || it==FollowMode.GRID) } ?: FollowMode.FREE,p.bus("beatBus"))
    return RhythmSettings(p.optInt("bpm",110).coerceIn(40,240),bass,beat,p.optDouble("startSeconds",0.0).coerceAtLeast(0.0))
}

private fun InstrumentFx.json()=JSONObject().apply {
    put("offset",offsetMs);put("boostOn",boostOn);put("boostDb",boostDb)
    put("compress",compress);put("echo",echo);put("beats",echoBeats)
    put("room",room);put("gate",sensitivity)
}
private fun JSONObject.amount(name:String,default:Float):Float =
    optDouble(name,default.toDouble()).toFloat().takeIf{it.isFinite()}?.coerceIn(0f,1f) ?: default
private fun JSONObject.bus(key:String):InstrumentFx {
    val p=optJSONObject(key) ?: return InstrumentFx()
    return InstrumentFx(p.optInt("offset").coerceIn(-120,120),p.optBoolean("boostOn"),
        p.optInt("boostDb",6).coerceIn(0,12),p.amount("compress",0f),p.amount("echo",0f),
        p.amount("beats",.5f).coerceAtLeast(.25f),p.amount("room",0f),p.amount("gate",0f))
}
