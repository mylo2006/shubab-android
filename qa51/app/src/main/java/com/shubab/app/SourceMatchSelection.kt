package com.shubab.app

internal object SourceMatchSelection {
    const val tempo = "TEMPO"
    private const val homeBass = "HOME_BASS"
    private const val homeDrums = "HOME_DRUMS"
    private val homeKeys = setOf("HOME", homeBass, homeDrums)
    fun key(tab: WorkTab?): String = when(tab) {
        null -> "HOME"
        WorkTab.SPATIAL -> WorkTab.FX.name
        else -> tab.name
    }
    val known = homeKeys + setOf(key(WorkTab.FX),key(WorkTab.BASS),key(WorkTab.BEAT),tempo)
    fun homeManual(fx: Fx, bass: Boolean): Boolean =
        key(null) in fx.sourceManual.orEmpty() || (if (bass) homeBass else homeDrums) in fx.sourceManual.orEmpty()
    fun isAutomatic(fx: Fx, tab: WorkTab?): Boolean = if (tab == null)
        !(homeManual(fx,true) && homeManual(fx,false)) else key(tab) !in fx.sourceManual.orEmpty()
    fun select(fx: Fx, tab: WorkTab?, enable: Boolean): Fx {
        val saved = fx.sourceManual.orEmpty()
        return fx.copy(sourceManual=when {
            enable && tab == null -> saved-homeKeys
            enable -> saved-key(tab)
            else -> saved+key(tab)
        })
    }

    /** A different input starts without the last input's inferred values. Only explicitly manual
     * settings may carry across. [base] decides whether non-matching controls retain their values. */
    fun newInput(previous: Fx, base: Fx, defaults: Fx): Fx {
        val manual = previous.sourceManual.orEmpty()
        val r = base.rhythm
        val d = defaults.rhythm
        val a = previous.rhythm
        val bass = if (key(WorkTab.BASS) in manual) a.bass else r.bass.copy(
            mode=d.bass.mode,brightness=d.bass.brightness,punch=d.bass.punch,sustain=d.bass.sustain)
        val beat = if (key(WorkTab.BEAT) in manual) a.beat else r.beat.copy(
            mode=d.beat.mode,clarity=d.beat.clarity,punch=d.beat.punch)
        var boost = base.originalBoost
        for (lane in listOf(true,false)) {
            boost = boost.change(lane,amount=if(homeManual(previous,lane))
                previous.originalBoost.db(lane) else defaults.originalBoost.db(lane))
        }
        return base.copy(
            rhythm=r.copy(bpm=if(tempo in manual) a.bpm else d.bpm,
                startSeconds=if(tempo in manual) a.startSeconds else d.startSeconds,
                bass=bass,beat=beat,guide=null),
            post=base.post.copy(reverb=if(key(WorkTab.FX) in manual) previous.post.reverb else defaults.post.reverb),
            originalBoost=boost,sourceManual=manual,
        )
    }
    fun edits(before: Fx, after: Fx): Set<String> = buildSet {
        if (before.rhythm.bpm != after.rhythm.bpm || before.rhythm.startSeconds != after.rhythm.startSeconds) add(tempo)
        if (before.rhythm.bass != after.rhythm.bass) add(key(WorkTab.BASS))
        if (before.rhythm.beat != after.rhythm.beat) add(key(WorkTab.BEAT))
        if (before.post.reverb != after.post.reverb) add(key(WorkTab.FX))
        if (before.originalBoost.db(true)!=after.originalBoost.db(true)) add(homeBass)
        if (before.originalBoost.db(false)!=after.originalBoost.db(false)) add(homeDrums)
    }
    fun record(before:Fx, after:Fx) = after.copy(
        sourceManual=(before.sourceManual.orEmpty() + after.sourceManual.orEmpty() + edits(before,after)).intersect(known))
    // Analysis publishes recommendations separately. An OFF effect never receives an active value.
    fun fitEnabled(fx: Fx, switches: StudioEffects, tab: WorkTab?, match: SourceMatch?, available: Boolean): Fx {
        if (!switches.enabled || match == null) return fx
        return when(tab) {
            null -> fit(fx,tab,match.copy(
                bass=match.bass.takeIf { fx.originalBoost.bassOn },
                drums=match.drums.takeIf { fx.originalBoost.drumsOn }),available)
            WorkTab.BASS -> if(switches.bass) fit(fx,tab,match,available) else fx
            WorkTab.BEAT -> if(switches.beat) fit(fx,tab,match,available) else fx
            WorkTab.FX, WorkTab.SPATIAL -> if(switches.post && fx.post.reverbOn) fit(fx,tab,match,available) else fx
            else -> fx
        }
    }

    fun matchingBassEnds(fx:Fx, guide:FollowMap?, match:SourceMatch?, externalGuide:Boolean):Boolean =
        fx.rhythm.bass.mode==FollowMode.SOURCE && guide?.available(FollowMode.SOURCE,true)==true &&
            match?.bass!=null && !externalGuide && isAutomatic(fx,WorkTab.BASS)

    fun fit(fx: Fx, tab: WorkTab?, match: SourceMatch?, available: Boolean): Fx {
        if (!available || match == null || !isAutomatic(fx,tab)) return fx
        if (tab == null) return SourceAutoMatch.apply(fx,null,match.copy(
            bass=match.bass.takeUnless { homeManual(fx,true) },
            drums=match.drums.takeUnless { homeManual(fx,false) }))
        // A manual tempo also exempts a grid fallback; an actual hit/note follow still works.
        val manualTempo=tempo in fx.sourceManual.orEmpty()
        if (manualTempo && ((tab==WorkTab.BASS && match.bass==null) || (tab==WorkTab.BEAT && match.drums==null))) return fx
        return SourceAutoMatch.apply(fx,tab,match,allowTempo=!manualTempo)
    }
}
