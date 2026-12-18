package com.shubab.app

import org.junit.Assert.*
import org.junit.Test

class AlignedStemClockTrialTest {
    private val clean=RhythmPulse(List(64){i->.03+i*.4},150,.9,4,0,false)
    private fun slipped()=clean.copy(beats=clean.beats.mapIndexed { i,t -> if(i>=30) t+.2 else t },varying=true)

    @Test fun retainsObservedStampWhenStemCorroboratesEarlyPhaseAndLaterSlip() {
        val out=AlignedStemClockTrial.resolve(slipped(),clean)!!
        assertSame(clean.beats,out.beats)
        assertEquals(150,out.bpm)
        assertNull(out.downbeatIndex)
        assertNull(out.beatsPerBar)
    }

    @Test fun doesNotChangeEarlyMismatchTempoAliasesOrSparseReferences() {
        val mix=slipped()
        assertSame(mix,AlignedStemClockTrial.resolve(mix,clean.copy(beats=clean.beats.map { it+.2 })))
        assertSame(mix,AlignedStemClockTrial.resolve(mix,clean.copy(bpm=75)))
        assertSame(mix,AlignedStemClockTrial.resolve(mix,clean.copy(beats=clean.beats.filterIndexed { i,_->i%2==0 })))
        assertSame(mix,AlignedStemClockTrial.resolve(mix,clean.copy(confidence=.5)))
    }

    @Test fun keepsExistingGridWhenBothSourcesAgreeOrNoStemWasSupplied() {
        assertSame(clean,AlignedStemClockTrial.resolve(clean,clean))
        assertSame(clean,AlignedStemClockTrial.resolve(clean,null))
        assertNull(AlignedStemClockTrial.resolve(null,clean))
    }
}
