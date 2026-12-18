package com.shubab.app

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** Range times are absolute on the input vocal before speed and sample-rate changes. */
data class VocalDoubleSettings(
    val enabled: Boolean = false,
    val amount: Float = .45f,
    val sectionOnly: Boolean = false,
    val startSeconds: Double? = null,
    val endSeconds: Double? = null,
) {
    fun hasValidSection(): Boolean {
        val start = startSeconds ?: return false
        val end = endSeconds ?: return false
        return start.isFinite() && end.isFinite() && start >= 0.0 && end > start
    }

    internal fun isAudible(): Boolean = enabled && amount.isFinite() && amount > 0f &&
        (!sectionOnly || hasValidSection())
}

/** An overdub-like second performance, not a delay tail: one subtly detuned, non-repeating tap. */
internal class VocalDouble(private val rate: Int, channels: Int) {
    private val capacity=ceil(rate*.062).toInt().coerceAtLeast(8)+4
    private val history=Array(channels) { FloatArray(capacity) }
    private val overdubTone=FloatArray(channels)
    private val toneCoeff=(1.0-exp(-2.0*PI*3900.0/rate)).toFloat()
    private val slew=(1.0-exp(-1.0/(rate*.018))).toFloat()
    private val warmup=(rate*.014).coerceAtLeast(1.0)
    private var cursor=-1
    private var available=0
    private var nextFrame=-1
    private var configured:VocalDoubleSettings?=null
    private var target=0f
    private var blend=0f
    private var depth=0f
    private var targetDepth=0f
    private var section=false
    private var start=0.0
    private var end=0.0
    private var fade=1.0
    private var lagL=0.0
    private var lagR=0.0

    fun prepare(p:VocalDoubleSettings,isolatedVocal:Boolean,frame:Int):Boolean {
        if (!isolatedVocal || !p.isAudible()) {
            nextFrame=-1
            return false
        }
        if (configured != p) {
            // The delayed voice stays quieter than the lead; the mix is never additive gain.
            val amount=p.amount.coerceIn(0f,1f)
            target=.50f * amount * (.6f + .4f * amount)
            targetDepth=amount
            section=p.sectionOnly
            if (section) {
                start=requireNotNull(p.startSeconds)*rate
                end=requireNotNull(p.endSeconds)*rate
                fade=min(rate*.035,(end-start)*.25)
            }
            configured=p
        }
        if (frame!=nextFrame) {
            // The ring is not cleared: available excludes all samples from the old position.
            cursor=-1
            available=0
            blend=target
            depth=targetDepth
            overdubTone.fill(0f)
        }
        return true
    }

    fun frameWeight(frame:Int):Float {
        nextFrame=frame+1
        cursor=(cursor+1)%capacity
        if (available<capacity) available++
        blend+=(target-blend)*slew
        depth+=(targetDepth-depth)*slew
        var weight=blend
        if (section) {
            val x=(min(frame-start,end-frame)/fade).coerceIn(0.0,1.0).toFloat()
            weight*=x*x*(3f-2f*x)
        }
        val t=2.0*PI*frame/rate
        // Shared drift preserves a coherent take in mono; independent microtiming widens stereo.
        val motion=(.0015+.0050*depth)*sin(.43*t) + (.00045+.00120*depth)*sin(1.07*t+.35)
        val center=.015 + .019*depth + motion
        val side=if(history.size>1) .001+.003*depth else 0.0
        lagL=(center-side+(.0011*depth)*sin(.73*t+.7))*rate
        lagR=(center+side+(.0011*depth)*sin(.73*t+2.1))*rate
        return weight
    }

    /** Keep an untreated history so other range-limited color never leaks through this tap. */
    fun sample(
        input:Float, channel:Int, weight:Float, lead:Float=input,
        muffle:VocalMuffle?=null, muffleWeight:Float=0f,
    ):Float {
        val ring=history[channel]
        ring[cursor]=input
        val lag=if((channel and 1)==0) lagL else lagR
        val whole=lag.toInt().coerceIn(1,capacity-2)
        if (available<=whole+1) return lead
        val fraction=(lag-whole).coerceIn(0.0,1.0).toFloat()
        val newer=(cursor+capacity-whole)%capacity
        val older=(newer+capacity-1)%capacity
        val delayed=ring[newer]+(ring[older]-ring[newer])*fraction
        overdubTone[channel]+=(delayed-overdubTone[channel])*toneCoeff
        val take=delayed+(overdubTone[channel]-delayed)*(.28f*depth)
        // Apply color at the CURRENT source position, not by writing filtered audio to the ring.
        // A late tap can never bring a previous section's color into a dry section.
        val colored=muffle?.sample(take,channel,muffleWeight) ?: take
        if (weight==0f) return lead
        val fadeIn=((available-whole-1)/warmup).coerceAtMost(1.0).toFloat()
        return lead+(colored-lead)*weight*fadeIn
    }
}
