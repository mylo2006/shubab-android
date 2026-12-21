package com.shubab.app

import kotlin.math.roundToInt
internal enum class HarshIntent { START, LESS, BEFORE, AFTER, SWAP, REVERT, HOLD, UNSUPPORTED, SAVE }

internal object HarshLanguage {
    private val texture=Regex("쨍|쩅|날카|쇠[소쏘]리|쇳|금속|귀[가를에]?(아프|아파|따갑|따가|찌르|찔|쏘)|쏘는|쏜다|쏴요|쏘네|찌르는|거슬[리려]|따갑|따가워|카랑카랑")
    private val high=Regex("고음|고역|높은음|고주파|하이대역")
    private val reduce=Regex("줄|낮|완화|부드럽|부드러|누르|눌러|없애|깎|덜|잡아|빼|가라앉|순화|둥글|죽여|약하|약해")
    private val reject=Regex("지마|지말|말아|말고|안해|안줄|안쨍|안날카|안아파|안거슬|안쏘|안따가|안나|안들려|않|아니|그대로|필요없|하지|싫지|놔둬|건들지|건드리지|안돼")
    private val brighten=Regex("쨍해지|쨍하[게도]|쨍한(느낌|소리)?(으로|나게)|더쨍|더날카|날카롭게|올[려리]|살려|강하|강조|키워|높여|추가|넣어|더해|만들어")
    private val other=Regex("저역|저음|베이스|드럼|박자|템포|리버브|음량|볼륨|피치|보컬만|목소리만|기타만|반주만|속도|마스터링|치찰음|[0-9]|db|bpm")
    fun read(input:String,active:Boolean):HarshIntent? {
        val q=aiCompact(input)
        val issue=texture.containsMatchIn(q)
        val target=issue || high.containsMatchIn(q)
        if((target || active || reduce.containsMatchIn(q)) && reject.containsMatchIn(q))return HarshIntent.HOLD
        if(Regex("^(아까보다|지금보다|방금보다|방금한거|이거|그거|효과를?|보정을?)?(아주|좀|조금|살짝|약간|반|절반|한번더|더)*(만)?(덜|약하게|약해지게|약하게해|줄여|절반만|반만)(해|하|하게|줄여|해줘|해봐|해주세요|줘|주세요|요|만)*$").matches(q))
            return HarshIntent.LESS
        if(active){
            when(q){
                "비교","비교청취","비교해","비교해줘","비교해서들려줘" -> return HarshIntent.SWAP
                "원본","원곡","원곡듣기","원본듣기","원곡들려줘","보정전","원본들려줘" -> return HarshIntent.BEFORE
                "보정음","보정음듣기","보정후","보정음들려줘","미리듣기","다시들려줘" -> return HarshIntent.AFTER
                "아니","제안취소","되돌려줘","원래대로","원상복구","되돌리기" -> return HarshIntent.REVERT
            }
            if(undoCount(input)==1)return HarshIntent.REVERT
            if("저장" in q)return HarshIntent.SAVE
        }
        if(!target)return null
        if(Regex("설명|뭐야|사용법|어떻게|이유|왜|뭔가요").containsMatchIn(q))return HarshIntent.UNSUPPORTED
        if(other.containsMatchIn(q))return HarshIntent.UNSUPPORTED
        if(brighten.containsMatchIn(q) && !(reduce.containsMatchIn(q) && ("덜쨍" in q || "덜날카" in q || "부드럽게" in q)))return HarshIntent.UNSUPPORTED
        if(reduce.containsMatchIn(q) || issue && Regex("쨍해|쨍하네|쨍한것같|쨍한거같|쨍한데|쨍하다|쨍함|날카로|쇳소리(가)?나|심해|거슬|따가|따갑|아파|아프|쏘|쏴|찌르|찔|쏜다").containsMatchIn(q))return HarshIntent.START
        return HarshIntent.UNSUPPORTED
    }
}

