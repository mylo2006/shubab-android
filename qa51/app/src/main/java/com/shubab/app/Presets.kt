package com.shubab.app

import org.json.JSONArray
import org.json.JSONObject

internal object Presets {
    fun restoreVoice(current: Fx, saved: Fx): Fx = current.copy(
        conversion=saved.conversion, wet=saved.wet, bypass=saved.bypass, character=saved.character,
        scene=saved.scene, enhancedTexture=saved.enhancedTexture, midiPitch=null, voiceLayer=saved.voiceLayer,
        voiceSlots=saved.voiceSlots,voicePrimaryEnabled=saved.voicePrimaryEnabled,
        voicePrimaryAmount=saved.voicePrimaryAmount,
    )

    fun classic(current: Fx): Fx = current.copy(
        conversion = VoiceSettings(engine = VoiceEngine.CLASSIC, wave = ExternalCarrier.SAW),
        wet = 1f, bypass = false, post = PostSettings(), master = MasterSettings(),
        vocalFilter = TrackSettings(),
    )

    fun encode(p: Fx): String = JSONObject().apply {
        put("version", 4)
        p.sourceManual?.let { put("sourceManual",JSONArray(it.filter { k -> k in SourceMatchSelection.known }.sorted())) }
        put("songSpeed",songPlaybackSpeed(p.songSpeed))
        put("songKeepPitch",p.songKeepPitch); put("songBpm",p.songBpm)
        put("scene",p.scene)
        p.voiceLayer?.let {
            put("voiceLayer", JSONObject().put("preset",it.preset).put("amount",it.amount.toDouble()))
        }
        if (p.voiceSlots.isNotEmpty()) put("voiceSlots",JSONArray().apply {
            repeat(2) { index ->
                val slot = p.voiceSlots.getOrNull(index)
                put(slot?.let {
                    JSONObject().put("preset",it.preset).put("amount",voiceLaneAmount(it.amount).toDouble())
                        .put("enabled",it.enabled).put("conversion",voice(it.conversion))
                        .put("character",character(it.character))
                } ?: JSONObject.NULL)
            }
        })
        if (!p.voicePrimaryEnabled) put("voicePrimaryEnabled",false)
        if (p.voicePrimaryAmount != 1f) put("voicePrimaryAmount",voiceLaneAmount(p.voicePrimaryAmount).toDouble())
        put("rhythm",encodeRhythm(p.rhythm))
        put("originalBoost", JSONObject().apply {
            put("bassOn",p.originalBoost.bassOn); put("bassDb",p.originalBoost.db(true).toDouble())
            put("drumsOn",p.originalBoost.drumsOn); put("drumsDb",p.originalBoost.db(false).toDouble())
        })
        put("character",character(p.character))
        put("enhancedTexture",p.enhancedTexture)
        put("levels", JSONArray(listOf(
            p.smear, p.tone, p.space, p.wet, p.vocal, p.backing, p.grain, p.synth, p.spectral,
            p.granular, p.formant, p.harmonic, p.diffusion, p.clean, p.suppression, p.resynthesis,
            p.hybrid, p.softness, p.vocoder,
        )))
        put("bypass", p.bypass)
        put("bands", p.bands)
        put("carrier", p.carrier.name)
        put("vocal", track(p.vocalFilter))
        put("backing", track(p.backingFilter))
        put("conversion",voice(p.conversion))
        put("post", JSONObject().apply {
            with(p.post) {
                put("switches",JSONArray(listOf(smearOn,chorusOn,reverbOn)))
                put("values",JSONArray(listOf(smear,chorus,reverb)))
                put("order",JSONArray(order.map { it.name }))
                put("tremoloOn",tremoloOn); put("tremolo",tremolo)
                put("delayOn",delayOn); put("delay",delay)
                put("distortionOn",distortionOn); put("distortion",distortion)
                put("flangerOn",flangerOn); put("flanger",flanger)
                put("phaserOn",phaserOn); put("phaser",phaser)
                put("glitchOn",glitchOn); put("glitch",glitch)
                put("pitchOn",pitchOn); put("pitch",pitch)
                put("granularOn",granularOn); put("granular",granular)
                put("target",target.name); put("wetMix",wet.toDouble())
                put("freezeOn",freezeOn); put("freeze",freeze)
                put("chopOn",chopOn); put("chop",chop)
                put("chopDivision",chopSteps(chopDivision)); put("chopGate",chopGate)
                put("crushOn",crushOn); put("crush",crush)
                put("crushBits",crushBits); put("crushHold",crushHold)
                put("muffle",JSONObject().apply {
                    put("enabled",muffle.enabled)
                    put("amount",muffle.amount.takeIf(Float::isFinite)?.coerceIn(0f,1f) ?: .45f)
                    put("sectionOnly",muffle.sectionOnly)
                    muffle.startSeconds?.takeIf { it.isFinite() && it>=0.0 }?.let { put("start",it) }
                    muffle.endSeconds?.takeIf { it.isFinite() && it>=0.0 }?.let { put("end",it) }
                })
                put("doubleTrack",JSONObject().apply {
                    put("enabled",doubleTrack.enabled)
                    put("amount",doubleTrack.amount.takeIf(Float::isFinite)?.coerceIn(0f,1f) ?: .45f)
                    put("sectionOnly",doubleTrack.sectionOnly)
                    doubleTrack.startSeconds?.takeIf { it.isFinite() && it>=0.0 }?.let { put("start",it) }
                    doubleTrack.endSeconds?.takeIf { it.isFinite() && it>=0.0 }?.let { put("end",it) }
                })
            }
        })
        put("master", JSONObject().apply {
            with(p.master) {
                put("qualityCurve",track(qualityCurve)); put("eq",track(eq)); put("limiter",limiter)
                qualityPresetMask?.let { put("qualityPresetMask",it); put("qualityPercent",qualityPercent) }
                if (bassQualityPercent != 100) put("bassQualityPercent",bassQualityPercent)
                if (beatQualityPercent != 100) put("beatQualityPercent",beatQualityPercent)
                put("values",JSONArray(listOf(mud,clarity,compression,width,output)))
                put("aiCeiling",aiCeiling); put("transientDb",transientDb); put("deEss",deEss); put("deHarsh",deHarsh)
            }
        })
        put("stems", JSONArray(with(p.stems) { listOf(vocalMute,backingMute,vocalSolo,backingSolo) }))
    }.toString()

