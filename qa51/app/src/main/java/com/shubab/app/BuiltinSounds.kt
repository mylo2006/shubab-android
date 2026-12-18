package com.shubab.app

import kotlin.math.*
import kotlin.random.Random

/** Original procedural sound effects, regenerated deterministically when reopening a project. */
internal object BuiltinSounds {
    data class Entry(val id: String, val name: String, val seconds: Double)
    val entries = listOf(Entry("bell", "종소리 / Bell", 2.0), Entry("whistle", "합성 휘파람 / Synth Whistle", 1.5),
        Entry("riser", "라이저 / Riser", 3.0), Entry("impact", "충격음 / Impact", 1.2),
        Entry("rain", "합성 빗소리 / Synth Rain", 5.0), Entry("wind", "합성 바람 / Synth Wind", 5.0),
        Entry("scratch", "합성 스크래치 / Synth Scratch", 1.2), Entry("downlifter", "다운리프터 / Downlifter", 3.0),
        Entry("reverse", "역재생 심벌 / Reverse Cymbal", 2.0), Entry("tapestop", "합성 테이프 스톱 / Synth Tape Stop", 1.5),
        Entry("radio", "합성 라디오 잡음 / Synth Radio Static", 3.0), Entry("thunder", "합성 천둥 / Synth Thunder", 5.0),
        Entry("waves", "합성 파도 / Synth Waves", 6.0), Entry("bird", "합성 새소리 / Synth Birdsong", 3.0),
        Entry("heartbeat", "합성 심장박동 / Synth Heartbeat", 4.0), Entry("clock", "합성 시계 / Synth Clock", 4.0),
        Entry("ringtone", "전화벨 / Ringtone", 3.0), Entry("clap", "합성 박수 / Synth Clap", 1.0),
        Entry("stream", "합성 시냇물 / Synth Stream", 6.0), Entry("fire", "합성 모닥불 / Synth Campfire", 6.0),
        Entry("crickets", "합성 귀뚜라미 / Synth Crickets", 6.0), Entry("forest", "합성 숲 / Synth Forest", 6.0),
        Entry("steps", "합성 발걸음 / Synth Footsteps", 4.0), Entry("breath", "합성 숨소리 / Synth Breathing", 4.0),
        Entry("train", "합성 기차 / Synth Train", 6.0), Entry("car", "합성 자동차 / Synth Car", 5.0),
        Entry("door", "합성 문소리 / Synth Door", 2.0), Entry("ambience", "합성 공간음 / Synth Ambience", 6.0),
        Entry("laugh", "합성 웃음 / Synth Laughter", 3.0), Entry("crowd", "합성 군중 / Synth Crowd", 6.0),
        Entry("environment", "합성 환경 소음 / Synth Environmental Noise", 6.0))
    val recordings = listOf(
        Entry("field-bird","녹음 새소리 / Bird chirps",5.0),
        Entry("field-thunder","녹음 천둥 / Thunder",5.0),
        Entry("field-whistle","녹음 휘파람 / Whistle",5.0),
        Entry("field-rain","현장 빗소리 / Recorded Rain",5.0),
        Entry("field-waves","현장 파도 / Recorded Waves",5.0),
        Entry("field-fire","현장 모닥불 / Recorded Fire",5.0),
        Entry("field-clock","실제 시계 / Recorded Clock",5.0)
    )
    val catalog = recordings + entries
    fun category(id: String): Int = when (id.removePrefix("field-")) {
        "bell", "riser", "impact", "scratch", "downlifter", "reverse", "tapestop", "radio" -> 1
        "rain", "wind", "thunder", "waves", "bird", "stream", "fire", "crickets", "forest" -> 2
        "whistle", "heartbeat", "clap", "steps", "breath", "laugh", "crowd" -> 3
        "clock", "ringtone", "train", "car", "door" -> 4
        "ambience", "environment" -> 5
        else -> 0
    }
    fun create(id: String): AudioData {
        val entry = entries.first { it.id == id }
        val rate = 44100
        val random = Random(42)
        var smooth = 0.0
        val pcm = FloatArray((entry.seconds * rate).toInt()) { i ->
            val t = i.toDouble()/rate
            val noise = random.nextDouble(-1.0,1.0)
            smooth = .98*smooth + .02*noise
            val edge = min(1.0,min(t/.015,(entry.seconds-t)/.08)).coerceAtLeast(0.0)
            val x = when(id) {
                "bell" -> exp(-2.8*t)*(.65*sin(2*PI*880*t)+.22*sin(2*PI*1327*t)+.13*sin(2*PI*2110*t))
                "whistle" -> .7*sin(2*PI*(1350*t+25*sin(2*PI*4*t)/(2*PI*4)))
                "riser" -> (t/entry.seconds)*(.5*sin(2*PI*(100*t+180*t*t))+.25*noise)
                "impact" -> exp(-7*t)*(.65*sin(2*PI*(45*t+3*(1-exp(-20*t))))+.3*noise)
                "rain" -> .22*noise+.25*smooth
                "wind" -> 1.8*smooth*(.6+.4*sin(2*PI*.3*t))
                "scratch" -> .45*noise*sin(2*PI*7*t)+.25*sin(2*PI*(300*t+40*sin(2*PI*3*t)))
                "downlifter" -> (1-t/entry.seconds)*(.5*sin(2*PI*(1200*t-170*t*t))+.2*noise)
                "reverse" -> (t/entry.seconds).pow(3.0)*(.55*noise+.2*sin(2*PI*4200*t))
                "tapestop" -> (1-t/entry.seconds)*(.5*sin(2*PI*(440*t-140*t*t))+.2*sin(2*PI*(880*t-280*t*t)))
                "radio" -> .35*noise+.15*sin(2*PI*1700*t)*sin(2*PI*13*t)
                "thunder" -> 3.0*smooth*exp(-.55*t)+.2*noise*exp(-8*t)
                "waves" -> (.2*noise+1.4*smooth)*(.5+.5*sin(2*PI*.35*t))
                "bird" -> .45*sin(2*PI*(2400*t+45*sin(2*PI*5*t)))*max(0.0,sin(2*PI*2*t))
                "heartbeat" -> .7*sin(2*PI*55*t)*(exp(-35*(t%1.0))+ .6*exp(-40*abs(t%1.0-.18)))
                "clock" -> .6*noise*exp(-180*(t%.5))
                "ringtone" -> .4*(sin(2*PI*440*t)+sin(2*PI*480*t))*if(t%1.0<.6) 1.0 else 0.0
                "clap" -> .65*noise*(exp(-65*t)+.6*exp(-90*abs(t-.025)))
                "stream" -> .18*noise + .6*smooth + .09*sin(2*PI*(700*t+30*sin(2*PI*7*t)))*sin(2*PI*3*t).pow(2)
                "fire" -> .15*noise + .7*smooth + (if (abs(noise)>.997) .55*noise else 0.0)
                "crickets" -> .3*sin(2*PI*4100*t)*max(0.0,sin(2*PI*12*t))*max(0.0,sin(2*PI*1.8*t))
                "forest" -> 1.2*smooth + .18*sin(2*PI*(2300*t+40*sin(2*PI*4*t)))*max(0.0,sin(2*PI*.7*t)).pow(8)
                "steps" -> exp(-24*(t%.65))*(.35*noise+.5*sin(2*PI*85*t))
                "breath" -> (.25*noise+.9*smooth)*sin(PI*t/2).pow(2)
                "train" -> .8*smooth + .18*sin(2*PI*75*t)+.25*noise*exp(-30*(t%.23))
                "car" -> (.3*sin(2*PI*(70*t+8*t*t))+.18*sin(2*PI*(140*t+16*t*t))+.6*smooth)*sin(PI*t/entry.seconds)
                "door" -> .3*sin(2*PI*(180*t+20*sin(2*PI*3*t)))*exp(-3*t)+(.5*noise+.4*sin(2*PI*65*t))*exp(-45*abs(t-1.1))
                "ambience" -> .9*smooth+.07*sin(2*PI*53*t)+.05*sin(2*PI*79*t)
                "laugh" -> {
                    val pulse = max(0.0, sin(2*PI*4.2*t)).pow(2)
                    val phase = 2*PI*(190*t+4*sin(2*PI*2*t))
                    pulse*exp(-.65*t)*(.28*sin(phase)+.18*sin(2*phase)+.12*sin(4*phase)+.1*noise)
                }
                "crowd" -> {
                    var voices = 0.0
                    for (v in 0..11) {
                        val f = 105.0+v*13.7
                        val phase = 2*PI*(f*t+2*sin(2*PI*(.7+v*.09)*t+v))
                        voices += (.5+.5*sin(2*PI*(1.1+v*.17)*t+v))*(sin(phase)+.4*sin(3*phase))
                    }
                    .035*voices+.7*smooth+.07*noise
                }
                "environment" -> .9*smooth+.12*noise+.06*sin(2*PI*60*t)*(.6+.4*sin(2*PI*.4*t))
                else -> error("Unknown built-in sound: $id")
            }
            (x*edge*.75).coerceIn(-1.0,1.0).toFloat()
        }
        return AudioData(arrayOf(pcm),rate)
    }
}
