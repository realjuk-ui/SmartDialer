package kr.smartdialer.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.*
import kotlinx.coroutines.*
import kr.smartdialer.core.ai.SummaryPrompts
import kr.smartdialer.core.model.*

val summaryOptions = listOf("chatgpt" to "ChatGPT 계정 · 통화 요약", "nano" to "Gemini Nano 직접 호출", "nano_adapter" to "Nano 대화 요약 어댑터", "clova" to "HyperCLOVA X SEED Text Instruct 1.5B", "exaone" to "EXAONE 4.0 1.2B")
@Composable fun SummaryModelSettings(graph:AppGraph) {
    KeepAiScreenAwake(graph)
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val testState by graph.checks.state.collectAsState()
    val processing by graph.aiProcessingState.collectAsState()
    var modelStates by remember { mutableStateOf<Map<String,kr.smartdialer.localai.LocalModelState>>(emptyMap()) }
    var selected by remember { mutableStateOf(graph.summaryModel()) }
    var caps by remember { mutableStateOf<Map<String,Capability>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<String?>(null) }
    var bullets by remember { mutableIntStateOf(graph.adapterBullets()) }
    fun model(id:String)=if(id=="clova")graph.clovaModels else graph.exaoneModels
    fun task(block:suspend()->Unit) { scope.launch { busy=true; try { block() } catch(e:CancellationException){throw e} catch(_:Exception){message="요청 실패 · 모델·메모리·통화 상태를 확인하고 다시 실행하세요"} finally{busy=false} } }
    LaunchedEffect(Unit) { while(isActive) {
        caps=summaryOptions.associate { (id,_) -> id to (withTimeoutOrNull(15000) { graph.rawSummary(id)!!.capability("ko-KR") } ?: Capability(Availability.UNKNOWN,"지원 조회 시간 초과 · 다시 확인하세요")) }
        modelStates = mapOf("clova" to graph.clovaModels.snapshot(), "exaone" to graph.exaoneModels.snapshot())
        delay(2000)
    } }
    AutoAiSettings(graph)
    if(summaryOptions.none { it.first==selected }) SettingsNote("이전 Qwen 기본값은 실행하지 않습니다. 새 엔진을 테스트한 뒤 선택하세요. 기존 요약은 보존됩니다.")
    summaryOptions.forEach { (id,label) ->
        val capability=caps[id]
        val tested=graph.checks.passed(id)
        SettingsSection(label) {
            if(id=="chatgpt") ChatGptConnectionSettings(graph, busy || processing)
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                RadioButton(selected==id,enabled=!busy && capability?.ready==true && tested,onClick={graph.selectSummaryModel(id);selected=id})
                Text("기본 요약으로 선택",style=MaterialTheme.typography.bodyMedium)
            }
            Text(capability?.reason ?: "지원 상태 확인 중",modifier=Modifier.fillMaxWidth(),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(testState[id] ?: graph.checks.message(id),style=MaterialTheme.typography.bodySmall)
            OutlinedButton(enabled=!busy && !processing && capability?.ready==true,onClick={task { message=graph.checks.summary(id) }}) { Text(if(id=="chatgpt") "연결·요약 실행 테스트" else "실행 테스트 · 재테스트") }
            if(id=="nano_adapter") {
                SettingsNote("입력: 전사 전체 · 한국어 · CONVERSATION · 구간당 요약 항목 수. 내장 프롬프트는 공개 API에서 조회하지 않습니다. 긴 대화는 전체 구간을 나눠 순서대로 표시합니다.")
                Row { (1..3).forEach { count -> TextButton(enabled=!busy,onClick={bullets=count;graph.setAdapterBullets(count)}) { Text(if(bullets==count) "● "+count+"개" else count.toString()+"개") } } }
            } else TextButton(onClick={prompt=(if(id in setOf("clova","exaone"))SummaryPrompts.localConversationInstruction else SummaryPrompts.conversationInstruction)+"\n전사문:\n{{TRANSCRIPT}}"}) { Text("앱 작성 요약 프롬프트 보기") }
            if(id in setOf("nano","nano_adapter") && capability?.availability==Availability.NEEDS_DOWNLOAD) Button(enabled=!busy,onClick={task { graph.checks.invalidate(id);message=if(id=="nano")graph.nano.download{message=it} else graph.nanoAdapter.download{message=it} }}) { Text("모델 준비 · 다운로드") }
            if(id in setOf("clova","exaone")) {
                val spec=model(id).spec
                val state=modelStates[id]
                if(state?.downloading==true) {
                    LinearProgressIndicator(progress={ (state.downloaded.toFloat()/state.total.coerceAtLeast(1)).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
                    Text("${state.downloaded/1_000_000} / ${state.total/1_000_000} MB",style=MaterialTheme.typography.bodySmall)
                }
                SettingsNote(spec.license+" · Q4_K_M · "+(spec.bytes/1_000_000)+" MB · 준비 시 약 "+(spec.bytes*2/1_000_000)+" MB 여유 공간 필요")
                TextButton(onClick={context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(if(id=="clova")"https://huggingface.co/naver-hyperclovax/HyperCLOVAX-SEED-Text-Instruct-1.5B/blob/main/LICENSE" else "https://huggingface.co/LGAI-EXAONE/EXAONE-4.0-1.2B-GGUF/blob/main/LICENSE")))}) { Text("모델 출처 및 라이선스") }
                Button(enabled=!busy && state?.downloading!=true && capability!=null && capability.availability!=Availability.UNSUPPORTED && !capability.ready,onClick={confirm=id}) { Text("모델 다운로드") }
                TextButton(enabled=!busy && !processing,onClick={remove=id}) { Text("다운로드 취소 · 모델 삭제") }
            }
        }
    }
    SettingsNote("엔진별 실제 테스트를 통과해야 기본값과 녹음별 요약에서 선택할 수 있습니다. 실행 실패 시 다른 엔진으로 자동 전환하지 않습니다.")
    if(message.isNotBlank()) Text(message)
    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    prompt?.let { text -> AlertDialog(onDismissRequest={prompt=null},title={Text("통화·대화 요약 프롬프트")},text={Text(text,Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()))},confirmButton={TextButton(onClick={prompt=null}){Text("닫기")}}) }
    confirm?.let { id -> AlertDialog(onDismissRequest={confirm=null},title={Text("모델 다운로드")},text={Text(model(id).spec.license+". 원본 모델의 사용 조건을 확인하고 동의한 경우에만 진행하세요. 모바일 데이터가 사용될 수 있습니다. 고정 버전의 SHA-256을 검증합니다.")},confirmButton={TextButton(onClick={confirm=null;task { graph.checks.invalidate(id);model(id).start();WorkManager.getInstance(context).enqueueUniqueWork("summary-model-"+id,ExistingWorkPolicy.KEEP,OneTimeWorkRequestBuilder<kr.smartdialer.app.work.LocalModelWorker>().setInputData(workDataOf("model" to id)).build()) }}){Text("조건 확인 후 다운로드")}},dismissButton={TextButton(onClick={confirm=null}){Text("취소")}}) }
    remove?.let { id -> AlertDialog(onDismissRequest={remove=null},text={Text("모델과 진행 중 다운로드를 제거합니다. 녹음·전사·저장된 요약은 유지됩니다.")},confirmButton={TextButton(onClick={remove=null;task { WorkManager.getInstance(context).cancelUniqueWork("summary-model-"+id);model(id).remove();graph.checks.invalidate(id) }}){Text("삭제")}},dismissButton={TextButton(onClick={remove=null}){Text("취소")}}) }
}
