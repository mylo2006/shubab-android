package com.shubab.app

import kotlin.math.*

data class Fx(
    val smear: Float = 0f,
    val tone: Float = 0f,
    val space: Float = 0f,
    val wet: Float = 1f,
    val vocal: Float = 1f,
    val backing: Float = 0.7f,
    val bypass: Boolean = false,
    val grain: Float = 0f,
    val synth: Float = 0f,
    val spectral: Float = 0f,
    val granular: Float = 0f,
    val formant: Float = 0f,
    val harmonic: Float = 0f,
    val diffusion: Float = 0f,
    val clean: Float = 0f,
    val suppression: Float = 0.78f,
    val resynthesis: Float = 0.72f,
    val hybrid: Float = 0.65f,
    val softness: Float = 0.55f,
    val vocoder: Float = 0f,
    val bands: Int = 32,
    val carrier: Carrier = Carrier.TRIANGLE,
    val vocalFilter: TrackSettings = TrackSettings(),
    val backingFilter: TrackSettings = TrackSettings(),
    val conversion: VoiceSettings = VoiceSettings(),
    val post: PostSettings = PostSettings(),
    val master: MasterSettings = MasterSettings(),
    val stems: StemSwitches = StemSwitches(),
    val midiPitch: MidiPitch? = null,
    val enhancedTexture: Boolean = true,
    val character: VoiceCharacter = VoiceCharacter(),
    val scene: String? = null,
    val rhythm: RhythmSettings = RhythmSettings(),
    val reduction: TrackReductionSettings = TrackReductionSettings(),
    val clips: List<TimelineClip> = emptyList(),
    val wholeMixInput: Boolean = false,
    val voiceLayer: VoiceLayer? = null,
    val songSpeed: Float = 1f,
    val songKeepPitch: Boolean = true, val songBpm: Int? = null,
    val voiceSlots: List<VoiceSlot?> = emptyList(),
    val voicePrimaryEnabled: Boolean = true,
    val voicePrimaryAmount: Float = 1f,
    val originalBoost: OriginalBoostSettings = OriginalBoostSettings(),
    val originalRhythm: OriginalRhythmInputs = OriginalRhythmInputs(),
    val sourceManual: Set<String>? = null,
    val sourceBeatBpm: Int? = null, val sourceBeatStartSeconds: Double? = null,
)

private val CARRIER_ENGINES = setOf(VoiceEngine.CLASSIC,VoiceEngine.EXTERNAL,VoiceEngine.VOCODER_11)

private fun blend(a: Float, b: Float, amount: Float) = a + amount * (b - a)

