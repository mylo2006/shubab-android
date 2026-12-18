package com.shubab.app

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

internal data class ProjectTrack(val uri: Uri, val name: String)

internal object StudioProject {
    fun encode(vocal: ProjectTrack?, backing: ProjectTrack?, wholeMix: Boolean, settings: Fx,
               switches: StudioEffects, position: Double,bassRef:Uri?=null,beatRef:Uri?=null,
               originalBassUri:Uri?=null,originalDrumsUri:Uri?=null): String = JSONObject().apply {
        put("version",1)
        bassRef?.let{put("bassRef",it.toString())};beatRef?.let{put("beatRef",it.toString())}
        originalBassUri?.let{put("originalBassUri",it.toString())}
        originalDrumsUri?.let{put("originalDrumsUri",it.toString())}
        put("vocal",vocal?.json())
        put("backing",backing?.json())
        put("wholeMix",wholeMix)
        put("settings",Presets.encode(settings))
        put("position",position)
        put("effects",JSONArray(with(switches) {
            listOf(enabled,voice,post,eq,quality,bass,beat,reduceDrums,reduceBass,clips)
        }))
        put("reduction",JSONArray(with(settings.reduction) {
            listOf(drum,bass,kick,snare,hat,bassHz,attackMs,sustainMs,threshold,ratio,releaseMs,bandwidth)
        }))
        put("clips",JSONArray(settings.clips.map { clip ->
            JSONObject().apply {
                put("uri", requireNotNull(clip.source) { "효과음 파일을 다시 지정하세요." })
                put("name",clip.name)
                put("start",clip.start)
                put("duration",clip.duration)
                put("sourceOffset",clip.sourceOffset)
                put("speed",clip.speed); put("semitones",clip.semitones)
                put("gain",clip.gain.toDouble())
                put("pan",clip.pan.toDouble())
                put("in",clip.fadeIn)
                put("out",clip.fadeOut)
                put("loop",clip.loop)
                put("enabled",clip.enabled)
            }
        }))
    }.toString()

    private fun ProjectTrack.json() = JSONObject().put("uri",uri.toString()).put("name",name)

    suspend fun decode(value: String, read: suspend (Uri, String) -> AudioData): Restored {
        val data=JSONObject(value)
        require(data.getInt("version")==1)
        fun track(key: String) = data.optJSONObject(key)?.let {
            ProjectTrack(Uri.parse(it.getString("uri")),it.getString("name"))
        }
        val vocal = track("vocal")
        val backing = track("backing")
        val vocalAudio = vocal?.let { read(it.uri,it.name) }
        val backingAudio = backing?.let { read(it.uri,it.name) }
        val r = data.getJSONArray("reduction")
        fun amount(i: Int) = r.getDouble(i).toFloat()
        val reduction = TrackReductionSettings(amount(0),amount(1),amount(2),amount(3),amount(4),
            amount(5),amount(6),amount(7),amount(8),amount(9),amount(10),amount(11))
        val clips = data.getJSONArray("clips")
        val entries = List(clips.length()) { i ->
            val clip=clips.getJSONObject(i)
            val uri=clip.getString("uri")
            val name=clip.getString("name")
            val audio = read(Uri.parse(uri),name)
            TimelineClip(i+1L,name,audio,clip.getDouble("start"),
                clip.getDouble("duration"),clip.getDouble("gain").toFloat(),clip.getDouble("pan").toFloat(),
                clip.getDouble("in"),clip.getDouble("out"),clip.getBoolean("loop"),clip.getBoolean("enabled"),uri,clip.optDouble("sourceOffset",0.0),clip.optDouble("speed",1.0).coerceIn(.5,2.0),clip.optDouble("semitones",0.0).coerceIn(-12.0,12.0))
        }
        val s=data.getJSONArray("effects")
        val switches=StudioEffects(s.getBoolean(0),s.getBoolean(1),s.getBoolean(2),s.getBoolean(3),s.getBoolean(4),
            s.getBoolean(5),s.getBoolean(6),s.getBoolean(7),s.getBoolean(8),s.getBoolean(9))
        return Restored(vocal,backing,vocalAudio,backingAudio,data.getBoolean("wholeMix"),
            Presets.decode(data.getString("settings")).copy(reduction=reduction,clips=entries),
            switches,data.getDouble("position"),
            data.optString("bassRef").takeIf{it.isNotBlank()}?.let(Uri::parse),data.optString("beatRef").takeIf{it.isNotBlank()}?.let(Uri::parse),
            data.optString("originalBassUri").takeIf{it.isNotBlank()}?.let(Uri::parse),
            data.optString("originalDrumsUri").takeIf{it.isNotBlank()}?.let(Uri::parse))
    }

    data class Restored(val vocal: ProjectTrack?, val backing: ProjectTrack?, val vocalAudio: AudioData?,
                        val backingAudio: AudioData?, val wholeMix: Boolean, val settings: Fx,
                        val switches: StudioEffects, val position: Double,val bassRef:Uri?=null,val beatRef:Uri?=null,
                        val originalBassUri:Uri?=null,val originalDrumsUri:Uri?=null)
}
