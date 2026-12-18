package kr.smartdialer.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.smartdialer.core.calling.ContactNumberRules
import kr.smartdialer.core.library.CallHistoryRules
import kr.smartdialer.core.model.*
import java.text.DateFormat
import java.util.Date

@Composable
internal fun CallHistoryCard(call: CallEntry, calls: List<CallEntry>, messageError: String? = null,
    onDismiss: () -> Unit, onCall: (String, Boolean) -> Unit, onMessage: (String) -> Unit,
    recordingInfo: CallRecordingInfo? = null, recordingLabel: String? = null,
    onRecordingOpen: (String) -> Unit = {}) {
    var history by rememberSaveable(call.id) { mutableStateOf(false) }
    val number = call.normalizedNumber?.let(ContactNumberRules::normalize)
    val recent = remember(calls, number) { CallHistoryRules.forNumber(calls, number) }
    AlertDialog(onDismissRequest = { if (history) history = false else onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(call.displayName?.takeIf { it.isNotBlank() } ?: number ?: "번호 미확인")
                if (number != null) Text(number, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }, text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (history) {
                    item { Text("최근 통화 · ${recent.size}건", style = MaterialTheme.typography.titleSmall) }
                    items(recent, key = { it.id }) { entry ->
                        CallHistoryEntry(entry)
                        HorizontalDivider(Modifier.padding(top = 12.dp))
                    }
                } else {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            listOf("phone" to "전화", "message" to "문자", "video" to "영상통화").forEach { (icon, label) ->
                                TextButton(enabled = number != null, modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 12.dp), onClick = {
                                        number?.let {
                                            if (icon == "message") onMessage(it)
                                            else { onDismiss(); onCall(it, icon == "video") }
                                        }
                                    }) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        AppIcon(icon)
                                        Text(label)
                                    }
                                }
                            }
                        }
                    }
                    item { CallHistoryEntry(call) }
                    if (recordingLabel != null) item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("연결된 녹음 · $recordingLabel", style = MaterialTheme.typography.titleSmall)
                            recordingInfo?.entries?.forEach { entry ->
                                TextButton(onClick = { onRecordingOpen(entry.recording.id) }, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Text(entry.recording.originalName, style = MaterialTheme.typography.bodySmall)
                                        Text("${entry.presence.label} · 녹음 상세 열기", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                    if (number == null) item {
                        Text("번호를 확인할 수 없어 전화·문자·영상통화를 연결할 수 없습니다.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    item { HorizontalDivider() }
                    item {
                        OutlinedCard(enabled = recent.isNotEmpty(), onClick = { history = true }, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AppIcon("phone")
                                Column(Modifier.weight(1f)) {
                                    Text("최근 통화", style = MaterialTheme.typography.titleSmall)
                                    Text(if (number == null) "번호 미확인" else "이 번호의 통화 ${recent.size}건",
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                AppIcon("chevron")
                            }
                        }
                    }
                    item {
                        OutlinedCard(enabled = number != null, onClick = { number?.let(onMessage) }, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AppIcon("message")
                                Column(Modifier.weight(1f)) {
                                    Text("문자 대화 바로가기", style = MaterialTheme.typography.titleSmall)
                                    Text("문자 앱에서 이전 대화 확인", style = MaterialTheme.typography.bodySmall)
                                }
                                AppIcon("chevron")
                            }
                        }
                    }
                }
                messageError?.let { error -> item { Text(error, color = MaterialTheme.colorScheme.error) } }
            }
        }, confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
        dismissButton = { if (history) TextButton(onClick = { history = false }) { Text("카드로 돌아가기") } })
}

@Composable
private fun CallHistoryEntry(call: CallEntry) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val direction = when (call.direction) {
            Direction.INCOMING -> "수신"
            Direction.OUTGOING -> "발신"
            Direction.MISSED -> "부재중"
            Direction.UNKNOWN -> "통화"
        }
        val media = when (call.media) { MediaKind.VIDEO -> "영상통화"; MediaKind.VOICE -> "음성통화"; else -> "통화" }
        Text("$direction · $media", style = MaterialTheme.typography.titleSmall,
            color = if (call.direction == Direction.MISSED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Text(call.startedAtMs?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) }
            ?: "시간 미확인", style = MaterialTheme.typography.bodyMedium)
        call.durationMs?.let { duration ->
            val seconds = duration.coerceAtLeast(0) / 1000
            Text("통화 시간 ${seconds / 60}분 ${seconds % 60}초", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
