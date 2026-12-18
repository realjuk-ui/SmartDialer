package kr.smartdialer.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kr.smartdialer.core.recording.RecordingEncoding
import kr.smartdialer.platform.recording.RecordingEncodingPreferences

@Composable
fun RecordingAudioSettings() {
    val context = LocalContext.current
    val preferences = remember(context) { RecordingEncodingPreferences(context) }
    var selected by remember { mutableStateOf(preferences.selected()) }
    SettingsSection("녹음 음질") {
        RecordingEncoding.entries.forEach { encoding ->
            Surface(onClick = { preferences.select(encoding); selected = encoding },
                color = if (selected == encoding) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.small) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected == encoding, onClick = null)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(encoding.label, style = MaterialTheme.typography.titleSmall)
                        Text("AAC · ${encoding.sampleRate / 1000.0} kHz · ${encoding.bitRate / 1000} kbps", style = MaterialTheme.typography.bodyMedium)
                        Text(encoding.sizePerMinute, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        SettingsNote("다음에 시작하는 녹음부터 적용합니다. 기존 녹음은 바꾸지 않습니다. 고음질을 선택해도 원래 통화 음원의 대역폭이나 캡처 품질이 높아지는 것은 아닙니다.")
    }
}
