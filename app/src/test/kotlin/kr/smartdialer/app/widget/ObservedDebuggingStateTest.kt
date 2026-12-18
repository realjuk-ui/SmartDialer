package kr.smartdialer.app.widget

import kr.smartdialer.platform.shizuku.AutomationStatus
import kotlin.test.*

class ObservedDebuggingStateTest {
    @Test fun missingObservationIsUnknown() {
        assertNull(observedDebuggingState(null))
    }

    @Test fun usbAndWirelessDetermineStateIndependentlyOfShizuku() {
        val cases = listOf(
            Triple(true, true, true), Triple(true, false, true), Triple(true, null, true),
            Triple(false, true, true), Triple(false, false, false), Triple(false, null, null),
            Triple(null, true, true), Triple(null, false, null), Triple(null, null, null)
        )
        for ((usb, wireless, expected) in cases) for (server in listOf(false, true)) {
            val status = AutomationStatus(false, false, false, server, usb, wireless, false, "")
            assertEquals(expected, observedDebuggingState(status), "usb=$usb wireless=$wireless server=$server")
        }
    }
}
