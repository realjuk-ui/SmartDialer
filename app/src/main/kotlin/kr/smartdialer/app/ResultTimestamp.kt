package kr.smartdialer.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The persisted result creation time, displayed in the device's current time zone. */
@Composable internal fun ResultTimestamp(label: String, createdAtMs: Long) {
    val locale = LocalConfiguration.current.locales[0]
    val zone = ZoneId.systemDefault()
    val time = remember(createdAtMs, locale, zone) {
        if (createdAtMs > 0) DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", locale)
            .withZone(zone).format(Instant.ofEpochMilli(createdAtMs))
        else "시각 정보 없음"
    }
    Text("$label · $time", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}
