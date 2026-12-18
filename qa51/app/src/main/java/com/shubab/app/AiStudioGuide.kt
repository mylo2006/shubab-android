package com.shubab.app

internal data class AiGuideReply(val topic:String,val text:String,val open:Boolean=false)
internal data class AiGuideState(val song:Boolean,val mix:Boolean,val voice:Boolean,val backing:Boolean,
    val original:Boolean,val fx:StudioEffects)

private val topics=linkedMapOf(
    "start" to "처음|곡열기|불러오기|음원가져",
    "play" to "재생바|구간반복|구간설정|루프|반복|파형|재생|비교|변환음",
    "voice" to "보코더|보커더|보코드|보컬변환|더블트래킹|보컬먹먹함|보컬찹|보컬크러시",
    "eq" to "이퀄라이|이퀄|eq|주파수|밴드",
    "sound" to "음질개선|음질|선명도|타격감|리미터|컴프레서|출력음량",
    "finish" to "완성곡|치찰음|쇳소리|먹먹함걷|전체최적화|좌우넓히기|배속",
    "bass" to "베이스추가|베이스따라|808|베이스|저음연주",
    "beat" to "드럼세팅|드럼설정|드럼추가|비트추가|드럼|킥|스네어|하이햇|비트",
    "mix" to "믹서|믹싱|솔로|음소거|보컬볼륨|반주볼륨",
    "fx" to "음향효과|리버브|잔향|에코|딜레이|코러스|트레몰로|플랜저|페이저|피치시프트|디스토션|글리치|스펙트럴|그래뉼러",
    "sfx" to "특수효과|효과음|삽입음",
    "library" to "라이브러리|즐겨찾기|효과음찾기|소리찾기",
    "timeline" to "타임라인|클립|효과음위치|삽입위치",
    "analysis" to "곡분석|음원분석|박자분석|bpm|템포|조성|첫박|곡키|코드표",
    "midi" to "미디|midi|악보|음표|멜로디추출",
    "split" to "스템분리|음원분리|보컬분리|반주분리|스템|분리",
    "export" to "내보내기|내보내|샘플레이트|출력포맷|합성본|mp3저장|wav저장|저장",
    "files" to "파일관리|프로젝트|작업다시열기|저장폴더|파일설정"
).mapValues{ Regex(it.value) }

private data class GuideCase(val id:String,val terms:Regex,val tip:String)
private fun g(id:String,terms:String,tip:String)=GuideCase(id,Regex(terms),tip)
private val cases=listOf(
    g("play","효과.{0,8}(안들|안먹|안나|차이없)|원곡이랑.{0,6}(같|차이없)|보정음.{0,8}안들","전체 FX와 해당 효과 스위치가 모두 켜져 있는지 확인하고 같은 구간에서 원곡과 보정음을 비교해."),
    g("analysis","bpm.{0,10}(반|두배|느|빨|안맞|안나)|박자가.{0,8}(안맞|밀)|템포.{0,8}(절반|틀려)|하프타임","실제 드럼과 비교해서 절반이나 두 배가 맞을 때만 ×2·÷2를 써. BPM 분석 보정은 재생 배속이랑 달라."),
    g("beat","드럼.{0,10}(늦|밀려|엇박|안맞|틱틱|장난감)|스네어.{0,7}날카|하이햇.{0,7}쏴","새 드럼만 먼저 들어. 전체 음량을 올리기 전에 킥·스네어·하이햇을 하나씩 확인하고, 박자가 밀리면 원곡 따라가기 결과와 비교해."),
    g("voice","(더블트래킹|보컬먹먹함|보컬찹|보컬크러시).{0,15}(후렴|구간|일부)|(?:후렴|구간|일부).{0,15}(더블트래킹|보컬먹먹함|보컬찹|보컬크러시)","보컬 스템을 열고 해당 효과에서 ‘일부 구간’을 골라 시작과 끝을 잡아. 전체에 쓰려면 ‘전체 곡’을 골라."),
    g("fx","리버브.{0,12}(뭉개|뭉게|가사|안들|잔향|말소리)|잔향.{0,8}(끊겨|흐려)","원곡의 잔향과 앱이 붙인 잔향을 따로 비교해. 가사가 흐려지면 앱 리버브를 10% 안팎으로 낮추고, 노래가 잠깐 멈추는 부분을 들어봐."),
    g("voice","보[코커][더드].{0,12}(튀|가사|음이탈|또렷|겹쳐|높은음|로봇)","보컬 스템에서 보코더 한 개만 먼저 들어. 목소리가 겹쳐 흐려지면 2·3번 비중이나 변환된 소리 비율을 낮춰 봐."),
    g("split","반주.{0,10}(목소리|보컬).{0,8}(남|들리)|분리.{0,8}(실패|멈|오류|안돼)","분리 후 반주에 작은 보컬이나 보컬 잔향이 남을 수 있어. 원곡과 분리본에서 같은 부분을 비교해."),
    g("midi","(미디|midi).{0,10}(재생|미리듣기|전부듣|안돼|안되|안나|시간|길이)","MIDI 메뉴에서 파일을 열고 상단 MIDI 재생줄을 확인해. MIDI는 음표 파일이라 일반 오디오 플레이어와는 달라."),
    g("export","저장.{0,8}(어디|안돼|안되|실패|오류|안보)|내보내.{0,8}(실패|안돼)|샘플레이트","다른 앱에서 들을 파일이면 ‘저장 → 합성본’을 확인해. 특별히 맞춰야 할 값이 없으면 샘플레이트는 ‘원본’으로 두고 저장 위치를 골라."),
    g("files","프로젝트.{0,9}(안열|복원|복구|불러)|마지막작업|작업이어","프로젝트는 원본 위치를 참조해. 원본을 옮겼다면 파일을 다시 지정해야 할 수 있어."),
    g("finish","재생속도|배속|음을유지|음높이유지","곡을 빠르게 또는 느리게 하려면 홈에서 속도를 바꿔. 음높이를 그대로 두려면 ‘음정 유지’를 켜. 새 비트만 바꾸려면 비트 BPM을 써.")
)

