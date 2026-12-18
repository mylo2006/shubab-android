package com.shubab.app

import kotlin.math.*

enum class BassKind(val label: String) {
    B808("808 베이스"), SUB("서브 베이스"), SYNTH("신스 베이스"), ACID("애시드 베이스"),
    REESE("리스 베이스"), SLAP("슬랩 베이스"), ACOUSTIC("어쿠스틱 베이스"), ELECTRIC("일렉 베이스"),
}

enum class BassPattern(val label: String, val mask: Int) {
    STRAIGHT("정박",0x1111), OFFBEAT("엇박",0x4444), SYNCOPATED("당김음",0x2949),
    ROLLING("롤링",0x7777), PULSING("펄스",0x5151),
}

enum class BeatPattern(val label: String, val kick: Int, val snare: Int, val hat: Int) {
    STRAIGHT("정박",0x1101,0x1010,0x5555), OFFBEAT("엇박",0x4444,0x1010,0x5555),
    SYNCOPATION("당김음",0x2149,0x1010,0x5755), SHUFFLE("셔플",0x1101,0x1010,0x9999),
    SWING("스윙",0x1111,0x1010,0x3333), HALF("하프타임",0x0401,0x0100,0x5555),
    DOUBLE("더블타임",0x5555,0x4444,0xffff), BREAKBEAT("브레이크비트",0x8225,0x1048,0xd555),
    FOUR("포 온 더 플로어",0x1111,0x1010,0x4444), GARAGE("UK 개러지",0x0249,0x1010,0x5775),
    JERSEY("저지 클럽",0xa145,0x1010,0x5555), TRAP("트랩",0x4185,0x0100,0xf555),
    BALTIMORE("볼티모어",0x8525,0x1010,0x5551),
    HIPHOP("힙합",0x1209,0x1010,0x5555),
    HOUSE("하우스",0x1111,0x1010,0x6666),
    BASS_HOUSE("베이스 하우스",0x1111,0x1090,0x4646),
    JAZZ("재즈",0x0101,0x1040,0x3333),
    WALTZ("왈츠",0x001,0x110,0x111),
    INDIE("인디",0x4101,0x1010,0x5757),
    BALLAD("발라드",0x0101,0x1010,0x1111),
    FUNK("펑크",0x2941,0x1090,0x5d75),
    INDIE_POP("인디팝",0x1141,0x1010,0x555d),
    INDIE_ROCK("인디록",0x4505,0x1010,0x5555),
    SLOWCORE("슬로코어",0x0041,0x0100,0x1111),
    SHOEGAZE("슈게이징",0x1515,0x1010,0x5555),
    DREAM_POP("드림팝",0x4101,0x1010,0x4444),
    FOLK("포크",0x0101,0x1010,0x5151),
    BEBOP("비밥",0x0141,0x4210,0x9999),
    COOL("쿨재즈",0x0101,0x1040,0x9191),
    JAZZ_WALTZ("재즈왈츠",0x041,0x110,0x191),
    CLASSICAL("클래식",0x0101,0x0000,0x1111),
    MARCH("행진곡",0x0101,0x5151,0x1111),
    ROCK("록",0x0505,0x1010,0x5555),
    ALT("얼터너티브",0x4905,0x1010,0x555d),
    BRITPOP("브릿팝",0x0541,0x1010,0x5555),
    BLUES("블루스",0x0909,0x1010,0x9999),
    SOUL("소울",0x1141,0x1010,0x5555),
    RNB("알앤비",0x2409,0x1010,0x5455),
    DISCO("디스코",0x1111,0x1010,0x5555),
    BOSSA("보사노바",0x4141,0x2409,0x5555),
    SAMBA("삼바",0x5151,0x4924,0xffff),
    TANGO("탱고",0x4149,0x1010,0x4949),
    SALSA("살사",0x4848,0x1449,0x5555),
    BOOM_BAP("붐뱁",0x0501,0x1010,0x5555),
    DRILL("드릴",0x2481,0x0100,0xb6db),
    TRIP_HOP("트립합",0x0841,0x0100,0x5155),
    TECHNO("테크노",0x1111,0x1000,0xdddd);
    val triple get() = this == WALTZ || this == JAZZ_WALTZ
    val ride get() = this == JAZZ || this == SWING || this == BEBOP || this == COOL || this == JAZZ_WALTZ
    val mellow get() = triple || ride || this == BALLAD || this == FOLK || this == DREAM_POP ||
        this == SLOWCORE || this == CLASSICAL || this == BOSSA || this == SOUL
}

