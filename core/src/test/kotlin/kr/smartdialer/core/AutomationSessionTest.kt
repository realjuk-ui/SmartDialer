package kr.smartdialer.core

import kotlinx.coroutines.test.runTest
import kr.smartdialer.core.model.*
import kr.smartdialer.core.recording.*
import org.junit.Test
import kotlin.test.*

class AutomationSessionTest {
    private class Store : AutomationSessionStore { override var state = AutomationSessionState() }
    private class Backend : AutomationBackend {
        val events = mutableListOf<String>()
        var alive = false
        var failStart = false
        var failStop = false
        var onStop: () -> Unit = {}
        var onOff: () -> Unit = {}
        override suspend fun ready() = alive
        override suspend fun debugging(enabled: Boolean, allowed: () -> Boolean): Outcome<Unit> {
            if (!allowed()) return failure(ErrorCode.BUSY, "call")
            events += if (enabled) "on" else "off"
            if (!enabled) onOff()
            return if (allowed()) Outcome.Ok(Unit) else failure(ErrorCode.BUSY, "new call")
        }
        override suspend fun startServer(): Outcome<Unit> { events += "start"; alive = !failStart; return if (failStart) failure(ErrorCode.NOT_READY, "start") else Outcome.Ok(Unit) }
        override suspend fun stopServer(allowed: () -> Boolean): Outcome<Unit> {
            events += "stop"; onStop()
            if (failStop) return failure(ErrorCode.NOT_READY, "auth")
            alive = false; return if (allowed()) Outcome.Ok(Unit) else failure(ErrorCode.BUSY, "new call")
        }
    }
    @Test fun fileBarrierPreventsShutdownUntilSaved() = runTest {
        val backend = Backend(); val store = Store(); val session = AutomationSession(backend, store) { true }
        assertIs<Outcome.Ok<Unit>>(session.start()); session.recordingOpening()
        assertIs<Outcome.Err>(session.stop()); assertEquals(listOf("on", "start"), backend.events)
        session.recordingSaved(); assertIs<Outcome.Ok<Unit>>(session.stop())
        assertEquals(listOf("on", "start", "stop", "off"), backend.events); assertFalse(store.state.managed)
    }
    @Test fun unownedServerIsNotStoppedAutomatically() = runTest {
        val backend = Backend().apply { alive = true }; val session = AutomationSession(backend, Store()) { true }
        assertIs<Outcome.Ok<Unit>>(session.stop()); assertTrue(backend.events.isEmpty())
    }
    @Test fun manualWidgetStopShutsDownAnUnownedServerBeforeDebuggingOff() = runTest {
        val backend = Backend().apply { alive = true }
        val store = Store()
        assertIs<Outcome.Ok<Unit>>(AutomationSession(backend, store) { true }.stop(manual = true))
        assertEquals(listOf("stop", "off"), backend.events)
        assertFalse(backend.alive)
        assertEquals(AutomationSessionState(), store.state)
    }
    @Test fun settingsUseBlocksAnAutomaticStopBeforeTheBackendIsTouched() = runTest {
        val backend = Backend().apply { alive = true }
        val store = Store().apply { state = AutomationSessionState(true) }
        assertIs<Outcome.Err>(AutomationSession(backend, store) { true }.stop(additionallyAllowed = { false }))
        assertTrue(backend.events.isEmpty())
        assertTrue(backend.alive)
    }
    @Test fun settingsOpenedDuringShutdownRestoresServerAndSkipsDebuggingOff() = runTest {
        var settingsVisible = false
        val backend = Backend().apply { alive = true; onStop = { settingsVisible = true } }
        val store = Store().apply { state = AutomationSessionState(true) }
        assertIs<Outcome.Err>(AutomationSession(backend, store) { true }.stop(additionallyAllowed = { !settingsVisible }))
        assertEquals(listOf("stop", "on", "start"), backend.events)
        assertTrue(backend.alive)
    }
    @Test fun existingServerIsNotBouncedOnRecordingStart() = runTest {
        val backend = Backend().apply { alive = true }; val store = Store()
        assertIs<Outcome.Ok<Unit>>(AutomationSession(backend, store) { true }.start())
        assertTrue(backend.events.isEmpty()); assertTrue(store.state.managed)
    }
    @Test fun rejectedStopDoesNotDisableDebugging() = runTest {
        val backend = Backend().apply { failStop = true }; val store = Store().apply { state = AutomationSessionState(true) }
        assertIs<Outcome.Err>(AutomationSession(backend, store) { true }.stop())
        assertEquals(listOf("stop"), backend.events); assertTrue(store.state.managed)
    }
    @Test fun newCallDuringStopRestoresServerInsteadOfDisablingDebugging() = runTest {
        var idle = true; val backend = Backend().apply { onStop = { idle = false } }
        val store = Store().apply { state = AutomationSessionState(true) }
        assertIs<Outcome.Err>(AutomationSession(backend, store) { idle }.stop())
        assertEquals(listOf("stop", "on", "start"), backend.events); assertTrue(backend.alive)
    }
    @Test fun newCallDuringOffRestoresDebuggingAndServer() = runTest {
        var idle = true; val backend = Backend().apply { onOff = { idle = false } }
        val store = Store().apply { state = AutomationSessionState(true) }
        assertIs<Outcome.Err>(AutomationSession(backend, store) { idle }.stop())
        assertEquals(listOf("stop", "off", "on", "start"), backend.events)
    }
    @Test fun persistedUnverifiedFileBlocksShutdownAfterProcessRestart() = runTest {
        val store = Store().apply { state = AutomationSessionState(true, true) }; val backend = Backend()
        assertIs<Outcome.Err>(AutomationSession(backend, store) { true }.stop(manual = true)); assertTrue(backend.events.isEmpty())
    }
    @Test fun failedStartRetainsCleanupOwnership() = runTest {
        val backend = Backend().apply { failStart = true }; val store = Store(); val session = AutomationSession(backend, store) { true }
        assertIs<Outcome.Err>(session.start()); assertTrue(store.state.managed)
        assertIs<Outcome.Ok<Unit>>(session.stop()); assertFalse(store.state.managed)
    }
    @Test fun unknownOrBusyCallStateBlocksManualStop() = runTest {
        val backend = Backend(); assertIs<Outcome.Err>(AutomationSession(backend, Store()) { false }.stop(manual = true))
        assertTrue(backend.events.isEmpty())
    }
    @Test fun manualStartIsNotOwnedByAutomaticCallCleanup() = runTest {
        val backend = Backend(); val store = Store(); val session = AutomationSession(backend, store) { true }
        assertIs<Outcome.Ok<Unit>>(session.start(ownSession = false))
        assertFalse(store.state.managed)
        assertIs<Outcome.Ok<Unit>>(session.stop()); assertEquals(listOf("on", "start"), backend.events)
    }
}
