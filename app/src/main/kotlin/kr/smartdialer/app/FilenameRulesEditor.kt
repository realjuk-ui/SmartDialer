package kr.smartdialer.app

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.smartdialer.core.recording.RecordingFileRules as Rules
import java.util.UUID

@Composable
fun FilenameRulesEditor(prefs: SharedPreferences) {
    var rules by remember { mutableStateOf(RecordingRuleStore.load(prefs)) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var pattern by rememberSaveable { mutableStateOf(Rules.DEFAULT_PATTERN) }
    var shortYear by rememberSaveable { mutableStateOf(false) }
    var template by rememberSaveable { mutableStateOf(prefs.getString("template", Rules.DEFAULT_NAME)!!) }
    var example by rememberSaveable { mutableStateOf("김민수_01012345678_20261130_143025.m4a") }
    var message by remember { mutableStateOf("") }
    fun save(next: List<Rules.Rule>) {
        try { RecordingRuleStore.save(prefs, next); rules = next; message = "규칙 목록 저장됨" }
        catch (_: Exception) { message = "규칙을 확인하세요. 최대 50개이며 날짜·시간 및 번호 또는 연락처 이름 그룹이 필요합니다" }
    }
    SettingsBanner("여러 규칙 자동 판별", "활성화한 규칙을 모두 비교합니다. 해석이 일치할 때만 분류하며, 충돌·불완전·미일치는 ROOT에서 원래 이름을 유지합니다.")
    Text("등록 규칙 ${rules.size}개 · 활성 ${rules.count { it.enabled }}개", style = MaterialTheme.typography.titleSmall)
    rules.forEach { rule ->
        OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
            SettingsToggleRow(rule.name, if(rule.shortYear) "6자리 날짜 · 2000~2099년" else "8자리 날짜", rule.enabled) { enabled -> save(rules.map { if(it.id == rule.id) it.copy(enabled = enabled) else it }) }
            Row {
                TextButton(onClick = { editId = rule.id; name = rule.name; pattern = rule.pattern; shortYear = rule.shortYear; showEditor = true }) { Text("수정") }
                TextButton(onClick = { save(rules.filterNot { it.id == rule.id }); if(editId == rule.id) { editId = null; name = "" } }) { Text("삭제") }
            }
        } }
    }
    TextButton(onClick = { save(rules + Rules.presets().filter { preset -> rules.none { it.id == preset.id } }) }) { Text("기본 규칙 추가") }
    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { editId = null; name = ""; pattern = Rules.DEFAULT_PATTERN; shortYear = false; showEditor = true }) { AppIcon("plus"); Spacer(Modifier.width(8.dp)); Text("새 규칙 등록") }
    if(showEditor) { SettingsSection(if(editId == null) "새 규칙 등록" else "규칙 수정") {
    OutlinedTextField(name, { name = it.take(80) }, label = { Text("규칙 이름") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(pattern, { pattern = it.take(1000) }, label = { Text("파일명 정규식") }, modifier = Modifier.fillMaxWidth())
    Text("필수 그룹: (?<number>…) 또는 (?<contact>…), 그리고 (?<date>…), (?<time>…)\n이름만 있으면 현재 주소록에서 단일 번호 확인 · 시간 HHmm 또는 HHmmss · 분 단위는 초를 00으로 정리", style = MaterialTheme.typography.bodySmall)
    SettingsToggleRow("6자리 날짜 사용", "yyMMdd · 2000~2099년", shortYear) { shortYear = it }
    Button(modifier = Modifier.fillMaxWidth(), onClick = {
        val rule = Rules.Rule(editId ?: UUID.randomUUID().toString(), name.trim(), pattern, shortYear, rules.firstOrNull { it.id == editId }?.enabled ?: true)
        try {
            Rules.validate(rule)
            val next = if(editId == null) rules + rule else rules.map { if(it.id == editId) rule else it }
            RecordingRuleStore.save(prefs, next); rules = next; editId = null; name = ""; showEditor = false; message = "규칙 저장됨"
        } catch (_: Exception) { message = "이름과 정규식, date/time 및 number 또는 contact 그룹을 입력하세요 (최대 50개)" }
    }) { Text(if(editId == null) "규칙 등록" else "수정 저장") }
    TextButton(onClick = { showEditor = false; editId = null; name = "" }) { Text("편집 닫기") }
    } }
    SettingsSection("저장 파일명") {
    OutlinedTextField(template, { template = it }, label = { Text("분류 후 저장 파일명 · 확장자 자동 유지") }, modifier = Modifier.fillMaxWidth())
    Text("사용 가능: {name}, {number}, {datetime}", style = MaterialTheme.typography.bodySmall)
    TextButton(onClick = {
        try {
            require(template.isNotBlank() && template.length <= 150 && template.contains("{number}") && template.contains("{datetime}"))
            require(Regex("\\{[^}]+}").findAll(template).all { it.value in setOf("{name}", "{number}", "{datetime}") })
            check(prefs.edit().putString("template", template).commit()); message = "저장 파일명 규칙 저장됨"
        } catch (_: Exception) { message = "저장명에 번호·일시가 필요하며 지원하는 치환자만 사용할 수 있습니다" }
    }) { Text("저장 파일명 규칙 저장") }
    }
    SettingsSection("판별 테스트") {
    OutlinedTextField(example, { example = it }, label = { Text("혼합 규칙 판별 테스트용 파일명") }, modifier = Modifier.fillMaxWidth())
    TextButton(onClick = {
        val result = Rules.detect(example, rules)
        message = result.reason + "\n번호: ${result.parsed.number ?: "미확인"}\n통화일시: ${result.parsed.timeMs?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) } ?: "미확인"}" +
            if(result.contactLabel != null) "\n연락처 이름: ${result.contactLabel}\n가져오기 분석에서 현재 주소록과 대조한 뒤 분류합니다" else if(!result.confirmed) "\nROOT / 원래 이름 유지" else ""
    }) { Text("등록된 전체 규칙으로 판별") }
    }
    if(message.isNotBlank()) Text(message)
}
