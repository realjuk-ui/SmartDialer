package kr.smartdialer.core

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.recording.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class MissedCallAutomationTest {
    private class Store : AutomationSessionStore { override var state = AutomationSessionState() }
    private class Backend(val firstStart: CompletableDeferred<Outcome<Unit>>) : AutomationBackend {
        val events = mutableListOf<String>()
        var alive = false
        var starts = 0
        override suspend fun ready() = alive
        override suspend fun debugging(enabled: Boolean, allowed: () -> Boolean): Outcome<Unit> {
            if (!allowed()) return failure(ErrorCode.BUSY, "new demand")
            events += if (enabled) "on" else "off"
            return Outcome.Ok(Unit)
        }
        override suspend fun startServer(): Outcome<Unit> {
            starts++; events += "start:$starts"
            val result = if (starts == 1) firstStart.await() else Outcome.Ok(Unit)
            alive = result is Outcome.Ok
            return result
        }
        override suspend fun stopServer(allowed: () -> Boolean): Outcome<Unit> {
            if (!allowed()) return failure(ErrorCode.BUSY, "new demand")
            events += "stop"; alive = false
            return Outcome.Ok(Unit)
        }
    }

    @Test fun queuedMissedCallCleanupCannotStopTheNextCallsPreparationOrRecording() = runTest {
        var idle = false
        val store = Store()
        val first = CompletableDeferred<Outcome<Unit>>()
        val backend = Backend(first)
        val session = AutomationSession(backend, store) { idle }
        val preparation = AutomaticServerPreparation(this, { session.start() }, {})
        preparation.update(setOf("call:missed")); runCurrent()
        assertFalse(store.state.unverifiedRecording)
        idle = true; preparation.update(emptySet())
        val queuedStop = async { session.stop() }; runCurrent()
        idle = false; preparation.update(setOf("call:next"))
        val recordingReady = async { preparation.awaitFor("call:next") }; runCurrent()
        first.complete(failure(ErrorCode.NOT_READY, "old start failed")); runCurrent()
        assertIs<Outcome.Err>(queuedStop.await())
        assertIs<Outcome.Ok<Unit>>(recordingReady.await())
        assertEquals(2, backend.starts)
        assertTrue(backend.alive)
        assertFalse(store.state.unverifiedRecording, "Missed ringing must not create a file barrier")
        assertFalse(backend.events.contains("stop"))
        session.recordingOpening()
        idle = true
        assertIs<Outcome.Err>(session.stop())
        assertTrue(store.state.unverifiedRecording)
        assertTrue(backend.alive)
        session.recordingSaved()
        assertIs<Outcome.Ok<Unit>>(session.stop())
        assertEquals(listOf("on", "start:1", "on", "start:2", "stop", "off"), backend.events)
    }

    @Test fun aMissedCallCanFinishCleanupAndTheFollowingCallCanColdStartAgain() = runTest {
        var idle = false
        var completed = 0
        val store = Store()
        val first = CompletableDeferred<Outcome<Unit>>()
        val backend = Backend(first)
        val session = AutomationSession(backend, store) { idle }
        val preparation = AutomaticServerPreparation(this, { session.start() }, { completed++ })
        preparation.update(setOf("call:missed")); runCurrent()
        idle = true; preparation.update(emptySet())
        first.complete(Outcome.Ok(Unit)); runCurrent()
        assertEquals(1, completed)
        assertFalse(store.state.unverifiedRecording)
        assertIs<Outcome.Ok<Unit>>(session.stop())
        assertFalse(store.state.managed)
        idle = false; preparation.update(setOf("call:next")); runCurrent()
        assertIs<Outcome.Ok<Unit>>(preparation.awaitCurrent())
        assertEquals(2, backend.starts)
        assertTrue(backend.alive)
        assertFalse(store.state.unverifiedRecording)
        assertEquals(listOf("on", "start:1", "stop", "off", "on", "start:2"), backend.events)
    }
}
