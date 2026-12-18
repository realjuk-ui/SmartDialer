package kr.smartdialer.app

import androidx.compose.runtime.*

@Composable fun AutoAiSettings(graph: AppGraph) {
    var transcribe by remember { mutableStateOf(graph.autoTranscribe()) }
    var summary by remember { mutableStateOf(graph.autoSummary()) }
    SettingsSection("자동 처리") {
        SettingsToggleRow("자동 전사", "새 녹음·가져오기에서 테스트를 통과한 기본 엔진 사용", transcribe) { transcribe=it; graph.setAutomatic("auto_transcribe",it) }
        SettingsToggleRow("자동 요약", "전사문이 있는 대상만 처리 · 수동 전사 후에도 이 설정 적용", summary) { summary=it; graph.setAutomatic("auto_summary",it) }
        SettingsNote("자동 처리를 꺼도 조회·재생과 개별 수동 실행은 가능합니다. 다시 켜도 과거 자료 전체를 처리하지 않습니다. 이미 진행 중인 자동 작업은 중단하며 기존 결과는 보존합니다.")
    }
}