data class BassSettings(
    val kind: BassKind = BassKind.B808,
    val pattern: BassPattern = BassPattern.STRAIGHT,
    val strength: Float = 0f,
    val depth: Float = .5f,
    val punch: Float = .5f,
    val brightness: Float = .5f,
    val wave: ExternalCarrier? = null,
    val note: Int = 36,
    val length: Float = .72f,
    val attack: Float = .2f,
    val release: Float = .4f,
    val harmonics: Float = .4f,
    val filter: Float = .7f,
    val custom: List<Int>? = null,
    val gainDb: Float = 9f,
    val mode: FollowMode = FollowMode.FREE,
    val bus: InstrumentFx = InstrumentFx(),
    val sustain:Float=.75f, val decay:Float=.55f, val glide:Float=.12f,
    val drive:Float=.5f, val long808:Boolean=true,
)

data class BeatSettings(
    val pattern: BeatPattern = BeatPattern.STRAIGHT,
    val strength: Float = 0f,
    val punch: Float = .5f,
    val clarity: Float = .5f,
    val volume: Float = .7f,
    val kick: Float = .8f,
    val snare: Float = .7f,
    val hat: Float = .42f,
    val swing: Float = 0f,
    val repeatSteps: Int = 16,
    val kickSteps: List<Int>? = null,
    val snareSteps: List<Int>? = null,
    val hatSteps: List<Int>? = null,
    val offsetMs: List<Int> = List(16) { 0 },
    val gainDb: Float = 12f,
    val mode: FollowMode = FollowMode.FREE,
    val bus: InstrumentFx = InstrumentFx(),
)

data class RhythmSettings(val bpm: Int = 110, val bass: BassSettings = BassSettings(),
                          val beat: BeatSettings = BeatSettings(), val startSeconds: Double = 0.0,
                          val guide: FollowMap? = null, val matchSourceBassEnds: Boolean = false)

internal fun rhythmSteps(mask: Int): List<Int> = List(16) { if (mask and (1 shl it) != 0) 3 else 0 }

/** Synthesized additions, deterministic from the source frame. No audio stem is modified on disk. */
private val swingPatterns = BeatPattern.entries.filter { it.ride }.toSet()

internal class RhythmSynth(private val rate: Int) {
    private val bassBus=InstrumentBus(rate,true)
    private val beatBus=InstrumentBus(rate,false)
    val bedGain:Float get()=min(bassBus.bed,beatBus.bed)
    private var bassOffset=0
    private var beatOffset=0
    private var lastFrame=-2
    private var lastAge=-1
    private var currentSourceBassStrike:Strike?=null
    private var currentSourceBassEnd:Double?=null
    private var bridge=0f
    private var bridgeLevel=0f
    private var glideHz=0.0
    private var glidePhase=0.0
    private var priorCycles=0.0
    private var glideAlpha=1.0
    private val joinStep=1f/(rate*.008f)
    private val cursors=Array(5){FollowCursor()}
    private var sourceDrumGuide: FollowMap? = null
    private var sourceDrumSensitivity = Float.NaN
    private val sourceDrumTracks = Array(3) { emptyList<Strike>() }

