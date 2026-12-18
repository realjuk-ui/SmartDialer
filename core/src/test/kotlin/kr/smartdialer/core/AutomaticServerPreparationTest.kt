package kr.smartdialer.core

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.recording.AutomaticServerPreparation
import kr.smartdialer.core.recording.AutomaticPreparationState
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AutomaticServerPreparationTest {
    @Test fun settingsAndAnArrivingCallShareTheSamePendingPreparation() = runTest {
        var starts = 0; var completed = 0
        val ready = CompletableDeferred<Unit>()
        val preparation = AutomaticServerPreparation(this, { starts++; ready.await(); Outcome.Ok(Unit) }, { completed++ })
        preparation.update(setOf("settings")); runCurrent()
        preparation.update(setOf("settings", "call:1")); runCurrent()
        assertEquals(1, starts); assertTrue(preparation.state.value.busy)
        ready.complete(Unit); runCurrent()
        assertIs<Outcome.Ok<Unit>>(preparation.awaitCurrent())
        assertEquals(1, completed); assertFalse(preparation.state.value.busy)
    }
    @Test fun leavingDuringStartDoesNotCancelASentStartAndStillRunsCleanup() = runTest {
        var completed = false
        val ready = CompletableDeferred<Unit>()
        val preparation = AutomaticServerPreparation(this, { ready.await(); Outcome.Ok(Unit) }, { completed = true })
        preparation.update(setOf("call:1")); runCurrent()
        preparation.update(emptySet()); runCurrent()
        assertTrue(preparation.state.value.busy); assertFalse(completed)
        ready.complete(Unit); runCurrent()
        assertTrue(completed)
        assertIs<Outcome.Ok<Unit>>(preparation.awaitCurrent())
    }
    @Test fun cancellingASettingsWaitDoesNotCancelCallPreparation() = runTest {
        val ready = CompletableDeferred<Unit>()
        val preparation = AutomaticServerPreparation(this, { ready.await(); Outcome.Ok(Unit) }, {})
        preparation.update(setOf("settings")); runCurrent()
        val screen = launch { preparation.awaitCurrent() }; runCurrent(); screen.cancelAndJoin()
        ready.complete(Unit); runCurrent()
        assertIs<Outcome.Ok<Unit>>(preparation.awaitCurrent())
    }
    @Test fun repeatedRefreshOfTheSameDemandDoesNotStartAgainUntilRetry() = runTest {
        var starts = 0
        val preparation = AutomaticServerPreparation(this, { starts++; failure(ErrorCode.NOT_READY, "not ready") }, {})
        preparation.update(setOf("settings")); runCurrent()
        repeat(4) { preparation.update(setOf("settings")) }; runCurrent()
        assertEquals(1, starts)
        preparation.update(setOf("settings"), retry = true); runCurrent()
        assertEquals(2, starts)
        assertIs<Outcome.Err>(preparation.awaitCurrent())
    }
    @Test fun ANewVisitAfterLeavingCanPrepareAgain() = runTest {
        var starts = 0
        val preparation = AutomaticServerPreparation(this, { starts++; Outcome.Ok(Unit) }, {})
        preparation.update(setOf("settings")); runCurrent()
        preparation.update(emptySet())
        preparation.update(setOf("settings")); runCurrent()
        assertEquals(2, starts)
    }
    @Test fun activeRecordingCanAwaitPreparationWithoutStartingAnotherServer() = runTest {
        var starts = 0
        val preparation = AutomaticServerPreparation(this, { starts++; delay(500); Outcome.Ok(Unit) }, {})
        preparation.update(setOf("call:1")); runCurrent()
        assertIs<Outcome.Ok<Unit>>(preparation.awaitInFlight())
        assertEquals(500L, currentTime); assertEquals(1, starts)
        assertNull(preparation.awaitInFlight())
    }
    @Test fun aNewCallRetriesAfterTheMissedCallsPendingPreparationFails() = runTest {
        var starts = 0
        val first = CompletableDeferred<Outcome<Unit>>()
        val preparation = AutomaticServerPreparation(this, {
            starts++
            if (starts == 1) first.await() else Outcome.Ok(Unit)
        }, {})
        preparation.update(setOf("call:missed")); runCurrent()
        preparation.update(emptySet())
        preparation.update(setOf("call:next")); runCurrent()
        val recordingWait = async { preparation.awaitInFlight() }; runCurrent()
        first.complete(failure(ErrorCode.NOT_READY, "previous start timed out")); runCurrent()
        assertIs<Outcome.Ok<Unit>>(recordingWait.await())
        assertEquals(2, starts)
    }
    @Test fun aQuicklyAnsweredCallCanRetryAFailedSettingsPreparation() = runTest {
        var starts = 0
        val first = CompletableDeferred<Outcome<Unit>>()
        val preparation = AutomaticServerPreparation(this, {
            starts++
            if (starts == 1) first.await() else Outcome.Ok(Unit)
        }, {})
        preparation.update(setOf("settings")); runCurrent()
        preparation.update(setOf("settings", "call:answered"))
        val recordingWait = async { preparation.awaitInFlight() }; runCurrent()
        first.complete(failure(ErrorCode.NOT_READY, "old connection failed")); runCurrent()
        assertIs<Outcome.Ok<Unit>>(recordingWait.await())
        assertEquals(2, starts)
    }
    @Test fun anEndedCallsRecordingWaitReleasesWithoutCancellingTheSentStart() = runTest {
        var starts = 0; var completed = 0
        val first = CompletableDeferred<Outcome<Unit>>()
        val preparation = AutomaticServerPreparation(this, {
            starts++
            if (starts == 1) first.await() else Outcome.Ok(Unit)
        }, { completed++ })
        preparation.update(setOf("call:ended")); runCurrent()
        val endedWait = async { preparation.awaitFor("call:ended") }; runCurrent()
        preparation.update(emptySet()); runCurrent()
        assertTrue(endedWait.isCompleted)
        assertIs<Outcome.Err>(endedWait.await())
        assertTrue(preparation.state.value.busy)
        assertFalse(first.isCancelled)
        preparation.update(setOf("call:next"))
        val nextWait = async { preparation.awaitFor("call:next") }; runCurrent()
        first.complete(failure(ErrorCode.NOT_READY, "previous start timed out")); runCurrent()
        assertIs<Outcome.Ok<Unit>>(nextWait.await())
        assertEquals(2, starts); assertEquals(1, completed)
    }
    @Test fun aSuccessfulPendingStartCanServeTheNextCallWithoutAnotherStart() = runTest {
        var starts = 0
        val first = CompletableDeferred<Outcome<Unit>>()
        val preparation = AutomaticServerPreparation(this, { starts++; first.await() }, {})
        preparation.update(setOf("call:missed")); runCurrent()
        preparation.update(emptySet()); preparation.update(setOf("call:next"))
        val wait = async { preparation.awaitFor("call:next") }; runCurrent()
        first.complete(Outcome.Ok(Unit)); runCurrent()
        assertIs<Outcome.Ok<Unit>>(wait.await())
        preparation.update(setOf("call:next")); runCurrent()
        assertEquals(1, starts)
    }
    @Test fun noNextCallMeansNoRetryAndNoStalePreparationMessage() = runTest {
        var starts = 0; var completed = 0
        val first = CompletableDeferred<Outcome<Unit>>()
        val preparation = AutomaticServerPreparation(this, { starts++; first.await() }, { completed++ })
        preparation.update(setOf("call:missed")); runCurrent()
        preparation.update(emptySet())
        first.complete(failure(ErrorCode.NOT_READY, "previous start failed")); runCurrent()
        assertEquals(1, starts); assertEquals(1, completed)
        assertEquals(AutomaticPreparationState(), preparation.state.value)
    }
    @Test fun aFailedNewCallAttemptDoesNotLoopUntilAnotherDemandOrExplicitRetry() = runTest {
        var starts = 0
        val first = CompletableDeferred<Outcome<Unit>>()
        val preparation = AutomaticServerPreparation(this, {
            starts++
            if (starts == 1) first.await() else failure(ErrorCode.PERMISSION_REQUIRED, "approval needed")
        }, {})
        preparation.update(setOf("call:missed")); runCurrent()
        preparation.update(emptySet()); preparation.update(setOf("call:next"))
        first.complete(failure(ErrorCode.NOT_READY, "old request")); runCurrent()
        assertIs<Outcome.Err>(preparation.awaitCurrent())
        assertEquals(2, starts)
        preparation.update(setOf("call:next")); runCurrent()
        assertEquals(2, starts)
        preparation.update(setOf("call:next"), retry = true); runCurrent()
        assertEquals(3, starts)
    }
}
