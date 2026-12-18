package com.shubab.app

/** An arranged or shortened guide need not match the mix. Reject only a measured clock mismatch. */
internal object FollowReferenceImportGuard {
    fun check(source:AudioData, guide:AudioData, cancel:()->Unit={}) {
        require(StemAlignmentTrial.assess(source,guide,cancel)!=StemAlignmentTrial.Verdict.OFFSET_OR_DRIFT) {
            "기준 음원의 타이밍이 곡과 다릅니다. 시작점이 같은 파일을 선택해 주세요."
        }
    }
}
