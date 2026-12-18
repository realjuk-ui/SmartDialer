package kr.smartdialer.app

import android.content.Context
import android.os.Build
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kr.smartdialer.core.ai.AiPolicy
import kr.smartdialer.core.model.*
import java.io.File

/** Real synthetic inference checks, separate from capability and download status. */
class AiEngineChecks(private val context: Context, private val graph: AppGraph) {
    private val prefs = context.getSharedPreferences("ai_engine_checks_v2", 0)
    private val signature = Build.FINGERPRINT + ";conversation-v2;sample-v1"
    private val results = MutableStateFlow<Map<String,String>>(emptyMap())
    val state = results.asStateFlow()
    private fun signature(id:String)=signature+when(id) {
        "clova", "exaone" -> ";local-summary-v4"
        "chatgpt" -> ";chatgpt-v1;"+graph.chatGpt.configurationId()
        else -> ""
    }
    fun passed(id: String) = prefs.getString("pass.$id",null) == signature(id)
    fun message(id: String) = results.value[id] ?: if(passed(id)) "실행 테스트 통과" else prefs.getString("message.$id",null) ?: "실행 테스트 필요"
    fun invalidate(id: String) { prefs.edit().remove("pass.$id").apply(); results.value = results.value - id }
    private fun save(id: String, value: String, success: Boolean) {
        prefs.edit().putString("message.$id",value).apply()
        if(success) prefs.edit().putString("pass.$id",signature(id)).apply() else prefs.edit().remove("pass.$id").apply()
        results.value = results.value + (id to value)
    }
    suspend fun speech(engine: SpeechEngine): String = graph.withEngineTest {
        val id = engine.name
        invalidate(id); save(id,"테스트 중 · 고정 한국어 샘플 전사",false)
        try {
            val cap = withTimeout(20000) { graph.rawSpeech.capabilities().firstOrNull { it.engine == engine }?.capability }
            if(cap?.ready != true) return@withEngineTest cap?.reason.orEmpty().also { save(id,it,false) }
            val file = File(context.cacheDir,"engine-check-ko.wav")
            try {
                withContext(Dispatchers.IO) { context.assets.open("engine-check-ko.wav").use { input -> file.outputStream().use { input.copyTo(it) } } }
                val asset = AudioAsset(android.net.Uri.fromFile(file).toString(),file.name,"synthetic",file.length(),"audio/wav",null)
                val result = withTimeout(180000) { graph.rawSpeech.transcribe(asset,"ko-KR",engine) }
                val text = (result as? Outcome.Ok)?.value
                val content = text?.segments?.joinToString(" ") { it.text }.orEmpty()
                val matches = listOf("내일","오후","전화","약속","확인").count { content.contains(it) }
                val ok = text != null && text.engine == engine && AiPolicy.validTranscript(text) && matches >= 2
                val message = if(ok) "실행 테스트 통과 · 한국어 샘플 인식 확인" else (result as? Outcome.Err)?.problem?.reason ?: "샘플 전사 내용 확인 실패 · 재테스트하세요"
                save(id,message,ok); message
            } finally { file.delete() }
        } catch(e: TimeoutCancellationException) { "시간 초과 · 일시 오류, 재테스트하세요".also { save(id,it,false) } }
        catch(e: CancellationException) { save(id,"테스트 중단 · 다시 실행하세요",false); throw e }
        catch(_: Exception) { "실행 오류 · 모델·서비스 상태 확인 후 재테스트하세요".also { save(id,it,false) } }
    }
    suspend fun summary(id: String): String = graph.withEngineTest {
        invalidate(id); save(id,"테스트 중 · 고정 대화문 요약",false)
        try {
            val cap = withTimeout(20000) { graph.rawSummary(id)?.capability("ko-KR") }
            if(cap?.ready != true) return@withEngineTest (cap?.reason ?: "지원하지 않는 엔진").also { save(id,it,false) }
            val result = withTimeout(300000) { graph.rawSummary(id)!!.summarize(SAMPLE) }
            val output = (result as? Outcome.Ok)?.value
            val ok = output != null && AiPolicy.validSummary(output,SAMPLE)
            val message = if(ok) "실행 테스트 통과 · 고정 대화문 요약 확인" else (result as? Outcome.Err)?.problem?.reason ?: "요약 출력 검증 실패 · 재테스트하세요"
            save(id,message,ok); message
        } catch(e: TimeoutCancellationException) { "시간 초과 · 일시 오류, 재테스트하세요".also { save(id,it,false) } }
        catch(e: CancellationException) { save(id,"테스트 중단 · 다시 실행하세요",false); throw e }
        catch(_: Exception) { "실행 실패 · 메모리·모델 확인 후 재테스트하세요".also { save(id,it,false) } }
    }
    companion object {
        val SAMPLE = TranscriptResult(SpeechEngine.MLKIT_BASIC,"synthetic-v1","ko-KR",listOf(
            TranscriptSegment(0,"내일 오후 세 시에 전화할 수 있을까요?",speaker="화자 1"),
            TranscriptSegment(1,"네, 그 시간에 가능합니다. 수리 비용은 오만 원이고 방문은 금요일입니다.",speaker="화자 2"),
            TranscriptSegment(2,"알겠습니다. 금요일 방문 전에 문자로 주소를 보내 주세요.",speaker="화자 1"),
            TranscriptSegment(3,"네, 오늘 주소를 문자로 보내겠습니다.",speaker="화자 2")))
    }
}
