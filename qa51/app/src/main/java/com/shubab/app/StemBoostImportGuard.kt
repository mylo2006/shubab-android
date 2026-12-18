package com.shubab.app

import kotlin.math.abs

/** Rejects only a strongly evidenced shift; weak correspondence is not a proof of misalignment. */
internal object StemBoostImportGuard {
    fun check(source:AudioData, stem:AudioData, cancel:()->Unit={}) {
        require(stem.frames > 0 && abs(source.frames.toDouble()/source.sampleRate-stem.frames.toDouble()/stem.sampleRate) < .11) {
            "스템 길이가 곡과 다릅니다. 시작점과 길이가 같은 파일을 선택해 주세요."
        }
        require(StemAlignmentTrial.assess(source,stem,cancel)!=StemAlignmentTrial.Verdict.OFFSET_OR_DRIFT) {
            "스템의 소리 타이밍이 곡과 다릅니다. 시작점이 같은 파일을 선택해 주세요."
        }
    }
}
