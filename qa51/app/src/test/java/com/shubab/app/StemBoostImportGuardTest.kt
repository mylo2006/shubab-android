package com.shubab.app

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random
import kotlinx.coroutines.CancellationException

class StemBoostImportGuardTest {
    private val rate=16000
    private fun audio(pcm:FloatArray)=AudioData(arrayOf(pcm),rate)
    private val stem=FloatArray(rate*16).also { a->
        val rng=Random(23)
        for (i in a.indices) {
            val step=(i/rate.toDouble()*3.15)
            a[i]=(rng.nextFloat()-.5f)*exp(-(step-floor(step))*12).toFloat()
        }
    }
    private val mix=audio(FloatArray(stem.size){i->.47f*stem[i]+.08f*sin(i*.063).toFloat()})

    @Test fun shiftedEvenWithSameLengthDoesNotEnterOriginalBoost() {
        for (shift in listOf(-3280,880)) {
            val shifted=audio(FloatArray(stem.size){i->stem.getOrElse(i-shift){0f}})
            assertEquals(mix.frames,shifted.frames)
            val reason=runCatching { StemBoostImportGuard.check(mix,shifted) }.exceptionOrNull()
            assertTrue(reason is IllegalArgumentException)
            assertTrue(reason?.message.orEmpty().contains("타이밍"))
        }
    }

    @Test fun matchingAndAmbiguousSourcesDoNotChangeTheManualImportContract() {
        StemBoostImportGuard.check(mix,audio(stem))
        StemBoostImportGuard.check(mix,audio(FloatArray(stem.size)))
        // Existing .11 s length tolerance is unchanged even when clock evidence is inconclusive.
        StemBoostImportGuard.check(mix,audio(stem.copyOf(stem.size-1280)))
        val wrongLength=runCatching {
            StemBoostImportGuard.check(mix,audio(stem.copyOf(stem.size-1761)))
        }.exceptionOrNull()
        assertTrue(wrongLength is IllegalArgumentException)
        assertTrue(wrongLength?.message.orEmpty().contains("길이"))
    }

    @Test fun changingTracksCanCancelValidationBeforeTheStemIsPublished() {
        val reason=runCatching {
            StemBoostImportGuard.check(mix,audio(stem)) { throw CancellationException("source moved") }
        }.exceptionOrNull()
        assertTrue(reason is CancellationException)
    }
    @Test fun followReferenceRejectsMeasuredOffsetWithoutRejectingShorterOrEditedGuide() {
        val shifted=audio(FloatArray(stem.size){i->stem.getOrElse(i-880){0f}})
        val error=runCatching { FollowReferenceImportGuard.check(mix,shifted) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("타이밍"))
        FollowReferenceImportGuard.check(mix,audio(stem))
        FollowReferenceImportGuard.check(mix,audio(stem.copyOf(rate*12)))
        FollowReferenceImportGuard.check(mix,audio(FloatArray(stem.size){i->.2f*sin(i*.14).toFloat()}))
    }
}
