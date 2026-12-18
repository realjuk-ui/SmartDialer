package kr.smartdialer.app

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import kr.smartdialer.platform.shizuku.AutomationStatus
import kr.smartdialer.app.widget.DebugToggleWidget

class DeviceControlActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as DialerApplication).graph
        setContent { SmartDialerTheme {
            val scope = rememberCoroutineScope()
            var state by remember { mutableStateOf<AutomationStatus?>(null) }
            var text by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var confirm by remember { mutableStateOf(false) }
            var refresh by remember { mutableIntStateOf(0) }
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
            LaunchedEffect(refresh) { state = graph.automation.status() }
            fun operation(start: Boolean) { scope.launch {
                busy = true
                try {
                    val result = if (start) graph.automation.start() else graph.automation.stop(manual = true)
                    text = if (result is Outcome.Err) result.problem.reason else if (start) "Shizuku 연결됨 · 디버깅 ON 적용" else "Shizuku 종료 · USB·무선 OFF 적용"
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { text = "자동화 설정과 권한을 확인하세요" }
                finally { busy = false; refresh++ }
            } }
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                DetailHeader("Shizuku · 디버깅 제어", onBack = { finish() })
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SettingsSection("현재 상태") {
                        fun label(value: Boolean?) = when (value) { true -> "ON"; false -> "OFF"; null -> "확인 제한" }
                        Text("Shizuku ${if (state?.serverRunning == true) "실행 중" else "연결 없음"}\nUSB ${label(state?.usb)} · 무선 ${label(state?.wireless)}")
                        Text(if (state?.settingsPermission == true) "설정 제어 권한 준비됨" else "설정 제어 권한 필요")
                        SettingsNote("일부 Android 버전은 서버 종료 후 상태 조회를 제한합니다. 적용 요청과 실제 조회 결과를 구분합니다. 개발자 옵션은 유지합니다.")
                        OutlinedButton(enabled = !busy, onClick = { refresh++ }) { Text("디버깅 상태 새로고침") }
                        TextButton(onClick = { permission.launch(Manifest.permission.READ_PHONE_STATE) }) { Text("통화 상태 권한 허용") }
                    }
                    SettingsSection("시작 및 종료") {
                        SettingsLinkRow("shield", "인증키 및 자동화 설정") { startActivity(Intent(this@DeviceControlActivity, FeaturesActivity::class.java).putExtra("section", "shizuku")) }
                        Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { operation(true) }) { Text("Shizuku 시작 · 디버깅 ON") }
                        OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { confirm = true }) { Text("Shizuku 종료 · 디버깅 OFF") }
                        SettingsNote("인증키를 사용하는 외장 모듈 전용입니다. 종료하면 다른 앱의 Shizuku 연결도 끊깁니다. 통화·녹음 처리 중에는 종료하지 않습니다.")
                    }
                    SettingsSection("홈 화면 위젯") {
                        SettingsNote("자동 관리 ON이면 위젯으로 Shizuku와 디버깅을 함께 켜고, 끌 때는 Shizuku 정상 종료 후 디버깅을 끕니다. 자동 관리 OFF이면 디버깅만 제어합니다. 위젯은 자동 관리 ON/OFF 설정을 바꾸지 않습니다. 새로고침은 디버깅 상태만 조회합니다.")
                        OutlinedButton(enabled = !busy, onClick = {
                            val manager = getSystemService(AppWidgetManager::class.java)
                            text = if (manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(android.content.ComponentName(this@DeviceControlActivity, DebugToggleWidget::class.java), null, null)) "런처에 디버깅 위젯 추가를 요청했습니다" else "홈 화면의 위젯 목록에서 Smart Dialer 디버깅을 추가하세요"
                        }) { Text("2×1 디버깅 위젯 추가") }
                    }
                    SettingsLinkRow("code", "시스템 개발자 옵션") { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
                    if (text.isNotBlank()) Text(text)
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            }
            if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Shizuku와 디버깅을 종료할까요?") }, text = { Text("외장 Shizuku에 정상 종료를 요청하고 USB·무선 디버깅을 끕니다. 다른 앱의 연결도 종료됩니다. 개발자 옵션 메뉴는 유지합니다.") }, confirmButton = { TextButton(onClick = { confirm = false; operation(false) }) { Text("종료") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("취소") } })
        } }
    }
}
