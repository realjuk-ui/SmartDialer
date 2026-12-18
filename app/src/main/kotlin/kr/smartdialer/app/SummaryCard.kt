package kr.smartdialer.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kr.smartdialer.core.model.Evidence
import kr.smartdialer.core.model.FollowUp
import kr.smartdialer.data.db.SummaryEntity

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun SummaryCard(summary: SummaryEntity, storedActions: List<FollowUp>) {
    val context = LocalContext.current
    val content = remember(summary.resultJson, summary.editedJson, storedActions) {
        SummaryPresentation.parse(summary.editedJson ?: summary.resultJson, storedActions)
    }
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${summary.model} · 전사 v${summary.sourceVersion}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ResultTimestamp("요약 생성", summary.createdAtMs)
        if (content == null) {
            Text("저장된 요약을 표시할 수 없습니다.", color = MaterialTheme.colorScheme.error)
        } else {
            if(content.formattedText!=null) {
                FormattedSummary(content.formattedText)
            } else {
            if (content.highlights.isNotEmpty()) {
                SummaryHeading("핵심 요약")
                content.highlights.forEachIndexed { index, point ->
                    Column { Text("${index + 1}. ${point.text}"); SummaryEvidence(point.evidence) }
                }
            }
            if (content.details.isNotEmpty()) {
                HorizontalDivider(); SummaryHeading("상세 내용")
                content.details.forEach { point -> Column { Text("• ${point.text}"); SummaryEvidence(point.evidence) } }
            }
            HorizontalDivider(); SummaryHeading("후속 조치")
            if (content.actions.isEmpty()) Text("확인된 후속 조치가 없습니다", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content.actions.forEach { action -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("• ${action.text}")
                val metadata = listOfNotNull(action.assignee?.let { "담당: $it" }, action.dueIso?.let { "기한: $it" }).joinToString(" · ")
                if (metadata.isNotEmpty()) Text(metadata, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SummaryEvidence(action.evidence)
            } }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("통화 요약", content.plainText())) }) { Text("요약 복사") }
                TextButton(onClick = { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, content.plainText()), "요약 공유")) }) { Text("요약 공유") }
            }
        }
    } }
}

@Composable private fun SummaryHeading(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

@Composable private fun SummaryEvidence(evidence: List<Evidence>) {
    if (evidence.isEmpty()) return
    var expanded by remember(evidence) { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "원문 근거 접기" else "원문 근거 보기") }
    if (expanded) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        evidence.forEach { source ->
            Text("“${source.quote}”", style = MaterialTheme.typography.bodySmall)
            Text("전사 ${source.segmentIndex + 1}구간", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun FormattedSummary(text:String) {
    text.lines().filter{it.isNotBlank()}.forEach { line ->
        when {
            line.startsWith("### ")->SummaryHeading(line.removePrefix("### "))
            line.startsWith("[")&&line.endsWith("]")->SummaryHeading(line.removeSurrounding("[","]"))
            else->Text(line)
        }
    }
}
