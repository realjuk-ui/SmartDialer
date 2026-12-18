package kr.smartdialer.core

import kotlinx.coroutines.test.runTest
import kr.smartdialer.core.model.*
import kr.smartdialer.core.recording.DebuggingToggle
import org.junit.Test
import kotlin.test.*

class DebuggingToggleTest {
    @Test fun manualOffWritesOnlyTheDebuggingSwitches() = runTest {
        val writes = mutableListOf<Pair<String, Boolean>>()
        val toggle = DebuggingToggle({ true }) { key, value -> writes += key to value; Outcome.Ok(Unit) }
        assertIs<Outcome.Ok<Unit>>(toggle.set(false))
        assertEquals(listOf("adb_wifi_enabled" to false, "adb_enabled" to false), writes)
        writes.clear()
        assertIs<Outcome.Ok<Unit>>(toggle.set(true))
        assertEquals(listOf("adb_enabled" to true), writes)
    }
    @Test fun newCallOrUnverifiedRecordingStopsFurtherWrites() = runTest {
        var allowed = false
        val writes = mutableListOf<String>()
        val toggle = DebuggingToggle({ allowed }) { key, _ -> writes += key; allowed = false; Outcome.Ok(Unit) }
        assertIs<Outcome.Err>(toggle.set(false))
        assertTrue(writes.isEmpty())
        allowed = true
        assertIs<Outcome.Err>(toggle.set(false))
        assertEquals(listOf("adb_wifi_enabled"), writes)
    }
    @Test fun rejectedSettingDoesNotReportSuccessOrContinue() = runTest {
        val writes = mutableListOf<String>()
        val result = DebuggingToggle({ true }) { key, _ -> writes += key; failure(ErrorCode.PERMISSION_REQUIRED, "denied") }.set(false)
        assertIs<Outcome.Err>(result)
        assertEquals(listOf("adb_wifi_enabled"), writes)
    }
}
