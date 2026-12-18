package com.shubab.app

import org.jtransforms.fft.FloatFFT_1D
import kotlin.math.*

enum class VoiceEngine { LEGACY, VOCODER_11, EXTERNAL, FILTER_BANK, SPECTRAL, GRANULAR, CLASSIC }
enum class ExternalCarrier { SAW, PULSE, ADDITIVE, SINE, TRIANGLE }

data class VoiceSettings(
    val engine: VoiceEngine = VoiceEngine.LEGACY,
    val wave: ExternalCarrier = ExternalCarrier.ADDITIVE,
    val pulseMix: Float = 0f,
    val harmonics: Float = 0f,
    val brightness: Float = 0f,
    val bands: Int = 16,
    val attack: Float = 6f,
    val release: Float = 43f,
    val strength: Float = 1f,
    val tracking: Boolean = false,
    val fixedHz: Float = 155f,
    val dictionVeil: Boolean = false,
)

enum class PostStage(val title: String) { SMEAR("발음 번짐"), CHORUS("목소리 겹치기"), REVERB("공간 울림") }

enum class FxTarget(val label: String) { VOCAL("보컬"), BACKING("반주"), MIX("전체") }

data class PostSettings(
    val smearOn: Boolean = false, val smear: Float = .35f,
    val chorusOn: Boolean = false, val chorus: Float = .35f,
    val reverbOn: Boolean = false, val reverb: Float = .35f,
    val order: List<PostStage> = PostStage.entries,
    val tremoloOn: Boolean = false, val tremolo: Float = .35f,
    val delayOn: Boolean = false, val delay: Float = .35f,
    val distortionOn: Boolean = false, val distortion: Float = .35f,
    val flangerOn: Boolean = false, val flanger: Float = .35f,
    val phaserOn: Boolean = false, val phaser: Float = .35f,
    val glitchOn: Boolean = false, val glitch: Float = .35f,
    val pitchOn: Boolean = false, val pitch: Float = .5f,
    val granularOn: Boolean = false, val granular: Float = .35f,
    val freezeOn: Boolean = false, val freeze: Float = .35f,
    val target: FxTarget = FxTarget.VOCAL, val wet: Float = 1f,
    val chopOn: Boolean = false, val chop: Float = .85f,
    val chopDivision: Int = 2, val chopGate: Float = .55f,
    val crushOn: Boolean = false, val crush: Float = .55f,
    val crushBits: Int = 10, val crushHold: Int = 4,
    val muffle: VocalMuffleSettings = VocalMuffleSettings(),
    val doubleTrack: VocalDoubleSettings = VocalDoubleSettings(),
)

internal fun chopSteps(value:Int): Int = if(value == 1 || value == 2 || value == 4) value else 2

data class MasterSettings(
    val eq: TrackSettings = TrackSettings(),
    val mud: Float = 0f, val clarity: Float = 0f, val compression: Float = 0f,
    val width: Float = .5f, val limiter: Boolean = false, val output: Float = .5f,
    val qualityCurve: TrackSettings = TrackSettings(),
    val qualityPresetMask: Int? = null,
    val qualityPercent: Int = 100,
    val deEss: Float = 0f,
    val deHarsh: Float = 0f,
    val bassQualityPercent: Int = 100,
    val beatQualityPercent: Int = 100,
    val transientDb: Float = 0f,
    val aiCeiling: Boolean = false,
)

data class StemSwitches(val vocalMute: Boolean = false, val backingMute: Boolean = false,
                       val vocalSolo: Boolean = false, val backingSolo: Boolean = false)

internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun smoothAlpha(rate: Int, ms: Float) = (1 - exp(-1000.0 / (rate * ms))).toFloat()
private fun dbGain(db: Float) = 10f.pow(db / 20f)

internal class CarrierOscillator(private val rate: Int) {
    private companion object {
        const val tableSize = 1024
        const val n = 48
        val cosine by lazy { Array(n) { k -> FloatArray(tableSize + 1) { cos(2*PI*(k+1)*it/tableSize).toFloat() } } }
        val sine by lazy { Array(n) { k -> FloatArray(tableSize + 1) { sin(2*PI*(k+1)*it/tableSize).toFloat() } } }
    }
    private val additive = floatArrayOf(1f,.60f,.47f,.35f,.27f,.20f,.15f,.11f,.085f,.065f,.048f,.036f,.026f,.019f,.014f,.010f)
    private val legacy = floatArrayOf(.6464546f,.5213344f,.2855531f,.2958063f,.2300531f,.1773775f,
        .1489255f,.1244628f,.09848276f,.07314435f,.0527535f,.03709556f)
    private val table = FloatArray(tableSize + 1)
    private val next = FloatArray(tableSize + 1)
    private val c = FloatArray(n)
    private val s = FloatArray(n)
    private val pc = FloatArray(n)
    private val ps = FloatArray(n)
    private var key: VoiceSettings? = null
    private var designHz = 0.0
    private var phase = 0.0
    private var hz = 155.0
    private var target = hz
    private var ramp = 1f
    private val speed = smoothAlpha(rate, 12f)

