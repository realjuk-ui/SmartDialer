package kr.smartdialer.app

import kotlin.test.*
import org.junit.Test

class SummaryPresentationTest {
    @Test fun persistedSummaryAndSeparatelyStoredActionsBecomeReadableContent() {
        val action = SummaryPresentation.action("견적 보내기", "담당자", "2026-12-01", """[{"segmentIndex":2,"quote":"견적을 보내겠습니다"}]""")
        val content = assertNotNull(SummaryPresentation.parse("""{"highlights":[{"text":"견적 전달을 요청했다","evidence":[{"segmentIndex":0,"quote":"견적 부탁합니다"}]}],"details":[{"text":"범위를 협의했다","evidence":[]}]}""", listOf(action)))
        assertEquals("견적 전달을 요청했다", content.highlights.single().text)
        assertEquals("견적 부탁합니다", content.highlights.single().evidence.single().quote)
        assertEquals("범위를 협의했다", content.details.single().text)
        assertEquals("견적 보내기", content.actions.single().text)
        assertTrue(content.plainText().contains("담당: 담당자"))
        assertTrue(content.plainText().contains("기한: 2026-12-01"))
        assertFalse(content.plainText().contains("segmentIndex"))
        assertFalse(content.plainText().contains("evidence"))
    }
    @Test fun embeddedEditedActionsReplaceOldStoredActionsAndNullMetadataStaysAbsent() {
        val old = SummaryPresentation.action("이전 조치", "이전 담당", null, "[]")
        val content = assertNotNull(SummaryPresentation.parse("""{"highlights":[{"text":"변경된 요약"}],"actions":[{"text":"새 조치","assignee":null,"dueIso":null}]}""", listOf(old)))
        assertEquals("새 조치", content.actions.single().text)
        assertNull(content.actions.single().assignee)
        assertFalse(content.plainText().contains("null"))
        assertFalse(content.plainText().contains("이전 조치"))
    }
    @Test fun explicitlyEmptyEditedActionsDoNotResurrectStoredActions() {
        val content = assertNotNull(SummaryPresentation.parse("""{"highlights":["요약"],"actions":[]}""", listOf(SummaryPresentation.action("이전 조치", null, null, "[]"))))
        assertTrue(content.actions.isEmpty())
        assertTrue(content.plainText().contains("확인된 후속 조치가 없습니다"))
    }
    @Test fun fencedLegacyStringArraysAreShownWithoutJsonSyntax() {
        val content = assertNotNull(SummaryPresentation.parse("```json\n{\"highlights\":[\"첫 요약\"],\"details\":[\"상세 내용입니다\"]}\n```"))
        assertEquals(listOf("첫 요약"), content.highlights.map { it.text })
        assertFalse(content.plainText().contains("```"))
        assertFalse(content.plainText().contains("highlights"))
    }
    @Test fun malformedOrUnrecognizedPayloadDoesNotFallBackToRawJson() {
        assertNull(SummaryPresentation.parse("{not valid json"))
        assertNull(SummaryPresentation.parse("""{"internal":"do not render"}"""))
        assertNull(SummaryPresentation.parse("""{"highlights":[],"details":[]}"""))
    }
    @Test fun invalidEvidenceDoesNotInventTranscriptReferencesOrHideUsefulText() {
        val content = assertNotNull(SummaryPresentation.parse("""{"highlights":[{"text":"읽을 내용","evidence":[{"segmentIndex":-1,"quote":"음수"},{"segmentIndex":1.5,"quote":"소수"},{"segmentIndex":2,"quote":"실제 인용"}]}]}"""))
        assertEquals(listOf(2), content.highlights.single().evidence.map { it.segmentIndex })
        assertEquals("읽을 내용", content.highlights.single().text)
    }
    @Test fun formattedSummaryRendersAndCopiesOnlyTextNotStorageJson() {
        val text="[한 줄 요약]\n- 일정 협의\n[핵심 내용]\n- 다음 주 논의\n[할 일·일정]\n- 없음\n[주요 교정]\n- 없음"
        val payload=org.json.JSONObject().put("format","nano-korean-v1").put("formattedText",text).put("highlights",org.json.JSONArray()).toString()
        val content=assertNotNull(SummaryPresentation.parse(payload))
        assertEquals(text,content.plainText())
        assertFalse(content.plainText().contains("formattedText"))
        assertFalse(content.plainText().contains("highlights"))
    }
    @Test fun malformedFormattedPayloadNeverFallsBackToRawJson() {
        val payload=org.json.JSONObject().put("format","nano-korean-v1").put("formattedText","{\"key\":1}").toString()
        assertNull(SummaryPresentation.parse(payload))
    }

    @Test fun jsonEmbeddedInLegacyTextIsNeverShownAsSummaryText() {
        val payload=org.json.JSONObject().put("highlights",org.json.JSONArray().put("{\"debug_key\":1}")).toString()
        assertNull(SummaryPresentation.parse(payload))
    }

}
