package kr.smartdialer.app.calling

import android.telecom.TelecomManager
import kr.smartdialer.platform.calling.CallNumberCache
import kotlin.test.*

class CallNumberCacheTest {
    private val allowed = TelecomManager.PRESENTATION_ALLOWED

    @Test fun `late number appears and survives an empty update for the same call`() {
        val cache = CallNumberCache()
        assertNull(cache.update("a", null, allowed))
        assertEquals("01012345678", cache.update("a", "01012345678", allowed))
        assertEquals("01012345678", cache.update("a", null, allowed))
        assertEquals("01012345678", cache.update("a", "  ", allowed))
    }

    @Test fun `a new handle replaces the previous number`() {
        val cache = CallNumberCache()
        cache.update("a", "01012345678", allowed)
        assertEquals("01087654321", cache.update("a", "01087654321", allowed))
        assertEquals("01087654321", cache.update("a", null, allowed))
    }

    @Test fun `restricted and unknown presentations clear rather than reuse the number`() {
        for (presentation in listOf(TelecomManager.PRESENTATION_RESTRICTED, TelecomManager.PRESENTATION_UNKNOWN, TelecomManager.PRESENTATION_PAYPHONE)) {
            val cache = CallNumberCache()
            cache.update("a", "01012345678", allowed)
            assertNull(cache.update("a", "01012345678", presentation))
            assertNull(cache.update("a", null, allowed))
        }
    }

    @Test fun `different calls cannot borrow a number`() {
        val cache = CallNumberCache()
        cache.update("a", "01012345678", allowed)
        assertNull(cache.update("b", null, allowed))
        cache.update("b", "01087654321", allowed)
        assertEquals("01012345678", cache.update("a", null, allowed))
        assertEquals("01087654321", cache.update("b", null, allowed))
    }

    @Test fun `removal discards the cached identity`() {
        val cache = CallNumberCache()
        cache.update("a", "01012345678", allowed)
        cache.remove("a")
        assertNull(cache.update("a", null, allowed))
    }
}
