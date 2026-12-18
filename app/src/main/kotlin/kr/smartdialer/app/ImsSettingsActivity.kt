package kr.smartdialer.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.telephony.SubscriptionManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kr.smartdialer.platform.ims.ImsOptionSchema

class ImsSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as DialerApplication).graph
        val keys = linkedMapOf("VOLTE" to "carrier_volte_available_bool", "VONR" to "vonr_enabled_bool", "VT" to "carrier_vt_available_bool", "CROSS SIM CALLING" to "carrier_cross_sim_ims_available_bool", "UT 서비스" to "carrier_supports_ss_over_ut_bool")
        val nrKey = "carrier_nr_availabilities_int_array"
        val agentKey = "ims.ims_user_agent_string"
        setContent { SmartDialerTheme {
            val scope = rememberCoroutineScope()
            var subId by remember { mutableIntStateOf(-1) }
            var values by remember { mutableStateOf(Bundle()) }
            var edits by remember { mutableStateOf(ImsOptionSchema.viltePreset()) }
            var overrides by remember { mutableStateOf(Bundle()) }
            var search by remember { mutableStateOf("") }
            var expertExpanded by remember { mutableStateOf(false) }
            var agent by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var confirm by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("SIM을 선택하고 현재 설정을 조회하세요") }
            fun load(apply: Boolean) { scope.launch {
                busy = true
                val serverLease = graph.holdSettingsServer()
                try {
                    if (apply && !graph.runtimeState.snapshot().idle) { message = "통화 중이거나 통화 상태 미확인입니다"; return@launch }
                    when (val ready = graph.awaitSettingsPreparation(retry = true)) {
                        is kr.smartdialer.core.model.Outcome.Err -> { message = ready.problem.reason; return@launch }
                        else -> Unit
                    }
                    val service = graph.debug.service()
                    if (service == null) { message = "Shizuku 연결 및 승인이 필요합니다"; return@launch }
                    val before = if (apply) withContext(Dispatchers.IO) { service.imsOptions(subId, Bundle(), false) } else Bundle()
                    val requested = Bundle(edits)
                    if (apply && agent.isNotBlank() && agent != values.getString(agentKey)) requested.putString(agentKey, agent.trim())
                    val patch = if (apply) ImsOptionSchema.withSystemVolteToggle(ImsOptionSchema.withPreservedVilteSettings(requested, before), before.getBoolean(ImsOptionSchema.VOLTE)) else Bundle()
                    if (apply) {
                        if (before.containsKey("error")) { message = before.getString("error").orEmpty(); return@launch }
                        withContext(Dispatchers.IO) { ImsProfiles.capture(this@ImsSettingsActivity, subId, before) }
                    }
                    val actual = withContext(Dispatchers.IO) { service.imsOptions(subId, patch, apply) }
                    if (actual.containsKey("error")) { message = actual.getString("error").orEmpty(); return@launch }
                    val verified = ImsOptionSchema.matches(actual, patch)
                    if (apply && verified) withContext(Dispatchers.IO) { ImsProfiles.remember(this@ImsSettingsActivity, subId, before, actual, patch) }
                    overrides = withContext(Dispatchers.IO) { ImsProfiles.overrides(this@ImsSettingsActivity, subId) }
                    values = actual
                    edits = if (!apply) ImsOptionSchema.vilteDefaults(overrides) else if (verified) Bundle() else Bundle(patch)
                    agent = actual.getString(agentKey).orEmpty()
                    message = if (!apply) "현재 설정 조회됨 · 저장 이력이 없는 ViLTE 항목은 기본값으로 입력했습니다. 변경 설정 적용을 눌러 반영하세요" else if (verified) "요청 설정 재조회 및 사용자 오버라이드 저장 확인됨 · 실제 IMS 등록/통화 성공은 별도로 확인하세요" else "일부 값의 적용을 확인하지 못했습니다 · 오버라이드를 저장하지 않았습니다"
                } catch (e: CancellationException) { throw e } catch (_: Exception) { message = "IMS 설정 처리 또는 저장에 실패했습니다. 다시 조회한 뒤 권한 서버와 OS API를 확인하세요" } finally { serverLease.close(); busy = false }
            } }
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                DetailHeader("IMS 설정", onBack = { finish() })
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsNote(message)
                SettingsSection("적용할 SIM") {
                val subscriptions = if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) try { getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty() } catch (_: Exception) { emptyList() } else emptyList()
                if (subscriptions.isEmpty()) SettingsNote("전화 상태 권한 또는 활성 SIM이 필요합니다")
                subscriptions.forEach { sub -> Row { RadioButton(subId == sub.subscriptionId, { subId = sub.subscriptionId; values = Bundle(); agent = ""; overrides = ImsProfiles.overrides(this@ImsSettingsActivity, subId); edits = ImsOptionSchema.vilteDefaults(overrides); message = "선택한 SIM의 현재 설정을 조회하세요" }, enabled = !busy); Text("SIM ${sub.simSlotIndex + 1} · ${sub.carrierName}") } }
                OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && subId >= 0, onClick = { load(false) }) { Text("현재 설정 조회") }
                }
                SettingsSection("통화 서비스") {
                keys.forEach { (label, key) ->
                    SettingsToggleRow(label, if (!values.containsKey(key)) "조회 필요 또는 미지원" else when(label) { "VOLTE" -> "LTE 음성통화"; "VONR" -> "5G 음성통화"; "VT" -> "영상통화"; "UT 서비스" -> "IMS 부가 서비스"; else -> "다른 SIM의 데이터로 통화" }, if (edits.containsKey(key)) edits.getBoolean(key) else values.getBoolean(key), enabled = !busy && values.containsKey(key)) { on -> edits = Bundle(edits).apply { putBoolean(key, on) } }
                    if(label != "UT 서비스") HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                }
                SettingsSection("5G NR/SA") {
                listOf("NSA" to 1, "SA" to 2).forEach { (label, mode) ->
                    val modes = (if (edits.containsKey(nrKey)) edits.getIntArray(nrKey) else values.getIntArray(nrKey))?.toSet().orEmpty()
                    SettingsToggleRow(label, if(mode == 1) "LTE와 함께 사용하는 5G" else "독립형 5G", mode in modes, enabled = !busy && values.containsKey(nrKey)) { on -> edits = Bundle(edits).apply { putIntArray(nrKey, (if (on) modes + mode else modes - mode).sorted().toIntArray()) } }
                }
                }
                SettingsSection("IMS USER AGENT") {
                OutlinedTextField(agent, { agent = it.take(256) }, label = { Text("IMS USER AGENT") }, singleLine = true, enabled = !busy && values.containsKey(agentKey), modifier = Modifier.fillMaxWidth())
                }
                OutlinedButton(onClick = { expertExpanded = !expertExpanded }, modifier = Modifier.fillMaxWidth()
                    .semantics { stateDescription = if (expertExpanded) "펼쳐짐" else "접힘" }) {
                    Text("Expert Mode · ViLTE", modifier = Modifier.weight(1f))
                    AppIcon("chevron", modifier = Modifier.size(18.dp).rotate(if (expertExpanded) 270f else 90f))
                }
                if (expertExpanded) {
                SettingsSection("") {
                    SettingsNote("VoLTE·영상통화 사용은 위 통화 서비스에서 설정합니다. 아래 4개 항목은 Boolean 타입이며, 저장 이력이 없으면 기본값으로 입력합니다. 초기화는 VoLTE·영상통화를 포함한 6개 항목에 적용됩니다.")
                    OutlinedTextField(search, { search = it }, label = { Text("CarrierConfig 키 검색") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && !values.isEmpty, onClick = {
                        edits = Bundle(edits).apply { putAll(ImsOptionSchema.viltePreset()) }
                        message = "ViLTE 6개 항목을 기본값으로 초기화했습니다 · User Agent는 유지됩니다. 변경 설정 적용을 눌러 저장하세요"
                    }) { Text("기본값으로 초기화") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !busy && !values.isEmpty, onClick = {
                        edits = Bundle(edits).apply {
                            ImsOptionSchema.vilteValues.keys.forEach(::remove)
                            putAll(ImsOptionSchema.videoExtrasPreset())
                        }
                        message = "추가 2개 값 입력됨 · 기존 ViLTE 및 User Agent 값은 유지됩니다. 변경 설정 적용을 누르세요"
                    }) { Text("추가 2개만 입력 · 기존 값 유지") }
                    val labels = mapOf(ImsOptionSchema.VOLTE to "VoLTE 사용", ImsOptionSchema.VT to "영상통화 사용",
                        ImsOptionSchema.IGNORE_VIDEO_DATA_CHANGE to "데이터 스위치 변경 시 VT 등록 유지", ImsOptionSchema.VIDEO_CONFERENCE to "다자간 영상통화 지원",
                        ImsOptionSchema.VIDEO_PAUSE to "영상 일시정지 지원 요청", ImsOptionSchema.VIDEO_DATA_USAGE to "영상통화 데이터 사용량 기능 요청")
                    val filtered = ImsOptionSchema.vilteValues.filter { (key, _) ->
                        key != ImsOptionSchema.VOLTE && key != ImsOptionSchema.VT &&
                            (key.contains(search.trim(), ignoreCase = true) || labels.getValue(key).contains(search.trim(), ignoreCase = true))
                    }
                    if (filtered.isEmpty()) SettingsNote("일치하는 ViLTE 키가 없습니다")
                    filtered.forEach { (key, recommended) ->
                        Text(key, style = MaterialTheme.typography.bodySmall)
                        SettingsToggleRow(labels.getValue(key), "Boolean · 기본값 $recommended · 현재값 ${if (values.containsKey(key)) values.getBoolean(key).toString() else if (values.isEmpty) "미조회" else "미설정 · 추가 가능"}",
                            if (edits.containsKey(key)) edits.getBoolean(key) else values.getBoolean(key, overrides.getBoolean(key, recommended)), enabled = !busy && !values.isEmpty) { on ->
                            edits = Bundle(edits).apply { putBoolean(key, on) }
                        }
                    }
                    SettingsNote("데이터 스위치 변경에 따른 VT 등록 해제를 무시하도록 요청합니다. 데이터 한도·통신사 정책에 따른 실제 영상 유지 여부는 별도 확인이 필요합니다. 다자간 영상통화 권장값은 false입니다.")
                    SettingsNote("추가 2개 키는 기존 값이 없어도 입력할 수 있습니다. 오버라이드 저장과 해당 키의 실제 OS·통신사 동작 지원 여부는 별개입니다.")
                }
                SettingsSection("사용자 오버라이드 (Override)") {
                    if (overrides.isEmpty) SettingsNote("이 앱에서 저장한 오버라이드가 없습니다")
                    overrides.keySet().sorted().forEach { key ->
                        val saved = when (val value = overrides.get(key)) { is IntArray -> value.joinToString(", "); else -> value.toString() }
                        val matches = values.containsKey(key) && when (val value = overrides.get(key)) {
                            is IntArray -> values.getIntArray(key)?.contentEquals(value) == true
                            else -> values.get(key) == value
                        }
                        Text(key, style = MaterialTheme.typography.bodySmall)
                        Text("$saved · ${if (values.isEmpty) "현재값 미조회" else if (matches) "현재값 일치" else "현재값 불일치/미지원"}", style = MaterialTheme.typography.bodyMedium)
                    }
                    SettingsNote("선택한 SIM에 대해 적용 후 재조회가 일치한 요청만 앱에 저장합니다. 재부팅 후에는 IMS 사용자 설정을 다시 적용해야 할 수 있습니다.")
                }
                }
                val needsSystemToggle = values.getBoolean(ImsOptionSchema.VOLTE) &&
                    (values.getBoolean(ImsOptionSchema.HIDE_VOLTE, true) || !values.getBoolean(ImsOptionSchema.EDITABLE_VOLTE))
                Button(modifier = Modifier.fillMaxWidth(), enabled = !busy && subId >= 0 && !values.isEmpty && (edits.size() > 0 || needsSystemToggle || agent.isNotBlank() && agent != values.getString(agentKey)), onClick = { confirm = true }) { Text("변경 설정 적용") }
                SettingsNote("VoLTE를 켜서 적용하면 네트워크 및 인터넷 → SIM의 기본 VoLTE 토글 표시·변경 허용도 함께 요청합니다. 기기의 설정 앱에 따라 표시 이름이나 노출 여부가 달라질 수 있습니다.")
                SettingsNote("SIM별 임시 설정입니다. 설정 적용과 실제 IMS 등록은 별개입니다.")
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            }
            if (confirm) AlertDialog(onDismissRequest = { confirm = false }, text = { Text("선택한 SIM의 변경 항목을 적용하고 다시 조회합니다.") }, confirmButton = { TextButton(onClick = { confirm = false; load(true) }) { Text("적용") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("취소") } })
        } }
    }
}
