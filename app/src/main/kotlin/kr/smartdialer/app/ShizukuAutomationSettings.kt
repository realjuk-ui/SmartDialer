package kr.smartdialer.app

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import kr.smartdialer.platform.shizuku.AutomationStatus

@Composable fun ShizukuAutomationSettings(graph: AppGraph) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pkg by remember { mutableStateOf(graph.automation.packageName) }
    // The key deliberately never enters savedInstanceState.
    var token by remember { mutableStateOf("") }
    var state by remember { mutableStateOf<AutomationStatus?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf(false) }
    var recover by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    fun task(block: suspend () -> String) { if (busy) return; scope.launch {
        busy = true
        try { message = block() } catch (e: CancellationException) { throw e }
        catch (e: IllegalStateException) { message = e.message ?: "자동화 설정을 확인하세요" }
        catch (e: IllegalArgumentException) { message = e.message ?: "입력값을 확인하세요" }
        catch (_: Exception) { message = "설정 저장 실패 · 패키지·인증키·통화 상태를 확인하세요" }
        finally { token = ""; busy = false; revision++ }
    } }
    LaunchedEffect(revision) { state = graph.automation.status() }
    SettingsSection("Shizuku 자동화") {
        SettingsNote("최초 한 번 관리자에서 페어링·시작 후 이 앱의 Shizuku 권한을 승인하세요. 관리자 자동화 화면의 인증키를 입력합니다.")
        OutlinedTextField(pkg, { pkg = it.trim() }, label = { Text("Shizuku 관리자 패키지") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
        TextButton(enabled = !busy, onClick = { graph.automation.detectedPackageName()?.let { pkg = it } ?: run { message = "자동화를 지원하는 설치된 관리자를 찾지 못했습니다" } }) { Text("설치된 관리자 찾기") }
        OutlinedTextField(token, { token = it }, label = { Text(if (state?.configured == true) "새 인증키 · 비워두면 기존 키 유지" else "자동화 인증키") },
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "자동화 인증키 입력" })
        Text(if (state?.configured == true) "인증키 저장됨 · 암호화 보관" else "인증키 미설정")
        Button(enabled = !busy, onClick = {
            val selectedPackage = pkg
            val submittedToken = token
            task { withContext(Dispatchers.IO) { graph.automation.save(selectedPackage, submittedToken) }; "인증키 설정 저장됨 · 실제 시작·종료 때 인증을 확인합니다" }
        }) { Text("자동화 인증키 저장") }
        if (state?.configured == true) TextButton(enabled = !busy, onClick = { task { withContext(Dispatchers.IO) { graph.automation.clearKey() }; "인증키 삭제됨" } }) { Text("저장된 인증키 삭제") }
        HorizontalDivider()
        Text(if (state?.settingsPermission == true) "설정 제어 권한 준비됨" else "설정 제어 권한 필요")
        SettingsNote("인증키와 별개입니다. 이 권한이 있어야 서버가 꺼진 뒤에도 USB·무선 디버깅을 다시 켤 수 있습니다.")
        OutlinedButton(enabled = !busy && state?.settingsPermission != true, onClick = { task {
            when (val result = graph.debug.prepareAutomationPermission()) { is Outcome.Ok -> "설정 제어 권한 준비 완료"; is Outcome.Err -> result.problem.reason }
        } }) { Text("설정 제어 권한 준비") }
        if (state?.settingsPermission != true) SettingsNote("PC에서 준비할 때: adb shell pm grant kr.smartdialer.app android.permission.WRITE_SECURE_SETTINGS")
        SettingsToggleRow("설정·통화에 맞춰 Shizuku 자동 관리", "설정·수신·발신 때 준비 · 다른 탭에서는 통화·녹음 저장 후 종료", state?.enabled == true) { enabled ->
            if (!busy) { if (enabled) consent = true else task { graph.automation.setEnabled(false); "자동 관리 해제됨 · 서버 종료는 수동 제어를 사용하세요" } }
        }
        SettingsNote("설정 화면에서는 조회를 위해 연결을 유지합니다. 다른 탭이나 앱으로 나가면 통화·녹음 저장이 끝난 뒤 Shizuku와 디버깅을 끕니다. 다른 앱의 Shizuku 연결도 끊깁니다. 준비가 늦으면 녹음 앞부분이 빠질 수 있으며, 녹음할 번호 선택은 별도입니다.")
        TextButton(enabled = !busy, onClick = { revision++ }) { Text("자동화 상태 새로고침") }
        state?.let { Text(it.lastAction, style = MaterialTheme.typography.bodySmall) }
        if (state?.pendingRecording == true) {
            Text("녹음 저장 검증 미완료 · 자동 종료 보류", color = MaterialTheme.colorScheme.error)
            TextButton(enabled = !busy, onClick = { recover = true }) { Text("보존 파일 확인 후 종료 보류 해제") }
        }
        SettingsLinkRow("code", "시작·종료 수동 제어") { context.startActivity(Intent(context, DeviceControlActivity::class.java)) }
        if (message.isNotBlank()) Text(message)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (consent) AlertDialog(onDismissRequest = { consent = false }, title = { Text("설정·통화 자동 관리를 사용할까요?") }, text = { Text("설정 화면에 들어가거나 수신·발신이 시작되면 Shizuku를 미리 준비합니다. 설정에서는 연결을 유지하고, 다른 탭에서는 통화·녹음 저장이 끝난 뒤 서버와 USB·무선 디버깅을 끕니다. 종료 중 새 전화가 오거나 설정으로 돌아가면 종료를 중단합니다. 다른 앱의 Shizuku 연결도 끊기며 최초 승인과 인증키가 필요합니다. 자동녹음 대상 선택은 별도입니다.") },
        confirmButton = { TextButton(onClick = { consent = false; task { graph.automation.setEnabled(true); "자동 관리 사용 중" } }) { Text("사용") } }, dismissButton = { TextButton(onClick = { consent = false }) { Text("취소") } })
    if (recover) AlertDialog(onDismissRequest = { recover = false }, title = { Text("보존된 녹음 파일을 확인했나요?") }, text = { Text("자동 종료가 보류된 부분 파일은 삭제하지 않습니다. 통화가 없고 권한 서버의 녹음이 끝난 경우에만 보류를 해제합니다. 검증되지 않은 파일을 정상 녹음으로 표시하지 않습니다.") },
        confirmButton = { TextButton(onClick = { recover = false; task { when (val result = graph.automation.acknowledgePreservedFile()) { is Outcome.Ok -> "종료 보류 해제됨 · 수동 종료를 사용할 수 있습니다"; is Outcome.Err -> result.problem.reason } } }) { Text("확인 후 해제") } }, dismissButton = { TextButton(onClick = { recover = false }) { Text("취소") } })
}
