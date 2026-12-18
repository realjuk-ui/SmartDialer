package kr.smartdialer.core

import kr.smartdialer.core.recording.ServiceBindingAttempts
import kotlin.test.*

class ServiceBindingAttemptsTest {
    @Test fun noCallbackDoesNotLeaveBindingBlockedForever() {
        val attempts = ServiceBindingAttempts(5000)
        val old = assertNotNull(attempts.begin(100))
        assertNull(attempts.begin(5099))
        val next = assertNotNull(attempts.begin(5100))
        assertFalse(attempts.connected(old))
        assertTrue(attempts.connected(next))
    }
    @Test fun serverDeathAllowsImmediateFreshBindingAndRejectsItsLateCallback() {
        val attempts = ServiceBindingAttempts()
        val old = assertNotNull(attempts.begin(0))
        attempts.invalidate()
        val next = assertNotNull(attempts.begin(1))
        assertFalse(attempts.connected(old))
        assertTrue(attempts.connected(next))
    }
    @Test fun oldDisconnectCannotInvalidateANewerConnectedService() {
        val attempts = ServiceBindingAttempts(5000)
        val old = assertNotNull(attempts.begin(0))
        val next = assertNotNull(attempts.begin(5000))
        assertTrue(attempts.connected(next))
        assertFalse(attempts.invalidate(old))
        assertTrue(attempts.invalidate(next))
        assertNotNull(attempts.begin(5001))
    }
    @Test fun failedBindingCanBeClearedBeforeTimeoutAndDuplicateCallbacksAreIgnored() {
        val attempts = ServiceBindingAttempts()
        val failed = assertNotNull(attempts.begin(100))
        assertTrue(attempts.invalidate(failed))
        val next = assertNotNull(attempts.begin(101))
        assertTrue(attempts.connected(next))
        assertFalse(attempts.connected(next))
    }
}
