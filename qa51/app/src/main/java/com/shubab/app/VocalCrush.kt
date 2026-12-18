package com.shubab.app

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/** Deliberately lo-fi bit depth and sample-and-hold, without changing playback pitch or duration. */
internal class VocalCrush(rate: Int, channels: Int) {
    private val latched = FloatArray(channels)
    private val mix = FloatArray(channels) { -1f }
    private val last = IntArray(channels) { -2 }
    private val oldBits = IntArray(channels)
    private val oldHold = IntArray(channels)
    private val activeRamp = (1.0-exp(-1.0/(rate*.012))).toFloat()

    fun hasTail(): Boolean = mix.any { it > 0f }

    fun sample(x:Float, frame:Int, ch:Int, on:Boolean, amount:Float, bits:Int, hold:Int): Float {
        val goal = if(on) (amount.takeIf { it.isFinite() } ?: 0f).coerceIn(0f,1f) else 0f
        val continuous = last[ch]+1==frame
        last[ch] = frame
        val previous = mix[ch]
        mix[ch] = if(!continuous || previous < 0f || abs(goal-previous)<.0001f) goal
            else previous+(goal-previous)*activeRamp
        if(mix[ch] == 0f) return x
        val n = hold.coerceIn(1,16)
        val b = bits.coerceIn(4,16)
        if(!continuous || previous<=0f || frame%n==0 || oldBits[ch]!=b || oldHold[ch]!=n) {
            val steps = (1 shl (b-1))-1
            val clean = (x.takeIf { it.isFinite() } ?: 0f).coerceIn(-1f,1f)
            latched[ch] = (clean*steps).roundToInt().toFloat()/steps
            oldBits[ch] = b
            oldHold[ch] = n
        }
        return if(mix[ch]==1f) latched[ch] else x+(latched[ch]-x)*mix[ch]
    }
}
