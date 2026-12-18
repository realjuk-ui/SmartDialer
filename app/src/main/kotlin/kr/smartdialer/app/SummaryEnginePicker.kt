package kr.smartdialer.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.smartdialer.core.model.*

@Composable fun SummaryEnginePicker(graph: AppGraph, onConfirm: (String)->Unit, onDismiss: ()->Unit) {
    var caps by remember { mutableStateOf<Map<String,Capability>>(emptyMap()) }
    LaunchedEffect(Unit) { caps=summaryOptions.associate { (id,_) -> id to graph.summaryEngine.capabilityFor("ko-KR",id) } }
    AlertDialog(onDismissRequest=onDismiss,title={Text("이번 요약 엔진 선택")},text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState())) {
        summaryOptions.forEach { (id,label) ->
            TextButton(enabled=caps[id]?.ready==true,onClick={onConfirm(id)}) { Text(label) }
            Text(caps[id]?.reason ?: "상태 확인 중",style=MaterialTheme.typography.bodySmall)
        }
        Text("선택할 수 없으면 AI 요약 설정에서 모델 준비와 실행 테스트를 진행하세요.")
    }},confirmButton={TextButton(onClick=onDismiss){Text("닫기")}})
}
