package kr.smartdialer.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.smartdialer.core.ports.ContactAccount

@Composable
fun ContactDisplayDialog(accounts: List<ContactAccount>, selected: Set<String>?, onlyWithPhone: Boolean,
    onSave: (Set<String>?, Boolean) -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(selected) }
    var draftOnlyWithPhone by remember { mutableStateOf(onlyWithPhone) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("표시할 연락처") }, text = {
        Column {
            Text("주소록에 표시할 계정을 선택하세요. 연락처는 삭제되지 않습니다.", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = draftOnlyWithPhone, onCheckedChange = { draftOnlyWithPhone = it })
                Text("전화번호가 있는 연락처만 표시")
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = draft == null, onCheckedChange = { draft = if (it) null else emptySet() })
                Text("모든 계정")
            }
            HorizontalDivider()
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(accounts, key = { it.key }) { account ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = draft == null || account.key in draft.orEmpty(), onCheckedChange = { checked ->
                            val current = draft ?: accounts.mapTo(mutableSetOf()) { it.key }
                            draft = if (checked) current + account.key else current - account.key
                        })
                        Column(Modifier.weight(1f)) {
                            Text(account.label)
                            Text("${account.provider} · 전체 ${account.contactCount}명", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            Text("통합된 연락처는 한 번만 표시됩니다.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = { onSave(draft, draftOnlyWithPhone) }) { Text("적용") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } })
}
