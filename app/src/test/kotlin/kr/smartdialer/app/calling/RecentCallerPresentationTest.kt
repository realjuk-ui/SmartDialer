package kr.smartdialer.app.calling

import kr.smartdialer.platform.history.RecentCallerHistory
import kr.smartdialer.platform.history.RecentCallerOptions
import kotlin.test.*
import org.junit.Test

class RecentCallerPresentationTest {
    @Test fun presentsCallAndMessageSeparatelyAndBoundsMessagePreview() {
        val result = RecentCallerHistory(callAtMs = 1000, messageAtMs = 2000,
            messageBody = "hello\n\u202E" + "a".repeat(1000)).present()
        assertTrue(assertNotNull(result.call).startsWith("최근 통화 · "))
        val message = assertNotNull(result.message)
        assertTrue(message.startsWith("최근 문자 · "))
        assertFalse(message.contains('\u202E'))
        assertTrue(message.substringAfter('\n').length <= 160)
    }
    @Test fun deniedPermissionsDoNotLookLikeMissingHistory() {
        val result = RecentCallerHistory(callNotice = "통화기록 권한 필요", messageNotice = "문자 읽기 권한 필요").present()
        assertTrue(assertNotNull(result.call).contains("권한 필요"))
        assertTrue(assertNotNull(result.message).contains("권한 필요"))
        assertFalse(result.notificationText.contains("이전 문자 없음"))
    }
    @Test fun hiddenMessageBodyNeverLeaksIntoTimestampOnlyPresentation() {
        val result = RecentCallerHistory(callAtMs = 1000, messageAtMs = 2000, messageBody = "private contents")
            .present(RecentCallerOptions(showCall = false, showMessageBody = false))
        assertNull(result.call)
        val message = assertNotNull(result.message)
        assertTrue(message.startsWith("최근 문자 · "))
        assertFalse(message.contains("private contents"))
        assertFalse(message.contains('\n'))
        assertEquals(message, result.notificationText)
    }
    @Test fun disabledRowsHideTheirNoticesAndContent() {
        val result = RecentCallerHistory(callNotice = "통화기록 권한 필요", messageAtMs = 2000, messageBody = "private contents")
            .present(RecentCallerOptions(showCall = false, showMessage = false))
        assertNull(result.call); assertNull(result.message); assertEquals("", result.notificationText)
    }
}
