package com.shubab.app

import kotlin.math.*

internal enum class VoiceScene(val title: String, val engine: VoiceEngine, val carrier: ExternalCarrier) {
    CLASSIC("클래식 보코더",VoiceEngine.CLASSIC,ExternalCarrier.SAW),
    ROBOT("로봇 · 고정",VoiceEngine.EXTERNAL,ExternalCarrier.PULSE),
    MELODIC_ROBOT("로봇 · 멜로디 추적",VoiceEngine.EXTERNAL,ExternalCarrier.PULSE),
    SOFT("소프트 신스",VoiceEngine.EXTERNAL,ExternalCarrier.TRIANGLE),
    HARD("하드 신스",VoiceEngine.EXTERNAL,ExternalCarrier.SAW),
    ADDITIVE("가산파 보코더",VoiceEngine.EXTERNAL,ExternalCarrier.ADDITIVE),
    DREAM("몽환적 보컬",VoiceEngine.SPECTRAL,ExternalCarrier.ADDITIVE),
    ABSTRACT("추상적 신스",VoiceEngine.EXTERNAL,ExternalCarrier.ADDITIVE),
    SPECTRAL("스펙트럴 재합성",VoiceEngine.SPECTRAL,ExternalCarrier.ADDITIVE),
    GRANULAR("그래뉼러 변환",VoiceEngine.GRANULAR,ExternalCarrier.ADDITIVE),
    FILTER("필터뱅크 변환",VoiceEngine.FILTER_BANK,ExternalCarrier.ADDITIVE),
    SOFT_MELODY_VOCODER("부드러운 멜로디 보코더",VoiceEngine.CLASSIC,ExternalCarrier.ADDITIVE),
    MELODY_VEIL("멜로디 베일 신스",VoiceEngine.CLASSIC,ExternalCarrier.ADDITIVE);

    fun apply(current: Fx): Fx {
        val character = when (this) {
            ROBOT, MELODIC_ROBOT -> VoiceCharacter(VoiceColor.ROBOT,mechanical=.9f,synth=.54f,softness=.12f)
            SOFT -> VoiceCharacter(VoiceColor.SOFT,synth=.45f,softness=.74f)
            HARD -> VoiceCharacter(VoiceColor.HARD,synth=.8f,mechanical=.45f,softness=.14f)
            DREAM -> VoiceCharacter(VoiceColor.DREAM,synth=.35f,softness=.6f)
            ABSTRACT -> VoiceCharacter(VoiceColor.ABSTRACT,mechanical=.24f,synth=.55f,softness=.6f,formant=-.55f)
            else -> VoiceCharacter()
        }
        val tracking = this in listOf(MELODIC_ROBOT,SOFT,HARD,ABSTRACT)
        val voice = if (this == MELODY_VEIL) {
            VoiceSettings(engine,carrier,strength=.42f,brightness=-.52f,attack=21f,release=92f,
                tracking=true,fixedHz=155f,dictionVeil=true)
        } else if (this == SOFT_MELODY_VOCODER) {
            // Favor the smoothed whole-signal envelope over fast per-band articulation.
            VoiceSettings(engine,carrier,strength=.30f,brightness=-.55f,attack=16f,release=65f,
                tracking=true,fixedHz=155f)
        } else VoiceSettings(engine,carrier,bands=when(this) { ROBOT, MELODIC_ROBOT, ABSTRACT -> 8; else -> 16 },
            attack=if (this == ABSTRACT) 14f else 6f, release=if (this == ABSTRACT) 85f else 43f,
            tracking=tracking,fixedHz=if (this == ROBOT || this == MELODIC_ROBOT) 104f else 155f)
        return current.copy(bypass=false,wet=1f,conversion=voice,character=character,scene=this.name,
            enhancedTexture=true,midiPitch=null)
    }
}

data class VoiceLayer(val preset: String, val amount: Float = .5f)

internal fun VoiceEngine.supportsVoiceLayer(): Boolean =
    this == VoiceEngine.CLASSIC || this == VoiceEngine.EXTERNAL || this == VoiceEngine.VOCODER_11