    fun configure(settings: VoiceSettings, pitch: Double?, melodicRobot: Boolean = false) {
        val is11 = settings.engine == VoiceEngine.VOCODER_11
        val wantsTracking = settings.tracking
        target = if (wantsTracking) pitch ?: if (key?.tracking == true) target else settings.fixedHz.toDouble()
            else settings.fixedHz.toDouble()
        val peakHz = max(hz, target)
        val base = when {
            melodicRobot -> if (designHz > 0 && peakHz in (designHz / 2.4)..designHz) designHz
                else 100 * 2.0.pow(ceil(log2(peakHz / 100)))
            // Make the soft synth spectrum independent of the playback/export block size.
            settings.dictionVeil -> ceil(target / 25) * 25
            settings.engine == VoiceEngine.CLASSIC && !wantsTracking -> target
            else -> ceil(peakHz / 25) * 25
        }
        val shape = settings.copy(brightness = 0f, strength = 0f, bands = 16, attack = 6f, release = 43f)
        if (shape == key && base == designHz) return
        for (i in table.indices) table[i] = mix(table[i], next[i], ramp)
        val initializing = key == null
        key = shape
        designHz = base
        var power = 0f
        var pulsePower = 0f
        for (i in 0 until n) {
            val k = i+1
            val h = k * base
            // Reserve the higher tracked range during a gliding descent on low-rate inputs.
            val aliasHz = if(settings.dictionVeil) k*max(base,480.0) else h
            val roll = min(1.0, max(0.0, (rate*.48-aliasHz)/(rate*.07))) /
                sqrt(1+(h/(if (is11) 3700 else if (settings.dictionVeil) 1750 else 7000)).pow(if (is11) 6 else 8))
            val pCos = (2*sin(2*PI*k*.27)/(PI*k)*roll).toFloat()
            val pSin = (2*(1-cos(2*PI*k*.27))/(PI*k)*roll).toFloat()
            pc[i] = pCos
            ps[i] = pSin
            val boost = dbGain(settings.harmonics * 12f * ((k-4)/8f).coerceIn(0f,1f))
            c[i] = when {
                is11 -> 0f
                settings.wave == ExternalCarrier.ADDITIVE -> (additive.getOrNull(i) ?: 0f)*boost*roll.toFloat()
                settings.wave == ExternalCarrier.PULSE -> pCos*boost
                else -> 0f
            }
            s[i] = when {
                is11 -> (legacy.getOrNull(i) ?: 0f)*roll.toFloat()
                settings.wave == ExternalCarrier.SAW -> (if (k%2==0) -1f else 1f)/k*roll.toFloat()*boost
                settings.wave == ExternalCarrier.PULSE -> pSin*boost
                settings.wave == ExternalCarrier.SINE && k == 1 -> roll.toFloat()
                settings.wave == ExternalCarrier.TRIANGLE && k%2 == 1 ->
                    (if (k%4 == 1) 1f else -1f)/(k*k)*roll.toFloat()*boost
                else -> 0f
            }
            power += (c[i]*c[i]+s[i]*s[i])*.5f
            pulsePower += (pCos*pCos+pSin*pSin)*.5f
        }
        val weight = if (is11) 0f else settings.pulseMix
        val a = (1-weight)/sqrt(max(power,1e-9f))
        val b = weight/sqrt(max(pulsePower,1e-9f))
        next.fill(0f)
        for (i in 0 until n) {
            val real = c[i]*a + pc[i]*b
            val imag = s[i]*a + ps[i]*b
            if (real != 0f || imag != 0f) for (j in next.indices)
                next[j] += real*cosine[i][j]+imag*sine[i][j]
        }
        ramp = if (initializing) 1f else 0f
        if (initializing) hz = target
    }

    fun alignPhase(frame: Int) { phase = (frame.toDouble() * target / rate) % 1.0 }

    fun sample(): Float {
        hz += speed * (target-hz)
        phase += hz/rate
        if (phase >= 1.0) phase -= 1.0
        val p = phase*tableSize
        val i = p.toInt()
        val a = mix(table[i], table[i+1], (p-i).toFloat())
        val b = mix(next[i], next[i+1], (p-i).toFloat())
        ramp = min(1f, ramp + 1000f/(rate*20f))
        return mix(a,b,ramp)
    }
}

private class ChannelBank(rate: Int, private val count: Int, low: Int, high: Int) {
    private val analysis = Array(count) { Biquad() }
    private val synth = Array(count) { Biquad() }
    private val shape = FloatArray(count)
    private val level = FloatArray(count)
    private val controlPower = FloatArray(count)
    private val carrierPower = FloatArray(count)
    private val bandGain = FloatArray(count)
    private val basePower = smoothAlpha(rate, 28f)
    private var controlTick = 0
    init {
        val erbLow = 21.4*log10(1+.00437*low)
        val erbHigh = 21.4*log10(1+.00437*min(high.toDouble(),rate*.43))
        fun edge(i: Int) = (10.0.pow((erbLow+(erbHigh-erbLow)*i/count)/21.4)-1)/.00437
        for (i in 0 until count) {
            val a = edge(i); val b = edge(i+1)
            val f = sqrt(a*b)
            analysis[i].setup(rate, f.toFloat(), f/(b-a), "band")
            synth[i].setup(rate, f.toFloat(), f/(b-a), "band")
            shape[i] = (f/(f+1500)).toFloat()
        }
    }

    fun sample(input: Float, excitation: Float, attack: Float, release: Float,
               brightness: Float, smear: Float, floor: Float): Float {
        val updateLevel = controlTick == 0
        controlTick = (controlTick+1) and 15
        for (i in 0 until count) {
            val x = analysis[i].sample(input)
            controlPower[i] += basePower*7*(x*x-controlPower[i])
            if (updateLevel) {
                val goal = sqrt(max(controlPower[i],0f))
                level[i] += (if (goal > level[i]) attack else release)*(goal-level[i])
            }
        }
        var sum = 0f
        for (i in 0 until count) {
            val y = synth[i].sample(excitation)
            carrierPower[i] += basePower*(y*y-carrierPower[i])
            if (updateLevel) {
                val neighbor = (level[max(0,i-1)]+level[min(count-1,i+1)])*.5f
                bandGain[i] = mix(level[i],neighbor,smear)*(1+brightness*shape[i])/
                    sqrt(max(carrierPower[i],floor*floor))
            }
            sum += bandGain[i]*y
        }
        return sum / sqrt(count.toFloat())
    }
}

private class Residual {
    private val samples = FloatArray(8)
    private val weights = FloatArray(8)
    fun sample(x: Float): Float {
        var prediction = 0f
        var energy = .001f
        for (i in samples.indices) { prediction += samples[i]*weights[i]; energy += samples[i]*samples[i] }
        val error = x-prediction
        val step = .08f*error/energy
        for (i in weights.indices) weights[i] = (weights[i]+step*samples[i]).coerceIn(-1.5f,1.5f)
        for (i in samples.lastIndex downTo 1) samples[i] = samples[i-1]
        samples[0] = x
        return tanh(error*12f)
    }
}