internal fun aiGuideIds()=topics.keys
internal fun aiGuideIndex(raw:String)=Regex("^(?:슈밥)?(?:전체)?(?:사용설명서|사용방법|설명서|매뉴얼|가이드|사용법)(?:전체|목록|보여줘|열어줘|알려줘)?$").matches(aiCompact(raw))
internal fun aiGuideReply(raw:String,s:AiGuideState):AiGuideReply?{
    val q=aiCompact(raw)
    if(Regex("열지|말고|하지|지마|지말|취소|않|삭제|덮어|전송|공유").containsMatchIn(q))return null
    val problem=cases.firstOrNull{it.terms.containsMatchIn(q)}
    val open=Regex("열어(?:줘|줄래)?$|(?:설정|세팅|화면|메뉴)보여줘$|(?:화면|메뉴)로가줘$").containsMatchIn(q)
    val ask=Regex("어디|어떻|어떡|방법|사용법|설명|뭐야|뭔데|무슨|세팅|설정|도움|추천|문제").containsMatchIn(q)
    if(!ask&&!open&&problem==null&&Regex("(?:올려|내려|줄여|높여|낮춰|맞춰|적용해|켜|꺼)(?:줘|주세요|봐)?$").containsMatchIn(q))return null
    val ranked=topics.mapNotNull{(id,re)->re.findAll(q).maxOfOrNull{it.value.length}?.let{id to it}}.sortedByDescending{it.second}
    val control=aiEffectLabel(q)
    if(problem==null&&!open&&!ask&&control==null&&!topics.values.any{it.matches(q)})return null
    if(problem==null&&ranked.size>1&&ranked[0].second==ranked[1].second)return null
    val fromControl=control?.first?.let { when {
        "울림" in it -> "fx"
        "볼륨" in it || " 음량" in it && ("반주" in it || "목소리" in it) -> "mix"
        "증폭" in it && "드럼" in it || "스네어" in it -> "beat"
        "증폭" in it && "베이스" in it -> "bass"
        it in setOf("음질 효과 강도","공간감","탁한 소리 줄이기","높은 소리 선명도","큰 소리 눌러주기","좌우로 펼치기","과한 음량 제한","출력 음량") -> "sound"
        else->"voice"
    } }
    val id=problem?.id?:ranked.firstOrNull()?.first?:fromControl?:return null
    val t=studioGuide.firstOrNull{it.id==id}?:return null
    val state=when{
        !s.song&&id !in setOf("start","files","split","library","midi")->"아직 곡이 없어. 소리를 조절하려면 곡을 먼저 열어 줘."
        id=="play"&&s.original->"지금 원곡 듣기 상태야. ‘보정음’으로 전환해야 효과가 들려."
        id=="play"&&!s.fx.enabled->"지금 전체 FX가 꺼져 있어. 전체 FX부터 켜고 개별 효과를 확인해."
        id=="eq"&&!s.fx.eq->"지금 EQ가 꺼져 있어. 조절할 대상(전체·보컬·반주)을 고르고 켜야 소리가 달라져."
        id=="voice"&&(s.mix||!s.voice)->"보컬만 바꾸려면 먼저 완성곡을 분리하거나 보컬 파일을 따로 열어 줘."
        id=="mix"&&!(s.voice&&s.backing)->"보컬·반주 볼륨을 따로 조절하려면 두 파일이 따로 열려 있어야 해."
        else->null
    }
    val text=buildString{
        append(t.title.ko)
        state?.let{append("\n"+it)}
        when{
            problem!=null->append("\n"+problem.tip)
            control!=null->append("\n"+control.first+": "+control.second)
            else->{
                append("\n"+t.purpose.ko)
                t.steps.take(2).forEachIndexed{i,l->append("\n"+(i+1)+". "+l.ko)}
            }
        }
    }
    return AiGuideReply(id,text,open)
}
