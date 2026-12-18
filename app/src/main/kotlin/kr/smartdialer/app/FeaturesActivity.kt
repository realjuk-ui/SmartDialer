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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*

class FeaturesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as DialerApplication).graph
        val prefs = getSharedPreferences("features", MODE_PRIVATE)
        val section = intent.getStringExtra("section") ?: "shizuku"
        setContent { SmartDialerTheme {
            val scope = rememberCoroutineScope()
            var busy by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("") }
            var autoRecord by remember { mutableStateOf(prefs.getBoolean("auto_record", false)) }
            var recordingConfirm by remember { mutableStateOf(false) }
            fun task(block: suspend () -> String) { scope.launch {
                busy = true
                try { message = block() } catch (e: CancellationException) { throw e } catch (_: LinkageError) { message = "이 OS 또는 CPU에서 필요한 네이티브 라이브러리를 로드할 수 없습니다" } catch (_: Exception) { message = "권한·연결·입력을 확인하세요" } finally { busy = false }
            } }
            Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                DetailHeader(when (section) {
                    "shizuku", "automation" -> "자동화 설정"
                    "appearance" -> "외관 설정"
                    "record" -> "녹음 설정"
                    "call_alerts" -> "통화 알림 및 진동"
                    "ai" -> "AI 전사 및 요약"
                    "transcription" -> "음성 전사 설정"
                    "summary" -> "AI 요약 설정"
                    "ai_queue" -> "AI 작업 대기열"
                    else -> "연결과 보관"
                }, onBack = { finish() })
                Column(Modifier.weight(1f).padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (message.isNotBlank()) Card { Text(message, Modifier.padding(16.dp)) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (section in setOf("all", "shizuku", "automation")) {
                    SettingsSection("Shizuku 연결") {
                        SettingsNote("외부 Shizuku / Next에서 최초 페어링과 시작을 완료하세요.")
                        Button(enabled = !busy, onClick = { message = graph.debug.requestAccess() }) { Text("Shizuku 권한 연결") }
                    }
                    ShizukuAutomationSettings(graph)
                }
                if (section == "all" || section == "record") {
                SettingsSection("녹음 동작") {
                    SettingsToggleRow("연결된 통화 자동 녹음", "연결 시 시작하고 종료 후 저장", autoRecord) { if (it) recordingConfirm = true else { autoRecord = false; prefs.edit().putBoolean("auto_record", false).apply() } }
                    AutoRecordingTargetsSettings(graph)
                }
                SettingsSection("파일 관리") {
                    SettingsLinkRow("cloud", "녹음 파일 및 폴더 관리", "저장 위치 · 폴더 분류") { startActivity(Intent(this@FeaturesActivity, RecordingFilesActivity::class.java)) }
                    SettingsLinkRow("code", "파일이름 규칙 설정", "여러 규칙으로 혼합 파일명 자동 판별") { startActivity(Intent(this@FeaturesActivity, RecordingFilesActivity::class.java).putExtra("page", "rules")) }
                    SettingsLinkRow("record", "녹음 가져오기·정리", "파일·폴더 가져오기와 기존 녹음 정리를 한곳에서") { startActivity(Intent(this@FeaturesActivity, RecordingFilesActivity::class.java).putExtra("page", "organize")) }
                }
                RecordingAudioSettings()
                SettingsNote("기기에서 통화 캡처를 지원해야 합니다. 긴급·번호 미확인 통화는 제외합니다.")
                }
                if (section == "call_alerts") { CallAlertSettings(graph) }
                if (section == "appearance") { AppearanceSettings() }
                if (section == "ai") {
                    AutoAiSettings(graph)
                    SettingsSection("온디바이스 AI") {
                        SettingsLinkRow("record", "음성 전사 설정", "음성을 텍스트로 · 엔진과 모델 확인") { startActivity(Intent(this@FeaturesActivity, FeaturesActivity::class.java).putExtra("section", "transcription")) }
                        SettingsLinkRow("sparkle", "AI 요약 설정", "Gemini Nano · 지원 상태와 모델") { startActivity(Intent(this@FeaturesActivity, FeaturesActivity::class.java).putExtra("section", "summary")) }
                        SettingsLinkRow("grid", "AI 작업 대기열", "대기 작업 실행 및 처리 조건") { startActivity(Intent(this@FeaturesActivity, FeaturesActivity::class.java).putExtra("section", "ai_queue")) }
                    }
                }
                if (section == "transcription") {
                    SpeechModelsSettings(graph)
                }
                if (section == "summary") {
                    SummaryModelSettings(graph)
                }
                if (section == "ai_queue") {
                SettingsSection("작업 관리") {
                SettingsNote("처리 가능한 대기 작업을 실행합니다.")
                Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { task { when (val result = graph.runAi()) { is Outcome.Ok -> if (result.value) "작업 1개 처리됨" else "실행 가능한 작업 없음"; is Outcome.Err -> result.problem.reason } } }) { Text("대기 작업 실행") }
                SettingsNote("통화·발열·저전력 상태에서는 대기합니다.")
                }
                }
                if (section == "all") {
                    TextButton(onClick = { startActivity(Intent(this@FeaturesActivity, ImsSettingsActivity::class.java)) }) { Text("Pixel IMS 상세설정") }
                }
                }
            } }
            if (recordingConfirm) AlertDialog(onDismissRequest = { recordingConfirm = false }, title = { Text("통화 녹음 동의") }, text = { Text("관련 법률과 상대방 동의 요건을 확인했습니다. 이 기기의 통화 캡처 권한을 사용해 녹음을 시도합니다.") }, confirmButton = { TextButton(onClick = { autoRecord = true; prefs.edit().putBoolean("auto_record", true).apply(); recordingConfirm = false }) { Text("동의하고 활성화") } }, dismissButton = { TextButton(onClick = { recordingConfirm = false }) { Text("취소") } })
        } }
    }
}