internal class VoiceConversion(private val rate: Int, private val channels: Int) {
    private val bandCounts = intArrayOf(8,16,32,64)
    private val external = Array(bandCounts.size) { i -> Array(channels) { ChannelBank(rate,bandCounts[i],105,7600) } }
    private val eleven = Array(channels) { ChannelBank(rate,8,120,5600) }
    // Candidate only: default/release QA42 builds keep their established bank.
    private val voclibTrial = BuildConfig.VOCLIB_TRIAL && rate in 8000..192000
    private val trialBanks by lazy(LazyThreadSafetyMode.NONE) {
        Array(bandCounts.size) { i -> Array(channels) { VoclibBank(rate,bandCounts[i],4) } }
    }
    private val trialEleven by lazy(LazyThreadSafetyMode.NONE) { Array(channels) { VoclibBank(rate,11,4) } }
    private val trialMakeup by lazy(LazyThreadSafetyMode.NONE) { Array(channels) { VoclibMakeup(rate) } }
    private var trialFrame = Int.MIN_VALUE
    private fun resetTrial() {
        trialBanks.forEach { bank -> bank.forEach { it.reset() } }
        trialEleven.forEach { it.reset() }
        trialMakeup.forEach { it.reset() }
        trialFrame = Int.MIN_VALUE
    }
    private val sourceBank = Array(channels) { ChannelBank(rate,12,105,5650) }
    private val residual = Array(channels) { Residual() }
    private val spectral = Array(channels) { SpectralFx(rate) }
    private val grains = Array(channels) { AlignedGrains(rate) }
    private val osc by lazy(LazyThreadSafetyMode.NONE) { CarrierOscillator(rate) }
    private val lowPass = Array(channels) { Biquad() }
    private val broad = FloatArray(channels)
    private var current = VoiceSettings()
    private var bank = 1
    private var oldBank = 1
    private var bandMix = 1f
    private var excitation = 0f
    private var strength = 1f
    private var brightness = 0f
    private var attack = 0f
    private var release = 0f
    private var fade = 1f
    private var configured = false
    private var enhanced = false
    private val alpha = smoothAlpha(rate, 15f)
    fun configure(p: VoiceSettings, pitch: Double?, enhancedTexture: Boolean = false, melodicRobot: Boolean = false) {
        enhanced = enhancedTexture
        if (!configured || p.engine != current.engine) {
            if (voclibTrial && (p.engine == VoiceEngine.EXTERNAL || p.engine == VoiceEngine.VOCODER_11))
                resetTrial()
            fade = if (configured) 0f else 1f
            configured = true
            val cutoff = when (p.engine) {
                VoiceEngine.VOCODER_11 -> 4700f
                VoiceEngine.FILTER_BANK -> 4600f
                else -> 7100f
            }.coerceAtMost(rate*.46f)
            lowPass.forEach { it.setup(rate,cutoff,.707,"low") }
        }
        current = p
        val ix = bandCounts.indexOf(p.bands).coerceAtLeast(0)
        if (ix != bank) {
            oldBank = bank; bank = ix; bandMix = 0f
            if (voclibTrial && p.engine == VoiceEngine.EXTERNAL) trialBanks[bank].forEach { it.reset() }
        }
        val timing = when (p.engine) {
            VoiceEngine.VOCODER_11 -> 8f to 42f
            VoiceEngine.FILTER_BANK -> 7f to 37f
            else -> p.attack to p.release
        }
        attack = smoothAlpha(rate,timing.first / 16)
        release = smoothAlpha(rate,timing.second / 16)
        if (p.engine == VoiceEngine.EXTERNAL || p.engine == VoiceEngine.VOCODER_11) {
            osc.configure(p,pitch,melodicRobot)
            if (voclibTrial) {
                if (p.engine == VoiceEngine.VOCODER_11) trialEleven.forEach { it.configure(p.attack,p.release,p.brightness) }
                else {
                    trialBanks[bank].forEach { it.configure(p.attack,p.release,p.brightness) }
                    if (bank != oldBank && bandMix < 1f) trialBanks[oldBank].forEach { it.configure(p.attack,p.release,p.brightness) }
                }
            }
        }
    }

    fun advance() {
        strength += alpha*(current.strength-strength)
        brightness += alpha*(current.brightness-brightness)
        fade = min(1f,fade+1000f/(rate*20f))
        bandMix = min(1f,bandMix+1000f/(rate*45f))
        if (current.engine == VoiceEngine.EXTERNAL || current.engine == VoiceEngine.VOCODER_11) excitation = osc.sample()
    }

    fun sample(source: Samples, frame: Int, channel: Int, input: Float): Float {
        val processed = when (current.engine) {
            VoiceEngine.EXTERNAL, VoiceEngine.VOCODER_11 -> {
                val is11 = current.engine == VoiceEngine.VOCODER_11
                val y = if (voclibTrial) {
                    // Rendering is interleaved by frame/channel; reset on seek, never block boundaries.
                    if (channel == 0) {
                        if (trialFrame != Int.MIN_VALUE && frame != trialFrame+1) resetTrial()
                        trialFrame = frame
                    }
                    val raw = if (is11) trialEleven[channel].sample(input, excitation)
                    else {
                        val next = trialBanks[bank][channel].sample(input,excitation)
                        if (bandMix == 1f) next else mix(
                            trialBanks[oldBank][channel].sample(input,excitation),next,bandMix)
                    }
                    trialMakeup[channel].sample(input,raw)
                } else if (is11) eleven[channel].sample(input,excitation,attack,release,0f,.25f,.14f)
                else {
                    val next = external[bank][channel].sample(input,excitation,attack,release,brightness,0f,.10f)
                    if (bandMix == 1f) next else mix(
                        external[oldBank][channel].sample(input,excitation,attack,release,brightness,0f,.10f),next,bandMix)
                }
                val energy = input*input
                broad[channel] += ((if (energy>broad[channel]) attack else release)/16)*(energy-broad[channel])
                lowPass[channel].sample(mix(sqrt(max(0f,broad[channel]))*excitation,y,strength))
            }
            VoiceEngine.FILTER_BANK -> {
                val y = sourceBank[channel].sample(input,residual[channel].sample(input),attack,release,0f,.48f,.075f)
                val colored = lowPass[channel].sample(y)
                if (enhanced) mix(colored,y,.45f*(1-strength)) else mix(input,colored,strength)
            }
            VoiceEngine.SPECTRAL -> {
            val reshaped = spectral[channel].sample(source,frame,0f,0f,input,resynthesis = true,
                enhanced = enhanced,tone = strength)
            if (enhanced) reshaped else mix(input,reshaped,strength)
        }
            VoiceEngine.GRANULAR -> {
            val result = grains[channel].sample(source,frame,if (enhanced) strength else -1f)
            if (enhanced) result else mix(input,result,strength)
        }
            VoiceEngine.LEGACY, VoiceEngine.CLASSIC -> input
        }
        val transitionSource = if (current.engine == VoiceEngine.EXTERNAL || current.engine == VoiceEngine.VOCODER_11)
            0f else input
        return mix(transitionSource,processed,fade)
    }
}

