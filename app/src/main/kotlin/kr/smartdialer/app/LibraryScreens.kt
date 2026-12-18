package kr.smartdialer.app

import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kr.smartdialer.core.library.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import kr.smartdialer.core.model.*
import java.text.DateFormat
import java.util.Date

@Composable
fun LibraryScreen(graph: AppGraph, tab: Int, query: String = "", onCall: (String, Boolean) -> Unit, onDial: (String) -> Unit) {
    val sizes=LocalAppTextSizes.current
    val fonts=LocalAppFonts.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    val prefs = remember { context.getSharedPreferences("features", 0) }
    var recordingQuery by rememberSaveable { mutableStateOf("") }
    var recordingSort by remember { mutableStateOf(runCatching { RecordingSort.valueOf(prefs.getString("recording_sort", "NEWEST")!!) }.getOrDefault(RecordingSort.NEWEST)) }
    var sortMenu by remember { mutableStateOf(false) }
    var recordingCalls by remember { mutableStateOf<Map<String, CallEntry>>(emptyMap()) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, tab) {
        val observer = LifecycleEventObserver { _, event -> if(event == Lifecycle.Event.ON_RESUME) refresh++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    if (tab == 1) {
        DisposableEffect(context) {
            val resolver = context.contentResolver
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { refresh++ }
            }
            val registered = try {
                resolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
                true
            } catch (_: SecurityException) {
                false
            }
            onDispose { if (registered) resolver.unregisterContentObserver(observer) }
        }
    }
    var recordings by remember { mutableStateOf<List<Recording>>(emptyList()) }
    var calls by remember { mutableStateOf<List<CallEntry>?>(null) }
    var callHistoryLoading by remember { mutableStateOf(true) }
    var selectedCallId by rememberSaveable(tab) { mutableStateOf<String?>(null) }
    var cardMessageError by remember(selectedCallId) { mutableStateOf<String?>(null) }
    var callRecordingInfos by remember { mutableStateOf<Map<String, CallRecordingInfo>?>(null) }
    var recordingInfoFailed by remember { mutableStateOf(false) }
    val activeRecordingCallId by graph.activeRecordingCallId.collectAsState()
    fun recordingInfo(callId: String): CallRecordingInfo? = callRecordingInfos?.let { it[callId] ?: CallRecordingInfo.NONE }
    fun recordingLabel(callId: String): String = when {
        callId == activeRecordingCallId -> "녹음 중"
        recordingInfoFailed -> "녹음 확인 실패"
        else -> recordingInfo(callId)?.label ?: "녹음 확인 중"
    }
    var busy by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deleteTargets by remember { mutableStateOf<List<Recording>?>(null) }
    fun toggle(id: String) { selected = if(id in selected) selected - id else selected + id }
    LaunchedEffect(recordings) { selected = selected.intersect(recordings.map { it.id }.toSet()) }

    LaunchedEffect(tab, refresh) {
        try {
            when (tab) {
                1 -> {
                    if (calls == null) calls = graph.savedCallHistory()
                    calls = graph.refreshCallHistory()
                }
                3 -> {
                    val loaded = withContext(Dispatchers.IO) { graph.recordings() to graph.recordingCalls().associateBy { it.id } }
                    recordings = loaded.first; recordingCalls = loaded.second
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            message = "저장된 데이터를 불러오지 못했습니다"
        }
        if (tab == 1) callHistoryLoading = false
    }
    LaunchedEffect(tab, refresh) {
        if (tab == 1) {
            recordingInfoFailed = false
            callRecordingInfos = null
            try {
                graph.observeRecordings().collectLatest { rows -> callRecordingInfos = inspectCallRecordings(context, rows) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { recordingInfoFailed = true; callRecordingInfos = null }
        }
    }
    message?.let { AlertDialog(onDismissRequest = { message = null }, confirmButton = { TextButton(onClick = { message = null }) { Text("확인") } }, text = { Text(it) }) }
    calls.orEmpty().firstOrNull { it.id == selectedCallId }?.let { selectedCall ->
        CallHistoryCard(selectedCall, calls.orEmpty(), cardMessageError,
            onDismiss = { selectedCallId = null }, onCall = onCall, onMessage = { number ->
                cardMessageError = null
                try { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))) }
                catch (_: Exception) { cardMessageError = "문자 앱을 열 수 없습니다. 문자 앱 설치와 기본 앱 설정을 확인하세요." }
            }, recordingInfo = recordingInfo(selectedCall.id), recordingLabel = recordingLabel(selectedCall.id),
            onRecordingOpen = { id ->
                selectedCallId = null
                context.startActivity(Intent(context, RecordingDetailActivity::class.java).putExtra("recording", id))
            })
    }
    deleteTargets?.let { targets -> RecordingDeleteDialog(targets, busy, onConfirm = { deleteOriginal ->
        if(!busy) scope.launch {
            busy = true
            try {
                val report = graph.deleteRecordings(targets, deleteOriginal)
                selected = selected - report.removedIds
                recordings = recordings.filterNot { it.id in report.removedIds }
                message = report.message(); deleteTargets = null; refresh++
            } catch(e: CancellationException) { throw e }
            catch (_: Exception) { message = "삭제 처리 실패 · 목록과 파일 상태를 다시 확인하세요"; deleteTargets = null; refresh++ }
            finally { busy = false }
        }
    }, onDismiss = { deleteTargets = null }) }
    when (tab) {
        1 -> if (calls.isNullOrEmpty() && callHistoryLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (calls.isNullOrEmpty()) QuietEmpty("phone", "통화 기록이 없습니다", "기본 전화 지정과 통화기록 권한은 설정에서 확인하세요", Modifier.fillMaxHeight()) else LazyColumn {
            item { Text("최근 통화", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp)) }
            items(calls.orEmpty().filter { query.isBlank() || (it.displayName.orEmpty() + it.normalizedNumber.orEmpty()).contains(query, true) }, key = { it.id }) { call ->
                Surface(onClick = { call.normalizedNumber?.let(onDial) }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ContactAvatar(call.displayName ?: "#")
                        Column(Modifier.weight(1f)) {
                            Text(call.displayName ?: call.normalizedNumber ?: "미확인 연락처",fontSize=(14*sizes.historyScale).sp,lineHeight=(20*sizes.historyScale).sp,fontWeight=sizes.historyWeight,fontFamily=fonts.family(sizes.historyWeight), style = MaterialTheme.typography.titleSmall)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(call.normalizedNumber ?: "번호 미확인", modifier = Modifier.weight(1f, fill = false), fontSize=(12*sizes.historyScale).sp,lineHeight=(17*sizes.historyScale).sp,fontWeight=sizes.historyWeight,fontFamily=fonts.family(sizes.historyWeight), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if ((recordingInfo(call.id)?.presentCount ?: 0) > 0 || call.id == activeRecordingCallId) {
                                    AppIcon("record", description = if (call.id == activeRecordingCallId) "녹음 중" else "녹음 파일 있음",
                                        modifier = Modifier.size(14.dp), color = MaterialTheme.colorScheme.primary)
                                }
                                Text(when (call.direction) {
                                    Direction.INCOMING -> "수신"
                                    Direction.OUTGOING -> "발신"
                                    Direction.MISSED -> "부재중"
                                    Direction.UNKNOWN -> "구분 미확인"
                                }, fontSize = (12 * sizes.historyScale).sp, lineHeight = (17 * sizes.historyScale).sp,
                                    fontWeight = sizes.historyWeight, fontFamily = fonts.family(sizes.historyWeight), maxLines = 1,
                                    color = if (call.direction == Direction.MISSED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(call.startedAtMs?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) } ?: "시간 미확인",modifier=Modifier.widthIn(max=100.dp),maxLines=2,fontSize=(11*sizes.historyScale).sp,lineHeight=(16*sizes.historyScale).sp,fontWeight=sizes.historyWeight,fontFamily=fonts.family(sizes.historyWeight), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        IconButton(onClick = { selectedCallId = call.id }) {
                            AppIcon("info", description = "${call.displayName ?: call.normalizedNumber ?: "번호 미확인"} 통화 정보", color = MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        3 -> Column(Modifier.fillMaxSize()) {
            val visible = remember(recordings, recordingCalls, recordingQuery, recordingSort) { RecordingListRules.select(recordings, recordingCalls, recordingQuery, recordingSort) }
            OutlinedTextField(recordingQuery, { recordingQuery = it }, singleLine = true,
                label = { Text("녹음 검색") }, placeholder = { Text("파일명 · 이름 · 전화번호 · 초성") },
                leadingIcon = { AppIcon("search") }, trailingIcon = { if(recordingQuery.isNotEmpty()) IconButton(onClick = { recordingQuery = "" }) { AppIcon("delete", "녹음 검색 지우기") } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${visible.size}개 / 전체 ${recordings.size}개", style = MaterialTheme.typography.labelMedium)
                Box {
                    TextButton(onClick = { sortMenu = true }) { Text(recordingSort.label); AppIcon("chevron", "정렬 방식 변경", modifier = Modifier.size(16.dp)) }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        RecordingSort.entries.forEach { option -> DropdownMenuItem(text = { Text(option.label) }, onClick = {
                            recordingSort = option; sortMenu = false; prefs.edit().putString("recording_sort", option.name).apply()
                        }) }
                    }
                }
            }
            Row {
                TextButton(enabled = !busy, onClick = { context.startActivity(Intent(context, RecordingFilesActivity::class.java).putExtra("page", "import")) }) { Text("파일 가져오기") }
                TextButton(enabled = !busy, onClick = { managing = !managing; selected = emptySet() }) { Text(if(managing) "선택 완료" else "선택 관리") }
            }
            if(managing) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = visible.isNotEmpty() && visible.all { it.id in selected }, enabled = !busy && visible.isNotEmpty(), onCheckedChange = { checked -> selected = if(checked) selected + visible.map { it.id } else selected - visible.map { it.id }.toSet() })
                Text("표시 항목 선택 · ${selected.size}개", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                TextButton(enabled = !busy && selected.isNotEmpty(), onClick = { deleteTargets = recordings.filter { it.id in selected } }) { Text("선택 삭제") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (visible.isEmpty()) QuietEmpty("record", if(recordings.isEmpty()) "저장된 녹음이 없습니다" else "검색 결과가 없습니다", if(recordings.isEmpty()) "녹음한 통화와 가져온 파일이 여기에 표시됩니다" else "다른 검색어를 입력해 보세요", Modifier.weight(1f))
            if(visible.isNotEmpty()) LazyColumn(Modifier.weight(1f)) { items(visible, key = { it.id }) { recording ->
                OutlinedCard(onClick = { if(managing) toggle(recording.id) else context.startActivity(Intent(context, RecordingDetailActivity::class.java).putExtra("recording", recording.id)) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), shape = RoundedCornerShape(17.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxWidth().padding(17.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if(managing) Checkbox(recording.id in selected, enabled = !busy, onCheckedChange = { toggle(recording.id) })
                        Text(recording.originalName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if(!managing) TextButton(enabled = !busy, onClick = { deleteTargets = listOf(recording) }) { Text("삭제") }
                    }
                    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(RecordingListRules.time(recording, recordingCalls))), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${recording.sizeBytes / 1024} KB · ${recording.durationMs?.let { "${it / 60000}:${(it / 1000 % 60).toString().padStart(2, '0')}" } ?: "길이 미확인"} · ${recording.state}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if(!managing) TextButton(onClick = { context.startActivity(Intent(context, RecordingDetailActivity::class.java).putExtra("recording", recording.id)) }) { AppIcon("play", description = "녹음 상세"); Spacer(Modifier.width(8.dp)); Text("재생 · 전사 · 요약") }
                }
                }
            } }
        }
    }
}

