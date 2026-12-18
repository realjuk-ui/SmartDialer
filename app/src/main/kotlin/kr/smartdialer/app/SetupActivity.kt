package kr.smartdialer.app

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

class SetupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SmartDialerTheme {
            var stage by rememberSaveable { mutableIntStateOf(if(intent.getBooleanExtra("auto_request", false)) 0 else 3) }
            var revision by remember { mutableIntStateOf(0) }
            var message by remember { mutableStateOf("") }
            val owner = LocalLifecycleOwner.current
            DisposableEffect(owner) {
                val observer = LifecycleEventObserver { _, event -> if(event == Lifecycle.Event.ON_RESUME) revision++ }
                owner.lifecycle.addObserver(observer)
                onDispose { owner.lifecycle.removeObserver(observer) }
            }
            val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { stage = 1; revision++ }
            val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { stage = 2; revision++ }
            val fullScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { stage = 3; revision++ }
            val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { revision++ }
            val smsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                revision++
                message = if (granted) "수신 화면에 최근 문자를 표시합니다" else "문자 읽기 권한이 허용되지 않았습니다. 설치 방식이나 기기 정책에 따라 제한될 수 있습니다."
            }
            LaunchedEffect(stage) {
                when(stage) {
                    0 -> if(AppSetup.isDefault(this@SetupActivity)) stage = 1 else {
                        stage = 10
                        try { role.launch(AppSetup.roleIntent(this@SetupActivity)) }
                        catch (_: Exception) { message = "기본 전화 앱 지정 화면을 열 수 없습니다"; stage = 1 }
                    }
                    1 -> {
                        val missing = AppSetup.missing(this@SetupActivity)
                        if(missing.isEmpty()) stage = 2 else {
                            stage = 11
                            try { permissions.launch(missing.toTypedArray()) }
                            catch (_: Exception) { message = "권한 요청을 완료하지 못했습니다. 앱 권한 설정을 확인하세요"; stage = 2 }
                        }
                    }
                    2 -> if(AppSetup.fullScreenAllowed(this@SetupActivity) || Build.VERSION.SDK_INT < 34) stage = 3 else {
                        stage = 12
                        try { fullScreen.launch(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"))) }
                        catch (_: Exception) { message = "전체 화면 통화 알림 설정을 열 수 없습니다"; stage = 3 }
                    }
                }
            }
            val isDefault = remember(revision) { AppSetup.isDefault(this@SetupActivity) }
            val grants = remember(revision) { AppSetup.permissions().associate { it.first to (checkSelfPermission(it.first) == PackageManager.PERMISSION_GRANTED) } }
            val fullScreenGranted = remember(revision) { AppSetup.fullScreenAllowed(this@SetupActivity) }
            val smsGranted = remember(revision) { checkSelfPermission(android.Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED }
            Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                DetailHeader("권한 및 초기 설정", onBack = { finish() })
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SettingsBanner("Smart Dialer 시작하기", "처음 실행하면 기본 전화 앱 → 전화·연락처·마이크·카메라·알림 권한 → 전체화면 수신 권한을 차례로 요청합니다. 각 Android 시스템 화면에서 승인해 주세요.")
                    SettingsSection("기본 앱") {
                        Text("기본 전화 앱", style = MaterialTheme.typography.titleSmall)
                        Text(if(isDefault) "Smart Dialer로 설정됨" else "아직 설정되지 않음", color = if(isDefault) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SettingsSection("앱 권한") {
                        AppSetup.permissions().forEach { (permission, label) -> Row(Modifier.fillMaxWidth()) {
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text(if(grants[permission] == true) "허용됨" else "미허용", color = if(grants[permission] == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        } }
                        Text("전체 화면 통화 알림: ${if(fullScreenGranted) "사용 가능" else "설정 필요"}", style = MaterialTheme.typography.bodySmall)
                    }
                    if(message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
                    SettingsSection("최근 문자 표시 · 선택 권한") {
                        Text("수신 화면에 상대방과 주고받은 최근 SMS/MMS 1건을 표시합니다. 문자 읽기 권한이 필요하며 메시지의 읽음 상태는 변경하지 않습니다.", style = MaterialTheme.typography.bodyMedium)
                        Text(if (smsGranted) "문자 읽기 허용됨" else "문자 읽기 미허용", style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = !smsGranted, onClick = { smsPermission.launch(android.Manifest.permission.READ_SMS) }) { Text("최근 문자 표시 권한 허용") }
                    }
                    Button(modifier = Modifier.fillMaxWidth(), enabled = stage == 3, onClick = { stage = 0 }) { Text("기본 앱 지정 및 필요한 권한 요청") }
                    if(Build.VERSION.SDK_INT >= 34) SettingsLinkRow("phone", "전체화면 수신 권한 설정", if(fullScreenGranted) "허용됨" else "잠금·화면 꺼짐 상태의 수신 표시를 위해 필요") {
                        try { settings.launch(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"))) } catch (_: Exception) { message = "전체화면 수신 설정을 열 수 없습니다" }
                    }
                    SettingsLinkRow("gear", "앱 권한 설정 열기", "거부한 권한은 시스템 설정에서 변경") {
                        try { settings.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: Exception) { message = "앱 설정 화면을 열 수 없습니다" }
                    }
                    SettingsSection("추가 연결") {
                        SettingsLinkRow("shield", "Shizuku 모듈 설정", "선택한 모듈에서 별도 페어링·승인") { startActivity(Intent(this@SetupActivity, FeaturesActivity::class.java).putExtra("section", "shizuku")) }
                        SettingsLinkRow("cloud", "녹음 저장 폴더 지정", "Android 폴더 선택기로 접근 허용") { startActivity(Intent(this@SetupActivity, RecordingFilesActivity::class.java)) }
                    }
                    SettingsNote("미허용 항목은 그대로 표시합니다. 나중에 설정 화면에서 다시 요청할 수 있습니다.")
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { finish() }) { Text("앱으로 돌아가기") }
                }
            } }
        } }
    }
}
