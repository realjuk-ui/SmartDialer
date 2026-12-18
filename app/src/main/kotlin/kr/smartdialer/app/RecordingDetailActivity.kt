package kr.smartdialer.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import kr.smartdialer.data.db.TranscriptEntity
import kr.smartdialer.data.db.SummaryEntity
import kr.smartdialer.data.db.TaskEntity

class RecordingDetailActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as DialerApplication).graph
        val id = intent.getStringExtra("recording") ?: run { finish(); return }
        setContent { SmartDialerTheme {
            KeepAiScreenAwake(graph)
            val scope = rememberCoroutineScope()
            val notices = remember { JobNotices(this@RecordingDetailActivity) }
            var noticeRevision by remember { mutableIntStateOf(0) }
            var showJobNotices by rememberSaveable { mutableStateOf(false) }
            var dismissedMessages by rememberSaveable { mutableStateOf(emptyList<String>()) }
            var deleting by remember { mutableStateOf(false) }
            var confirmDelete by remember { mutableStateOf(false) }
            var recording by remember { mutableStateOf<Recording?>(null) }
            var transcripts by remember { mutableStateOf<List<TranscriptEntity>>(emptyList()) }
            var summaries by remember { mutableStateOf<List<SummaryEntity>>(emptyList()) }
            var summaryTasks by remember { mutableStateOf<List<TaskEntity>>(emptyList()) }
            var jobs by remember { mutableStateOf<List<kr.smartdialer.core.model.Job>>(emptyList()) }
            var jobEngines by remember { mutableStateOf<Map<String, SpeechEngine>>(emptyMap()) }
            var summaryTranscript by remember { mutableStateOf<String?>(null) }
            var chooseEngine by remember { mutableStateOf(false) }
            var enqueueing by remember { mutableStateOf(false) }
            var engineMessage by remember { mutableStateOf("") }
            var position by remember { mutableLongStateOf(0) }
            var duration by remember { mutableLongStateOf(0) }
            var message by remember { mutableStateOf("") }
            var editing by remember { mutableStateOf<TranscriptEntity?>(null) }
            var editText by remember { mutableStateOf("") }
            fun task(block: suspend () -> Unit) { dismissedMessages = emptyList(); scope.launch { try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { message = "파일 또는 데이터 접근 실패" } } }
            LaunchedEffect(id) {
                while (isActive) {
                    try {
                        recording = withContext(Dispatchers.IO) { graph.recording(id) }
                        transcripts = withContext(Dispatchers.IO) { graph.transcripts(id) }
                        summaries = withContext(Dispatchers.IO) { graph.summaries(id) }
                        summaryTasks = withContext(Dispatchers.IO) { graph.summaryTasks(id) }
                        jobs = withContext(Dispatchers.IO) { graph.jobs(id) }
                        jobEngines = withContext(Dispatchers.IO) { jobs.mapNotNull { job -> graph.requestedSpeechEngine(job.id)?.let { job.id to it } }.toMap() }
                        position = graph.playback.position(); duration = graph.playback.duration()
                    } catch (e: CancellationException) { throw e } catch (_: Exception) { message = "데이터를 불러오지 못했습니다" }
                    delay(1000)
                }
            }
            DisposableEffect(Unit) { onDispose { graph.playback.pauseNow() } }
            Surface(Modifier.fillMaxSize()) { Column(Modifier.safeDrawingPadding().padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(recording?.originalName ?: "녹음 상세", style = MaterialTheme.typography.headlineSmall)
                TextButton(enabled = recording != null && !deleting, onClick = { confirmDelete = true }) { Text("녹음 삭제") }
                Text("채널 ${recording?.channels ?: "미확인"} · 품질 ${recording?.quality ?: "미확인"}")
                if (message.isNotBlank() && message !in dismissedMessages) Row {
                    Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { dismissedMessages = dismissedMessages + message; message = "" }) { Text("닫기") }
                }
                graph.playback.error?.takeIf { it !in dismissedMessages }?.let { error -> Row {
                    Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { dismissedMessages = dismissedMessages + error }) { Text("닫기") }
                } }
                Text("${position / 1000} / ${duration / 1000}초")
                Slider(value = position.toFloat().coerceIn(0f, duration.toFloat().coerceAtLeast(1f)), onValueChange = { graph.playback.seek(it.toLong()); position = it.toLong() }, valueRange = 0f..duration.toFloat().coerceAtLeast(1f), enabled = duration > 0)
                Row { Button(onClick = { task { val result = graph.playback.open(id); if (result is Outcome.Err) message = result.problem.reason } }) { Text("재생") }; TextButton(onClick = { task { graph.playback.pause() } }) { Text("일시정지") }; TextButton(onClick = { graph.playback.resume() }) { Text("이어듣기") } }
                Row { TextButton(onClick = { graph.playback.seek(position - 10000) }) { Text("−10초") }; TextButton(onClick = { graph.playback.seek(position + 10000) }) { Text("+10초") }; listOf(0.5f, 1f, 1.5f, 2f).forEach { rate -> TextButton(onClick = { graph.playback.speed(rate) }) { Text("${rate}×") } } }
                Row { Button(enabled = recording != null && !enqueueing, onClick = { engineMessage = ""; chooseEngine = true }) { Text(if (transcripts.isEmpty()) "전사" else "재전사") }
                    TextButton(onClick = { startActivity(Intent(this@RecordingDetailActivity, FeaturesActivity::class.java).putExtra("section", "ai")) }) { Text("AI 지원 / 모델 관리") } }
                val visibleJobs = remember(jobs, noticeRevision) { jobs.filterNot(notices::hidden) }
                if (visibleJobs.isNotEmpty()) Row {
                    TextButton(modifier = Modifier.weight(1f), onClick = { showJobNotices = !showJobNotices }) {
                        Text("작업 메시지 ${visibleJobs.size}개 · 실패 ${visibleJobs.count { it.state == JobState.FAILED }}개 · ${if (showJobNotices) "접기" else "보기"}")
                    }
                    if (visibleJobs.any(kr.smartdialer.core.ai.JobNoticePolicy::dismissible)) TextButton(onClick = {
                        notices.dismiss(visibleJobs); noticeRevision++
                    }) { Text("메시지 지우기") }
                }
                if (showJobNotices) visibleJobs.forEach { job -> Card { Column(Modifier.padding(12.dp)) {
                    Text("${job.kind} · ${jobEngines[job.id]?.let(::speechEngineLabel)?.plus(" · ").orEmpty()}${job.state} · ${job.progress}% · ${job.reason.orEmpty()}")
                    Row {
                        if (job.state in setOf(JobState.WAITING, JobState.RUNNING, JobState.INTERRUPTED)) TextButton(onClick = { task { withContext(Dispatchers.IO) { graph.api.cancelJob(job.id) } } }) { Text("취소") }
                        if (job.state in setOf(JobState.FAILED, JobState.INTERRUPTED, JobState.CANCELLED)) TextButton(onClick = { task { withContext(Dispatchers.IO) { graph.api.retryJob(job.id) } } }) { Text("재시도") }
                        if (kr.smartdialer.core.ai.JobNoticePolicy.dismissible(job)) TextButton(onClick = { notices.dismiss(listOf(job)); noticeRevision++ }) { Text("메시지 삭제") }
                    }
                } } }
                Text("요약", style = MaterialTheme.typography.titleLarge)
                if (summaries.isEmpty()) Text(if(transcripts.isEmpty()) "요약하려면 전사가 필요합니다. 필요한 녹음에서 수동 전사를 실행하세요" else "아직 생성된 요약이 없습니다")
                summaries.forEach { summary -> key(summary.id) {
                    SummaryCard(summary, summaryTasks.filter { it.summaryId == summary.id }.map {
                        SummaryPresentation.action(it.text, it.assignee, it.dueIso, it.evidenceJson)
                    })
                } }
                Text("전사 버전", style = MaterialTheme.typography.titleLarge)
                transcripts.forEach { transcript -> Card { Column(Modifier.padding(16.dp)) {
                    Text("${transcript.kind} · v${transcript.version} · ${transcript.engine}", style = MaterialTheme.typography.labelLarge)
                    ResultTimestamp(when(transcript.kind) {
                        "EDITED" -> "편집본 저장"
                        "CORRECTED" -> "보정본 생성"
                        else -> "전사 생성"
                    }, transcript.createdAtMs)
                    Text(transcript.text)
                    Row { TextButton(onClick = { editing = transcript; editText = transcript.text }) { Text("사본 편집") }; TextButton(onClick = { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, transcript.text), "전사 공유")) }) { Text("공유") } }
                    TextButton(onClick = { summaryTranscript = transcript.id }) { Text("이 버전 요약 · 엔진 선택") }
                    TextButton(onClick = { task { message = when (val result = withContext(Dispatchers.IO) { graph.api.enqueueAi(id, JobKind.CORRECT, transcript.id) }) { is Outcome.Ok -> "보정 대기열 등록됨"; is Outcome.Err -> result.problem.reason } } }) { Text("Nano 보정본 생성") }
                } } }
            } }
            if(confirmDelete) recording?.let { row -> RecordingDeleteDialog(listOf(row), deleting, onConfirm = { deleteOriginal ->
                if(!deleting) scope.launch {
                    deleting = true
                    try {
                        val report = graph.deleteRecordings(listOf(row), deleteOriginal)
                        if(row.id in report.removedIds) finish() else message = report.message()
                        confirmDelete = false
                    } catch(e: CancellationException) { throw e }
                    catch (_: Exception) { message = "삭제 처리 실패 · 파일과 목록을 다시 확인하세요"; confirmDelete = false }
                    finally { deleting = false }
                }
            }, onDismiss = { confirmDelete = false }) }
            summaryTranscript?.let { sourceId -> SummaryEnginePicker(graph,onConfirm={ model -> summaryTranscript=null;task { message=when(val result=withContext(Dispatchers.IO){graph.enqueueSummary(id,sourceId,model)}) { is Outcome.Ok -> "요약 대기열 등록됨"; is Outcome.Err -> result.problem.reason } } },onDismiss={summaryTranscript=null}) }
            if (chooseEngine) TranscriptionEnginePicker(graph.speech::capabilities, enqueueing, engineMessage,
                onConfirm = { engine ->
                    val row = recording
                    if (!enqueueing && row != null) scope.launch {
                        enqueueing = true
                        try {
                            when (val result = withContext(Dispatchers.IO) { graph.enqueueTranscription(id, row.sha256, engine) }) {
                                is Outcome.Ok -> { message = "${speechEngineLabel(engine)} 전사 대기열에 등록됨"; chooseEngine = false }
                                is Outcome.Err -> engineMessage = result.problem.reason
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { engineMessage = "전사 작업을 등록하지 못했습니다" }
                        finally { enqueueing = false }
                    }
                }, onModels = { chooseEngine = false; startActivity(Intent(this@RecordingDetailActivity, FeaturesActivity::class.java).putExtra("section", "transcription")) },
                onDismiss = { chooseEngine = false })
            editing?.let { source -> AlertDialog(onDismissRequest = { editing = null }, title = { Text("원문을 보존하고 편집본 저장") }, text = { OutlinedTextField(editText, { editText = it }, modifier = Modifier.heightIn(max = 350.dp)) }, confirmButton = { TextButton(enabled = editText.isNotBlank(), onClick = { task { withContext(Dispatchers.IO) { graph.editTranscript(source.id, editText) }; editing = null } }) { Text("새 버전 저장") } }, dismissButton = { TextButton(onClick = { editing = null }) { Text("취소") } }) }
        } }
    }
}