class LiveDsp(private val vocal: AudioData, private val backing: AudioData? = null,
              private val original: AudioData? = null) {
    val rate = vocal.sampleRate
    val channels = max(vocal.channels, backing?.channels ?: 1)
    val frames = mixFrames(vocal, backing)
    private var vocalFilters = List(channels) { TrackFilter(rate) }
    private val backingFilters = List(channels) { TrackFilter(rate) }
    private val voice by lazy(LazyThreadSafetyMode.NONE) { List(channels) { VoiceTexture(rate) } }
    private val vocoders = List(channels) { Vocoder(rate) }
    private val conversion by lazy(LazyThreadSafetyMode.NONE) { VoiceConversion(rate, channels) }
    private val classicVocoder by lazy(LazyThreadSafetyMode.NONE) { ClassicVocoder(rate, channels) }
    private val envelopeGuards by lazy(LazyThreadSafetyMode.NONE) { Array(channels) { VocoderEnvelopeGuard(rate) } }
    private var post = VocalPost(rate, channels)
    private val vocalMuffle = VocalMuffle(rate, channels)
    private val overdubMuffle = VocalMuffle(rate, channels)
    private val vocalDouble = VocalDouble(rate, channels)
    private var postTarget = FxTarget.VOCAL
    private fun insert(input: Float, frame: Int, channel: Int, settings: PostSettings): Float {
        return mix(input, post.sample(input,frame,channel,settings), settings.wet)
    }
    private var master = MasterBus(rate, channels)
    private val masterFrame = FloatArray(channels)
    private val pcmBuffer = FloatArray(512 * channels)
    private val mixAlpha = (1 - exp(-1.0 / (rate * .012))).toFloat()
    private var referenceGain = -1f
    private var wetGain = -1f
    private var secondVoice: LiveDsp? = null
    private var layerFrame: FloatArray? = null
    private var layerPlan: Fx? = null
    private var layerAmount = 0f
    private var voiceLaneB: VoiceLane? = null
    private var voiceLaneC: VoiceLane? = null
    private var primaryVoiceAmount = -1f
    private var voiceHeadroom = 1f
    private var vocalGain = -1f
    private var backingGain = -1f
    private val tracker = PitchTracker(rate)
    private var trackedAt = -rate
    private var pitch: Double? = null
    private val rhythmSynth by lazy(LazyThreadSafetyMode.NONE) { RhythmSynth(rate) }
    private var rhythmReleasing = false
    private var rhythmHeadroom = 1.0
    private var boostBass = -1f
    private var boostDrums = -1f
    private val recover = 1.0-exp(-1.0/(rate*.055))
    private val reduction by lazy(LazyThreadSafetyMode.NONE) { List(channels) { TrackReduction(rate) } }
    private var reductionTail = 0
    private val robotPitch by lazy(LazyThreadSafetyMode.NONE) { MelodicRobotPitch(rate) }
    private var robotTrackingActive = false
    private var robotTrackedAt = -rate
    private var robotTarget: Double? = null
    private val stablePitch = StableCarrierPitch()
    private val characterTone by lazy(LazyThreadSafetyMode.NONE) { CharacterTone(rate,channels) }
    private val neutralCharacter = VoiceCharacter()
    private var midiGain = 1f
    private var midiTarget = 1f

    private val low = FloatArray(channels)
    private val mid = FloatArray(channels)
    private val delay = Array(channels) { FloatArray(rate / 5) }
    private var delayPosition = 0
    private val smooth = FloatArray(channels)
    private val grainOffsets = doubleArrayOf(-0.075, -0.041, -0.019, 0.0, 0.023, 0.047, 0.081)
    private val grainLow = FloatArray(channels)
    private val grainHigh = FloatArray(channels)
    private val grainAlpha = smoothing(850.0)
    private val grainBeta = smoothing(180.0)
    private val toneBeta = smoothing(500.0)
    private val cleanFx by lazy(LazyThreadSafetyMode.NONE) { List(channels) { SpectralFx(rate) } }
    private val spectralFx by lazy(LazyThreadSafetyMode.NONE) { List(channels) { SpectralFx(rate) } }
    private val diffuse = List(channels) {
        List(4) { k -> FloatArray(max(1, (rate * (0.007 + 0.0061 * k)).toInt())) }
    }
    private val diffusePosition = List(channels) { IntArray(4) }

    private fun smoothing(hz: Double) = (1 - exp(-2 * PI * hz / rate)).toFloat()

    private fun sampleAt(audio: AudioData?, frame: Int, channel: Int): Float {
        if (audio == null) return 0f
        val position = frame.toDouble() * audio.sampleRate / rate
        val i = position.toInt()
        val samples = audio.samples[min(channel, audio.channels - 1)]
        if (i >= samples.size) return 0f
        return blend(samples[i], samples.getOrElse(i + 1) { 0f }, (position - i).toFloat())
    }

    private fun grain(source: Samples, index: Int, channel: Int, amount: Float): Float {
        var sum = 0f
        var weights = 0f
        for (k in grainOffsets.indices) {
            val j = index + (grainOffsets[k] * rate * amount).roundToInt()
            val weight = if (k == 3) 0.5f else 1f
            if (j in source.indices) {
                sum += source[j] * weight
                weights += weight
            }
        }
        grainLow[channel] += grainAlpha * (sum / max(weights, 0.5f) - grainLow[channel])
        grainHigh[channel] += grainBeta * (grainLow[channel] - grainHigh[channel])
        return tanh((grainLow[channel] - 0.35f * grainHigh[channel]) * 3f) * 0.85f
    }

    private fun granular(source: Samples, frame: Int): Float {
        val hop = rate / 45
        val weight = (0.5 - 0.5 * cos(2 * PI * (frame % hop) / hop)).toFloat()
        return blend(source.getOrElse(frame + rate / 39) { 0f }, source.getOrElse(frame - rate / 32) { 0f }, weight)
    }

    private fun diffusion(input: Float, channel: Int): Float {
        var y = input
        for ((k, buffer) in diffuse[channel].withIndex()) {
            val position = diffusePosition[channel][k]
            val delayed = buffer[position]
            val current = y + 0.65f * delayed
            buffer[position] = current
            y = delayed - 0.65f * current
            diffusePosition[channel][k] = (position + 1) % buffer.size
        }
        return y
    }

    fun block(start: Int, count: Int, fx: Fx, out: ShortArray) {
        require(out.size >= count * channels)
        var offset = 0
        while (offset < count) {
            val size = min(512, count - offset)
            floatBlock(start + offset, size, fx, pcmBuffer)
            for (i in 0 until size * channels)
                out[offset * channels + i] = (pcmBuffer[i].coerceIn(-1f, 32767f/32768) * 32768).roundToInt().toShort()
            offset += size
        }
    }

    private var wasClassic = false
    private var wasPureWet = false
    private var beforeFx: Fx? = null
    private val lastWet = FloatArray(channels)
    private val correction = FloatArray(channels)
    private val switchFrames = max(1,rate/120)
    private var switchLeft = 0

    /** A lane renderer owns its own carrier/history; only the read-only vocal source is shared. */
    private class VoiceLane(private val source: AudioData) {
        val buffer = FloatArray(512 * source.channels)
        private var dsp: LiveDsp? = null
        private var settings: VoiceSlot? = null
        private var plan: Fx? = null
        private var target = 0f
        var amount = 0f
            private set

        fun adopt(oldDsp: LiveDsp, oldPlan: Fx, oldAmount: Float) {
            dsp = oldDsp
            plan = oldPlan
            settings = VoiceSlot(requireNotNull(oldPlan.scene),oldPlan.conversion,oldPlan.character,oldAmount)
            amount = oldAmount
        }

        fun configure(slot: VoiceSlot?, allowed: Boolean, initial: Boolean): Boolean {
            val requested = if (allowed && slot?.enabled == true && slot.conversion.engine != VoiceEngine.LEGACY)
                voiceLaneAmount(slot.amount) else 0f
            val next = slot?.takeIf { requested > 0f }
            val old = settings
            val sameSource = next != null && old != null && next.preset == old.preset &&
                next.conversion.engine == old.conversion.engine
            if (next != null && (sameSource || amount <= .0001f)) {
                if (!sameSource) dsp = LiveDsp(source)
                if (next != old) {
                    settings = next
                    plan = Fx(vocal=1f,backing=0f,wet=1f,conversion=next.conversion,
                        character=next.character,scene=next.preset,enhancedTexture=true)
                }
                target = requested
                if (initial) amount = target
            } else target = 0f
            if (target == 0f && amount <= .0001f) {
                amount = 0f
                dsp = null
                plan = null
                settings = null
                return false
            }
            return true
        }

        fun advance(frame: Int, index: Int, count: Int, alpha: Float) {
            if (index % 512 == 0) dsp!!.floatBlock(frame,min(512,count-index),plan!!,buffer)
            amount += alpha * (target - amount)
        }
    }

    fun floatBlock(start: Int, count: Int, fx: Fx, out: FloatArray, reference: Boolean = false) {
        val legacy = fx.conversion.engine == VoiceEngine.LEGACY
        val classic = fx.conversion.engine == VoiceEngine.CLASSIC
        val targetReference = if (reference) 1f else 0f
        if (referenceGain < 0f) referenceGain = targetReference
        val previousFx = beforeFx
        val voiceOnly = !fx.wholeMixInput && vocal.frames > 0
        val allowedPrimary = voiceOnly || !fx.conversion.dictionVeil
        val useSlots = !allowedPrimary || fx.voiceSlots.isNotEmpty() || !fx.voicePrimaryEnabled || fx.voicePrimaryAmount != 1f
        val slotB = if (useSlots) fx.voiceSlots.getOrNull(0)?.takeIf { voiceOnly || !it.conversion.dictionVeil } else null
        val slotC = if (useSlots) fx.voiceSlots.getOrNull(1)?.takeIf { voiceOnly || !it.conversion.dictionVeil } else null
        val wantedPrimary = if (allowedPrimary && !fx.bypass && fx.voicePrimaryEnabled) voiceLaneAmount(fx.voicePrimaryAmount) else 0f
        val wantedB = slotB?.enabled == true && slotB.conversion.engine != VoiceEngine.LEGACY && voiceLaneAmount(slotB.amount) > 0f
        val wantedC = slotC?.enabled == true && slotC.conversion.engine != VoiceEngine.LEGACY && voiceLaneAmount(slotC.amount) > 0f
        val targetWet = if (fx.bypass || (useSlots && wantedPrimary == 0f && !wantedB && !wantedC)) 0f else fx.wet
        val external = fx.conversion.engine in CARRIER_ENGINES
        val pureWet = (external || (useSlots && wantedPrimary == 0f)) && targetWet == 1f
        if ((classic && !wasClassic) || (pureWet && !wasPureWet && wetGain >= 0f)) {
            // Discard any tails that could contain the previous dry signal.
            vocalFilters = List(channels) { TrackFilter(rate) }
            post = VocalPost(rate, channels)
            master = MasterBus(rate, channels)
        }
        if (postTarget != fx.post.target) {
            post = VocalPost(rate, channels)
            postTarget = fx.post.target
        }
        val vocalPostWet = fx.post.wet.takeIf(Float::isFinite)?.coerceIn(0f,1f) ?: 0f
        val muffleActive = vocalMuffle.prepare(fx.post.muffle, voiceOnly && vocalPostWet > 0f, start)
        val doubleActive = vocalDouble.prepare(fx.post.doubleTrack, voiceOnly && vocalPostWet > 0f, start)
        val overdubMuffleActive = overdubMuffle.prepare(fx.post.muffle, muffleActive && doubleActive, start)
        val dedicatedVocal = voiceOnly && fx.post.wet > 0f &&
            (fx.post.chopOn || fx.post.crushOn || post.hasDedicatedTail())
        if (dedicatedVocal && fx.post.chopOn) post.configureChopTiming(fx.songBpm ?: fx.sourceBeatBpm ?: fx.rhythm.bpm,
            if (fx.songBpm != null) fx.rhythm.startSeconds else fx.sourceBeatStartSeconds ?: fx.rhythm.startSeconds)
        val switched = previousFx != null && (previousFx.scene != fx.scene ||
            previousFx.conversion.engine != fx.conversion.engine || previousFx.character.color != fx.character.color)
        val canUseOldWet = !pureWet || wasPureWet
        beforeFx = fx
        wasClassic = classic
        wasPureWet = pureWet
        for (channel in 0 until channels) {
            vocalFilters[channel].configure(fx.vocalFilter)
            backingFilters[channel].configure(fx.backingFilter)
        }
        val targetVocal = if (fx.stems.vocalMute || (fx.stems.backingSolo && !fx.stems.vocalSolo)) 0f else fx.vocal
        val targetBacking = if (fx.stems.backingMute || (fx.stems.vocalSolo && !fx.stems.backingSolo)) 0f else fx.backing
        if (wetGain < 0f) wetGain = targetWet
        if (vocalGain < 0f) vocalGain = targetVocal
        if (backingGain < 0f) backingGain = targetBacking
        val bassStem = fx.originalRhythm.bass
        val drumStem = fx.originalRhythm.drums
        // Original rhythm belongs to the backing bus, or to the single input for a complete song.
        val stemBus = backing != null || fx.wholeMixInput
        val bassTarget = if (stemBus && bassStem != null) fx.originalBoost.extra(true) else 0f
        val drumTarget = if (stemBus && drumStem != null) fx.originalBoost.extra(false) else 0f
        if (boostBass < 0f || bassStem == null) boostBass = bassTarget
        if (boostDrums < 0f || drumStem == null) boostDrums = drumTarget
        val addOriginal = bassTarget > 0f || drumTarget > 0f || boostBass > .00001f || boostDrums > .00001f
        val wet = targetWet > 0f || wetGain > .0001f
        val trackedEngine = external
        val midi = fx.midiPitch?.takeIf { wet && trackedEngine }
        val voiceSettings = if (midi != null && !fx.conversion.tracking)
            fx.conversion.copy(tracking = true) else fx.conversion
        val tracking = midi == null && wet && if (legacy) (fx.resynthesis > 0f || fx.vocoder > 0f)
            else (trackedEngine && fx.conversion.tracking)
        val robotTracking = tracking && fx.scene == VoiceScene.MELODIC_ROBOT.name &&
            fx.conversion.engine == VoiceEngine.EXTERNAL
        if (robotTracking && (!robotTrackingActive || start < robotTrackedAt)) {
            robotPitch.reset()
            robotTrackedAt = -rate
            robotTarget = null
        }
        robotTrackingActive = robotTracking
        val texture = legacy && wet && (fx.suppression > 0f || fx.resynthesis > 0f || fx.hybrid > 0f)
        val character = fx.character != neutralCharacter && wet
        if (character) characterTone.configure(fx.character)
        val rhythm = fx.rhythm.bass.strength > 0f || fx.rhythm.beat.strength > 0f
        // A 512-frame playback block is shorter than the instrument gain release.
        // Keep rendering until the gain and mix headroom have recovered.
        val renderRhythm = rhythm || rhythmReleasing
        if (renderRhythm) rhythmSynth.configure(fx.rhythm)
        if ((backing != null || fx.wholeMixInput) && (fx.reduction.drum > 0f || fx.reduction.bass > 0f)) reductionTail = rate / 10
        val reduceBacking = reductionTail > 0
        if (reduceBacking) reduction.forEach { it.configure(fx.reduction) }
        master.configure(fx.master)
        // Continue the already-rendering legacy B without briefly running four voices when
        // a pre-slot project is first edited. The old relative A/B weights are also retained.
        if (useSlots && secondVoice != null && layerPlan != null && layerAmount > .0001f) {
            if (voiceLaneB == null) {
                voiceLaneB = VoiceLane(vocal).also { it.adopt(secondVoice!!,layerPlan!!,layerAmount) }
                primaryVoiceAmount = 1f-layerAmount
            }
            secondVoice = null
            layerPlan = null
            layerAmount = 0f
        }
        val layer = fx.voiceLayer?.takeIf { !useSlots && targetWet > 0f && it.amount.isFinite() }
        val layerScene = layer?.sceneFor(fx)
        val requestedLayer = if (layerScene != null) (layer?.amount ?: 0f).coerceIn(0f,1f) else 0f
        if (requestedLayer > 0f && layerScene != null && layerPlan?.scene != layerScene.name &&
            layerAmount <= .005f) {
            // Separate oscillators and analysis histories; share the read-only input, never the buses.
            secondVoice = LiveDsp(vocal)
            if (layerFrame == null) layerFrame = FloatArray(512 * vocal.channels)
            layerPlan = layerScene.apply(Fx(backing=0f))
            layerAmount = if (previousFx == null) requestedLayer else 0f
        }
        // Retire an old layer before starting the replacement, keeping at most two voices active.
        val desiredLayer = if (layerScene?.name == layerPlan?.scene) requestedLayer else 0f
        val layerRenderer = secondVoice
        val innerPlan = layerPlan
        val layerBuffer = layerFrame
        val layerActive = wet && layerRenderer != null && innerPlan != null && layerBuffer != null &&
            (desiredLayer > 0f || layerAmount > .0001f)
        // Lazily keep one renderer/buffer per occupied slot. Edits in the same preset reuse state.
        if (targetWet > 0f && wantedB && voiceLaneB == null) voiceLaneB = VoiceLane(vocal)
        if (targetWet > 0f && wantedC && voiceLaneC == null) voiceLaneC = VoiceLane(vocal)
        val b = voiceLaneB?.takeIf { it.configure(slotB,targetWet > 0f,previousFx == null) }
        val c = voiceLaneC?.takeIf { it.configure(slotC,targetWet > 0f,previousFx == null) }
        val slotMix = useSlots || b != null || c != null
        if (primaryVoiceAmount < 0f) primaryVoiceAmount = wantedPrimary
        if (!slotMix) primaryVoiceAmount = 1f
        val primaryWet = wet && (!slotMix || wantedPrimary > 0f || primaryVoiceAmount > .0001f)
        val protectVoicePeak = b != null || c != null
        val alpha = smoothing(6500.0 - 5400 * fx.smear)
        for (i in 0 until count) {
            val frame = start + i
            val muffleWeight = if (muffleActive && frame < vocal.frames) vocalMuffle.frameWeight(frame)*vocalPostWet else 0f
            val doubleWeight = if (doubleActive && frame < vocal.frames) vocalDouble.frameWeight(frame)*vocalPostWet else 0f
            val overdubMuffleWeight = if (overdubMuffleActive && frame < vocal.frames) overdubMuffle.frameWeight(frame)*vocalPostWet else 0f
            if (layerActive) {
                if (i % 512 == 0) layerRenderer!!.floatBlock(frame,min(512,count-i),innerPlan!!,layerBuffer!!)
                layerAmount += mixAlpha * (desiredLayer-layerAmount)
            }
            if (slotMix) {
                b?.advance(frame,i,count,mixAlpha)
                c?.advance(frame,i,count,mixAlpha)
                primaryVoiceAmount += mixAlpha * (wantedPrimary - primaryVoiceAmount)
            }
            val bAmount = b?.amount ?: 0f
            val cAmount = c?.amount ?: 0f
            val laneWeight = if (slotMix) 1f / max(1f,primaryVoiceAmount+bAmount+cAmount) else 1f
            val lastUpdate = if (robotTracking) robotTrackedAt else trackedAt
            val updatePitch = primaryWet && tracking && (frame < lastUpdate || frame - lastUpdate >= rate / 50)
            if (updatePitch && robotTracking) {
                robotTrackedAt = frame
                robotTarget = robotPitch.update(vocal, frame)
            } else if (updatePitch) {
                trackedAt = frame
                val estimate = tracker.estimate(vocal, frame)
                pitch = if (fx.scene != null && trackedEngine) stablePitch.accept(estimate) else estimate
            }
            if (legacy && primaryWet && fx.vocoder > 0f && (i == 0 || updatePitch)) {
                for (vocoder in vocoders) vocoder.configure(fx, pitch)
            }
            val midiUpdate = midi != null && (i == 0 || frame % max(1, rate / 1000) == 0)
            if (midiUpdate) {
                val note = midi?.noteAt(frame.toDouble() / rate)
                midiTarget = if (note == null) 0f else 1f
                if (note != null) pitch = noteFrequency(note.midi)
            }
            if (midi == null) midiGain = 1f else midiGain += mixAlpha * (midiTarget - midiGain)
            if (primaryWet && classic) {
                if (i == 0 || updatePitch || midiUpdate) classicVocoder.configure(voiceSettings, pitch)
                classicVocoder.advance(frame)
            } else if (!legacy && primaryWet) {
                if (i == 0 || updatePitch || midiUpdate) conversion.configure(voiceSettings,if (robotTracking) robotTarget else pitch,fx.enhancedTexture,robotTracking)
                conversion.advance()
            }
            if (pureWet && !reference) referenceGain = 0f
            else referenceGain += mixAlpha*(targetReference-referenceGain)
            if (pureWet) wetGain = 1f else wetGain += mixAlpha*(targetWet-wetGain)
            vocalGain += mixAlpha*(targetVocal-vocalGain)
            backingGain += mixAlpha*(targetBacking-backingGain)
            boostBass += mixAlpha*(bassTarget-boostBass)
            boostDrums += mixAlpha*(drumTarget-boostDrums)
            val rhythmSignal = if (renderRhythm) rhythmSynth.sample(frame,fx.rhythm) else 0f
            val bed = if (renderRhythm) rhythmSynth.bedGain else 1f
            var hasStemSignal = false
            for (channel in 0 until channels) {
                val source = vocal.samples[min(channel, vocal.channels - 1)]
                val dry = source.getOrElse(frame) { 0f }
                var signal = dry
                if (legacy && primaryWet) {
                    low[channel] += alpha * (dry - low[channel])
                    mid[channel] += toneBeta * (low[channel] - mid[channel])
                    val delayed = delay[channel][delayPosition]
                    delay[channel][delayPosition] = low[channel] + delayed * 0.35f
                    val toned = blend(low[channel], mid[channel], fx.tone * 0.7f)
                    signal = blend(dry, toned, fx.smear)
                    if (fx.grain > 0f) signal = blend(signal, grain(source, frame, channel, fx.grain), fx.grain)
                    smooth[channel] += 0.12f * (signal - smooth[channel])
                    if (fx.synth > 0f) signal = blend(signal, tanh(smooth[channel] * 5f) / 0.9999092f, fx.synth)
                    if (fx.granular > 0f) signal = blend(signal, granular(source, frame), fx.granular)
                    if (fx.spectral > 0f || fx.formant > 0f) {
                        signal = spectralFx[channel].sample(source, frame, fx.spectral, fx.formant, signal)
                    }
                    if (fx.harmonic > 0f) signal = blend(signal, tanh(signal * 7f) * 0.65f, fx.harmonic)
                    if (fx.diffusion > 0f) signal = blend(signal, diffusion(signal, channel), fx.diffusion)
                    if (fx.clean > 0f) signal = cleanFx[channel].sample(source, frame, 0f, 0f, signal, fx.clean)
                    if (texture) signal = voice[channel].sample(source, frame, signal, pitch, fx)
                    if (fx.vocoder > 0f) signal = blend(signal, vocoders[channel].sample(signal), fx.vocoder)
                    signal = blend(signal, delayed, fx.space * (if (fx.enhancedTexture) 1f else .25f))
                    signal += fx.tone * (mid[channel] - low[channel]) * 0.25f
                }
                if (primaryWet) {
                    if (classic) signal = classicVocoder.sample(source, frame, channel)
                    else if (!legacy) signal = conversion.sample(source, frame, channel, dry)
                    if (character) signal = characterTone.sample(signal,channel,fx.character)
                    if (BuildConfig.VOCLIB_ENVELOPE_TRIAL &&
                        (fx.conversion.engine == VoiceEngine.EXTERNAL || fx.conversion.engine == VoiceEngine.VOCODER_11))
                        signal = envelopeGuards[channel].sample(frame,dry,signal)
                    if (midi != null) signal *= midiGain
                    if (switched && i == 0) {
                        switchLeft = switchFrames
                        correction[channel] = (if(canUseOldWet) lastWet[channel] else 0f)-signal
                    }
                    if (switchLeft > 0) signal += correction[channel]*switchLeft/switchFrames
                    lastWet[channel] = signal
                    if (layerActive) {
                        val layerSample = layerBuffer!![(i % 512) * vocal.channels + min(channel,vocal.channels - 1)]
                        signal = blend(signal,layerSample,layerAmount)
                    }
                }
                if (wet) {
                    if (slotMix) {
                        val index = (i % 512)*vocal.channels + min(channel,vocal.channels-1)
                        val first = if (primaryWet) primaryVoiceAmount*signal else 0f
                        val second = if (b != null) bAmount*b.buffer[index] else 0f
                        val third = if (c != null) cAmount*c.buffer[index] else 0f
                        signal = (first+second+third)*laneWeight
                    }
                    signal = if (pureWet) signal else blend(dry, signal, wetGain)
                }
                if (dedicatedVocal) {
                    signal = mix(signal,post.chopAndCrush(signal,frame,channel,fx.post),fx.post.wet)
                }
                val vocalFxInput = signal
                if (muffleActive && frame < vocal.frames) signal = vocalMuffle.sample(vocalFxInput, channel, muffleWeight)
                if (doubleActive && frame < vocal.frames) signal = vocalDouble.sample(
                    vocalFxInput, channel, doubleWeight, lead=signal,
                    muffle=if (overdubMuffleActive) overdubMuffle else null, muffleWeight=overdubMuffleWeight,
                )
                val busInput = if (reduceBacking && backing == null) reduction[channel].sample(signal,fx.reduction) else signal
                val effected = if (postTarget == FxTarget.VOCAL) insert(busInput,frame,channel,fx.post) else busInput
                val a = vocalFilters[channel].sample(effected) * vocalGain
                val backingSample = sampleAt(backing, frame, channel)
                val reduced = if (reduceBacking && backing != null) reduction[channel].sample(backingSample,fx.reduction) else backingSample
                val backingPost = if (postTarget == FxTarget.BACKING) insert(reduced,frame,channel,fx.post) else reduced
                val b = backingFilters[channel].sample(backingPost) * backingGain
                val extra = if (!addOriginal) 0f else
                    (sampleAt(bassStem,frame,channel)*boostBass + sampleAt(drumStem,frame,channel)*boostDrums) *
                        (if (backing != null) backingGain else vocalGain)
                hasStemSignal = hasStemSignal || abs(extra) >= 1e-8f
                // Headroom reserved by a new-instrument booster doesn't change the source stem gain.
                masterFrame[channel] = (a+b)*bed + rhythmSignal + extra
            }
            if (fx.clips.isNotEmpty()) {
                val seconds = frame.toDouble()/rate
                for (clip in fx.clips) for (channel in 0 until channels) {
                    masterFrame[channel] += clip.sample(seconds,channel,channels)
                }
            }
            if (postTarget == FxTarget.MIX) for (ch in 0 until channels) masterFrame[ch] = insert(masterFrame[ch],frame,ch,fx.post)
            master.sample(masterFrame,fx.master)
            // A shared peak envelope protects a multilane mix, including any backing. No
            // per-lane limiting (which would change the relative timbre), and dry is untouched.
            if (protectVoicePeak || voiceHeadroom < .99999f) {
                if (protectVoicePeak) {
                    var peak = 0f
                    for (ch in 0 until channels) peak = max(peak,abs(masterFrame[ch]))
                    val allowed = min(1f,.97f/max(peak,1e-6f))
                    voiceHeadroom = min(allowed,voiceHeadroom + (1f-voiceHeadroom)*recover.toFloat())
                } else voiceHeadroom += (1f-voiceHeadroom)*recover.toFloat()
                for (ch in 0 until channels) masterFrame[ch] *= voiceHeadroom
            } else voiceHeadroom = 1f
            // Link channels and leave unmodified playback alone. Avoid lowering the
            // original before the first rhythm event or with all instrument levels at zero.
            if (rhythmHeadroom < 1.0 || rhythmSignal != 0f || hasStemSignal) {
                var peak = 0f
                if (rhythmSignal != 0f || hasStemSignal) {
                    for (ch in 0 until channels) peak = max(peak,abs(masterFrame[ch]))
                }
                val limit = if (peak > .97f) .97/peak else 1.0
                rhythmHeadroom = min(limit, rhythmHeadroom + recover*(1.0-rhythmHeadroom))
                if (rhythmHeadroom > .99999 && limit == 1.0) rhythmHeadroom = 1.0
                for (ch in 0 until channels) masterFrame[ch] *= rhythmHeadroom.toFloat()
            } else rhythmHeadroom = 1.0
            for (channel in 0 until channels) {
                val processed = masterFrame[channel]
                val originalSample = if (referenceGain > .0001f) {
                    if (original != null) sampleAt(original,frame,channel)
                    else vocal.samples[min(channel,vocal.channels-1)].getOrElse(frame){0f} + sampleAt(backing,frame,channel)
                } else processed
                out[i*channels+channel] = blend(processed,originalSample,referenceGain)
            }
            if (switchLeft > 0) switchLeft--
            if (legacy && primaryWet) delayPosition = (delayPosition + 1) % delay[0].size
        }
        if (desiredLayer == 0f && (!wet || layerAmount <= .0001f)) {
            layerPlan = null
            secondVoice = null
            layerAmount = 0f
        }
        rhythmReleasing = renderRhythm && (rhythmSynth.hasAudibleGain || rhythmHeadroom < 1.0)
        if (reduceBacking) reductionTail = (reductionTail-count).coerceAtLeast(0)
    }
}