private class AlignedGrains(rate: Int) {
    private val hop = max(1,rate/100)
    private val window = FloatArray(4*hop) { (.5-.5*cos(2*PI*it/(4*hop))).toFloat() }
    private val offsets = IntArray(4)
    private val amount = FloatArray(4)
    private val lowPass = Biquad().also { it.setup(rate,min(4300f,rate*.45f),.707,"low") }
    private val rounded = Biquad().also { it.setup(rate,min(1350f,rate*.45f),.707,"low") }
    private val roundedAgain = Biquad().also { it.setup(rate,min(1350f,rate*.45f),.707,"low") }
    private var last = Int.MIN_VALUE

    private fun align(source: Samples, center: Int, slot: Int) {
        var best = .68f
        offsets[slot] = 0
        amount[slot] = 0f
        for (lag in -hop/2..hop/2 step max(2,hop/64)) {
            if (abs(lag) < hop/10) continue
            var dot = 0f; var a = 1e-7f; var b = 1e-7f
            for (i in -hop until hop step max(1,hop/64)) {
                val x = source.getOrElse(center+i){0f}
                val y = source.getOrElse(center+i+lag){0f}
                dot += x*y; a += x*x; b += y*y
            }
            val score = dot/sqrt(a*b) - .03f*abs(lag)/hop
            if (score > best) { best = score; offsets[slot] = lag; amount[slot] = min(.33f,(best-.68f)*1.25f) }
        }
    }

    fun sample(source: Samples, frame: Int, tone: Float): Float {
        val grid = frame/hop
        if (last != frame-1) for (g in grid-1..grid+2) align(source,g*hop,Math.floorMod(g,4))
        else if (frame%hop == 0) align(source,(grid+2)*hop,(grid+2)%4)
        last = frame
        val x = source.getOrElse(frame){0f}
        var y = 0f
        for (g in grid-1..grid+2) {
            val slot = Math.floorMod(g,4)
            val j = frame-g*hop+2*hop
            val weight = if (tone < 0f) amount[slot] else (amount[slot]*(1.4f+.65f*tone)).coerceAtMost(.62f)
            y += window[j]*mix(x,source.getOrElse(frame+offsets[slot]){0f},weight)*.5f
        }
        val low = lowPass.sample(y)
        if (tone < 0f) return tanh((.75f*low+.25f*y)*1.6f)/1.6f
        val body = roundedAgain.sample(rounded.sample(y))
        val shaped = mix(low,body,.48f+.50f*tone)
        return tanh(shaped*1.45f)/1.45f
    }
}

internal const val POST_DELAY_SECONDS = .28
internal const val POST_DELAY_FEEDBACK = .30f

private class DelayLine(size: Int) {
    private val data = FloatArray(size)
    private var cursor = 0
    fun read(delay: Float): Float {
        val d = delay.toInt()
        val a = data[Math.floorMod(cursor-d,data.size)]
        val b = data[Math.floorMod(cursor-d-1,data.size)]
        return mix(a,b,delay-d)
    }
    fun push(x: Float) { data[cursor] = x; if (++cursor == data.size) cursor = 0 }
}

private class StreamingSmear(private val rate: Int) {
    private val n = 512
    private val hop = n / 4
    private val fft = FloatFFT_1D(n.toLong())
    private val input = FloatArray(n)
    private val output = FloatArray(n)
    private val spectrum = FloatArray(2 * n)
    private val window = FloatArray(n) { sqrt((.5 - .5 * cos(2 * PI * it / n)).toFloat()) }
    private val previousReal = FloatArray(n / 2 + 1)
    private val previousImag = FloatArray(n / 2 + 1)
    private val tailReal = FloatArray(n / 2 + 1)
    private val tailImag = FloatArray(n / 2 + 1)
    private val advanceReal = FloatArray(n / 2 + 1) { cos(PI * it / 2).roundToInt().toFloat() }
    private val advanceImag = FloatArray(n / 2 + 1) { sin(PI * it / 2).roundToInt().toFloat() }
    private var pos = 0

    fun sample(x: Float, amount: Float): Float {
        val y = output[pos]
        output[pos] = 0f
        input[pos] = x
        pos = (pos + 1) % n
        if (pos % hop != 0) return y

        for (i in 0 until n) {
            spectrum[2 * i] = input[(pos + i) % n] * window[i]
            spectrum[2 * i + 1] = 0f
        }
        fft.complexForward(spectrum)
        val decay = exp(-hop / (rate * (.012 + .085 * amount))).toFloat()
        for (k in tailReal.indices) {
            val real = spectrum[2 * k]
            val imag = spectrum[2 * k + 1]
            val dr = real * previousReal[k] + imag * previousImag[k]
            val di = imag * previousReal[k] - real * previousImag[k]
            val energy = dr * dr + di * di
            if (energy > 1e-9f) {
                val inverse = 1f / sqrt(energy)
                advanceReal[k] = dr * inverse
                advanceImag[k] = di * inverse
            }
            val carriedReal = tailReal[k] * advanceReal[k] - tailImag[k] * advanceImag[k]
            val carriedImag = tailReal[k] * advanceImag[k] + tailImag[k] * advanceReal[k]
            val a = real * (1 - decay) + carriedReal * decay
            val b = imag * (1 - decay) + carriedImag * decay
            previousReal[k] = real
            previousImag[k] = imag
            tailReal[k] = a
            tailImag[k] = b
            spectrum[2 * k] = a
            spectrum[2 * k + 1] = b
            if (k in 1 until n / 2) {
                spectrum[2 * (n - k)] = a
                spectrum[2 * (n - k) + 1] = -b
            }
        }
        spectrum[1] = 0f
        spectrum[n + 1] = 0f
        fft.complexInverse(spectrum, true)
        for (i in 0 until n) output[(pos + i) % n] += .5f * window[i] * spectrum[2 * i]
        return y
    }

