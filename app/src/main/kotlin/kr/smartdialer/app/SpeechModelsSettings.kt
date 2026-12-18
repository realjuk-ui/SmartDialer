package kr.smartdialer.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.work.*
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.SpeechCapability
import kr.smartdialer.platform.ai.WhisperModelState
import kr.smartdialer.app.work.WhisperModelWorker

@Composable
fun SpeechModelsSettings(graph: AppGraph) {
    KeepAiScreenAwake(graph)
    val checkResults by graph.checks.state.collectAsState()
    val processing by graph.aiProcessingState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val work = remember { WorkManager.getInstance(context.applicationContext) }
    var state by remember { mutableStateOf(WhisperModelState("checking", "모델 확인 중")) }
    var google by remember { mutableStateOf<List<SpeechCapability>>(emptyList()) }
    var googleChecking by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(graph.preferredSpeechEngine()) }
    var refresh by remember { mutableIntStateOf(0) }
    fun task(block: suspend () -> Unit) { scope.launch {
        busy = true
        try { block() } catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "모델 준비 실패 · 네트워크와 저장 공간을 확인하세요" }
        finally { busy = false; refresh++ }
    } }
    LaunchedEffect(refresh) { googleChecking = true; google = withTimeoutOrNull(15000) { graph.googleSpeech.capabilities() }.orEmpty(); googleChecking = false }
    LaunchedEffect(refresh) {
        while (isActive) {
            try { state = graph.whisperModels.snapshot() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { state = WhisperModelState("error", "모델 확인 실패 · 저장 공간과 다운로드 상태를 확인하세요") }
            delay(1500)
        }
    }
    AutoAiSettings(graph)
    SettingsSection("기본 음성 전사") {
        SettingsNote("자동 전사에 사용할 모듈을 선택하세요. 다운로드는 아래 버튼을 눌렀을 때만 진행합니다.")
        listOf(SpeechEngine.WHISPER_SMALL, SpeechEngine.MLKIT_ADVANCED, SpeechEngine.MLKIT_BASIC).forEach { engine ->
            val prepared = if(engine==SpeechEngine.WHISPER_SMALL)state.ready else google.any { it.engine==engine && it.capability.ready }
            Row(Modifier.fillMaxWidth().selectable(selected == engine, enabled=!busy && prepared && graph.checks.passed(engine.name), role = Role.RadioButton, onClick = { graph.selectSpeechEngine(engine); selected = engine }), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                RadioButton(selected == engine, onClick = null, enabled=!busy && prepared && graph.checks.passed(engine.name))
                Text(speechEngineLabel(engine),modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            }
            Text(if(engine==SpeechEngine.WHISPER_SMALL)state.message else google.firstOrNull { it.engine==engine }?.capability?.reason ?: "지원 상태 확인 중",modifier=Modifier.fillMaxWidth(),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(checkResults[engine.name] ?: graph.checks.message(engine.name),style=MaterialTheme.typography.bodySmall)
            OutlinedButton(enabled=!busy && !processing && prepared,onClick={task { message=graph.checks.speech(engine) }}) { Text(speechEngineLabel(engine)+" 실행 테스트 · 재테스트") }
        }
        Text("선택됨: ${speechEngineLabel(selected)}", style = MaterialTheme.typography.bodySmall)
    }
    SettingsNote("녹음은 기기 안에서 전사합니다. 모델을 다운로드해 두면 전사할 때 인터넷이나 API 키가 필요 없습니다.")
    SettingsSection("Whisper small · 한국어 정확도 우선") {
        Text(state.message)
        SettingsNote("다국어 Q5 모델 · 약 190 MB · 준비 중 약 450 MB 여유 공간 필요. 긴 녹음은 시간이 걸리고 기기가 뜨거워질 수 있습니다.")
        SettingsNote("녹음 상세의 전사·재전사에서 사용할 모듈을 선택합니다. 선택한 모듈이 실패해도 다른 모듈로 바꾸지 않습니다. 자동 전사는 위에서 선택한 기본 모듈을 사용하며 준비되지 않았으면 다운로드 후 다시 실행하세요. 요약용 Nano와는 별개입니다.")
        if (state.downloading) {
            LinearProgressIndicator(progress = { (state.downloaded.toFloat() / state.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text("${state.downloaded / 1_000_000} / ${state.total / 1_000_000} MB")
            TextButton(enabled = !busy, onClick = { task { work.cancelUniqueWork(WhisperModelWorker.NAME); graph.checks.invalidate(SpeechEngine.WHISPER_SMALL.name); graph.whisperModels.remove(); message = "다운로드 취소됨" } }) { Text("Whisper 다운로드 취소") }
        } else if (state.ready) {
            TextButton(enabled = !busy && !processing, onClick = { remove = true }) { Text("Whisper 모델 삭제") }
        } else Button(enabled = !busy && state.phase !in setOf("unsupported", "checking"), modifier = Modifier.fillMaxWidth(), onClick = { confirm = true }) { Text("Whisper small 다운로드") }
    }
    SettingsSection("Google 전사") {
        SettingsNote("Advanced는 품질을, Basic은 속도와 기기 호환을 우선합니다. 전사할 때 준비된 모듈 중 선택할 수 있으며, 미지원은 설정만으로 활성화할 수 없습니다.")
        if (google.isEmpty()) Text(if (googleChecking) "Google 서비스 상태 확인 중" else "Google 서비스 응답이 없습니다. 지원 상태를 다시 확인해 주세요.")
        google.filter { it.engine != SpeechEngine.GOOGLE_ON_DEVICE }.forEach { item ->
            Text(if (item.engine == SpeechEngine.MLKIT_ADVANCED) "Google Advanced" else "Google Basic", style = MaterialTheme.typography.titleSmall)
            Text(item.capability.reason, style = MaterialTheme.typography.bodySmall)
            if (item.capability.availability == Availability.NEEDS_DOWNLOAD) {
                OutlinedButton(enabled = !busy, onClick = { task { graph.checks.invalidate(item.engine.name); message = graph.googleSpeech.download(item.engine) { message = it } } }) {
                    Text(if (item.engine == SpeechEngine.MLKIT_ADVANCED) "Google Advanced 다운로드" else "Google Basic 다운로드")
                }
            }
        }
        TextButton(enabled = !busy, onClick = { refresh++ }) { Text("음성 전사 지원 상태") }
    }
    if (message.isNotBlank()) Text(message)
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Whisper small을 다운로드할까요?") }, text = { Text("약 190 MB를 다운로드합니다. 모바일 데이터가 사용될 수 있습니다. 다운로드가 끝나면 파일을 검증하고 오프라인 전사에 사용합니다.") }, confirmButton = { TextButton(onClick = {
        confirm = false
        task {
            graph.checks.invalidate(SpeechEngine.WHISPER_SMALL.name)
            state = graph.whisperModels.start()
            work.enqueueUniqueWork(WhisperModelWorker.NAME, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<WhisperModelWorker>().build())
        }
    }) { Text("다운로드") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("취소") } })
    if (remove) AlertDialog(onDismissRequest = { remove = false }, text = { Text("Whisper 모델을 삭제할까요? 저장된 녹음·전사·요약은 유지됩니다.") }, confirmButton = { TextButton(onClick = { remove = false; task { graph.whisperModels.remove(); message = "Whisper 모델 삭제됨" } }) { Text("삭제") } }, dismissButton = { TextButton(onClick = { remove = false }) { Text("취소") } })
}
