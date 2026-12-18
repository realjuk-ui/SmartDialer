package kr.smartdialer.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import kr.smartdialer.core.recording.awaitCallEndRecording
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class CallEndWaitTest {
    @Test fun quickSaveStillShowsTheEndForOneSecond() = runTest {
        awaitCallEndRecording(MutableStateFlow(false))
        assertEquals(1000L, currentTime)
    }
    @Test fun slowSaveCannotBeCutOffByTheOneSecondTimer() = runTest {
        val saving = MutableStateFlow(true)
        launch { delay(3000); saving.value = false }
        awaitCallEndRecording(saving)
        assertEquals(3000L, currentTime)
    }
    @Test fun aNewCallCanCancelThePreviousEndScreenWait() = runTest {
        val saving = MutableStateFlow(true)
        var closed = false
        val wait = launch { awaitCallEndRecording(saving); closed = true }
        advanceTimeBy(1500); runCurrent(); wait.cancelAndJoin()
        saving.value = false; runCurrent()
        assertFalse(closed)
    }
}
