package kr.smartdialer.app

import android.app.Activity
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kr.smartdialer.core.calling.ContactNumberRules
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.FavoriteNumber
import kr.smartdialer.core.ports.FavoriteCallAction

@Composable
fun FavoritesScreen(graph: AppGraph, onCall: (String, Boolean) -> Unit, onDial: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var favorites by remember { mutableStateOf<List<FavoriteNumber>>(emptyList()) }
    var shortcuts by remember { mutableStateOf<List<SpeedDial>>(emptyList()) }
    var favoriteNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var shortcutNames by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var manage by rememberSaveable { mutableStateOf(false) }
    var slot by rememberSaveable { mutableStateOf("") }
    var number by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var lookup by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerTarget by rememberSaveable { mutableStateOf("favorite") }
    var replacement by remember { mutableStateOf<SpeedDial?>(null) }
    var selectedFavorite by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedLookup by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedName by rememberSaveable { mutableStateOf("") }
    var selectedAction by rememberSaveable { mutableStateOf(FavoriteCallAction.VOICE.name) }
    var removal by remember { mutableStateOf<SpeedDial?>(null) }
    fun operation(block: suspend () -> Unit) { scope.launch {
        busy = true
        try { block() } catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "연락처 또는 저장된 번호를 읽지 못했습니다" }
        finally { busy = false }
    } }
    fun saveShortcut(value: SpeedDial) = operation {
        when (val result = withContext(Dispatchers.IO) { graph.speedDials.save(value) }) {
            is Outcome.Ok -> { slot = ""; number = ""; name = ""; lookup = null; revision++ }
            is Outcome.Err -> message = result.problem.reason
        }
    }
    LaunchedEffect(revision) {
        try {
            favorites = withContext(Dispatchers.IO) { graph.favorites.list() }
            shortcuts = withContext(Dispatchers.IO) { graph.speedDials.list() }
            favoriteNames = favorites.associate { it.normalizedNumber to (graph.contactNumbers.currentName(it.normalizedNumber, it.contactLookupKey) ?: it.displayName) }
            shortcutNames = shortcuts.associate { it.slot to (graph.contactNumbers.currentName(it.normalizedNumber, it.contactLookupKey) ?: it.normalizedNumber) }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { message = "저장된 번호를 불러오지 못했습니다" }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) operation {
            when (val selected = graph.contactNumbers.picked(uri)) {
                is Outcome.Err -> message = selected.problem.reason
                is Outcome.Ok -> if (pickerTarget == "favorite") {
                    selectedFavorite = selected.value.normalizedNumber
                    selectedLookup = selected.value.contactLookupKey
                    selectedName = selected.value.displayName
                    selectedAction = (favorites.firstOrNull { it.normalizedNumber == selectedFavorite }?.callAction ?: FavoriteCallAction.VOICE).name
                } else {
                    name = selected.value.displayName; lookup = selected.value.contactLookupKey
                    number = selected.value.normalizedNumber; manage = true
                }
            }
        }
    }
    fun pick(target: String) {
        pickerTarget = target
        try {
            picker.launch(Intent(Intent.ACTION_PICK).setDataAndType(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE))
        } catch (_: Exception) { message = "번호 선택을 지원하는 연락처 앱이 필요합니다" }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("즐겨찾기", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { editing = !editing; if (!editing) manage = false }) { Text(if (editing) "완료" else "편집") }
        }
        if (editing) Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { pick("favorite") }) {
            AppIcon("addContact"); Spacer(Modifier.width(8.dp)); Text("즐겨찾기 추가")
        }
        if (editing) Text("저장된 연락처에서 사용할 번호를 선택하세요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (favorites.isEmpty()) QuietEmpty("star", "즐겨찾기를 등록해 보세요", "오른쪽 위 편집에서 연락처를 추가하세요")
        favorites.chunked(3).forEach { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { favorite ->
                val current = favoriteNames[favorite.normalizedNumber] ?: favorite.displayName
                val label = if (ContactNumberRules.normalize(current) == favorite.normalizedNumber) "이름 없음" else current
                OutlinedCard(onClick = { if (!editing) when (favorite.callAction) {
                    FavoriteCallAction.DIAL -> onDial(favorite.normalizedNumber)
                    FavoriteCallAction.VOICE -> onCall(favorite.normalizedNumber, false)
                    FavoriteCallAction.VIDEO -> onCall(favorite.normalizedNumber, true)
                } }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        FavoritePhoto(graph, favorite, label)
                        if (editing) TextButton(enabled = !busy, onClick = {
                            selectedFavorite = favorite.normalizedNumber; selectedLookup = favorite.contactLookupKey
                            selectedName = current; selectedAction = favorite.callAction.name
                        }) { Text("통화 설정") }
                        Text(label, style = MaterialTheme.typography.labelLarge, fontSize = (14 * LocalAppTextSizes.current.contactScale).sp, lineHeight = (18 * LocalAppTextSizes.current.contactScale).sp, fontWeight=LocalAppTextSizes.current.contactWeight,fontFamily=LocalAppFonts.current.family(LocalAppTextSizes.current.contactWeight), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        if (editing) TextButton(enabled = !busy, onClick = { operation {
                            when (val result = withContext(Dispatchers.IO) { graph.favorites.remove(favorite.normalizedNumber) }) {
                                is Outcome.Ok -> revision++
                                is Outcome.Err -> message = result.problem.reason
                            }
                        } }) { Text("해제") }
                    }
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        } }
        if (editing) HorizontalDivider()
        if (editing) OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { manage = !manage }) { AppIcon("grid"); Spacer(Modifier.width(8.dp)); Text("단축번호 관리") }
        if (editing && manage) {
            Text("단축번호 등록 및 수정", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(slot, { slot = it.filter(Char::isDigit).take(2) }, label = { Text("단축번호 2~99") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { pick("shortcut") }) { Text("연락처에서 번호 선택") }
            if (name.isNotBlank()) Text(name, style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(number, { number = it; lookup = null; name = "" }, label = { Text("전화번호") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(enabled = !busy, onClick = {
                val n = slot.toIntOrNull()
                val selected = ContactNumberRules.normalize(number)
                if (n == null || n !in 2..99 || selected == null) message = "단축번호 2~99와 선택한 전화번호를 확인하세요"
                else {
                    val value = SpeedDial(n, lookup, selected, true)
                    val existing = shortcuts.firstOrNull { it.slot == n }
                    if (existing != null && (existing.normalizedNumber != selected || existing.contactLookupKey != lookup)) replacement = value else saveShortcut(value)
                }
            }) { Text("단축번호 저장") }
            shortcuts.forEach { entry -> OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                Text("${entry.slot} · ${shortcutNames[entry.slot] ?: entry.normalizedNumber}", style = MaterialTheme.typography.titleSmall)
                Text(entry.normalizedNumber, style = MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(enabled = !busy, onClick = { slot = entry.slot.toString(); number = entry.normalizedNumber; lookup = entry.contactLookupKey; name = shortcutNames[entry.slot].orEmpty() }) { Text("수정") }
                    TextButton(enabled = !busy, onClick = { removal = entry }) { Text("삭제") }
                }
            } } }
        }
    }
    replacement?.let { entry -> AlertDialog(onDismissRequest = { replacement = null }, title = { Text("등록된 단축번호를 바꿀까요?") }, text = { Text("단축번호 ${entry.slot}을 선택한 번호 ${entry.normalizedNumber}로 변경합니다.") }, confirmButton = { TextButton(onClick = { replacement = null; saveShortcut(entry) }) { Text("바꾸기") } }, dismissButton = { TextButton(onClick = { replacement = null }) { Text("취소") } }) }
    removal?.let { entry -> AlertDialog(onDismissRequest = { removal = null }, text = { Text("단축번호 ${entry.slot}을 삭제할까요?") }, confirmButton = { TextButton(onClick = { removal = null; operation {
        when (val result = withContext(Dispatchers.IO) { graph.speedDials.remove(entry.slot) }) { is Outcome.Ok -> revision++; is Outcome.Err -> message = result.problem.reason }
    } }) { Text("삭제") } }, dismissButton = { TextButton(onClick = { removal = null }) { Text("취소") } }) }
    selectedFavorite?.let { selectedNumber ->
        AlertDialog(onDismissRequest = { if (!busy) selectedFavorite = null }, title = { Text("즐겨찾기 통화 설정") }, text = {
            Column {
                Text("$selectedName\n$selectedNumber")
                FavoriteCallAction.entries.forEach { action ->
                    TextButton(enabled = !busy, onClick = { selectedAction = action.name }) {
                        RadioButton(selected = selectedAction == action.name, onClick = null)
                        Text(action.label)
                    }
                }
            }
        }, confirmButton = { TextButton(enabled = !busy, onClick = { operation {
            val value = FavoriteNumber(selectedLookup, selectedName, selectedNumber, FavoriteCallAction.valueOf(selectedAction))
            when (val result = withContext(Dispatchers.IO) { graph.favorites.save(value) }) {
                is Outcome.Ok -> { selectedFavorite = null; revision++ }
                is Outcome.Err -> message = result.problem.reason
            }
        } }) { Text("저장") } }, dismissButton = { TextButton(enabled = !busy, onClick = { selectedFavorite = null }) { Text("취소") } })
    }
    message?.let { AlertDialog(onDismissRequest = { message = null }, text = { Text(it) }, confirmButton = { TextButton(onClick = { message = null }) { Text("확인") } }) }
}

@Composable private fun FavoritePhoto(graph: AppGraph, favorite: FavoriteNumber, label: String) {
    val photo by produceState<android.graphics.Bitmap?>(null, favorite.normalizedNumber, favorite.contactLookupKey) {
        value = graph.contactNumbers.photo(favorite.normalizedNumber, favorite.contactLookupKey)
    }
    val modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp))
    val bitmap = photo
    if (bitmap != null) Image(bitmap.asImageBitmap(), contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    else ContactAvatar(label, modifier)
}