    private fun track(p: TrackSettings) = JSONObject().apply {
        put("eq", JSONArray(p.eq))
        put("hp", p.highPass.toDouble())
        put("lp", p.lowPass.toDouble())
    }

    private fun character(p: VoiceCharacter) =
        JSONArray(listOf(p.color.name,p.mechanical,p.synth,p.softness,p.formant))

    private fun voice(p: VoiceSettings) = JSONObject().apply {
        with(p) {
            put("engine",engine.name); put("wave",wave.name); put("bands",bands); put("tracking",tracking)
            put("values",JSONArray(listOf(pulseMix,harmonics,brightness,attack,release,strength,fixedHz)))
            if(dictionVeil) put("dictionVeil",true)
        }
    }

    fun decode(value: String): Fx {
        val data = JSONObject(value)
        require(data.getInt("version") in 1..4)
        val levels = data.getJSONArray("levels")
        fun at(i: Int) = levels.getDouble(i).toFloat().coerceIn(0f, 1f)
        fun filter(track: JSONObject): TrackSettings {
            val eq = track.getJSONArray("eq")
            return TrackSettings(
                List(10) { eq.getDouble(it).toFloat().coerceIn(-12f, 12f) },
                track.getDouble("hp").toFloat().coerceIn(0f, 2000f),
                track.getDouble("lp").toFloat().coerceIn(0f, 20000f),
            )
        }
        val bands = data.getInt("bands")
        require(bands in listOf(8, 16, 32, 64))
        fun JSONArray.value(i: Int, min: Float = 0f, max: Float = 1f) =
            getDouble(i).toFloat().coerceIn(min,max)
        fun voice(voice: JSONObject): VoiceSettings {
            val v = voice.getJSONArray("values")
            return VoiceSettings(VoiceEngine.valueOf(voice.getString("engine")),
                ExternalCarrier.valueOf(voice.getString("wave")),v.value(0),v.value(1),v.value(2,-1f,1f),
                voice.getInt("bands").takeIf { it in listOf(8,16,32,64) } ?: 16,
                v.value(3,1f,80f),v.value(4,5f,240f),v.value(5),voice.getBoolean("tracking"),
                v.value(6,65f,400f),voice.optBoolean("dictionVeil",false))
        }
        fun character(data: JSONArray) = VoiceCharacter(VoiceColor.valueOf(data.getString(0)),
            data.value(1),data.value(2),data.value(3),data.value(4,-1f,1f))

        val conversion = data.optJSONObject("conversion")?.let(::voice) ?: VoiceSettings()
        val post = data.optJSONObject("post")?.let {
            val on = it.getJSONArray("switches")
            val v = it.getJSONArray("values")
            val order = it.optJSONArray("order")?.let { array ->
                List(array.length()) { PostStage.valueOf(array.getString(it)) }.distinct()
            }.orEmpty()
            PostSettings(on.getBoolean(0),v.value(0),on.getBoolean(1),v.value(1),on.getBoolean(2),v.value(2),
                order.takeIf { it.size==PostStage.entries.size } ?: PostStage.entries,
                it.optBoolean("tremoloOn",false),it.optDouble("tremolo",.35).toFloat().coerceIn(0f,1f),
                it.optBoolean("delayOn",false),it.optDouble("delay",.35).toFloat().coerceIn(0f,1f),
                it.optBoolean("distortionOn",false),it.optDouble("distortion",.35).toFloat().coerceIn(0f,1f),
                it.optBoolean("flangerOn",false),it.optDouble("flanger",.35).toFloat().coerceIn(0f,1f),
                it.optBoolean("phaserOn",false),it.optDouble("phaser",.35).toFloat().coerceIn(0f,1f),
                it.optBoolean("glitchOn",false),it.optDouble("glitch",.35).toFloat().coerceIn(0f,1f),
                it.optBoolean("pitchOn",false),it.optDouble("pitch",.5).toFloat().coerceIn(0f,1f),
                it.optBoolean("granularOn",false),it.optDouble("granular",.35).toFloat().coerceIn(0f,1f),
                it.optBoolean("freezeOn",false),it.optDouble("freeze",.35).toFloat().coerceIn(0f,1f),
                FxTarget.entries.find { target -> target.name == it.optString("target") } ?: FxTarget.VOCAL,
                it.optDouble("wetMix",1.0).toFloat().coerceIn(0f,1f),
                chopOn=it.optBoolean("chopOn",false),
                chop=it.optDouble("chop",.85).takeIf { n -> n.isFinite() }?.toFloat()?.coerceIn(0f,1f) ?: .85f,
                chopDivision=chopSteps(it.optInt("chopDivision",2)),
                chopGate=it.optDouble("chopGate",.55).takeIf { n -> n.isFinite() }?.toFloat()?.coerceIn(.12f,.90f) ?: .55f,
                crushOn=it.optBoolean("crushOn",false),
                crush=it.optDouble("crush",.55).takeIf { n -> n.isFinite() }?.toFloat()?.coerceIn(0f,1f) ?: .55f,
                crushBits=it.optInt("crushBits",10).coerceIn(4,16),
                crushHold=it.optInt("crushHold",4).coerceIn(1,16),
                muffle=it.optJSONObject("muffle")?.let { voiceFx ->
                    VocalMuffleSettings(
                        enabled=voiceFx.optBoolean("enabled",false),
                        amount=voiceFx.optDouble("amount",.45).takeIf(Double::isFinite)?.coerceIn(0.0,1.0)?.toFloat() ?: .45f,
                        sectionOnly=voiceFx.optBoolean("sectionOnly",false),
                        startSeconds=voiceFx.optDouble("start").takeIf { n -> n.isFinite() && n>=0.0 },
                        endSeconds=voiceFx.optDouble("end").takeIf { n -> n.isFinite() && n>=0.0 },
                    )
                } ?: VocalMuffleSettings(),
                doubleTrack=it.optJSONObject("doubleTrack")?.let { voiceFx ->
                    VocalDoubleSettings(
                        enabled=voiceFx.optBoolean("enabled",false),
                        amount=voiceFx.optDouble("amount",.45).takeIf(Double::isFinite)?.coerceIn(0.0,1.0)?.toFloat() ?: .45f,
                        sectionOnly=voiceFx.optBoolean("sectionOnly",false),
                        startSeconds=voiceFx.optDouble("start").takeIf { n -> n.isFinite() && n>=0.0 },
                        endSeconds=voiceFx.optDouble("end").takeIf { n -> n.isFinite() && n>=0.0 },
                    )
                } ?: VocalDoubleSettings())
        } ?: PostSettings()
        val master = data.optJSONObject("master")?.let {
            val v = it.getJSONArray("values")
            MasterSettings(filter(it.getJSONObject("eq")),v.value(0),v.value(1),v.value(2),
                v.value(3),it.getBoolean("limiter"),v.value(4), it.optJSONObject("qualityCurve")?.let(::filter) ?: TrackSettings(),
                transientDb=it.optDouble("transientDb",0.0).takeIf(Double::isFinite)?.toFloat()?.coerceIn(-1.5f,1.5f) ?: 0f,
                aiCeiling=it.optBoolean("aiCeiling",false),
                deEss=it.optDouble("deEss",0.0).takeIf(Double::isFinite)?.toFloat()?.coerceIn(0f,1f) ?: 0f,
                deHarsh=it.optDouble("deHarsh",0.0).takeIf(Double::isFinite)?.toFloat()?.coerceIn(0f,1f) ?: 0f,
                bassQualityPercent=it.optInt("bassQualityPercent",100).coerceIn(0,150),
                beatQualityPercent=it.optInt("beatQualityPercent",100).coerceIn(0,150)).let { master ->
                val mask = it.optInt("qualityPresetMask", -1)
                if (mask < 0) master else master.setQualityPresets(mask,it.optInt("qualityPercent",100))
            }
        } ?: MasterSettings()
        val stems = data.optJSONArray("stems")?.let {
            StemSwitches(it.getBoolean(0),it.getBoolean(1),it.getBoolean(2),it.getBoolean(3))
        } ?: StemSwitches()
        val layer = data.optJSONObject("voiceLayer")?.let { value ->
            val preset = VoiceScene.entries.find {
                it.name == value.optString("preset") && it.engine.supportsVoiceLayer()
            }
            preset?.let { VoiceLayer(it.name,value.optDouble("amount",.5).takeIf(Double::isFinite)?.toFloat()?.coerceIn(0f,1f) ?: .5f) }
        }
        val slots = data.optJSONArray("voiceSlots")?.let { array ->
            List(2) { index ->
                array.optJSONObject(index)?.let { encoded ->
                    val scene = VoiceScene.entries.find { it.name == encoded.optString("preset") }
                    scene?.let { preset ->
                        // Ignore one malformed/superseded slot without losing the rest of the project.
                        val defaults = preset.toVoiceSlot()
                        val settings = encoded.optJSONObject("conversion")?.let { json ->
                            runCatching { voice(json) }.getOrNull()?.takeIf { it.engine != VoiceEngine.LEGACY }
                        } ?: defaults.conversion
                        val tone = encoded.optJSONArray("character")?.let { json ->
                            runCatching { character(json) }.getOrNull()
                        } ?: defaults.character
                        val amount = encoded.optDouble("amount",.5).takeIf(Double::isFinite)?.toFloat() ?: .5f
                        VoiceSlot(preset.name,settings,tone,voiceLaneAmount(amount),encoded.optBoolean("enabled",true))
                    }
                }
            }
        }.orEmpty()
        return Fx(
            smear = at(0), tone = at(1), space = at(2), wet = at(3), vocal = at(4), backing = at(5),
            bypass = data.getBoolean("bypass"), grain = at(6), synth = at(7), spectral = at(8),
            granular = at(9), formant = at(10), harmonic = at(11), diffusion = at(12), clean = at(13),
            suppression = at(14), resynthesis = at(15), hybrid = at(16), softness = at(17), vocoder = at(18),
            bands = bands, carrier = Carrier.valueOf(data.getString("carrier")),
            vocalFilter = filter(data.getJSONObject("vocal")), backingFilter = filter(data.getJSONObject("backing")),
            conversion = conversion, post = post, master = master, stems = stems,
            sourceManual = data.optJSONArray("sourceManual")?.let { a ->
                (0 until a.length()).map(a::optString).filter { it in SourceMatchSelection.known }.toSet()
            },
            enhancedTexture = data.optBoolean("enhancedTexture", false),
            scene = data.optString("scene").takeIf { it.isNotEmpty() },
            voiceLayer = layer.takeIf { slots.isEmpty() },
            voiceSlots = slots,
            voicePrimaryEnabled = data.optBoolean("voicePrimaryEnabled",true),
            voicePrimaryAmount = voiceLaneAmount(data.optDouble("voicePrimaryAmount",1.0)
                .takeIf(Double::isFinite)?.toFloat() ?: 1f),
            songSpeed = songPlaybackSpeed(data.optDouble("songSpeed",1.0).toFloat()),
            songKeepPitch=data.optBoolean("songKeepPitch",true),songBpm=data.optInt("songBpm",0).takeIf { it in 20..400 },
            originalBoost = data.optJSONObject("originalBoost")?.let {
                OriginalBoostSettings(it.optBoolean("bassOn"),OriginalBoostSettings.safeDb(it.optDouble("bassDb",8.0).toFloat()),
                    it.optBoolean("drumsOn"),OriginalBoostSettings.safeDb(it.optDouble("drumsDb",7.0).toFloat()))
            } ?: OriginalBoostSettings(),
            rhythm = data.optString("rhythm").takeIf { it.isNotEmpty() }?.let(::decodeRhythm) ?: RhythmSettings(),
            character = data.optJSONArray("character")?.let(::character) ?: VoiceCharacter(),
        )
    }
}