    // Filter the trigger list, not the current sound. An ignored hit should
    // not replace a still-ringing sample from the previous accepted hit.
    private fun configureSourceDrums(guide: FollowMap?, sensitivity: Float) {
        if (sourceDrumGuide === guide && sourceDrumSensitivity == sensitivity) return
        sourceDrumGuide = guide
        sourceDrumSensitivity = sensitivity
        for (i in sourceDrumTracks.indices) {
            val hits = guide?.tracks?.get(i+1).orEmpty()
            sourceDrumTracks[i] = if (sensitivity.isNaN() || hits.none { it.level < sensitivity }) hits
                else hits.filterNot { it.level < sensitivity }
        }
    }
    private var beatIndex=0
    private var lastNote=-1
    private var bassRootHz=1.0
    private fun setNote(note:Int,bass:BassSettings) {
        if(note==lastNote) return
        lastNote=note
        pitch=noteFrequency(note)
        val acoustic=bass.kind==BassKind.ACOUSTIC
        if(kit!=null && (acoustic || bass.kind==BassKind.ELECTRIC)) {
            val root=kit.root(note,acoustic)
            recordedBass=kit.bass(root,acoustic)
            bassRootHz=noteFrequency(root)
            bassStep=sampleStep*pitch/bassRootHz
        }
    }
    private fun gridFrame(guide:FollowMap?,seconds:Double):Int {
        val t=guide?.beats ?: return -1
        if(t.size<2 || seconds<t[0]) return -1
        if(beatIndex !in 0 until t.lastIndex || seconds<t[beatIndex] || seconds>=t[beatIndex+1] && beatIndex<t.lastIndex-1) {
            val k=t.binarySearch(seconds)
            beatIndex=(if(k<0) -k-2 else k).coerceIn(0,t.lastIndex-1)
        }
        val f=((seconds-t[beatIndex])/(t[beatIndex+1]-t[beatIndex]).coerceAtLeast(.05))
            .coerceIn(0.0,1.0)
        return ((beatIndex+f)*4*stepFrames).roundToInt()
    }
    // A grid chooses the event. Replay its attack, decay and waveform at the
    // original PCM rate, never at the variable speed of the virtual grid.
    private fun sourceGridOnset(beatTimes: DoubleArray, slotBeat: Double, offsetFrames: Int): Int {
        val index = floor(slotBeat).toInt().coerceIn(0,beatTimes.lastIndex-1)
        val interval = (beatTimes[index+1]-beatTimes[index]).coerceAtLeast(.05)
        return ((beatTimes[index]+(slotBeat-index)*interval)*rate).roundToInt()+offsetFrames
    }
    private fun drumAge(lane:Int,frame:Int,raw:Int,swing:Double,settings:RhythmSettings,source:Int):Int {
        if(settings.beat.mode==FollowMode.SOURCE) {
            val track=sourceDrumTracks[lane-1]
            val adjusted=source-beatOffset
            val hit=cursors[lane].at(track,(adjusted+.5)/rate) ?: return -1
            lanes[lane].level=hit.level
            return adjusted-(hit.time*rate).roundToInt()
        }
        if(frame<0) return -1
        val beats = if (settings.beat.mode == FollowMode.GRID) settings.guide?.beats else null
        val barPhase = if (beats != null) (settings.guide?.downbeatIndex ?: 0)*4 else 0
        return lanes[lane].age(frame,raw,stepFrames,swing,settings.beat.offsetMs,rate,beats,source,barPhase)
    }
    private var current: RhythmSettings? = null
    private var stepFrames = 1.0
    private var pitch = 1.0
    private val lanes = Array(4) { Lane() }
    private val kit = RecordedKit.active
    private var drumCharacter = DrumCharacter.of(BeatPattern.STRAIGHT)
    private val sampleStep = 44100.0/rate
    private var bassStep = 1.0
    private var recordedBass = FloatArray(0)
    private var kick = FloatArray(0)
    private var snare = FloatArray(0)
    private var hat = FloatArray(0)
    private var low = 0f
    private var filterAlpha = .5f
    private var targetBass = 0f
    private var targetDrum = 0f
    private var gainBass = -1f
    private var safety = 1f
    private val release = (1-exp(-1.0/(rate*.045))).toFloat()

    // Same peak protection for solo previews, live playback and offline rendering.
    private fun protect(x: Float): Float {
        val desired = if (abs(x) > .96f) .96f / abs(x) else 1f
        safety = min(desired, safety + release*(1f-safety))
        return x*safety
    }
    private var gainDrum = -1f
    private val speed = (1-exp(-1.0/(rate*.012))).toFloat()
    private val audibleGain = .0001f
    val hasAudibleGain: Boolean get() = gainBass > audibleGain || gainDrum > audibleGain