    fun clear() {
        input.fill(0f)
        output.fill(0f)
        previousReal.fill(0f)
        previousImag.fill(0f)
        tailReal.fill(0f)
        tailImag.fill(0f)
        for (k in advanceReal.indices) {
            advanceReal[k] = when (k % 4) { 0 -> 1f; 2 -> -1f; else -> 0f }
            advanceImag[k] = when (k % 4) { 1 -> 1f; 3 -> -1f; else -> 0f }
        }
        pos = 0
    }
}

private class ChorusVoice(private val rate: Int, channel: Int) {
    private val line = DelayLine(rate / 35 + 4)
    private val phase = channel * .91
    private val first = rate * (.0102f + channel * .0008f)
    private val second = rate * (.0168f - channel * .0005f)
    private var cursor = Int.MIN_VALUE
    private var a0 = 0f
    private var a1 = 0f
    private var b0 = 0f
    private var b1 = 0f

    fun sample(x: Float, frame: Int, amount: Float): Float {
        val step = 64
        if (cursor == Int.MIN_VALUE || frame < cursor || frame - cursor >= step) {
            cursor = frame
            val begin = frame.toDouble() / rate
            val end = (frame + step).toDouble() / rate
            a0 = sin(2 * PI * .33 * begin + phase).toFloat()
            a1 = sin(2 * PI * .33 * end + phase).toFloat()
            b0 = sin(2 * PI * .46 * begin + 2.13 - phase).toFloat()
            b1 = sin(2 * PI * .46 * end + 2.13 - phase).toFloat()
        }
        val position = (frame - cursor) / step.toFloat()
        val depth = rate * (.00045f + .0025f * amount)
        val wet = .53f * line.read(first + depth * mix(a0, a1, position)) +
            .47f * line.read(second + depth * mix(b0, b1, position))
        line.push(x)
        return wet
    }

    fun prime(x: Float) { line.push(x) }
}

internal class DiffuseVerb(rate: Int, channel: Int) {
    private val tank = floatArrayOf(23.7f, 29.1f, 33.7f, 39.7f).mapIndexed { i, ms ->
        FeedbackLine(((ms + channel * (i + 1) * .63f) * rate / 1000).roundToInt().coerceAtLeast(1))
    }
    private val smearA = FeedbackLine((rate * .0047).roundToInt().coerceAtLeast(1))
    private val smearB = FeedbackLine((rate * .0083).roundToInt().coerceAtLeast(1))
    private val highPass = smoothAlpha(rate, 2f)
    private var dc = 0f

    fun sample(x: Float, amount: Float): Float {
        dc += highPass * (x - dc)
        val dry = x - dc
        val feedback = .59f + .16f * amount
        val summed = tank[0].comb(dry, feedback) + tank[1].comb(dry, feedback) +
            tank[2].comb(dry, feedback) + tank[3].comb(dry, feedback)
        return smearB.allPass(smearA.allPass(summed * .38f))
    }

    fun clear() {
        tank.forEach { it.clear() }
        smearA.clear()
        smearB.clear()
        dc = 0f
    }

    private class FeedbackLine(length: Int) {
        private val data = FloatArray(length)
        private var cursor = 0
        private var tone = 0f

        fun comb(x: Float, feedback: Float): Float {
            val delayed = data[cursor]
            tone += .39f * (delayed - tone)
            write(x + tone * feedback)
            return delayed
        }

        fun allPass(x: Float): Float {
            val delayed = data[cursor]
            val sum = x + .61f * delayed
            write(sum)
            return delayed - .61f * sum
        }

        fun clear() {
            data.fill(0f)
            cursor = 0
            tone = 0f
        }

        private fun write(x: Float) {
            data[cursor] = x
            if (++cursor == data.size) cursor = 0
        }
    }
}

// Capture a windowed spectrum and advance its phase at the measured hop rate.
private class StreamingFreeze {
    private val n = 1024
    private val hop = n / 4
    private val fft = FloatFFT_1D(n.toLong())
    private val input = FloatArray(n)
    private val output = FloatArray(n)
    private val spectrum = FloatArray(2 * n)
    private val window = FloatArray(n) { sqrt((.5 - .5 * cos(2 * PI * it / n)).toFloat()) }
    private val previous = FloatArray(n / 2 + 1)
    private val phase = FloatArray(previous.size)
    private val advance = FloatArray(previous.size)
    private val magnitude = FloatArray(previous.size)
    private var pos = 0
    private var primed = false
    private var held = false

    fun sample(x: Float, enabled: Boolean, render: Boolean): Float {
        val y = output[pos]
        output[pos] = 0f
        input[pos] = x
        pos = (pos + 1) % n
        if (!enabled) held = false
        if (pos % hop != 0) return y
        if (!render && !enabled) { primed = false; return y }
        if (!held) {
            for (i in 0 until n) {
                spectrum[2*i] = input[(pos+i)%n] * window[i]
                spectrum[2*i+1] = 0f
            }
            fft.complexForward(spectrum)
            for (k in previous.indices) {
                val r = spectrum[2*k]; val im = spectrum[2*k+1]
                val a = atan2(im, r)
                val expected = (2 * PI * k * hop / n).toFloat()
                val delta = a - previous[k] - expected
                advance[k] = if (primed) expected + atan2(sin(delta), cos(delta)) else expected
                previous[k] = a
                phase[k] = a
                magnitude[k] = sqrt(r*r + im*im)
            }
            held = enabled && primed
            primed = true
        } else {
            for (k in phase.indices) phase[k] = (phase[k] + advance[k]) % (2*PI).toFloat()
        }
        for (k in phase.indices) {
            val r = magnitude[k] * cos(phase[k]); val im = magnitude[k] * sin(phase[k])
            spectrum[2*k] = r; spectrum[2*k+1] = if (k == 0 || k == n/2) 0f else im
            if (k in 1 until n/2) { spectrum[2*(n-k)] = r; spectrum[2*(n-k)+1] = -im }
        }
        fft.complexInverse(spectrum, true)
        for (i in 0 until n) output[(pos+i)%n] += .5f * window[i] * spectrum[2*i]
        return y
    }
}

/**
 * Manual vocal / mix insert only. Keep the dry channel untouched; control
 * buildup on the return while the source is active. The rhythm-room tank
 * and a backing-only insert retain their existing response.
 */
