package kr.smartdialer.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kr.smartdialer.core.recording.RecordingBatch

class RecordingFilesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as DialerApplication).graph
        val manager = RecordingFiles(this, graph)
        setContent { SmartDialerTheme {
            val scope = rememberCoroutineScope()
            var page by rememberSaveable { mutableStateOf(when(val entry = intent.getStringExtra("page")) {
                "import", "migrate", "organize" -> "organize"
                else -> entry ?: "settings"
            }) }
            var history by rememberSaveable { mutableStateOf(emptyList<String>()) }
            var root by remember { mutableStateOf(manager.prefs.getString("root", null)) }
            var message by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var task by remember { mutableStateOf<Job?>(null) }
            val entries = remember { mutableStateListOf<RecordingFiles.Entry>() }
            var selected by remember { mutableStateOf(setOf<Int>()) }
            val results = remember { mutableStateMapOf<Int, String>() }
            var progress by remember { mutableIntStateOf(0) }
            var failures by remember { mutableStateOf<List<String>>(emptyList()) }
            var move by remember { mutableStateOf(false) }
            var confirm by remember { mutableStateOf(false) }
            var batchSize by rememberSaveable { mutableIntStateOf(100) }
            var retryOnly by remember { mutableStateOf(false) }
            var total by remember { mutableIntStateOf(0) }
            var phase by remember { mutableStateOf("") }
            fun retainSourceAccess(uri: Uri) {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                catch (_: SecurityException) { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
            fun navigate(target: String) { history = history + page; page = target; entries.clear() }
            fun back() {
                task?.cancel()
                if (history.isEmpty()) finish()
                else { page = history.last(); history = history.dropLast(1); entries.clear() }
            }
            BackHandler { back() }
            fun work(block: suspend () -> Unit) {
                if (busy) return
                busy = true
                task = scope.launch {
                    try { block() } catch (e: CancellationException) { message = "취소됨 · 완료된 파일은 유지합니다. 다시 분석해 이어서 처리할 수 있습니다"; throw e }
                    catch (e: Exception) { message = e.message ?: "파일 또는 폴더 접근 권한을 확인하세요" }
                    finally { selected = selected.filterNot { RecordingBatch.completed(results[it]) }.toSet(); busy = false }
                }
            }
            suspend fun analyze(uris: List<Uri>, migration: Boolean) {
                entries.clear(); selected = emptySet(); results.clear(); failures = emptyList(); progress = 0
                phase = "녹음 분석"; total = uris.size
                var failed = 0
                val known = if(migration) withContext(Dispatchers.IO) { graph.migrationRecordings().associateBy { it.uri } } else emptyMap()
                for(uri in uris) {
                    currentCoroutineContext().ensureActive()
                    try { entries += manager.analyze(uri, known[uri.toString()]) }
                    catch(e: CancellationException) { throw e }
                    catch(e: Exception) { failed++; failures = failures + "분석 제외 $uri · ${e.message}" }
                    progress++
                }
                selected = entries.indices.filter { migration || entries[it].existing == null }.toSet()
                message = "전체 ${uris.size}개 분석 완료 · 확인 필요 ${entries.count { it.plan.folder == null }}개 · 이미 등록 ${entries.count { it.existing != null }}개 · 분석 실패 ${failed}개"
            }
            val targetPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if(uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    check(manager.prefs.edit().putString("root", uri.toString()).commit())
                    root = uri.toString(); entries.clear(); results.clear(); selected = emptySet(); message = "새 기준 폴더를 지정했습니다. 이후 녹음부터 적용하며 기존 파일은 자동 이동하지 않습니다"
                } catch (_: Exception) { message = "선택한 폴더의 읽기·쓰기 권한을 확보하지 못했습니다" }
            } }
            val sourcePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if(uri != null) work {
                phase = "하위 폴더 전체 목록 확인"; progress = 0; total = 0
                entries.clear(); results.clear(); selected = emptySet(); failures = emptyList(); message = "전체 파일 목록을 확인하고 있습니다"
                withContext(Dispatchers.IO) { retainSourceAccess(uri); manager.prefs.edit().putString("source", uri.toString()).commit() }
                val files = manager.scan(uri) { progress = it }
                analyze(files, true)
            } }
            val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if(uris.isNotEmpty()) work {
                uris.forEach(::retainSourceAccess)
                analyze(uris, true)
            } }
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                DetailHeader(when(page) { "organize" -> "녹음 가져오기·정리"; "rules" -> "파일명 규칙"; else -> "녹음 파일 및 폴더" }, onBack = { back() })
                if(page == "settings" || page == "rules") Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if(page == "settings") {
                        SettingsBanner("녹음 기준 폴더", "등록 연락처 → 이름_전화번호 폴더\n미등록 번호 → ETC\n확인 필요 → ROOT / 원래 파일명")
                        SettingsSection("저장 위치") {
                            SettingsNote(root?.let(Uri::parse)?.lastPathSegment ?: "기준 폴더 미지정 · 신규 녹음은 앱 내부에 보관")
                            SettingsLinkRow("cloud", "새 저장 폴더 지정", "이후 녹음부터 적용", enabled = !busy) { targetPicker.launch(root?.let(Uri::parse)) }
                        }
                        SettingsSection("파일 정리") {
                            SettingsLinkRow("code", "파일이름 규칙 설정", "여러 형식 자동 판별") { navigate("rules") }
                            SettingsLinkRow("record", "녹음 가져오기·정리", "미등록 녹음 추가 · 등록된 녹음 위치 정리") { navigate("organize") }
                        }
                        SettingsNote("폴더를 바꿔도 기존 파일은 자동 이동하지 않습니다.")
                        SettingsNote("최근 원본 폴더: ${manager.prefs.getString("source", null)?.let(Uri::parse)?.lastPathSegment ?: "미지정"}")
                    } else {
                        FilenameRulesEditor(manager.prefs)
                    }
                    if(message.isNotBlank()) Text(message)
                } else {
                    LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    item {
                    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("미등록 녹음은 녹음관리에 추가하고, 등록된 녹음은 전사·요약을 유지하며 저장 위치와 파일명을 정리합니다. 대상을 선택해 먼저 분석하세요.", style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { filePicker.launch(arrayOf("audio/*")) }) { Text("파일 선택") }
                        OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { sourcePicker.launch(manager.prefs.getString("source", null)?.let(Uri::parse)) }) { Text("원본 폴더 선택") }
                        OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { work { val recordings = withContext(Dispatchers.IO) { graph.migrationRecordings() }; analyze(recordings.map { Uri.parse(it.uri) }, true) } }) { Text("앱 녹음 분석") }
                        if(root == null) TextButton(onClick = { targetPicker.launch(null) }) { Text("저장 기준 폴더 지정 필요") }
                        Row { Checkbox(move, { move = it }, enabled = !busy); Text("이동 모드 · 등록 확인 후 원본 삭제") }
                        Text("기본은 복사입니다. 이동 모드를 켜면 복사·등록 확인 후 원본을 삭제합니다. 확인 필요 파일은 원래 이름을 유지합니다.", style = MaterialTheme.typography.bodyMedium)
                        SettingsNote("현재 주소록을 다시 확인합니다. 녹음 후 번호를 연락처에 추가했다면 앱 녹음 분석으로 이름_번호 폴더에 다시 정리할 수 있습니다. 이름만 있는 파일은 정확한 이름과 단일 번호가 확인될 때만 분류합니다.")
                        if(message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
                        if(busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("$phase · $progress${if(total > 0) " / $total" else ""}개", style = MaterialTheme.typography.bodyMedium); TextButton(onClick = { task?.cancel() }) { Text("취소") } }
                        if(entries.isNotEmpty()) {
                        Row {
                            TextButton(enabled = !busy, onClick = { selected = entries.indices.filterNot { RecordingBatch.completed(results[it]) }.toSet() }) { Text("전체 선택") }
                            TextButton(enabled = !busy, onClick = { selected = emptySet() }) { Text("선택 해제") }
                        }
                        Text("한 번에 처리할 개수", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RecordingBatch.sizes.forEach { size -> FilterChip(selected = batchSize == size, enabled = !busy,
                                onClick = { batchSize = size }, label = { Text("${size}개") }) }
                        }
                        val pending = selected.count { !results.containsKey(it) }
                        val retry = selected.count { results.containsKey(it) && !RecordingBatch.completed(results[it]) }
                        Text("전체 ${entries.size}개 · 미처리 선택 ${pending}개 · 미완료 선택 ${retry}개", style = MaterialTheme.typography.bodyMedium)
                        Button(modifier = Modifier.fillMaxWidth(), enabled = !busy && pending > 0 && root != null,
                            onClick = { retryOnly = false; confirm = true }) { Text("다음 ${minOf(batchSize, pending)}개 처리") }
                        if(retry > 0) OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && root != null,
                            onClick = { retryOnly = true; confirm = true }) { Text("미완료 ${minOf(batchSize, retry)}개 재시도") }
                        SettingsNote("완료 항목은 다음 묶음에서 제외합니다. 이 화면을 나가면 다시 분석해야 하지만 완료된 파일과 앱 등록은 유지됩니다.")
                        }
                    }
                    }
                        itemsIndexed(failures) { _, failure -> Text(failure, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp)) }
                        itemsIndexed(entries) { index, entry ->
                        OutlinedCard(Modifier.fillMaxWidth().padding(vertical = 5.dp)) { Row(Modifier.padding(10.dp)) {
                            Checkbox(index in selected && !RecordingBatch.completed(results[index]), { selected = if(it) selected + index else selected - index }, enabled = !busy && !RecordingBatch.completed(results[index]))
                            Column(Modifier.weight(1f)) {
                                Text(entry.preview.asset.originalName, style = MaterialTheme.typography.titleSmall)
                                Text("번호 ${entry.preview.hints.number ?: "미확인"} · ${entry.preview.hints.callTimeMs?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) } ?: "일시 미확인"}", style = MaterialTheme.typography.bodySmall)
                                Text("→ ${entry.plan.folder ?: "ROOT"}/${entry.plan.filename}", style = MaterialTheme.typography.bodySmall)
                                Text(results[index] ?: (entry.plan.reason + if(entry.existing != null) " · 이미 등록됨" else ""), style = MaterialTheme.typography.bodySmall)
                            }
                        } }
                    } }
                }
            } }
            val currentBatch = if(confirm) RecordingBatch.next(selected, results, batchSize, retryOnly) else emptyList()
            if(confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("이번 ${currentBatch.size}개를 처리할까요?") }, text = { Text("${graph.processingDescription()}. 전체 목록 중 이번 ${currentBatch.size}개 파일을 미리보기 경로로 ${if(move) "이동합니다. 복사 검증과 등록 후 원본을 삭제합니다" else "복사합니다. 원본은 유지합니다"}. 나머지는 다음 묶음에서 처리합니다.") }, confirmButton = { TextButton(onClick = {
                confirm = false
                val batch = currentBatch; val migration = true; val moveOriginal = move
                work {
                    progress = 0; total = batch.size; phase = if(moveOriginal) "이동·등록" else "복사·등록"
                    for(index in batch) {
                        currentCoroutineContext().ensureActive()
                        val result = try { manager.execute(entries[index], migration, moveOriginal) } catch(e: CancellationException) { throw e } catch(e: Exception) { "실패 · ${e.message}" }
                        results[index] = result; progress++
                        if(result.startsWith("중단")) break
                    }
                    message = "이번 ${progress}개 처리 종료 · 나머지는 다음 묶음으로 진행하세요. 미완료 항목은 별도로 재시도할 수 있습니다"
                }
            }) { Text(if(move) "이동 실행" else "복사 및 등록") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("취소") } })
        } }
    }
}