internal fun VoiceLayer.sceneFor(primary: Fx): VoiceScene? =
    if (primary.conversion.engine.supportsVoiceLayer() && primary.scene != preset)
        VoiceScene.entries.find { it.name == preset && it.engine.supportsVoiceLayer() }
    else null

/** B/C are independent wet lanes. Amount is the lane's contribution before shared headroom. */
data class VoiceSlot(
    val preset: String,
    val conversion: VoiceSettings,
    val character: VoiceCharacter,
    val amount: Float = .5f,
    val enabled: Boolean = true,
)

internal fun VoiceScene.toVoiceSlot(amount: Float = .5f): VoiceSlot {
    val settings = apply(Fx())
    return VoiceSlot(name,settings.conversion,settings.character,voiceLaneAmount(amount))
}

internal fun voiceLaneAmount(value: Float): Float = if (value.isFinite()) value.coerceIn(0f,1f) else 0f

internal fun Fx.extraVoiceSlots(): List<VoiceSlot?> =
    if (voiceSlots.isNotEmpty()) List(2) { voiceSlots.getOrNull(it) }
    else listOf(voiceLayer?.let { layer ->
        layer.sceneFor(this)?.toVoiceSlot(layer.amount)
    }, null)

internal fun Fx.effectiveVoicePrimaryAmount(): Float =
    if (voiceSlots.isEmpty() && voiceLayer?.sceneFor(this) != null)
        1f - voiceLaneAmount(voiceLayer.amount)
    else voiceLaneAmount(voicePrimaryAmount)

internal fun Fx.withVoicePrimary(
    enabled: Boolean = voicePrimaryEnabled,
    amount: Float = effectiveVoicePrimaryAmount(),
): Fx = copy(voiceLayer=null,voiceSlots=extraVoiceSlots(),voicePrimaryEnabled=enabled,
    voicePrimaryAmount=voiceLaneAmount(amount))

internal fun Fx.withVoiceSlot(index: Int, slot: VoiceSlot?): Fx {
    require(index in 0..1)
    return withVoicePrimary().let { migrated ->
        migrated.copy(voiceSlots=List(2) { if (it == index) slot else migrated.voiceSlots[it] })
    }
}

enum class VoiceColor { NEUTRAL, ROBOT, SOFT, HARD, DREAM, ABSTRACT }

data class VoiceCharacter(
    val color: VoiceColor = VoiceColor.NEUTRAL,
    val mechanical: Float = 0f,
    val synth: Float = 0f,
    val softness: Float = 0f,
    val formant: Float = 0f,
)

/** Operates on the wet path. No branch here reads the source waveform. */
internal class CharacterTone(private val rate: Int, channels: Int) {
    private val low = FloatArray(channels)
    private val shape = List(channels) { Biquad() }
    private val cutoff = List(channels) { Biquad() }
    private val main = List(channels) { Biquad() }
    private val depth = FloatArray(channels)
    private val attack = (1-exp(-1/(rate*.006))).toFloat()
    private val release = (1-exp(-1/(rate*.035))).toFloat()
    private var current: VoiceCharacter? = null
    private val position = IntArray(channels)
    private val overlap = List(channels) { FloatArray((rate*.018).toInt().coerceAtLeast(2)) }
    private val neutral = VoiceCharacter()

    fun configure(p: VoiceCharacter) {
        if (current == p) return
        current = p
        val center = 700f * 2f.pow(p.formant)
        shape.forEach { it.setup(rate,center,1.0,"peak",abs(p.formant)*6f) }
        cutoff.forEach { it.setup(rate,min(rate*.44f,5200f-3600f*p.softness),.707,"low") }
        main.forEach { it.setup(rate,if (p.color == VoiceColor.ROBOT) 980f else 420f,.8,"peak",4f) }
    }

