package kr.smartdialer.app

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kr.smartdialer.core.model.Outcome

@Composable fun SettingsScreen(graph: AppGraph) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("features", 0)
    val scope = rememberCoroutineScope()
    var recording by remember { mutableStateOf(prefs.getBoolean("auto_record", false)) }
    var adb by remember { mutableStateOf<Boolean?>(null) }
    var server by remember { mutableStateOf<Boolean?>(null) }
    var registration by remember { mutableStateOf("IMS 등록 미확인") }
    var observedAt by remember { mutableStateOf("") }
    val phonePermission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { refreshResult -> if(refreshResult) registration = "새로고침하여 등록 상태를 확인하세요" }
    var ims by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val preparation by graph.automaticPreparation.collectAsState()
    var defaultDialer by remember { mutableStateOf(AppSetup.isDefault(context)) }
    val defaultAppRequest = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        defaultDialer = AppSetup.isDefault(context)
        message = if(defaultDialer) "기본 전화 앱으로 설정되었습니다" else "기본 전화 앱이 지정되지 않았습니다"
        refresh++
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    fun open(section: String) { context.startActivity(Intent(context, FeaturesActivity::class.java).putExtra("section", section)) }
    LaunchedEffect(refresh) {
        defaultDialer = AppSetup.isDefault(context)
        recording = prefs.getBoolean("auto_record", false)
        val serverLease = graph.holdSettingsServer()
        try {
            val ready = graph.awaitSettingsPreparation(retry = refresh > 0)
            if (ready is Outcome.Err) { message = ready.problem.reason; return@LaunchedEffect }
            message = ""
            registration = readImsRegistrationStatus(context, graph)
            observedAt = java.text.DateFormat.getTimeInstance().format(java.util.Date())
            ims = ImsProfiles.active(context, graph)
            val control = graph.automation.status()
            adb = control.usb?.let { usb -> control.wireless?.let { usb || it } }
            server = control.serverRunning
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { ims = null; adb = null; server = null; message = "권한 서비스 연결을 확인하세요" }
        finally { serverLease.close() }
    }
    @Composable fun Feature(label: String, checked: Boolean?, action: (Boolean) -> Unit, detail: () -> Unit) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(39.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    AppIcon(when(label) { "IMS" -> "signal"; "SHIZUKU" -> "shield"; "디버깅" -> "code"; else -> "record" }, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(21.dp))
                }
                Column(Modifier.weight(1f)) { Text(label, style = MaterialTheme.typography.titleSmall); Text(when(checked) { true -> if (label == "녹음") "자동녹음 사용 중" else "사용 중"; false -> "사용 안 함"; null -> "상태 미확인" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                DialerSwitch(checked == true, action, enabled = !busy, modifier = Modifier.scale(.8f))
                IconButton(onClick = detail, modifier = Modifier.size(36.dp).semanticsLabel("$label 상세설정")) { AppIcon("gear", color = MaterialTheme.colorScheme.outline, modifier = Modifier.size(19.dp)) }
            }
            if (label != "디버깅") HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        if (preparation.busy) { Text("Shizuku 준비 중 · 완료 후 상태를 조회합니다"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
        Text("필요한 기능을 한눈에 관리하세요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 24.dp))
        Text("상태", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 10.dp))
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("IMS 등록 상태", style = MaterialTheme.typography.titleSmall)
                Text(registration, style = MaterialTheme.typography.bodyMedium)
                if(observedAt.isNotEmpty()) Text("확인 시각 ${observedAt}", style = MaterialTheme.typography.labelSmall)
                Row {
                    TextButton(onClick = { refresh++ }) { Text("상태 새로고침") }
                    TextButton(onClick = { phonePermission.launch(android.Manifest.permission.READ_PHONE_STATE) }) { Text("전화 상태 권한") }
                }
                Text("설정 활성화와 실제 IMS 등록은 별개입니다.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Surface(shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) { Column {
        Feature("IMS", ims, { on -> scope.launch {
            busy = true
            val serverLease = graph.holdSettingsServer()
            try {
                when (val ready = graph.awaitSettingsPreparation(retry = true)) {
                    is Outcome.Err -> { message = ready.problem.reason; return@launch }
                    else -> Unit
                }
                message = ImsProfiles.set(context, graph, on); ims = ImsProfiles.active(context, graph)
            }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "IMS 설정 연결을 확인하세요"; ims = null }
            finally { serverLease.close(); busy = false }
            if (ims == null) context.startActivity(Intent(context, ImsSettingsActivity::class.java))
        } }, { context.startActivity(Intent(context, ImsSettingsActivity::class.java)) })
        Feature("녹음", recording, { if (it) consent = true else { recording = false; prefs.edit().putBoolean("auto_record", false).apply() } }, { open("record") })
        Feature("디버깅", adb, { on -> scope.launch {
            busy = true
            try {
                if (on) {
                    if (!graph.runtimeState.snapshot().idle) message = "통화 중이거나 상태 미확인입니다"
                    else { val result = graph.automation.start(); message = if (result is Outcome.Err) result.problem.reason else "Shizuku 연결·디버깅 ON 적용됨" }
                } else { val result = graph.automation.stop(manual = true); message = if (result is Outcome.Err) result.problem.reason else "Shizuku 종료·USB·무선 OFF 적용됨" }
                val result = graph.automation.status(); adb = result.usb?.let { usb -> result.wireless?.let { usb || it } }; server = result.serverRunning
            } finally { busy = false }
        } }, { context.startActivity(Intent(context, DeviceControlActivity::class.java)) })

        } }
        Text("앱 설정", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 28.dp, bottom = 12.dp))
        @Composable fun Menu(icon: String, text: String, action: () -> Unit) {
            Surface(onClick = action) { Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AppIcon(icon, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                AppIcon("chevron", color = MaterialTheme.colorScheme.outline, modifier = Modifier.size(16.dp))
            } }
        }
        Menu("sparkle", "외관 설정") { open("appearance") }
        Menu("phone", "통화 알림 및 진동") { open("call_alerts") }
        Menu("shield", "자동화") { open("automation") }
        Menu("sparkle", "AI") { open("ai") }
        SettingsSection("기본 앱 및 권한") {
            SettingsLinkRow("phone", "기본 전화 앱으로 설정", if(defaultDialer) "현재 기본 전화 앱: Smart Dialer" else "현재 기본 전화 앱이 아닙니다") {
                try { defaultAppRequest.launch(AppSetup.roleIntent(context)) } catch (_: Exception) { message = "기본 앱 설정 화면을 열 수 없습니다" }
            }
            SettingsLinkRow("shield", "권한 및 초기 설정", "전화 · 연락처 · 녹음 · 카메라 · 알림") { context.startActivity(Intent(context, SetupActivity::class.java)) }
        }
        Text("Smart Dialer · 모든 순간을 또렷하게", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 30.dp))
    }
    if (consent) AlertDialog(onDismissRequest = { consent = false }, title = { Text("자동녹음 사용") }, text = { Text("녹음 동의 및 기기 지원이 필요합니다. 이 설정만으로 Pixel 양방향 녹음이 보장되지는 않습니다.") }, confirmButton = { TextButton(onClick = { recording = true; prefs.edit().putBoolean("auto_record", true).apply(); consent = false }) { Text("활성화") } }, dismissButton = { TextButton(onClick = { consent = false }) { Text("취소") } })
}

private fun Modifier.semanticsLabel(label: String) = this.then(Modifier.semantics { contentDescription = label })

