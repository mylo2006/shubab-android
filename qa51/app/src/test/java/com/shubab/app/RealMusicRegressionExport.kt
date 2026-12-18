package com.shubab.app

import java.io.File
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in validation of the complete-mix path. No source recordings are distributed. */
class RealMusicRegressionExport {
    @Test fun renderPrivateFixture() {
        val output = File(System.getenv("SHUBAB_PRIVATE_AB_DIR") ?: "/dev/null")
        val inputFile = File(output,"in.wav")
        assumeTrue(inputFile.isFile)
        val song = inputFile.inputStream().use { WavAudio.read(it,output) {} }
        RecordedKit.prepare { File("src/main/assets",it).inputStream() }
        val music=MusicAnalysis.analyze(song,song) {}
        val guide=FollowAnalysis.read(song,music)
        assertTrue(guide.available(FollowMode.SOURCE,true))
        assertTrue(guide.available(FollowMode.SOURCE,false))
        val dry=Fx(bypass=true,wholeMixInput=true,backing=1f)
        val additions=RhythmSettings(bpm=music.bpm?.coerceIn(40,240) ?: 110,
            startSeconds=music.pulse?.beats?.firstOrNull() ?: 0.0,guide=guide,
            beat=BeatSettings(pattern=BeatPattern.HIPHOP,strength=.50f,mode=FollowMode.SOURCE),
            bass=BassSettings(kind=BassKind.ELECTRIC,strength=.50f,mode=FollowMode.SOURCE))
        val bass=OriginalRhythm.extract(song,guide,output,true)
        val drums=OriginalRhythm.extract(song,guide,output,false)
        val source=OriginalRhythmInputs(bass=bass,drums=drums)
        val settings=OriginalBoostSettings(bassOn=true,bassDb=8f,drumsOn=true,drumsDb=7f)
        val boosts=dry.copy(originalRhythm=source,originalBoost=settings)
        fun render(name:String,fx:Fx) {
            val spec=ExportSpec(ExportFormat.WAV32_FLOAT)
            val fresh=MixRender(song,null,fx,spec)
            val live=LiveDsp(song)
            val liveSamples=FloatArray(512*fresh.channels)
            var frame=0
            var peak=0f
            var sum=0.0
            var error=0f
            fresh.blocks({}) { data, count ->
                for(i in 0 until count step 512) {
                    val n=min(512,count-i)
                    live.floatBlock(frame+i,n,fx,liveSamples)
                    for(j in 0 until n*fresh.channels) {
                        val a=data[i*fresh.channels+j]
                        assertTrue(a.isFinite())
                        error=max(error,abs(liveSamples[j]-a))
                        peak=max(peak,abs(a)); sum+=a.toDouble()*a
                    }
                }
                frame+=count
            }
            assertEquals(song.frames,frame)
            assertEquals("Playback core and export must render identical PCM",0f,error,0f)
            println("AB_MODERN $name peak=$peak rms="+sqrt(sum/(frame*fresh.channels)))
            File(output,"$name.wav").outputStream().use { encodeMix(it,song,null,fx,spec) {} }
        }
        for ((name,stem) in listOf("bass-reference" to bass,"drums-reference" to drums)) {
            require(stem.frames==song.frames && stem.sampleRate==song.sampleRate)
            File(output,"$name.wav").outputStream().use {
                encodeMix(it,stem,null,dry,ExportSpec(ExportFormat.WAV32_FLOAT)) {}
            }
        }
        render("dry-new",dry)
        render("added-new",dry.copy(rhythm=additions))
        render("boost-new",boosts)
        render("boost-bass-new",boosts.copy(originalBoost=settings.copy(drumsOn=false)))
        render("boost-drums-new",boosts.copy(originalBoost=settings.copy(bassOn=false)))
        // Isolate the actual master limiter's effect; the boost bus still retains its own peak safety.
        render("boost-limiter-on-new",boosts.copy(master=boosts.master.copy(limiter=true)))
        render("both-new",boosts.copy(rhythm=additions))
        println("AB_MODERN events="+guide.tracks.joinToString(",") { it.size.toString() }+" bpm="+music.bpm)
    }
}