    private inner class Lane {
        private var back = IntArray(16)
        private var levels = IntArray(16)
        private var period = 16
        private var valid = false
        var slotOfHit = 0
            private set
        var level = 0f

        fun configure(steps: List<Int>, count: Int) {
            period = count
            valid = steps.take(count).any { it > 0 }
            for (i in 0 until count) {
                levels[i] = steps[i]
                back[i] = (0 until count).firstOrNull { steps[Math.floorMod(i-it,count)] > 0 } ?: count
            }
        }

        fun age(frame: Int, rawStep: Int, stepFrames: Double, swing: Double,
                offsets: List<Int>, rate: Int, beatTimes: DoubleArray? = null,
                sourceFrame: Int = frame, barPhase: Int = 0): Int {
            if (!valid) return -1
            var current = if (beatTimes == null) rawStep else rawStep+2
            repeat(if (beatTimes == null) 2 else 5) {
                val slot = Math.floorMod(current-barPhase,period)
                val event = current-back[slot]
                if (event < 0) return -1
                val accent = levels[Math.floorMod(event-barPhase,period)]
                val offset = offsets[Math.floorMod(event-barPhase,period)] * rate / 1000
                val beat = event * stepFrames + (if (event%2 == 1) swing else 0.0)
                val age = if (beatTimes == null) {
                    if (frame >= beat+offset) (frame-beat-offset).toInt() else -1
                } else {
                    val slotBeat=beat/(4*stepFrames)
                    if(slotBeat>beatTimes.lastIndex+1e-8) -1
                    else sourceFrame-sourceGridOnset(beatTimes,slotBeat,offset)
                }
                if (age >= 0) {
                    slotOfHit = Math.floorMod(event-barPhase,period)
                    level = accent/3f
                    return age
                }
                current = event-1
            }
            return -1
        }
    }

    fun configure(settings: RhythmSettings) {
        if (current == settings) return
        val previous = current
        current = settings
        val bass = settings.bass
        val drums = settings.beat
        configureSourceDrums(settings.guide.takeIf { drums.mode == FollowMode.SOURCE },drums.bus.sensitivity)
        drumCharacter = DrumCharacter.of(drums.pattern)
        bassOffset=(bass.bus.offsetMs.coerceIn(-120,120)*rate*.001).roundToInt()
        beatOffset=(drums.bus.offsetMs.coerceIn(-120,120)*rate*.001).roundToInt()
        glideAlpha=if(bass.glide<.001f) 1.0 else 1-exp(-1.0/(rate*bass.glide*.085))
        bassBus.setup(bass.bus,settings.bpm,bass.strength>0f,
            source=if (bass.mode==FollowMode.SOURCE) settings.guide?.profile(true) else null)
        beatBus.setup(drums.bus,settings.bpm,drums.strength>0f,
            source=if (drums.mode==FollowMode.SOURCE) settings.guide?.profile(false) else null)
        stepFrames = 15.0*rate/settings.bpm.coerceIn(40,240)
        lastNote=-1
        setNote(bass.note,bass)
        filterAlpha = (1-exp(-2*PI*(110+3600*bass.filter)/rate)).toFloat()
        val total = drums.repeatSteps.coerceIn(4,16)
        lanes[0].configure(bass.custom ?: rhythmSteps(bass.pattern.mask),16)
        lanes[1].configure(drums.kickSteps ?: rhythmSteps(drums.pattern.kick),total)
        lanes[2].configure(drums.snareSteps ?: rhythmSteps(drums.pattern.snare),total)
        lanes[3].configure(drums.hatSteps ?: rhythmSteps(drums.pattern.hat),total)
        if (kit == null && kick.isEmpty() && drums.strength > 0f) buildDrums()
        targetBass = bass.strength * 10f.pow(bass.gainDb.coerceIn(0f,18f)/20f)
        targetDrum = drums.strength * 10f.pow(drums.gainDb.coerceIn(0f,18f)/20f)
        if (previous == null) { gainBass = targetBass; gainDrum = targetDrum }
    }

    private fun buildDrums() {
        kick = FloatArray((rate*.39).toInt()) { i ->
            val t = i.toDouble()/rate
            (sin(2*PI*(43*t+2.1*(1-exp(-t*48))))*exp(-t*12)*min(1.0,t*1200)).toFloat()
        }
        var memory = 0f
        snare = FloatArray((rate*.24).toInt()) { i ->
            val t = i.toDouble()/rate
            val white = noise(i)
            memory += .12f*(white-memory)
            ((.75*(white-memory)+.25*sin(2*PI*185*t)*exp(-t*17))*exp(-t*25)*min(1.0,t*1800)).toFloat()
        }
        memory = 0f
        hat = FloatArray((rate*.12).toInt()) { i ->
            val t = i.toDouble()/rate
            val white = noise(i+321)
            memory += .59f*(white-memory)
            ((white-memory)*exp(-t*47)*min(1.0,t*2200)).toFloat()
        }
    }

