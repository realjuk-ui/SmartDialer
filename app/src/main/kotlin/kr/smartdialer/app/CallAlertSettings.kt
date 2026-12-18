package kr.smartdialer.app

import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kr.smartdialer.app.calling.*

@Composable fun CallAlertSettings(graph: AppGraph) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("features", 0) }
    var connect by remember { mutableStateOf(prefs.getBoolean("vibrate_call_connect", false)) }
    var end by remember { mutableStateOf(prefs.getBoolean("vibrate_call_end", false)) }
    var dialpadHaptic by remember { mutableStateOf(prefs.getBoolean("dialpad_haptic", true)) }
    var dialpadTone by remember { mutableStateOf(prefs.getBoolean("dialpad_tone", true)) }
    var incomingPhoto by remember { mutableStateOf(prefs.getBoolean(INCOMING_CONTACT_PHOTO, true)) }
    var history by remember { mutableStateOf(prefs.incomingHistoryOptions()) }
    @Composable fun DisplayCheckbox(label: String, note: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = change)
            .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked, onCheckedChange = null, enabled = enabled)
            Column(Modifier.weight(1f)) {
                Text(label, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .38f))
                SettingsNote(note)
            }
        }
    }
    SettingsSection("수신 화면") {
        DisplayCheckbox("수신 화면에 연락처 사진 표시", "주소록 사진을 이름 위에 원형으로 표시합니다.", incomingPhoto) {
            incomingPhoto = it; prefs.edit().putBoolean(INCOMING_CONTACT_PHOTO, it).apply()
        }
        DisplayCheckbox("최근 통화 1건 표시", "이 번호와의 가장 최근 통화 일시를 표시합니다.", history.showCall) {
            history = history.copy(showCall = it); prefs.edit().putBoolean(INCOMING_RECENT_CALL, it).apply()
        }
        DisplayCheckbox("최근 문자 1건 표시", "이 번호와의 가장 최근 문자 일시를 표시합니다.", history.showMessage) {
            history = history.copy(showMessage = it); prefs.edit().putBoolean(INCOMING_RECENT_MESSAGE, it).apply()
        }
        DisplayCheckbox("문자 내용 표시", "최근 문자 내용도 표시합니다. 잠금 중 전체화면에도 적용됩니다.", history.showMessageBody, history.showMessage) {
            history = history.copy(showMessageBody = it); prefs.edit().putBoolean(INCOMING_MESSAGE_BODY, it).apply()
        }
    }
    SettingsSection("다이얼패드") {
        SettingsToggleRow("숫자 버튼 햅틱", "전화번호·초성 키패드 입력 시 진동 · 시스템 터치 진동 설정 적용", dialpadHaptic) {
            dialpadHaptic = it; prefs.edit().putBoolean("dialpad_haptic", it).apply()
        }
        SettingsToggleRow("숫자 버튼 톤", "숫자·별표·우물정 키패드 소리 · 무음·진동 모드에서는 재생하지 않음", dialpadTone) {
            dialpadTone = it; prefs.edit().putBoolean("dialpad_tone", it).apply()
        }
    }
    SettingsSection("통화 진동") {
        SettingsToggleRow("통화 연결 시 진동", "상대방과 연결되면 짧게 한 번 진동", connect) {
            connect = it; prefs.edit().putBoolean("vibrate_call_connect", it).apply()
        }
        SettingsToggleRow("통화 종료 시 진동", "연결된 통화가 종료되면 짧게 한 번 진동", end) {
            end = it; prefs.edit().putBoolean("vibrate_call_end", it).apply()
        }
    }
    val manager = context.getSystemService(NotificationManager::class.java)
    SettingsSection("수신 및 부재중 알림") {
        SettingsNote("기본 전화 앱: ${if(graph.isDefaultDialer()) "지정됨" else "지정 필요"} · 알림: ${if(manager.areNotificationsEnabled()) "허용" else "차단"}")
        SettingsNote("화면이 꺼지거나 잠겨 있으면 전체화면 수신, 사용 중이면 상단 팝업을 표시합니다. 위의 최근 통화·문자 설정은 전체화면과 수신 알림에 함께 적용됩니다. 전체화면의 사진·기록 설정은 잠금 중에도 적용되며, 상단 알림은 시스템의 잠금 화면 개인정보 설정도 따릅니다. 부재중 전화는 별도 알림으로 남습니다.")
        TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }) { Text("통화·부재중 알림 설정") }
        if (Build.VERSION.SDK_INT >= 34) {
            Text("전체화면 수신 권한: ${if(manager.canUseFullScreenIntent()) "허용" else "설정 필요"}")
            TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:${context.packageName}"))) }) { Text("전체화면 수신 권한 설정") }
        }
    }
}