    fun sample(input: Float, channel: Int, p: VoiceCharacter): Float {
        if (p == neutral) return input
        val y = shape[channel].sample(input)
        val smooth = cutoff[channel].sample(y)
        val body = main[channel].sample(y)
        val amp = abs(y)
        depth[channel] += (if (amp > depth[channel]) attack else release) * (amp-depth[channel])
        val dynamic = depth[channel]
        val modified = when(p.color) {
            VoiceColor.ROBOT -> {
                // A bounded envelope expander and soft limiting produce a hard articulated carrier.
                val gate = (.52f + dynamic*8f).coerceIn(.52f,1.18f)
                tanh(11f*body*gate)*.13f
            }
            VoiceColor.SOFT -> tanh((.66f*smooth+.34f*body)*4.5f)*.21f
            VoiceColor.HARD -> tanh(body*13f + (.35f*p.synth)*(body-smooth)*8f)*.17f
            VoiceColor.DREAM -> {
                val buffer = overlap[channel]
                val i = position[channel]
                val prior = buffer[i]
                buffer[i] = smooth
                position[channel] = (i+1)%buffer.size
                .71f*smooth + .26f*prior
            }
            VoiceColor.ABSTRACT -> {
                // Track long vowel envelopes while suppressing fast articulatory energy.
                low[channel] += release*(dynamic-low[channel])
                val gate = ((low[channel]+.003f)/(dynamic+.006f)).coerceIn(.35f,1.08f)
                tanh(smooth*8f*gate)*.17f
            }
            VoiceColor.NEUTRAL -> y
        }
        val colored = mix(modified, filteredBlend(modified, smooth), p.softness*.68f)
        val synthetic = tanh(colored*(2.6f+5f*p.synth)) / (2.6f+4f*p.synth)
        val mechanical = colored*(.80f+.4f*(dynamic*14f).coerceAtMost(1f))
        return mix(mix(colored,synthetic,p.synth),mechanical,p.mechanical*.65f)
    }

    private fun filteredBlend(processed: Float, alreadyFiltered: Float) =
        if (current?.color == VoiceColor.NEUTRAL) alreadyFiltered else processed*.46f + alreadyFiltered*.54f
}

/** Holds low-confidence gaps and requires two agreeing frames for very large jumps. */
internal class StableCarrierPitch {
    private var held: Double? = null
    private var pending: Double? = null
    fun accept(candidate: Double?): Double? {
        candidate ?: return held
        val last = held
        if (last == null || abs(log2(candidate/last)) < .43 ||
            pending?.let { abs(log2(candidate/it)) < .09 } == true) {
            held = candidate
            pending = null
        } else {
            pending = candidate
        }
        return held
    }
}


/** Holds the last voiced target through consonants, but clears continuity bias after a gap. */
internal class MelodicRobotPitch(rate: Int) {
    private val tracker = PitchTracker(rate)
    private var held: Double? = null
    private var pending: Double? = null
    private var gaps = 0

    fun reset() {
        held = null
        pending = null
        gaps = 0
    }

    fun update(audio: AudioData, frame: Int): Double? {
        val anchor = held.takeIf { gaps < 5 }
        val estimate = tracker.estimate(audio, frame, anchor)
        if (estimate == null) {
            gaps++
            pending = null
            return held
        }
        if (anchor == null || abs(log2(estimate / anchor)) < .30 ||
            pending?.let { abs(log2(estimate / it)) < .10 } == true) {
            held = estimate
            pending = null
        } else {
            pending = estimate
        }
        gaps = 0
        return held
    }
}

/** A sound change only replaces the selected lane. Preserve the A/B ratio of old projects. */
internal fun Fx.replaceVocoderSound(index: Int, sound: VoiceScene): Fx {
    require(index in 0..2)
    if (index != 0) {
        val previous = extraVoiceSlots()[index - 1]
        if (previous?.preset == sound.name) return this
        return withVoiceSlot(index - 1, sound.toVoiceSlot(previous?.amount ?: .5f)
            .copy(enabled = previous?.enabled ?: false))
    }
    if (scene == sound.name) return this
    val firstUse = bypass && scene == null && conversion == VoiceSettings() &&
        vocoder == 0f && voicePrimaryEnabled
    return sound.apply(withVoicePrimary()).copy(wet = wet, bypass = bypass && !firstUse,
        enhancedTexture = enhancedTexture)
}
