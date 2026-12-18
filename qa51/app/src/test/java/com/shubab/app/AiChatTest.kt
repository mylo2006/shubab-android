package com.shubab.app
import org.junit.Test
import java.io.File
import shubab.ai.CommandModel

class AiChatTest {
    private val model=CommandModel(File("src/main/assets/model.bin").inputStream())
    @Test fun followUps(){
        val first=AiConversation.resolve("베이스가 너무 약해",null)
        val p=proposeAi(model,first,Fx(),StudioEffects(),null,true)
        val second=AiConversation.resolve("조금 더",first)
        val q=proposeAi(model,second,p.fx,p.switches,null,true)
        check(q.fx.originalBoost.bassDb==4f)
        val r=proposeAi(model,AiConversation.resolve("반대로",second),q.fx,q.switches,null,true)
        check(r.fx.originalBoost.bassDb==2f)
        check(AiConversation.resolve("좀 줄여","드럼 올려")=="드럼 줄여")
    }
    @Test fun uncertain(){
        check(runCatching{AiConversation.resolve("더",null)}.isFailure)
        check(runCatching{AiConversation.resolve("더","베이스 올려 리버브 올려")}.isFailure)
        check(AiConversation.isUndo("방금 효과 취소해"))
        check(!AiConversation.isUndo("취소하지 마"))
    }
    @Test fun tone(){
        val s=AiConversation.resolve("보컬이 반주에 묻히는 것 같아.",null)
        val p=proposeAi(model,s,Fx(),StudioEffects(),null,true)
        check(p.fx.master.clarity>0f)
        check(AiConversation.explain(s).contains("4.2"))
        check(AiConversation.resolve("반대로","리버브 10% 올려")=="리버브 줄여")
    }
    @Test fun version(){
        check(BuildConfig.VOCLIB_TRIAL && BuildConfig.VOCLIB_ENVELOPE_TRIAL)
    }
}