    private fun noise(index: Int): Float {
        var code = index*1103515245+12345
        code = (code xor (code ushr 16)) * 0x119de1f3
        return ((code ushr 9)*(1f/4194304) - 1f)
    }

    private fun presetVelocity(lane: Int, beat: BeatSettings, mode: FollowMode): Float {
        val v = lanes[lane].level
        if (mode == FollowMode.SOURCE) return v
        val slot = lanes[lane].slotOfHit
        // Fine accents only for default grooves; authored pad velocities always take priority.
        return when (lane) {
            1 -> if (beat.kickSteps == null && slot % 4 != 0) v*.76f else v
            2 -> if (beat.snareSteps == null && slot % 4 != 0) v*.54f else v
            else -> if (beat.hatSteps != null || slot % 4 == 0) v else v*(if (slot % 2 == 0) .72f else .50f)
        }
    }

    fun sample(sourceFrame: Int, settings: RhythmSettings): Float {
        val frame = sourceFrame - (settings.startSeconds*rate).roundToInt()
        gainBass += speed*(targetBass-gainBass)
        gainDrum += speed*(targetDrum-gainDrum)
        if(lastFrame+1!=sourceFrame) {
            lastAge=-1;bridgeLevel=0f;low=0f;glideHz=0.0
            currentSourceBassStrike=null;currentSourceBassEnd=null
        }
        lastFrame=sourceFrame
        val time=sourceFrame.toDouble()/rate
        val guide=settings.guide
        val bm=settings.bass.mode
        val dm=settings.beat.mode
        val grid=if (bm==FollowMode.GRID || bm==FollowMode.CHORD || dm==FollowMode.GRID) gridFrame(guide,time) else -1
        val drumFrame=if(dm==FollowMode.GRID) grid else frame
        val bass = settings.bass
        val drum = settings.beat
        val raw = ((drumFrame+rate*.025)/stepFrames).toInt()
        val swing = stepFrames*max(drum.swing*.60,when (drum.pattern) {
            in swingPatterns -> .35
            BeatPattern.SHUFFLE, BeatPattern.BLUES -> .32
            BeatPattern.BOOM_BAP, BeatPattern.RNB, BeatPattern.TRIP_HOP -> .19
            else -> 0.0
        })
        var output = 0f
        if (gainBass > audibleGain) {
            val direct=bm==FollowMode.SOURCE || bm==FollowMode.KICK
            val adjusted=sourceFrame-bassOffset
            val event=if(direct && guide!=null) cursors[0].at(if(bm==FollowMode.KICK) guide.kicks else guide.tracks[0],(adjusted+.5)/rate)?.takeIf{it.level>=bass.bus.sensitivity} else null
            val local=if(bm==FollowMode.FREE) frame else grid
            val age=if(direct) {
                if(event==null) -1 else {
                    lanes[0].level=event.level
                    adjusted-(event.time*rate).roundToInt()
                }
            } else if(local<0) -1 else lanes[0].age(local,((local+rate*.025)/stepFrames).toInt(),stepFrames,swing,drum.offsetMs,rate,
                if(bm==FollowMode.FREE) null else guide?.beats,sourceFrame,
                if(bm==FollowMode.FREE) 0 else (guide?.downbeatIndex ?: 0)*4)
            val is808=bass.kind==BassKind.B808 && bass.wave==null
            val held808=is808 && bass.long808
            val normalHold=when {
                event != null && bm == FollowMode.SOURCE -> rate*event.duration*(.5+bass.length/.72*.5)
                event != null -> rate*event.duration*(.46+.75*bass.length)
                else -> stepFrames*(.16+.94*bass.length)
            }
            val defaultTail=rate*(.015+(if(held808) .58 else .19)*bass.release)
            // SOURCE automatic fitting uses the tracked end, not the 808 preset's
            // minimum hold. Taper inside the tracked window rather than past it.
            // Keep the preset envelope for manually shaped and non-SOURCE parts.
            val sourceStrike=event.takeIf { bm==FollowMode.SOURCE }
            if(currentSourceBassStrike!==sourceStrike) {
                // A live setting change applies at the next onset (or seek), so
                // neither setting can abruptly cut or restart an in-flight note.
                currentSourceBassStrike=sourceStrike
                currentSourceBassEnd=sourceStrike?.duration?.takeIf {
                    settings.matchSourceBassEnds && it.isFinite() && it>=.065
                }?.times(rate)
            }
            val sourceEnd=currentSourceBassEnd
            val tail=if(sourceEnd!=null) min(defaultTail,min(rate*.032,sourceEnd*.35)) else defaultTail
            val hold=if(sourceEnd!=null) sourceEnd-tail
                else if(held808) max(normalHold,rate*(.15+.56*bass.length)) else normalHold
            val chord=if(bm==FollowMode.CHORD && guide!=null) cursors[4].at(guide.roots,time) else null
            if (age >= 0 && age < hold+tail && (bm!=FollowMode.CHORD || chord!=null)) {
                setNote(event?.note?.takeIf{it>0} ?: chord?.note ?: bass.note,bass)
                val seconds = age.toDouble()/rate
                val cycles=if(event!=null && event.note>0) event.cycles(seconds) else pitch*seconds
                val recordedPosition=if(event!=null && event.note>0) cycles*44100/bassRootHz else age*bassStep
                val retrigger=age!=lastAge+1 || age==0
                val linked=held808 && lastAge>=0 && glideHz>0 && bass.glide>.001f
                if(retrigger && lastAge>=0){bridge=low;bridgeLevel=1f}
                if(is808){
                    val hz=if(retrigger || lastAge<0) pitch else ((cycles-priorCycles)*rate).coerceIn(25.0,1100.0)
                    if(lastAge<0 || (retrigger && !linked)) {glidePhase=cycles;glideHz=hz}
                    else {glideHz+=glideAlpha*(hz-glideHz);glidePhase+=glideHz/rate}
                    priorCycles=cycles
                }
                lastAge=age
                val phase=2*PI*(if(is808) glidePhase+.44*bass.punch*(1-exp(-seconds*125)) else cycles)
                val tone = when (bass.wave) {
                    ExternalCarrier.SINE -> sin(phase)
                    ExternalCarrier.TRIANGLE -> sin(phase)-sin(phase*3)/9+sin(phase*5)/25
                    ExternalCarrier.SAW -> sin(phase)-sin(phase*2)/2+sin(phase*3)/3-sin(phase*4)/4
                    ExternalCarrier.PULSE -> sin(phase)+sin(phase*3)/3+sin(phase*5)/5
                    ExternalCarrier.ADDITIVE -> sin(phase)+.46*sin(phase*2)+.24*sin(phase*3)
                    null -> when(bass.kind) {
                        BassKind.ELECTRIC -> if (recordedBass.isEmpty()) sin(phase) else
                            1.85 * kit!!.playBass(recordedBass, recordedPosition, seconds,false,bass.sustain)
                        BassKind.B808 -> {
                            val fundamental=sin(phase)
                            val body=tanh((1.15+1.4*bass.drive)*fundamental)
                            val texture=(.14+.46*bass.drive)*(.45+bass.brightness)
                            val overtones=sin(2*phase)*.65+sin(3*phase)*.42+sin(4*phase)*.37+sin(5*phase)*.22
                            (body+texture*overtones)*(bass.sustain+(1-bass.sustain)*exp(-seconds/(.055+.75*bass.decay)))
                        }
                        BassKind.SUB -> sin(phase)
                        BassKind.SYNTH -> .68*sin(phase)+.32*sin(phase*1.006) +
                            (.5*sin(phase*2)+.31*sin(phase*3)+.16*sin(phase*5))*exp(-seconds*5)
                        BassKind.ACID -> tanh((sin(phase)+.55*sin(phase*3)+.3*sin(phase*5))*1.9)
                        BassKind.REESE -> .58*sin(phase*.991)+.58*sin(phase*1.009)+.23*sin(2*phase)
                        BassKind.ACOUSTIC -> if (recordedBass.isNotEmpty())
                            1.76 * kit!!.playBass(recordedBass, recordedPosition, seconds,true,bass.sustain)
                        else sin(phase)*exp(-seconds*2)+.48*sin(phase*2)*exp(-seconds*8)+.28*sin(phase*4)*exp(-seconds*22)
                        BassKind.SLAP -> sin(phase)+(.5*sin(phase*3)+.32*sin(phase*5))*exp(-seconds*24)
                    }
                }
                val attackTime=if(is808) .0008+.03*bass.attack*bass.attack else .001+.036*bass.attack
                val envelope = min(1.0,age/(rate*attackTime)) *
                    if (age <= hold) 1.0 else (1-(age-hold)/tail).coerceAtLeast(0.0)
                val snap = 1+.55*bass.punch*exp(-seconds*27)
                val usesRecording = bass.wave == null && recordedBass.isNotEmpty() &&
                    (bass.kind == BassKind.ELECTRIC || bass.kind == BassKind.ACOUSTIC)
                // Keep depth/harmonics usable without flattening the electric and pizzicato samples into a sine.
                val shaped = if (usesRecording)
                    tone*(.79+.24*bass.depth+.19*bass.brightness) + sin(phase*2)*bass.harmonics*.07
                else tone*(.63+.37*bass.brightness)+sin(phase)*bass.depth*.34+sin(phase*2)*bass.harmonics*.27
                val value = (shaped*envelope*snap).toFloat()
                low += filterAlpha*(value-low)
                val joined=low*(1-bridgeLevel)+bridge*bridgeLevel
                bridgeLevel=max(0f,bridgeLevel-joinStep)
                output += joined*gainBass*lanes[0].level*.255f
            } else {low=0f;lastAge=-1;bridgeLevel=0f}
        }
        val bassOut=bassBus.at(output,sourceFrame,bass.bus,targetBass>0f)
        output=0f
        if (gainDrum > audibleGain && (kit != null || kick.isNotEmpty())) {
            val k = drumAge(1,drumFrame,raw,swing,settings,sourceFrame)
            val s = drumAge(2,drumFrame,raw,swing,settings,sourceFrame)
            val h = drumAge(3,drumFrame,raw,swing,settings,sourceFrame)
            val punch = .71f+.51f*drum.punch
            if (kit != null) {
                val kv = presetVelocity(1,drum,dm)
                val sv = presetVelocity(2,drum,dm)
                val hv = presetVelocity(3,drum,dm)
                val kickHit = kit.drumSample(0,drumCharacter,kv,k*sampleStep)
                val snareHit = kit.drumSample(1,drumCharacter,sv,s*sampleStep)
                val hatHit = kit.drumSample(2,drumCharacter,hv,h*sampleStep)
                // Mild parallel drive. The shell and room decay stay dynamic at lower stick velocity.
                val kickBody=kickHit*(1.10f-.10f*abs(kickHit))
                val snareBody=snareHit*(1.13f-.13f*abs(snareHit))
                output=(kickBody*kv*drum.kick*punch*.57f +
                    snareBody*sv*drum.snare*punch*.54f +
                    hatHit*hv*drum.hat*(.54f+.74f*drum.clarity)*.36f)*gainDrum*drum.volume
            } else {
            val kOut = if (k in kick.indices) kick[k]*lanes[1].level*drum.kick*punch else 0f
            val sOut = if (s in snare.indices) snare[s]*lanes[2].level*drum.snare*punch else 0f
            val hOut = if (h in hat.indices) hat[h]*lanes[3].level*drum.hat*(.45f+drum.clarity) else 0f
            output += (kOut*.32f+sOut*.29f+hOut*.23f)*gainDrum*drum.volume
        }
        }
        val beatOut=beatBus.at(output,sourceFrame,drum.bus,targetDrum>0f)
        return protect(bassOut+beatOut)
    }
}


// The step display uses the same observed beat interval and bar phase as the GRID renderer.
internal fun displayedBeatStep(settings: RhythmSettings, guide: FollowMap?, time: Double): Int = when(settings.beat.mode) {
    FollowMode.FREE -> floor((time-settings.startSeconds)*settings.bpm/60*4).toInt()
    FollowMode.GRID -> {
        val t=guide?.beats
        if(t==null || t.size<2 || time<t[0] || time>t.last()) -1 else {
            val found=t.binarySearch(time)
            val beat=if(found>=0) found else -found-2
            val subdivision=if(found>=0) 0 else
                floor((time-t[beat])/(t[beat+1]-t[beat]).coerceAtLeast(.05)*4).toInt().coerceIn(0,3)
            Math.floorMod((beat-(guide.downbeatIndex ?: 0))*4+subdivision,
                settings.beat.repeatSteps.coerceIn(4,16))
        }
    }
    else -> -1 // SOURCE events are unquantized; a grid highlight would misrepresent them.
}