/** Immutable working snapshot and one fixed playback anchor. No writes to the project. */
internal data class HarshTrial(
    val source:AudioData, val anchor:Int, val before:Fx, val amount:Float,
    val floor:Float=before.master.deHarsh, val dry:Boolean=false
) {
    fun plan()=if(dry)before else before.copy(master=before.master.copy(deHarsh=amount))
    fun move(intent:HarshIntent)=when(intent){
        HarshIntent.LESS -> copy(amount=(floor+(amount-floor)*.5f).coerceIn(floor,amount),dry=false)
        HarshIntent.BEFORE,HarshIntent.REVERT -> copy(dry=true)
        HarshIntent.AFTER -> copy(dry=false)
        HarshIntent.SWAP -> copy(dry=!dry)
        else -> this
    }
    fun edit(fx:Fx,e:StudioEffects):AiEdit {
        val flags=e.copy(enabled=true,quality=true)
        val proposed=fx.copy(master=fx.master.copy(deHarsh=amount))
        val base=e.applyTo(fx)
        // Never awaken unrelated bypassed settings when arming the quality bus.
        require(flags.applyTo(proposed)==base.copy(master=base.master.copy(deHarsh=amount))){
            "꺼 둔 다른 효과도 함께 켜져서 이번 보정은 보류했어."
        }
        return AiEdit(proposed,flags,"완성곡 전체의 쇳소리만 줄여. 다른 설정은 그대로야.")
    }
    companion object {
        fun begin(source:AudioData,frame:Int,plan:Fx):HarshTrial {
            require(source.frames>0){"재생할 구간이 없어."}
            val start=frame.coerceIn(0,(source.frames-source.sampleRate*4).coerceAtLeast(0))
            return HarshTrial(source,start,plan,(plan.master.deHarsh+.16f).coerceAtMost(1f))
        }
    }
}


internal data class HarshReply(val message:String,val listen:HarshTrial?=null,
                               val edit:AiEdit?=null,val keep:Boolean=false)

/** One instance per loaded song. The player and project writer stay outside this state machine. */
internal class HarshConversation {
    var trial:HarshTrial?=null
    var appliedFloor:Float?=null
    fun respond(input:String, mix:AudioData?, fx:Fx, e:StudioEffects, steps:AiSteps,
                hasOtherProposal:Boolean, previewPositionSeconds:()->Double, renderPlan:()->Fx):HarshReply? {
        if(trial!=null && trial?.source!==mix){trial=null;appliedFloor=null}
        val active=trial
        val intent=HarshLanguage.read(input,active!=null) ?: return null
        fun reply(message:String)=HarshReply(message)
        if(intent==HarshIntent.HOLD || intent==HarshIntent.UNSUPPORTED){
            trial=null
            return reply(if(intent==HarshIntent.HOLD)"설정은 그대로야." else "그 요청은 아직 처리할 수 없어. 설정은 그대로야.")
        }
        if(intent==HarshIntent.SAVE)return HarshReply("아직 미리듣기야. 보정 적용 후 홈에서 따로 저장해 줘.",keep=true)
        if(mix==null)return reply("아래 + 버튼으로 완성곡을 먼저 열어 줘.")
        if(intent==HarshIntent.REVERT && active!=null){
            trial=null
            return HarshReply("미리듣기를 취소했어. 보정 전 소리야.",active.move(intent))
        }
        val applied=steps.last?.takeIf{it.after.fx==fx && it.after.switches==e && it.request=="쇳소리 줄이기"}
        if(intent==HarshIntent.LESS && active==null && (applied==null || hasOtherProposal)){
            if(input=="아까보다 약하게" && steps.last!=null && !hasOtherProposal)return null
            return reply("먼저 줄이고 싶은 소리를 말해 줘.")
        }
        val next=try{
            val current=active ?: HarshTrial.begin(mix,(previewPositionSeconds()*mix.sampleRate).roundToInt(),renderPlan())
            when {
                active==null && intent==HarshIntent.LESS -> current.copy(
                    floor=appliedFloor ?: applied!!.before.switches.applyTo(applied.before.fx).master.deHarsh,
                    amount=current.before.master.deHarsh
                ).move(intent)
                intent==HarshIntent.START -> current.copy(dry=false)
                else -> current.move(intent)
            }
        }catch(ex:IllegalArgumentException){return reply(ex.message.orEmpty())}
        if(next.amount==next.before.master.deHarsh && active==null)return reply("더 조절할 수 있는 범위가 없어.")
        val edit=try{next.edit(fx,e)}catch(ex:IllegalArgumentException){return reply(ex.message.orEmpty())}
        trial=next
        return HarshReply(when {
            next.dry -> "같은 위치에서 보정 전 소리야."
            intent==HarshIntent.LESS -> if(active?.amount==next.amount)"가장 약한 상태야." else "방금 한 보정만 약하게 했어. 미리듣기야."
            intent==HarshIntent.START -> "완성곡 전체의 쇳소리만 살짝 줄인 미리듣기야. ‘비교’로 들어 봐."
            else -> "같은 위치에서 보정한 소리야. 아직 미리듣기야."
        },next,edit.takeIf{next.amount!=next.before.master.deHarsh})
    }
}
