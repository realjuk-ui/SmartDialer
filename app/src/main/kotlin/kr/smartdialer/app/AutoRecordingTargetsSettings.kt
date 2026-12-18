package kr.smartdialer.app

import android.app.Activity
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kr.smartdialer.core.model.Outcome
import kr.smartdialer.core.recording.AutoRecordingPolicy
import kr.smartdialer.core.recording.AutoRecordingScope

@Composable
internal fun AutoRecordingTargetsSettings(graph: AppGraph) {
    val context = LocalContext.current
    val store = remember(context) { RecordingTargets(context) }
    var selectedScope by remember { mutableStateOf(store.scope()) }
    var targets by remember { mutableStateOf(store.targets()) }
    var managing by rememberSaveable { mutableStateOf(false) }
    Text("자동 녹음 대상", style = MaterialTheme.typography.titleSmall)
    listOf(AutoRecordingScope.ALL to "전체 번호 녹음", AutoRecordingScope.SELECTED to "선택한 번호만 녹음").forEach { (value, label) ->
        Surface(onClick = { store.setScope(value); selectedScope = value }) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selectedScope == value, onClick = null)
                Text(label, Modifier.padding(start = 8.dp))
            }
        }
    }
    if (selectedScope == AutoRecordingScope.SELECTED) {
        Text(if (targets.isEmpty()) "선택한 번호가 없습니다. 번호를 추가해야 자동 녹음합니다." else "선택한 번호 ${targets.size}개", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { managing = true }) { Text("녹음할 번호 선택·관리") }
    }
    Text("자동 녹음이 켜져 있을 때 수신·발신 모두 적용합니다. 통화 중 수동 녹음은 직접 시작할 수 있습니다.", style = MaterialTheme.typography.bodySmall)
    if (managing) RecordingTargetDialog(graph, targets, onSave = {
        store.save(it); targets = store.targets(); managing = false
    }, onDismiss = { managing = false })
}

@Composable
private fun RecordingTargetDialog(graph: AppGraph, initial: List<RecordingTarget>, onSave: (List<RecordingTarget>) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(initial) }
    var number by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) scope.launch {
            picking = true
            try {
                when (val chosen = graph.contactNumbers.picked(uri)) {
                    is Outcome.Ok -> {
                        val value = chosen.value
                        if (AutoRecordingPolicy.normalize(value.normalizedNumber) == null) error = "지원하지 않는 전화번호 형식입니다"
                        else { draft = RecordingTargets.normalize(draft + RecordingTarget(value.normalizedNumber, value.displayName)); error = null }
                    }
                    is Outcome.Err -> error = chosen.problem.reason
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "선택한 번호를 불러오지 못했습니다" }
            finally { picking = false }
        }
    }
    AlertDialog(onDismissRequest = { if (!picking) onDismiss() }, title = { Text("녹음할 번호 선택") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !picking, onClick = {
                try { picker.launch(Intent(Intent.ACTION_PICK).setDataAndType(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)) }
                catch (_: Exception) { error = "번호를 선택할 연락처 앱을 열 수 없습니다" }
            }) { Text("연락처에서 번호 선택") }
            OutlinedTextField(number, { number = it; error = null }, label = { Text("전화번호 직접 입력") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
            TextButton(enabled = !picking && number.isNotBlank(), onClick = {
                val valid = AutoRecordingPolicy.normalize(number)
                if (valid == null) error = "전화번호를 확인하세요. 내선·일시정지 문자는 지원하지 않습니다."
                else { draft = RecordingTargets.normalize(draft + RecordingTarget(valid)); number = ""; error = null }
            }) { Text("입력 번호 추가") }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Text("선택한 번호 ${draft.size}개", style = MaterialTheme.typography.labelLarge)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
                if (draft.isEmpty()) item { Text("아직 선택한 번호가 없습니다.", style = MaterialTheme.typography.bodySmall) }
                items(draft, key = { it.number }) { entry ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            if (entry.name != entry.number) Text(entry.name, style = MaterialTheme.typography.bodyMedium)
                            Text(entry.number, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(enabled = !picking, onClick = { draft = draft - entry }) { Text("제외") }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(enabled = !picking, onClick = {
        if (number.isNotBlank()) error = "입력 번호 추가를 누르거나 입력란을 비워 주세요."
        else onSave(draft)
    }) { Text("적용") } }, dismissButton = { TextButton(enabled = !picking, onClick = onDismiss) { Text("취소") } })
}
