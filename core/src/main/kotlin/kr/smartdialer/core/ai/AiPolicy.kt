package kr.smartdialer.core.ai

import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.SpeechCapability

object AiPolicy {
    fun blocked(kind: JobKind, state: RuntimeState, bulk: Boolean): String? = when {
        !state.callsKnown -> "CALL_STATE_UNKNOWN"
        state.callCount > 0 -> "CALL_IN_PROGRESS"
        state.lowBattery -> "LOW_BATTERY"
        state.thermalSevere -> "THERMAL_LIMIT"
        bulk && !state.charging -> "WAITING_FOR_CHARGER"
        kind != JobKind.TRANSCRIBE && (!state.foreground || !state.screenOn) -> "FOREGROUND_REQUIRED"
        else -> null
    }
    fun speechOrder(capabilities: List<SpeechCapability>, language: String): List<SpeechEngine> =
        listOf(SpeechEngine.WHISPER_SMALL, SpeechEngine.MLKIT_ADVANCED, SpeechEngine.MLKIT_BASIC, SpeechEngine.GOOGLE_ON_DEVICE).filter { engine -> capabilities.any {
            it.engine == engine && it.capability.ready && it.fileInput && language in it.languages
        } }
    fun validTranscript(result: TranscriptResult): Boolean = result.segments.isNotEmpty() &&
        result.segments.map { it.index }.distinct().size == result.segments.size && result.segments.all {
            it.index >= 0 && it.text.isNotBlank() && (it.startMs == null || it.startMs >= 0) &&
                (it.endMs == null || (it.startMs != null && it.endMs >= it.startMs))
        }
    /** Structural evidence checks, not a semantic guarantee against model hallucinations. */
    fun validSummary(summary: SummaryResult, transcript: TranscriptResult): Boolean {
        if(summary.formattedText != null) return summary.model.isNotBlank() && summary.modelVersion.isNotBlank() &&
            summary.highlights.isEmpty() && summary.details.isEmpty() && summary.actions.isEmpty() &&
            SummaryFormatting.valid(summary.format.orEmpty(), summary.formattedText)
        val segments = transcript.segments.associateBy { it.index }
        fun validEvidence(evidence: List<Evidence>) = evidence.isNotEmpty() && evidence.all {
            it.quote.isNotBlank() && segments[it.segmentIndex]?.text?.contains(it.quote) == true
        }
        return summary.model.isNotBlank() && summary.modelVersion.isNotBlank() &&
            summary.highlights.size in 3..5 && (summary.highlights + summary.details).all {
                it.text.isNotBlank() && validEvidence(it.evidence)
            } && summary.actions.all { it.text.isNotBlank() && validEvidence(it.evidence) }
    }
}
