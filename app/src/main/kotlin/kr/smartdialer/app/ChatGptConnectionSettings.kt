package kr.smartdialer.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kr.smartdialer.app.ai.ChatGptAuth
import kr.smartdialer.app.ai.ChatGptHttp

@Composable
fun ChatGptConnectionSettings(graph: AppGraph, locked: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("ChatGPT 연결 확인 중") }
    var loginStatus by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var models by remember { mutableStateOf<List<ChatGptAuth.Model>>(emptyList()) }
    var accounts by remember { mutableStateOf<List<ChatGptAuth.Model>>(emptyList()) }
    var selected by remember { mutableStateOf(graph.chatGpt.model()) }
    var chooseModel by remember { mutableStateOf(false) }
    var chooseAccount by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    var seenRevision by remember { mutableStateOf("") }
    fun task(block: suspend () -> Unit) { scope.launch {
        busy = true
        try { block() } catch(e: CancellationException) { throw e }
        catch(e: Exception) { message = ChatGptHttp.safeError(e) }
        finally { busy = false }
    } }
    suspend fun loadModels() {
        models = withContext(Dispatchers.IO) { ChatGptAuth.models(context) }
        message = "사용 가능한 모델 ${models.size}개를 불러왔습니다"
    }
    fun login(client: String?) {
        val activity = context.activity() ?: return
        graph.checks.invalidate("chatgpt")
        ChatGptAuth.login(activity, client) { }
    }
    LaunchedEffect(Unit) {
        ChatGptAuth.recoverLogin(context)
        while(isActive) {
            pending = ChatGptAuth.loginPending()
            loginStatus = ChatGptAuth.loginStatus()
            val info = withContext(Dispatchers.IO) { runCatching { Triple(ChatGptAuth.connectionStatus(context), ChatGptAuth.connected(context), ChatGptAuth.accounts(context)) } }
            info.onSuccess { (s, c, a) -> status = s; connected = c; accounts = a }
                .onFailure { status = "저장된 ChatGPT 인증을 읽지 못했습니다. 다시 로그인하세요"; connected = false }
            selected = graph.chatGpt.model()
            val revision = graph.chatGpt.configurationId()
            if(connected && !pending && seenRevision != revision && !busy) {
                seenRevision = revision
                models = emptyList()
                try { loadModels() } catch(e: CancellationException) { throw e } catch(e: Exception) { message = ChatGptHttp.safeError(e) }
            }
            delay(1000)
        }
    }
    SettingsNote("ChatGPT 계정으로 연결해 전사문을 요약하고 이 앱에 저장합니다. 사용량은 계정·워크스페이스 정책을 따릅니다.")
    Text(status, style = MaterialTheme.typography.bodyMedium)
    if(loginStatus.isNotBlank() && (pending || !loginStatus.startsWith("ChatGPT 연결 완료"))) Text(loginStatus, style = MaterialTheme.typography.bodySmall)
    Button(enabled = !locked && !busy && !pending, onClick = { task {
        val client = withContext(Dispatchers.IO) { ChatGptAuth.savedClient(context) }
        login(client)
    } }) { Text("Continue with ChatGPT") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !locked && !busy && !pending, onClick = { login(null) }) { Text("다른 계정 추가") }
        TextButton(enabled = !locked && !busy && !pending && accounts.isNotEmpty(), onClick = { chooseAccount = true }) { Text("저장된 계정 선택") }
    }
    if(pending) TextButton(onClick = { ChatGptAuth.cancelLogin() }) { Text("로그인 취소") }
    if(connected) {
        OutlinedButton(enabled = !locked && !busy && !pending, onClick = { task { loadModels(); chooseModel = true } }) { Text(if(selected.isBlank()) "요약 모델 선택" else "모델 변경 · $selected") }
        TextButton(enabled = !locked && !busy && !pending, onClick = { task {
            graph.checks.invalidate("chatgpt")
            message = withContext(Dispatchers.IO) { ChatGptAuth.signOut(context) }
            models = emptyList()
        } }) { Text("ChatGPT 로그아웃") }
    }
    if(message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    SettingsNote("녹음 파일은 전송하지 않습니다. 기기에서 만든 전사문과 기존 통화 요약 프롬프트를 사용합니다.")
    if(chooseModel) AlertDialog(onDismissRequest = { chooseModel = false }, title = { Text("ChatGPT 요약 모델") }, text = {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            models.forEach { model -> TextButton(onClick = {
                graph.chatGpt.selectModel(model); graph.checks.invalidate("chatgpt")
                selected = model.id(); chooseModel = false
            }) { Text(model.label()) } }
        }
    }, confirmButton = { TextButton(onClick = { chooseModel = false }) { Text("닫기") } })
    if(chooseAccount) AlertDialog(onDismissRequest = { chooseAccount = false }, title = { Text("저장된 ChatGPT 계정") }, text = {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            accounts.forEach { account -> TextButton(onClick = { chooseAccount = false; login(account.id()) }) { Text(account.label()) } }
        }
    }, confirmButton = { TextButton(onClick = { chooseAccount = false }) { Text("닫기") } })
}

private fun Context.activity(): Activity? = when(this) {
    is Activity -> this
    is ContextWrapper -> baseContext.takeIf { it !== this }?.activity()
    else -> null
}
