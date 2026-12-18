package kr.smartdialer.app

import java.lang.reflect.InvocationTargetException
import kr.smartdialer.platform.shizuku.ImsPermissionDelegate
import org.junit.Assert.*
import org.junit.Test

class ImsPermissionDelegateTest {
    class Legacy {
        var calls = 0
        fun stopDelegateShellPermissionIdentity() { calls++ }
    }
    class Current {
        var revokedUid = -1
        fun stopDelegateShellPermissionIdentity(uid: Int) { revokedUid = uid }
    }
    class Both {
        var revokedUid = -1
        var legacyCalls = 0
        fun stopDelegateShellPermissionIdentity(uid: Int) { revokedUid = uid }
        fun stopDelegateShellPermissionIdentity() { legacyCalls++ }
    }
    class Denied {
        var legacyCalls = 0
        fun stopDelegateShellPermissionIdentity(uid: Int) { throw SecurityException("denied $uid") }
        fun stopDelegateShellPermissionIdentity() { legacyCalls++ }
    }

    @Test fun revokesSpecificUidOnCurrentApi() {
        val manager = Current()
        ImsPermissionDelegate.revoke(manager, 12345)
        assertEquals(12345, manager.revokedUid)
    }
    @Test fun supportsLegacyApi() {
        val manager = Legacy()
        ImsPermissionDelegate.revoke(manager, 12345)
        assertEquals(1, manager.calls)
    }
    @Test fun prefersUidScopedApiWhenBothExist() {
        val manager = Both()
        ImsPermissionDelegate.revoke(manager, 12345)
        assertEquals(12345, manager.revokedUid)
        assertEquals(0, manager.legacyCalls)
    }
    @Test fun permissionFailureDoesNotFallBackToUnscopedApi() {
        val manager = Denied()
        val failure = assertThrows(InvocationTargetException::class.java) { ImsPermissionDelegate.revoke(manager, 12345) }
        assertTrue(failure.cause is SecurityException)
        assertEquals(0, manager.legacyCalls)
    }
    @Test fun unsupportedApiHasNamedMethodError() {
        val failure = assertThrows(NoSuchMethodException::class.java) { ImsPermissionDelegate.revoke(Any(), 12345) }
        assertTrue(failure.message.orEmpty().contains("stopDelegateShellPermissionIdentity"))
    }
}
