package com.shubab.app

import kotlin.math.*

data class InstrumentFx(
    val offsetMs:Int=0, val boostOn:Boolean=false, val boostDb:Int=6,
    val compress:Float=0f, val echo:Float=0f, val echoBeats:Float=.5f,
    val room:Float=0f, val sensitivity:Float=0f
)

internal class InstrumentBus(private val rate:Int, bass:Boolean) {
    private val line=FloatArray(rate*3/2+2)
    private val room=DiffuseVerb(rate,if(bass) 0 else 1)
    private val smooth=(1-exp(-1.0/(rate*.008))).toFloat()
    private val lowCut=(1-exp(-2*PI*(if(bass) 95 else 140)/rate)).toFloat()
    private val highCut=(1-exp(-2*PI*4600/rate)).toFloat()
    private val release=(1-exp(-1.0/(rate*.09))).toFloat()
    private val attack=(1-exp(-1.0/(rate*.003))).toFloat()
    private var gain=1f
    private var target=1f
    private var last=-2
    private var pos=0
    private var filled=0
    private var delay=1
    private var dc=0f
    private var lp=0f
    private var env=0f
    private var echo=0f
    private var verb=0f
    private var c=0f
    private var trim=1f
    private val blendSplit=(1-exp(-2*PI*(if(bass) 280 else 1050)/rate)).toFloat()
    private var shade=0f
    private var shadeTarget=0f
    private var shadeLow=0f
    private var sourceCompression=0f
    private var sourceRoom=0f
    var bed=1f
        private set
    fun setup(p:InstrumentFx,bpm:Int,enabled:Boolean,source:FollowSoundProfile?=null) {
        shadeTarget=(source?.tone ?: 0f)*.25f
        // Keep automatic ambience independent of, and below, the manual room setting.
        sourceRoom=((source?.room ?: 0f)*(1f+(source?.width ?: 0f)*.35f)).coerceAtMost(.20f)
        // Only tame a little of the transient range in consistently levelled references.
        sourceCompression=if(source!=null) (.32f-source.dynamics).coerceAtLeast(0f)*.28f else 0f
        val boost=if(p.boostOn && enabled) p.boostDb.coerceIn(0,12) else 0
        target=10f.pow(boost/20f)
        trim=10f.pow(-boost/40f)
        val next=(p.echoBeats*60*rate/bpm.coerceIn(40,240)).roundToInt().coerceIn(1,line.lastIndex)
        if(delay!=next){delay=next;filled=0}
        if(last==-2) gain=target
    }
    fun at(input:Float,frame:Int,p:InstrumentFx,on:Boolean):Float {
        if(last+1!=frame && last!=-2){
            room.clear(); filled=0;env=0f;dc=0f;lp=0f;bed=1f;shadeLow=0f
        }
        last=frame
        gain+=smooth*(target-gain)
        c+=smooth*((p.compress+if(on) sourceCompression*(1f-p.compress) else 0f)-c)
        shade+=smooth*((if(on)shadeTarget else 0f)-shade)
        shadeLow+=blendSplit*(input-shadeLow)
        val shaped=input+shade*(input-shadeLow)
        echo+=smooth*((if(on)p.echo else 0f)-echo)
        verb+=smooth*((if(on)p.room+sourceRoom*(1f-p.room) else 0f)-verb)
        val a=abs(shaped)
        env+=(if(a>env) attack else release)*(a-env)
        // Parallel compression retains the leading edge. Saturation limits only the extra drive.
        val level=1f+c*(2.35f/(1f+2.6f*env)-1f)
        val driven=shaped*level*gain
        val x=if(abs(driven)<.53f) driven else sign(driven)*(.53f+.39f*tanh((abs(driven)-.53f)/.39f))
        val depth=((env-.0001f)*45f).coerceIn(0f,1f)
        bed+=(if(a>.002f) attack else release)*(1f-depth*(1f-trim)-bed)
        if(abs(bed-1f)<.00001f && depth==0f) bed=1f
        if(echo<.0001f && verb<.0001f) {
            if(filled>0){filled=0;room.clear();dc=0f;lp=0f}
            return x
        }
        dc+=lowCut*(x-dc)
        lp+=highCut*(x-dc-lp)
        val delayed=if(filled>=delay) line[(pos+line.size-delay)%line.size] else 0f
        line[pos]=if(echo>.0001f) lp+.34f*delayed else 0f
        if(++pos==line.size) pos=0
        if(filled<line.size) filled++
        val wet=room.sample(if(verb>.0001f) lp else 0f,verb)
        return x+delayed*echo*.78f+wet*verb*.56f
    }
}
