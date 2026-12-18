package com.shubab.app

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import kotlin.math.*

internal fun guidePart(notes:List<MelodyNote>,bass:Boolean,velocities:List<Int> = emptyList()):Array<List<Strike>> {
    val tracks=Array(4){mutableListOf<Strike>()}
    for((index,n) in notes.withIndex().sortedBy{it.value.start}){
        val lane=if(bass) 0 else when(n.midi) {
            35,36 -> 1
            37,38,39,40 -> 2
            42,44,46,51,53,59 -> 3
            else -> continue
        }
        if(bass)require(n.midi in 12..84){"베이스 MIDI 음역을 확인해 주세요."}
        tracks[lane]+=Strike(n.start,(velocities.getOrNull(index) ?: 127)/127f,if(bass)n.midi else 0,n.end-n.start)
    }
    return Array(4){tracks[it]}
}
internal fun FollowMap.replacePart(part:Array<List<Strike>>,bass:Boolean):FollowMap {
    val next=Array(4){i->if((i==0)==bass) part[i] else tracks[i]}
    val notes=FollowCursor();val chords=FollowCursor()
    val kickNotes=next[1].map { hit ->
        val pitch=notes.at(next[0],hit.time+.075)?.takeIf{it.time+it.duration>=hit.time}
        Strike(hit.time,hit.level,pitch?.note ?: chords.at(roots,hit.time)?.note ?: 0,.17)
    }
    return FollowMap(next,beats,roots,kickNotes,downbeatIndex,beatsPerBar)
}

internal fun FollowMap.writePart(out:OutputStream,bass:Boolean,settings:InstrumentFx,bpm:Int) =
    writePart(out,bass,settings,MidiExportTiming.fixed(bpm))

internal fun FollowMap.writePart(out:OutputStream,bass:Boolean,settings:InstrumentFx,timing:MidiExportTiming){
    data class Msg(val tick:Int,val key:Int,val velocity:Int)
    val events=ArrayList<Msg>()
    val micros=timing.microsPerBeat
    val division=3840
    val ticks=timing.ticksPerSecond(division)
    for(i in tracks.indices) if((i==0)==bass) {
        val list=tracks[i]
        for((j,e) in list.withIndex()){
            if(e.level<settings.sensitivity) continue
            val key=when(i){0->e.note;1->36;2->38;else->42}
            val shiftedStart=e.time+settings.offsetMs.coerceIn(-120,120)*.001
            val duration=min(if(bass)e.duration else .055,(list.getOrNull(j+1)?.time ?: Double.MAX_VALUE)-e.time)
            val end=shiftedStart+duration
            // PCM advances from source frame zero. Trim pre-roll instead of
            // replaying a fully expired note or delaying a surviving note's end.
            if (end<=0.0 || duration<=0.0) continue
            val start=shiftedStart.coerceAtLeast(0.0)
            val a=(start*ticks).roundToInt()
            events+=Msg(a,key,(127*e.level).roundToInt().coerceIn(1,127))
            events+=Msg(max(a+1,(end*ticks).roundToInt()),key,0)
        }
    }
    require(events.isNotEmpty()){"저장할 음표가 없습니다. 타이밍과 약한 음 제외 설정을 확인하세요."}
    val buffer=ByteArrayOutputStream()
    val t=DataOutputStream(buffer)
    t.writeInt(0x00ff5103);t.writeByte(micros ushr 16);t.writeShort(micros)
    var prev=0
    var downbeat=timing.downbeatTick(division)?.takeIf { it<=events.maxOf { m->m.tick } }
    fun delta(next:Int) {
        val diff=next-prev
        require(diff in 0..0x0fffffff)
        for(s in 3 downTo 1) if(diff ushr (s*7)>0)t.writeByte((diff ushr (s*7) and 127) or 128)
        t.writeByte(diff and 127);prev=next
    }
    for(m in events.sortedWith(compareBy<Msg>{it.tick}.thenBy{it.velocity})){
        val marker=downbeat
        if(marker!=null && marker<=m.tick) {
            delta(marker)
            val name="Source downbeat".toByteArray(Charsets.US_ASCII)
            t.writeByte(0xff);t.writeByte(0x06);t.writeByte(name.size);t.write(name)
            downbeat=null
        }
        delta(m.tick)
        t.writeByte(if(bass)0x90 else 0x99);t.writeByte(m.key);t.writeByte(m.velocity)
    }
    t.writeInt(0x00ff2f00)
    with(DataOutputStream(out)){
        writeBytes("MThd");writeInt(6);writeInt(1);writeShort(division)
        writeBytes("MTrk");writeInt(buffer.size());buffer.writeTo(this);flush()
    }
}
