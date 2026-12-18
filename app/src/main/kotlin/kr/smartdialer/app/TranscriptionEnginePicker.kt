package kr.smartdialer.app

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.SpeechCapability
import kotlinx.coroutines.*

fun speechEngineLabel(engine: SpeechEngine) = when (engine) {
    SpeechEngine.WHISPER_SMALL -> "Whisper small"
    SpeechEngine.MLKIT_ADVANCED -> "Google Advanced"
    SpeechEngine.MLKIT_BASIC -> "Google Basic"
    SpeechEngine.GOOGLE_ON_DEVICE -> "Google 기기 내 전사"
}

@Composable fun TranscriptionEnginePicker(
    capabilities: suspend () -> List<SpeechCapability>, busy: Boolean, message: String,
    onConfirm: (SpeechEngine) -> Unit, onModels: () -> Unit, onDismiss: () -> Unit
) {
    var options by remember { mutableStateOf<List<SpeechCapability>?>(null) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try { options = withContext(Dispatchers.IO) { capabilities() } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true; options = emptyList() }
    }
    fun ready(engine: SpeechEngine) = options?.any { it.engine == engine && it.capability.ready && it.fileInput && "ko-KR" in it.languages } == true
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("음성 전사 모듈 선택") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("이번 전사에 사용할 모듈을 선택하세요. 선택한 모듈만 사용합니다.")
            if (options == null) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("전사 모듈 확인 중") }
            if (failed) Text("모듈 상태를 확인하지 못했습니다. 잠시 후 다시 시도하세요.")
            listOf(SpeechEngine.WHISPER_SMALL, SpeechEngine.MLKIT_ADVANCED, SpeechEngine.MLKIT_BASIC).forEach { engine ->
                val available = ready(engine)
                Row(Modifier.fillMaxWidth().selectable(selected == engine.name, enabled = !busy && available, role = Role.RadioButton, onClick = { selected = engine.name }).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected == engine.name, onClick = null, enabled = !busy && available)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(speechEngineLabel(engine))
                        Text(options?.firstOrNull { it.engine == engine }?.capability?.reason ?: if (options == null) "확인 중" else "지원 상태를 확인할 수 없습니다", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            TextButton(enabled = !busy, onClick = onModels) { Text("전사 모델 다운로드 · 관리") }
            if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        } },
        confirmButton = { TextButton(enabled = !busy && selected?.let { ready(SpeechEngine.valueOf(it)) } == true, onClick = { selected?.let { onConfirm(SpeechEngine.valueOf(it)) } }) { Text("선택한 모듈로 전사") } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("취소") } })
}
