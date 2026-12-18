package kr.smartdialer.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kr.smartdialer.core.calling.ContactNumberRules
import kr.smartdialer.core.model.Outcome
import kr.smartdialer.platform.contacts.ContactCardDetails
import kr.smartdialer.platform.contacts.ContactCardReader

@Composable
fun ContactCard(lookupKey: String, revision: Int, onDismiss: () -> Unit,
    onEdit: () -> Unit, onNumberSelected: (String) -> Unit, onCall: (String, Boolean) -> Unit) {
    val context = LocalContext.current
    val reader = remember(context) { ContactCardReader(context) }
    val primaryNumbers = remember(context) { ContactPrimaryNumbers(context) }
    var selectedNumber by rememberSaveable(lookupKey) { mutableStateOf<String?>(null) }
    var primaryNumber by remember(lookupKey) { mutableStateOf<String?>(null) }
    var details by remember(lookupKey) { mutableStateOf<ContactCardDetails?>(null) }
    var error by remember(lookupKey) { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(lookupKey, revision) {
        loading = true; error = null; details = null
        when (val result = reader.read(lookupKey)) {
            is Outcome.Ok -> {
                details = result.value
                val numbers = result.value.numbers.map { it.number }
                val saved = primaryNumbers.saved(lookupKey)
                primaryNumber = ContactNumberRules.normalize(saved.orEmpty())?.takeIf { value -> numbers.any { ContactNumberRules.normalize(it) == value } }
                val previous = selectedNumber?.takeIf { value -> numbers.any { ContactNumberRules.normalize(it) == value } }
                selectedNumber = ContactNumberRules.preferred(numbers, previous ?: saved)
                selectedNumber?.let(onNumberSelected)
            }
            is Outcome.Err -> error = result.problem.reason
        }
        loading = false
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(details?.name ?: "연락처 카드") }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            details?.let { contact ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val photo = contact.photo
                    if (photo == null) ContactAvatar(contact.name, Modifier.size(96.dp))
                    else Image(photo.asImageBitmap(), "연락처 사진", Modifier.size(96.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                }
                if (contact.numbers.isEmpty()) Text("등록된 전화번호가 없습니다")
                contact.numbers.forEach { entry ->
                    val number = ContactNumberRules.normalize(entry.number)
                    OutlinedCard(enabled = number != null, modifier = Modifier.fillMaxWidth(), onClick = {
                        selectedNumber = number; number?.let(onNumberSelected)
                    }) {
                        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = number != null && selectedNumber == number, onClick = null)
                            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                Text(entry.label, style = MaterialTheme.typography.labelMedium)
                                Text(entry.number, style = MaterialTheme.typography.titleMedium)
                                if (number != null && primaryNumber == number) Text("주 번호", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                val number = selectedNumber
                if (number != null) {
                    Text("선택한 번호: $number", style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = primaryNumber != number, onClick = {
                        primaryNumbers.save(lookupKey, number); primaryNumber = number
                    }) { Text(if (primaryNumber == number) "주 번호로 저장됨" else "주 번호로 저장") }
                }
                Row(Modifier.fillMaxWidth()) {
                    TextButton(enabled = number != null, modifier = Modifier.weight(1f), onClick = { number?.let { onDismiss(); onCall(it, false) } }) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) { AppIcon("phone"); Text("전화") }
                    }
                    TextButton(enabled = number != null, modifier = Modifier.weight(1f), onClick = {
                        try { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))) }
                        catch (_: Exception) { error = "문자 앱을 열 수 없습니다" }
                    }) { Column(horizontalAlignment = Alignment.CenterHorizontally) { AppIcon("message"); Text("문자") } }
                    TextButton(enabled = number != null, modifier = Modifier.weight(1f), onClick = { number?.let { onDismiss(); onCall(it, true) } }) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) { AppIcon("video"); Text("영상통화") }
                    }
                }
                HorizontalDivider()
                Text("주소", style = MaterialTheme.typography.titleSmall)
                if (contact.addresses.isEmpty()) Text("등록된 주소가 없습니다. 편집에서 추가하세요.")
                contact.addresses.forEach { Text(it) }
            }
        }
    }, confirmButton = { TextButton(onClick = onEdit) { Text("편집 · 사진/주소 추가") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("닫기") } })
}
