#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
src=app/src/main/java/com/shubab/app
# Use the actual production interpolation function without unrelated FFT dependencies.
{ echo 'package com.shubab.app'; grep '^internal fun mix(' "$src/StudioDsp.kt"; } > "$tmp/Mix.kt"
cat > "$tmp/Check.kt" <<'KOTLIN'
package com.shubab.app
import kotlin.math.*
fun main() {
    val audio=AudioData(Array(2){ ch -> FloatArray(4800){ sin(it*.07+ch).toFloat() } },48000)
    var count=0
    for (loop in listOf(false,true)) for (offset in listOf(0.0,.013)) {
        val clip=TimelineClip(1,"test",audio,.02,if(loop) .25 else .08, gain=.7f,pan=.3f,fadeIn=.012,fadeOut=.018,loop=loop,enabled=true,sourceOffset=offset)
        check(!clip.canSplitAt(.011)); check(!clip.canSplitAt(clip.duration-.012))
        val (a,b)=clip.splitAt(.04,2)
        for(i in 0..14000) for(ch in 0..1) {
            val t=(i+.25)/48000.0
            check(abs(clip.sample(t,ch,2)-a.sample(t,ch,2)-b.sample(t,ch,2))<1e-5f)
            count++
        }
    }
    println("PASS: $count sample/channel comparisons; fade guards passed")
}
KOTLIN
kotlinc "$src/AudioData.kt" "$src/TimelineClip.kt" "$tmp/Mix.kt" "$tmp/Check.kt" -include-runtime -d "$tmp/check.jar"
java -jar "$tmp/check.jar"