private class ClearReverbReturn(rate: Int) {
    private val bassAlpha = (1.0 - exp(-2.0 * PI * 145.0 / rate)).toFloat()
    private val presenceAlpha = (1.0 - exp(-2.0 * PI * 7400.0 / rate)).toFloat()
    private val attack = smoothAlpha(rate, 4f)
    private val release = smoothAlpha(rate, 18f)
    private var sourceLevel = 0f
    private var lowReturn = 0f
    private var filteredReturn = 0f
    // Stable peaking EQ on the return only. Precompute coefficients outside
    // the sample loop; transposed direct form II uses two state values.
    private val w = 2.0 * PI * 2450.0 / rate
    private val peakAlpha = sin(w) / (2.0 * .72)
    private val a = 10.0.pow(-13.0 / 40.0)
    private val norm = 1.0 + peakAlpha / a
    private val b0 = ((1.0 + peakAlpha * a) / norm).toFloat()
    private val b1a1 = (-2.0 * cos(w) / norm).toFloat()
    private val b2 = ((1.0 - peakAlpha * a) / norm).toFloat()
    private val a2 = ((1.0 - peakAlpha / a) / norm).toFloat()
    private var peakZ1 = 0f
    private var peakZ2 = 0f

    fun reset() {
        sourceLevel = 0f
        lowReturn = 0f
        filteredReturn = 0f
        peakZ1 = 0f
        peakZ2 = 0f
    }

    fun sample(direct: Float, wet: Float): Float {
        val peak = abs(direct)
        sourceLevel += (if (peak > sourceLevel) attack else release) * (peak - sourceLevel)
        lowReturn += bassAlpha * (wet - lowReturn)
        val thinned = wet - lowReturn
        filteredReturn += presenceAlpha * (thinned - filteredReturn)
        // Smooth, bounded ducking. Silence doesn't gate the decay; as spoken
        // energy falls, the return can come up again instead of swallowing syllables.
        val activity = (sourceLevel - .006f).coerceAtLeast(0f)
        val duck = .30f + .70f / (1f + 34f * activity)
        val peaked = b0 * filteredReturn + peakZ1
        peakZ1 = b1a1 * (filteredReturn - peaked) + peakZ2
        peakZ2 = b2 * filteredReturn - a2 * peaked
        // No lookahead: the same causal envelope controls the dry-presence dip.
        // Between words the blend tends to zero, letting the original room return.
        val blend = .68f * (activity / .038f).coerceAtMost(1f)
        return (filteredReturn + blend * (peaked - filteredReturn)) * duck
    }
}

internal class VocalPost(private val rate: Int, channels: Int) {
    private val spectra = Array(channels) { StreamingSmear(rate) }
    private val chorus = Array(channels) { ChorusVoice(rate, it) }
    private val reverb = Array(channels) { DiffuseVerb(rate, it) }
    private val clearReturns = Array(channels) { ClearReverbReturn(rate) }
    private val smearMix = FloatArray(channels)
    private val chorusMix = FloatArray(channels)
    private val verbMix = FloatArray(channels)
    private val tremoloMix = FloatArray(channels)
    private val distortionMix = FloatArray(channels)
    private val freezeMix = FloatArray(channels)
    private val freezes = Array(channels) { StreamingFreeze() }
    private val granularMix = FloatArray(channels)
    private val grainSize = (rate * .08f).toInt().coerceAtLeast(8)
    private val grainLines = Array(channels) { DelayLine(grainSize * 5 + 8) }
    private val grainClock = IntArray(channels)
    private val pitchMix = FloatArray(channels)
    private val pitchWindow = (rate * .06f).coerceAtLeast(4f)
    private val pitchLines = Array(channels) { DelayLine(pitchWindow.toInt() + 8) }
    private val pitchPhase = FloatArray(channels)
    private val glitchMix = FloatArray(channels)
    private val glitchSize = (rate / 16).coerceAtLeast(2)
    private val glitchBuffer = Array(channels) { FloatArray(glitchSize) }
    private val glitchCount = IntArray(channels)
    private val glitchLast = IntArray(channels) { -2 }
    private val phaserMix = FloatArray(channels)
    private val phaserState = Array(channels) { FloatArray(4) }
    private val flangerMix = FloatArray(channels)
    private val flangeBuffer = Array(channels) { FloatArray((rate * .012).toInt().coerceAtLeast(4) + 2) }
    private val flangeCursor = IntArray(channels)
    private val delayMix = FloatArray(channels)
    private val delayBuffer = Array(channels) { FloatArray((rate * POST_DELAY_SECONDS).toInt().coerceAtLeast(1)) }
    private val delayCursor = IntArray(channels)
    private val alpha = smoothAlpha(rate, 15f)

    private val vocalCrush = VocalCrush(rate,channels)
    private val chopMix = FloatArray(channels) { -1f }
    private val chopLastFrame = IntArray(channels) { -2 }
    private val chopGain = FloatArray(channels) { 1f }
    private val chopAlpha = smoothAlpha(rate, .8f)
    private var chopBeatFrames = rate * .5
    private var chopOrigin = 0.0

    /** Original-song time; playback-speed conversion happens downstream of this stage. */
    fun configureChopTiming(bpm: Int, firstBeatSeconds: Double) {
        chopBeatFrames = rate * 60.0 / bpm.coerceIn(40,240)
        chopOrigin = (firstBeatSeconds.takeIf { it.isFinite() } ?: 0.0)*rate
    }

    private fun chopSample(x: Float, frame: Int, ch: Int, p: PostSettings): Float {
        val target = if (p.chopOn) (p.chop.takeIf { it.isFinite() } ?: 0f).coerceIn(0f,1f) else 0f
        val fresh = chopLastFrame[ch]+1 != frame
        chopLastFrame[ch] = frame
        chopMix[ch] = if (fresh || chopMix[ch]<0f) target else ramp(chopMix[ch],target)
        if (chopMix[ch] == 0f) {
            chopGain[ch] = 1f
            return x // preserve exact dry samples, including when never armed
        }
        val step = chopBeatFrames / chopSteps(p.chopDivision)
        val beats = (frame-chopOrigin) / step
        val local = (beats-floor(beats))*step
        val width = step * (p.chopGate.takeIf { it.isFinite() } ?: .55f).coerceIn(.12f,.90f)
        val edge = minOf(rate*.004, width*.40)
        val cross = (minOf(local,width-local)/edge).coerceIn(0.0,1.0).toFloat()
        val gate = cross*cross*(3f-2f*cross)
        val expected = 1f-chopMix[ch]*(1f-gate)
        // Short extra interpolation covers UI division/tempo edits made between blocks.
        val prior = chopGain[ch]
        chopGain[ch] = if (fresh || abs(expected-prior)<.000001f) expected
            else prior+(expected-prior)*chopAlpha
        return x*chopGain[ch]
    }

