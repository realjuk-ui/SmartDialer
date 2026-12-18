package kr.smartdialer.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.ContactsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.smartdialer.app.calling.DialerInCallService
import kr.smartdialer.core.model.Outcome
import kr.smartdialer.core.ports.ContactSearchRow
import kr.smartdialer.core.ports.PlaceCallRequest
import kr.smartdialer.core.calling.LongPressAction
import kr.smartdialer.core.calling.SpeedDialPolicy

class MainActivity : ComponentActivity() {
    private val dialIntent = mutableStateOf("")
    private val entryRevision = mutableIntStateOf(0)
    private val resumeRevision = mutableIntStateOf(0)
    private val setup = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resumeRevision.intValue++ }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            dialIntent.value = intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
        }
        setContent { SmartDialerTheme { DialerScreen((application as DialerApplication).graph) } }
        clearMissedAlert(intent)
        launchInitialSetupIfNeeded(intent)
        pinContactsIfRequested()
    }
    private fun clearMissedAlert(entry:Intent) {
        if(entry.data?.scheme=="smartdialer" && entry.data?.host=="missed" && AppSetup.isDefault(this))
            runCatching { getSystemService(android.telecom.TelecomManager::class.java).cancelMissedCallsNotification() }
    }
    private fun launchInitialSetupIfNeeded(entry: Intent) {
        if (AppSetup.shouldStart(this, entry)) {
            if (getSharedPreferences(AppSetup.PREFS, MODE_PRIVATE).edit().putBoolean("seen", true).commit()) {
                setup.launch(Intent(this, SetupActivity::class.java).putExtra("auto_request", true))
            }
        }
    }
    override fun onResume() { super.onResume(); resumeRevision.intValue++; pinContactsIfRequested() }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); dialIntent.value = intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty(); entryRevision.intValue++; clearMissedAlert(intent); launchInitialSetupIfNeeded(intent); pinContactsIfRequested() }

    override fun onWindowFocusChanged(hasFocus:Boolean) { super.onWindowFocusChanged(hasFocus); if(hasFocus) pinContactsIfRequested() }
    private fun pinContactsIfRequested() {
        if(!intent.getBooleanExtra("pin_contacts_shortcut",false))return
        window.decorView.post {
            if(intent.getBooleanExtra("pin_contacts_shortcut",false) && !getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) {
                intent.removeExtra("pin_contacts_shortcut")
                ContactsShortcut.request(this)
            }
        }
    }
    @OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
    @Composable private fun DialerScreen(graph: AppGraph) {
        KeepAiScreenAwake(graph)
        val sizes = LocalAppTextSizes.current
        val feedbackView = androidx.compose.ui.platform.LocalView.current
        val dialpadFeedback = remember { DialpadFeedback(this@MainActivity) }
        val feedbackOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(feedbackOwner, dialpadFeedback) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) dialpadFeedback.release()
            }
            feedbackOwner.lifecycle.addObserver(observer)
            onDispose { feedbackOwner.lifecycle.removeObserver(observer); dialpadFeedback.release() }
        }
        val scope = rememberCoroutineScope()
        val cardReader = remember { kr.smartdialer.platform.contacts.ContactCardReader(this@MainActivity) }
        val primaryNumbers = remember { ContactPrimaryNumbers(this@MainActivity) }
        val contactDisplaySettings = remember { ContactDisplaySettings(this@MainActivity) }
        var displayedAccounts by remember { mutableStateOf(contactDisplaySettings.selected()) }
        var onlyContactsWithPhone by remember { mutableStateOf(contactDisplaySettings.onlyWithPhone()) }
        var availableAccounts by remember { mutableStateOf<List<kr.smartdialer.core.ports.ContactAccount>>(emptyList()) }
        var showAccountFilter by rememberSaveable { mutableStateOf(false) }
        var contactsLoading by remember { mutableStateOf(false) }
        val contactListState = rememberLazyListState()
        var tab by rememberSaveable { mutableIntStateOf(intent.getIntExtra("tab", 1).coerceIn(0, 4)) }
        SideEffect { graph.onMainTabChanged(tab) }
        var keypad by rememberSaveable { mutableStateOf(!intent.hasExtra("tab")) }
        var input by rememberSaveable { mutableStateOf("") }
        val callEnd = DialerInCallService.lastCallEnd
        var handledCallEnd by rememberSaveable { mutableLongStateOf(callEnd.value) }
        LaunchedEffect(callEnd) {
            callEnd.collect { endedAt ->
                if (endedAt != 0L && endedAt != handledCallEnd) {
                    input = ""
                    handledCallEnd = endedAt
                }
            }
        }
        LaunchedEffect(dialIntent.value) {
            val number = dialIntent.value
            if (number.isNotEmpty()) {
                input = number
                tab = 1
                keypad = true
                dialIntent.value = ""
            }
        }
        LaunchedEffect(entryRevision.intValue) { if (intent.hasExtra("tab") && dialIntent.value.isEmpty()) { tab = intent.getIntExtra("tab", 1).coerceIn(0, 4); keypad = tab == 1 } }
        var permission by remember { mutableStateOf(checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) }
        var contacts by remember { mutableStateOf<List<ContactSearchRow>>(emptyList()) }
        var selectedContactKey by rememberSaveable { mutableStateOf<String?>(null) }
        var search by rememberSaveable { mutableStateOf("") }
        val searchKeyboard = LocalSoftwareKeyboardController.current
        val focusManager = LocalFocusManager.current
        val searchFocus = remember(tab) { FocusRequester() }
        var searchEditing by remember(tab, entryRevision.intValue) { mutableStateOf(false) }
        var searchKeyboardWasVisible by remember(tab, entryRevision.intValue) { mutableStateOf(false) }
        val searchKeyboardVisible = searchEditing && WindowInsets.isImeVisible
        LaunchedEffect(searchEditing) {
            if (searchEditing && searchFocus.requestFocus()) searchKeyboard?.show()
        }
        LaunchedEffect(searchKeyboardVisible) {
            if (searchKeyboardVisible) {
                searchKeyboardWasVisible = true
            } else if (searchKeyboardWasVisible) {
                searchKeyboardWasVisible = false
                searchEditing = false
                focusManager.clearFocus()
            }
        }
        LaunchedEffect(search, displayedAccounts, onlyContactsWithPhone) { contactListState.scrollToItem(0) }
        LaunchedEffect(entryRevision.intValue){if(ContactsShortcut.matches(intent)){input="";search="";tab=2;keypad=false}}
        var message by remember { mutableStateOf<String?>(null) }
        var simChoices by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
        var pendingVideo by remember { mutableStateOf(false) }
        var pendingNumber by remember { mutableStateOf("") }
        var videoReady by remember { mutableStateOf(false) }
        LaunchedEffect(resumeRevision.intValue) { permission = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED; videoReady = graph.videoReady() }
        val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permission = it }
        val contactQuery = if (tab == 2 || search.isNotBlank()) search else input
        LaunchedEffect(permission, tab, keypad, contactQuery, resumeRevision.intValue, displayedAccounts, onlyContactsWithPhone) {
            if (permission && (tab == 2 || keypad)) {
                contactsLoading = true
                try {
                    when (val result = graph.contacts.directory(contactQuery, displayedAccounts, onlyContactsWithPhone)) {
                        is Outcome.Ok -> { contacts = result.value.contacts; availableAccounts = result.value.accounts }
                        is Outcome.Err -> { contacts = emptyList(); availableAccounts = emptyList(); message = result.problem.reason }
                    }
                } finally {
                    contactsLoading = false
                }
            } else { contacts = emptyList(); availableAccounts = emptyList() }
        }
        if (showAccountFilter) ContactDisplayDialog(availableAccounts, displayedAccounts, onlyContactsWithPhone, onSave = { accounts, phoneOnly ->
            contactDisplaySettings.save(accounts, phoneOnly); displayedAccounts = accounts; onlyContactsWithPhone = phoneOnly; showAccountFilter = false
        }, onDismiss = { showAccountFilter = false })
        fun call(video: Boolean, account: String? = null, number: String = input) {
            scope.launch {
                if (video && !graph.videoReady()) { message = "이 SIM 또는 기기에서 영상통화 지원을 확인할 수 없습니다"; return@launch }
                if (account == null) {
                    val accounts = graph.callAccounts()
                    val emergency = graph.isEmergency(number)
                    if (accounts.size > 1 && !emergency) { pendingVideo = video; pendingNumber = number; simChoices = accounts; return@launch }
                }
                val result = withContext(Dispatchers.IO) { graph.api.placeCall(PlaceCallRequest(number, video, account)) }
                message = when (result) {
                    is Outcome.Ok -> null
                    is Outcome.Err -> if (result.problem.reason == "STAGE2_INCALL_UI_REQUIRED") "통화 화면 연결 후 사용할 수 있습니다" else result.problem.reason
                }
            }
        }
        if (simChoices.isNotEmpty()) AlertDialog(onDismissRequest = { simChoices = emptyList() }, title = { Text("SIM 선택") }, text = { Column { simChoices.forEach { (id, label) -> TextButton(onClick = { simChoices = emptyList(); call(pendingVideo, id, pendingNumber) }) { Text(label) } } } }, confirmButton = {})
        fun openContactEditor(lookupKey: String? = null) {
            val editor = if (lookupKey == null) Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
                .putExtra(ContactsContract.Intents.Insert.PHONE, input.takeIf { tab == 1 }.orEmpty())
            else Intent(Intent.ACTION_EDIT).setDataAndType(
                android.net.Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKey),
                ContactsContract.Contacts.CONTENT_ITEM_TYPE)
            try { startActivity(editor) } catch (_: Exception) { message = "연락처 추가·수정을 지원하는 연락처 앱을 열 수 없습니다" }
        }
        selectedContactKey?.let { key -> ContactCard(key, resumeRevision.intValue,
            onDismiss = { selectedContactKey = null }, onEdit = { openContactEditor(key) },
            onNumberSelected = { input = it },
            onCall = { number, video -> call(video, number = number) }) }
        fun callPrimary(contact: ContactSearchRow) {
            scope.launch {
                when (val result = cardReader.read(contact.lookupKey)) {
                    is Outcome.Err -> message = result.problem.reason
                    is Outcome.Ok -> {
                        val number = kr.smartdialer.core.calling.ContactNumberRules.preferred(result.value.numbers.map { it.number }, primaryNumbers.saved(contact.lookupKey))
                        if (number == null) message = "발신할 전화번호가 없습니다"
                        else { input = number; call(false, number = number) }
                    }
                }
            }
        }
        Scaffold(modifier = Modifier.safeDrawingPadding(), bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface) { Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().height(74.dp).padding(horizontal = 8.dp)) {
                listOf("즐겨찾기", "다이얼러", "연락처", "녹음관리", "설정").forEachIndexed { index, label ->
                    TextButton(onClick = { tab = index; keypad = index == 1; search = "" }, modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.textButtonColors(contentColor = if (tab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            AppIcon(listOf("star", "grid", "contact", "record", "gear")[index])
                            Text(label, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
                }
            } }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(listOf("즐겨찾기", "전화", "연락처", "녹음관리", "설정")[tab], fontSize = 29.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (tab == 1) IconButton(onClick = { keypad = !keypad }) { AppIcon("grid", "키패드 접기 또는 펼치기") }
                    if (tab == 2) TextButton(onClick = { openContactEditor() }) { Text("연락처 추가") }
                    if (tab == 1) {
                        IconButton(onClick = {
                            if (searchKeyboardVisible) searchKeyboard?.hide()
                            else if (searchEditing) {
                                if (searchFocus.requestFocus()) searchKeyboard?.show()
                            } else searchEditing = true
                        }) { AppIcon("keyboard", if (searchKeyboardVisible) "키보드 내리기" else "키보드 올리기") }
                    }
                }
                when (tab) {
                    1 -> DialerSearch(search, { search = it }, Modifier.focusRequester(searchFocus), readOnly = !searchEditing)
                    2 -> DialerSearch(search, { search = it })
                }
                message?.let { text ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(text, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { message = null }) { Text("확인") }
                    }
                }
                if (tab == 4) SettingsScreen(graph)
                else if (tab == 0) FavoritesScreen(graph, onCall = { number, video -> call(video, number = number) }) { number -> input = number; tab = 1; keypad = true }
                else if (keypad) {
                    Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (input.isBlank() && search.isBlank()) Box(Modifier.fillMaxWidth().weight(1f)) {
                            LibraryScreen(graph, 1, search, onCall = { number, video -> call(video, number = number) }) { number -> input = number }
                        }
                        if (!permission) TextButton(onClick = { permissions.launch(Manifest.permission.READ_CONTACTS) }) { Text("연락처 검색 권한 허용") }
                        if (input.isNotBlank() || search.isNotBlank()) LazyColumn(Modifier.fillMaxWidth().weight(1f)) { items(contacts, key = { it.lookupKey }) { contact ->
                            TextButton(onClick = { selectedContactKey = contact.lookupKey }) { Text("${contact.name}  ${contact.numbers.firstOrNull().orEmpty()}", fontSize = (16 * sizes.searchScale).sp, lineHeight = (22 * sizes.searchScale).sp, fontWeight=sizes.searchWeight, fontFamily=LocalAppFonts.current.family(sizes.searchWeight)) }
                        }
                        }
                        if (!searchKeyboardVisible) {
                            val density = LocalDensity.current
                            var numberKeySize by remember { mutableStateOf(IntSize.Zero) }
                            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                                Spacer(Modifier.width(48.dp))
                                Text(input.ifEmpty { "번호를 입력하세요" }, Modifier.weight(1f), fontSize = if (input.isEmpty()) 13.sp else (28 * sizes.dialScale).sp, lineHeight = if(input.isEmpty()) 16.sp else (34 * sizes.dialScale).sp, fontWeight = sizes.dialWeight, fontFamily = LocalAppFonts.current.family(sizes.dialWeight), color = if (input.isEmpty()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
                                if (input.isNotEmpty()) Box(Modifier.size(48.dp).combinedClickable(onClick = { input = input.dropLast(1) }, onLongClick = { input = "" }), contentAlignment = Alignment.Center) { AppIcon("delete", "번호 지우기") }
                                else Spacer(Modifier.width(48.dp))
                            }
                            val keys = listOf("1" to "", "2" to "ABC", "3" to "DEF", "4" to "ㄱㅋ GHI", "5" to "ㄴㄹ JKL", "6" to "ㄷㅌ MNO", "7" to "ㅂㅍ PQRS", "8" to "ㅅㅎ TUV", "9" to "ㅈㅊ WXYZ", "*" to "", "0" to "ㅇㅁ +", "#" to "")
                            keys.chunked(3).forEach { row -> Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                row.forEach { (digit, letters) -> Column(Modifier.weight(1f).heightIn(min = 56.dp).then(if (digit == "1") Modifier.onSizeChanged { numberKeySize = it } else Modifier).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(23.dp)).combinedClickable(hapticFeedbackEnabled = false, onClick = { dialpadFeedback.press(feedbackView, digit.single()); input += digit }, onLongClick = {
                                    dialpadFeedback.press(feedbackView, digit.single())
                                    when (val action = SpeedDialPolicy.longPress(input, digit.single())) {
                                        is Outcome.Err -> message = "단축번호는 2~99입니다"
                                        is Outcome.Ok -> when (val value = action.value) {
                                            LongPressAction.InsertPlus -> input = "+"
                                            LongPressAction.Voicemail -> message = "음성사서함 설정을 확인하세요"
                                            is LongPressAction.SpeedDial -> scope.launch {
                                                try {
                                                    val entry = withContext(Dispatchers.IO) { graph.speedDials.list().firstOrNull { it.slot == value.slot } }
                                                    if (entry == null) message = "등록되지 않은 단축번호입니다. 즐겨찾기에서 등록하세요"
                                                    else { input = entry.normalizedNumber; message = "단축번호 ${value.slot}을 선택했습니다. 번호를 확인한 뒤 발신하세요" }
                                                } catch (_: Exception) { message = "단축번호를 불러오지 못했습니다" }
                                            }
                                        }
                                    }
                                }).padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                    if (digit == "*" || digit == "#") Box(Modifier.height(with(density) { (29 * sizes.dialScale).sp.toDp() }), contentAlignment = Alignment.Center) {
                                        DialpadSymbol(digit, scale = sizes.dialScale, symbolSize = with(density) { (27 * sizes.dialScale).sp.toDp() })
                                    } else Text(digit, fontSize = (27 * sizes.dialScale).sp, lineHeight = (29 * sizes.dialScale).sp, fontWeight = sizes.dialWeight, fontFamily = LocalAppFonts.current.family(sizes.dialWeight))
                                    Text(letters, modifier = Modifier.offset(y = (-5).dp), fontSize = (10 * sizes.searchScale).sp, lineHeight = (12 * sizes.searchScale).sp, fontWeight = sizes.searchWeight, fontFamily = LocalAppFonts.current.family(sizes.searchWeight), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } }
                            } }
                            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = {
                                    openContactEditor()
                                }) { AppIcon("addContact", "연락처 추가", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                // Keep the existing row slot so enlarging the call button does not move its neighbours.
                                Box(Modifier.width(112.dp).height(55.dp), contentAlignment = Alignment.Center) {
                                    val callWidth = with(density) { numberKeySize.width.toDp() * 1.5f }.takeIf { it > 0.dp } ?: 112.dp
                                    val callHeight = with(density) { numberKeySize.height.toDp() }.takeIf { it > 0.dp } ?: 56.dp
                                    Button(onClick = { call(false) }, modifier = Modifier.requiredSize(callWidth, callHeight), enabled = input.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color(0xFF159651), contentColor = androidx.compose.ui.graphics.Color.White, disabledContainerColor = androidx.compose.ui.graphics.Color(0xFF159651), disabledContentColor = androidx.compose.ui.graphics.Color.White)) { AppIcon("phone", "음성 발신", modifier = Modifier.size(26.dp)) }
                                }
                                IconButton(onClick = { if (videoReady) call(true) else message = "이 SIM 또는 기기에서 영상통화 지원을 확인할 수 없습니다" }) { AppIcon("video", "영상 발신", color = if (videoReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline) }
                            }
                        }
                    }
                } else if (tab == 2) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = permission && !contactsLoading, onClick = { showAccountFilter = true }) { Text("표시할 연락처") }
                        Spacer(Modifier.weight(1f))
                        Text(if (displayedAccounts == null) "모든 계정 · ${contacts.size}명" else "선택한 계정 · ${contacts.size}명", style = MaterialTheme.typography.bodySmall)
                    }
                    if (contactsLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(if (onlyContactsWithPhone) "전화번호 있는 연락처만 표시 중 · 이름을 누르면 연락처 카드" else "이름을 누르면 연락처 카드 · 전화 버튼은 주 번호로 발신", Modifier.padding(horizontal = 22.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
                    if (!permission) TextButton(onClick = { permissions.launch(Manifest.permission.READ_CONTACTS) }) { Text("연락처 권한 허용") }
                    else if (contacts.isEmpty() && !contactsLoading) QuietEmpty("contact", "표시할 연락처가 없습니다", "표시할 계정이나 검색어를 확인하거나 새 연락처를 추가하세요", Modifier.weight(1f))
                    else LazyColumn(Modifier.weight(1f), state = contactListState) { items(contacts, key = { it.lookupKey }) { contact ->
                        Surface(onClick = { selectedContactKey = contact.lookupKey }) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                ContactAvatar(contact.name)
                                Column(Modifier.weight(1f)) { Text(contact.name, fontSize = (16 * sizes.contactScale).sp, lineHeight = (22 * sizes.contactScale).sp, fontWeight=sizes.contactWeight,fontFamily=LocalAppFonts.current.family(sizes.contactWeight)); Text(contact.numbers.joinToString(), fontSize = (12 * sizes.contactScale).sp, lineHeight = (16 * sizes.contactScale).sp,fontWeight=sizes.contactWeight,fontFamily=LocalAppFonts.current.family(sizes.contactWeight), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                IconButton(enabled = contact.numbers.isNotEmpty(), onClick = { callPrimary(contact) }) { AppIcon("phone", "${contact.name} 주 번호로 전화") }
                            }
                        }
                    }
                        item(key = "contacts_list_end") {
                            Text("연락처 ${contacts.size}명 · 목록 끝", Modifier.fillMaxWidth().padding(20.dp), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                        }
                    }
                } else LibraryScreen(graph, tab, search, onCall = { number, video -> call(video, number = number) }) { number -> input = number; tab = 1; keypad = true }
            }
        }
    }
}
