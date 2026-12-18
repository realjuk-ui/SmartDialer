package kr.smartdialer.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kr.smartdialer.core.model.Recording

@Composable fun RecordingDeleteDialog(rows: List<Recording>, busy: Boolean, onConfirm: (Boolean) -> Unit, onDismiss: () -> Unit) {
    var deleteOriginal by remember(rows.map { it.id }) { mutableStateOf(true) }
    AlertDialog(onDismissRequest = { if(!busy) onDismiss() }, title = { Text("녹음 ${rows.size}개를 삭제할까요?") }, text = {
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(rows.take(4).joinToString("\n") { it.originalName } + if(rows.size > 4) "\n외 ${rows.size - 4}개" else "")
            Text("선택한 녹음의 전사·요약·작업 기록도 함께 제거됩니다. 통화 기록은 유지됩니다.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = deleteOriginal, onCheckedChange = { deleteOriginal = it }, enabled = !busy)
                Text("원본 파일도 삭제", Modifier.weight(1f))
            }
            Text(if(deleteOriginal) "가져온 외부 파일도 실제로 삭제합니다. 삭제한 파일과 전사·요약은 복구할 수 없습니다." else "원본 파일은 남기고 앱의 녹음 목록에서만 제거합니다.", style = MaterialTheme.typography.bodySmall)
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(enabled = !busy, onClick = { onConfirm(deleteOriginal) }) { Text(if(deleteOriginal) "파일과 기록 삭제" else "목록에서만 제거") } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("취소") } })
}