    fun hasDedicatedTail(): Boolean = vocalCrush.hasTail() || chopMix.any { it > 0f }

    // Called explicitly on a real vocal stem before the unrelated global FX target routing.
    fun chopAndCrush(input: Float, frame: Int, ch: Int, p: PostSettings): Float {
        val crushed = vocalCrush.sample(input,frame,ch,p.crushOn,p.crush,p.crushBits,p.crushHold)
        return chopSample(crushed,frame,ch,p)
    }

    private fun ramp(previous: Float, goal: Float): Float {
        val difference = goal - previous
        return if (abs(difference) < .0001f) goal else previous + alpha * difference
    }

    private fun addReverbReturn(dry:Float,wet:Float):Float {
        val room=if(wet>0f) 1f-dry else 1f+dry
        return dry+wet.coerceIn(-room.coerceAtLeast(0f),room.coerceAtLeast(0f))
    }
    fun sample(input: Float, frame: Int, ch: Int, p: PostSettings): Float {
        val oldSmear = smearMix[ch]
        val oldVerb = verbMix[ch]
        smearMix[ch] = ramp(oldSmear, if (p.smearOn) p.smear else 0f)
        chorusMix[ch] = ramp(chorusMix[ch], if (p.chorusOn) p.chorus else 0f)
        verbMix[ch] = ramp(verbMix[ch], if (p.reverbOn) p.reverb else 0f)
        var x = input
        for (stage in p.order) when(stage) {
            PostStage.SMEAR -> if (smearMix[ch] != 0f) {
                if (oldSmear == 0f) spectra[ch].clear()
                x = mix(x, spectra[ch].sample(x,smearMix[ch]), smearMix[ch])
            } else Unit
            PostStage.CHORUS -> if (chorusMix[ch] != 0f) {
                x = mix(x, chorus[ch].sample(x,frame,chorusMix[ch]), chorusMix[ch])
            } else chorus[ch].prime(x)
            PostStage.REVERB -> if (verbMix[ch] != 0f) {
                if (oldVerb == 0f) {
                    reverb[ch].clear()
                    clearReturns[ch].reset()
                }
                val returnLevel = .64f * verbMix[ch]
                val room = reverb[ch].sample(x,verbMix[ch]) * returnLevel
                val wet = if (p.target == FxTarget.BACKING) room else clearReturns[ch].sample(input, room)
                x = addReverbReturn(x, wet)
            } else Unit
        }
        tremoloMix[ch] = ramp(tremoloMix[ch], if (p.tremoloOn) p.tremolo.coerceIn(0f, 1f) else 0f)
        if (tremoloMix[ch] != 0f) {
            val lfo = (0.5 + 0.5 * cos(2.0 * PI * 4.0 * frame / rate)).toFloat()
            x *= 1f - tremoloMix[ch] * lfo
        }
        delayMix[ch] = ramp(delayMix[ch], if (p.delayOn) p.delay.coerceIn(0f, 1f) else 0f)
        val buffer = delayBuffer[ch]
        val cursor = delayCursor[ch]
        val echo = buffer[cursor]
        buffer[cursor] = x + echo * POST_DELAY_FEEDBACK * delayMix[ch]
        delayCursor[ch] = (cursor + 1) % buffer.size
        if (delayMix[ch] != 0f) x = mix(x, echo, delayMix[ch] * .5f)
        distortionMix[ch] = ramp(distortionMix[ch], if (p.distortionOn) p.distortion.coerceIn(0f, 1f) else 0f)
        if (distortionMix[ch] != 0f) {
            val drive = 1.0 + 8.0 * distortionMix[ch]
            val wet = (kotlin.math.tanh(x * drive) / kotlin.math.tanh(drive)).toFloat()
            // Leave room for the unprocessed stem when distortion targets just one bus.
            val wetGain = 1f - .36f * distortionMix[ch]
            x = mix(x, wet * wetGain, distortionMix[ch])
        }
        flangerMix[ch] = ramp(flangerMix[ch], if (p.flangerOn) p.flanger.coerceIn(0f, 1f) else 0f)
        val fb = flangeBuffer[ch]
        val fc = flangeCursor[ch]
        if (flangerMix[ch] == 0f) {
            // Preserve the delay history for live enabling without running the oscillator.
            fb[fc] = x
        } else {
            val sweep = .5 + .5 * cos(2.0 * PI * .25 * frame / rate)
            val lag = (rate * (.001 + .007 * sweep)).coerceIn(1.0, (fb.size - 2).toDouble())
            val whole = lag.toInt()
            val frac = (lag - whole).toFloat()
            val a = fb[(fc - whole + fb.size) % fb.size]
            val b = fb[(fc - whole - 1 + fb.size) % fb.size]
            val delayed = a + (b - a) * frac
            fb[fc] = x + delayed * .35f * flangerMix[ch]
            x = mix(x, delayed, .5f * flangerMix[ch])
        }
        flangeCursor[ch] = (fc + 1) % fb.size
        val oldPhaser = phaserMix[ch]
        phaserMix[ch] = ramp(oldPhaser, if (p.phaserOn) p.phaser.coerceIn(0f, 1f) else 0f)
        if (phaserMix[ch] != 0f) {
            val state = phaserState[ch]
            if (oldPhaser == 0f) state.fill(0f)
            val sweepHz = 300.0 + 1500.0 * (.5 + .5 * cos(2.0 * PI * .35 * frame / rate))
            val t = kotlin.math.tan(PI * sweepHz.coerceAtMost(rate * .4) / rate)
            val coefficient = ((1.0 - t) / (1.0 + t)).toFloat()
            var wet = x
            for (i in state.indices) {
                val y = state[i] - coefficient * wet
                state[i] = wet + coefficient * y
                wet = y
            }
            x = mix(x, wet, .5f * phaserMix[ch])
        }

        glitchMix[ch] = ramp(glitchMix[ch], if (p.glitchOn) p.glitch.coerceIn(0f, 1f) else 0f)
        if (frame != glitchLast[ch] + 1) glitchCount[ch] = 0
        glitchLast[ch] = frame
        val phase = glitchCount[ch] % (glitchSize * 8)
        val slot = phase % glitchSize
        if (phase < glitchSize) glitchBuffer[ch][slot] = x
        if (phase in glitchSize until glitchSize * 4 && glitchMix[ch] != 0f) {
            val edge = (rate / 500).coerceAtLeast(1)
            val fade = minOf(1f, slot.toFloat() / edge, (glitchSize - 1 - slot).toFloat() / edge)
            x = mix(x, glitchBuffer[ch][slot], glitchMix[ch] * fade)
        }
        glitchCount[ch] = (phase + 1) % (glitchSize * 8)
        val semitones = (p.pitch.coerceIn(0f, 1f) - .5f) * 24f
        pitchMix[ch] = ramp(pitchMix[ch], if (p.pitchOn && abs(semitones) > .001f) 1f else 0f)
        val line = pitchLines[ch]
        line.push(x)
        if (pitchMix[ch] != 0f) {
            val ratio = 2.0.pow(semitones / 12.0).toFloat()
            val next = pitchPhase[ch] + (1f - ratio) / pitchWindow
            val a = next - floor(next)
            val b = (a + .5f) % 1f
            pitchPhase[ch] = a
            val weight = (.5 - .5 * cos(2.0 * PI * a)).toFloat()
            val wet = line.read(2f + a * pitchWindow) * weight +
                line.read(2f + b * pitchWindow) * (1f - weight)
            x = mix(x, wet, pitchMix[ch])
        }
        val grainLine = grainLines[ch]
        grainLine.push(x)
        granularMix[ch] = ramp(granularMix[ch], if (p.granularOn) p.granular.coerceIn(0f, 1f) else 0f)
        val grainFrame = grainClock[ch]
        if (granularMix[ch] != 0f) {
            val a = grainFrame.toFloat() / grainSize
            val b = (a + .5f) % 1f
            val w = (.5 - .5 * cos(2.0 * PI * a)).toFloat()
            val wet = grainLine.read(2f + grainSize * (1.5f + .65f * a)) * w +
                grainLine.read(2f + grainSize * (2.7f - .45f * b)) * (1f - w)
            x = mix(x, wet, granularMix[ch])
        }
        grainClock[ch] = (grainFrame + 1) % grainSize
        freezeMix[ch] = ramp(freezeMix[ch], if (p.freezeOn) p.freeze.coerceIn(0f,1f) else 0f)
        val frozen = freezes[ch].sample(x, p.freezeOn, freezeMix[ch] != 0f)
        if (freezeMix[ch] != 0f) x = mix(x, frozen, freezeMix[ch])
        return x
    }
}

