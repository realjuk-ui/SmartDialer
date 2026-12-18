package kr.smartdialer.app.calling

import android.telecom.TelecomManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CallIdentityTest {
    @Test fun `full screen caller ID depends on carrier presentation without notification privacy flags`() {
        val identity = callIdentity("01000000000", TelecomManager.PRESENTATION_ALLOWED)
        assertEquals("01000000000", identity.number)
    }

    @Test fun `incoming call respects restricted or unavailable caller ID`() {
        val restricted = callIdentity("01000000000", TelecomManager.PRESENTATION_RESTRICTED)
        assertNull(restricted.number)
        assertEquals("비공개 번호", restricted.fallbackLabel)
        val unknown = callIdentity(null, TelecomManager.PRESENTATION_ALLOWED)
        assertNull(unknown.number)
        assertEquals("알 수 없는 번호", unknown.fallbackLabel)
    }

    @Test fun `unknown presentation does not display a supplied number`() {
        val identity = callIdentity("01000000000", TelecomManager.PRESENTATION_UNKNOWN)
        assertNull(identity.number)
        assertEquals("알 수 없는 번호", identity.fallbackLabel)
    }
}