internal class MasterBus(rate: Int, private val channels: Int) {
    private val eq = Array(channels){ TrackFilter(rate) }
    private val quality = Array(channels) { TrackFilter(rate) }
    private val mud = Array(channels){ Biquad() }
    private val clarity = Array(channels){ Biquad() }
    private val masterRate = rate
    private val fast = smoothAlpha(rate,4f)
    private val slow = smoothAlpha(rate,75f)
    private var envelope = 0f
    private var gain = 1f
    private var width = 1f
    private var target = 1f
    private var limiterGain = 1f
    private var current: MasterSettings? = null
    private var attackFast = 0f
    private var attackSlow = 0f
    private var transientAmount = 0f
    private var protectPeaks = false
    private var cleanup: MasterCleanup? = null
    private var deEss = 0f
    private var deHarsh = 0f
    fun configure(p: MasterSettings) {
        if (current == p) return
        current = p
        transientAmount = dbGain(p.transientDb.coerceIn(-1.5f,1.5f))-1f
        protectPeaks = p.limiter || p.needsQualityPeakProtection()
        deEss = p.deEss.takeIf(Float::isFinite)?.coerceIn(0f,1f) ?: 0f
        deHarsh = p.deHarsh.takeIf(Float::isFinite)?.coerceIn(0f,1f) ?: 0f
        if ((deEss > 0f || deHarsh > 0f) && cleanup == null) cleanup = MasterCleanup(masterRate,channels)
        target = dbGain((p.output-.5f)*36f)
        for (ch in 0 until channels) {
            eq[ch].configure(p.eq)
            quality[ch].configure(p.qualityCurve)
            mud[ch].setup(masterRate,340f,.85,"peak",-9*p.mud)
            clarity[ch].setup(masterRate,4200f,.65,"peak",7*p.clarity)
        }
    }
    fun sample(frame: FloatArray, p: MasterSettings) {
        for (ch in 0 until channels) frame[ch] = clarity[ch].sample(mud[ch].sample(quality[ch].sample(eq[ch].sample(frame[ch]))))
        if (cleanup?.sample(frame,deEss,deHarsh) == false) cleanup = null
        if (channels == 2 && (p.width != .5f || width != 1f)) {
            val desired=2*p.width
            width = if(abs(desired-width)<.00001f) desired else width+fast*(desired-width)
            val middle = (frame[0]+frame[1])*.5f
            val side = (frame[0]-frame[1])*.5f*width
            frame[0] = middle+side; frame[1] = middle-side
        }
        var peak = 0f
        for (x in frame) peak = max(peak,abs(x))
        // One envelope for both channels preserves the stereo image.
        if (transientAmount != 0f) {
            attackFast += fast*(peak-attackFast)
            attackSlow += slow*(peak-attackSlow)
            val onset = ((attackFast-1.45f*attackSlow)/(attackFast+.01f)).coerceIn(0f,1f)
            val scale = 1f + transientAmount*onset
            peak *= scale
            for (ch in 0 until channels) frame[ch] *= scale
        } else { attackFast=0f; attackSlow=0f }
        envelope += (if (peak>envelope) fast else slow)*(peak-envelope)
        val compressed = if (envelope>.21f && p.compression>0f)
            (envelope/.21f).pow(1/(1+5*p.compression)-1) else 1f
        gain = if (abs(target-gain)<.00001f) target else gain+fast*(target-gain)
        val level = gain*compressed
        val requested = if (protectPeaks) min(1f,(if(p.aiCeiling && p.limiter) .83f else .965f)/max(peak*level,1e-6f)) else 1f
        limiterGain = if (requested<limiterGain) requested else mix(limiterGain,requested,slow)
        for (ch in 0 until channels) frame[ch] *= level*limiterGain
    }
}
