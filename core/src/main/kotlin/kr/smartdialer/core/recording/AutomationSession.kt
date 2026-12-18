package kr.smartdialer.core.recording

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kr.smartdialer.core.model.*

data class AutomationSessionState(val managed: Boolean = false, val unverifiedRecording: Boolean = false)
interface AutomationSessionStore { var state: AutomationSessionState }
interface AutomationBackend {
    suspend fun ready(): Boolean
    suspend fun debugging(enabled: Boolean, allowed: () -> Boolean): Outcome<Unit>
    suspend fun startServer(): Outcome<Unit>
    suspend fun stopServer(allowed: () -> Boolean): Outcome<Unit>
}

/** Persist the flush barrier; never turn off a server underneath a new call or an unverified file. */
class AutomationSession(private val backend: AutomationBackend, private val store: AutomationSessionStore,
    private val idle: () -> Boolean) {
    private val mutex = Mutex()
    val busy get() = mutex.isLocked
    val state get() = store.state
    fun recordingOpening() { store.state = store.state.copy(unverifiedRecording = true) }
    fun recordingSaved() { store.state = store.state.copy(unverifiedRecording = false) }
    suspend fun start(ownSession: Boolean = true): Outcome<Unit> = mutex.withLock {
        store.state = store.state.copy(managed = ownSession)
        if (backend.ready()) return@withLock Outcome.Ok(Unit)
        val enabled = backend.debugging(true) { true }
        if (enabled is Outcome.Err) return@withLock enabled
        backend.startServer()
    }
    suspend fun stop(manual: Boolean = false, additionallyAllowed: () -> Boolean = { true }): Outcome<Unit> = mutex.withLock {
        if (!manual && !store.state.managed) return@withLock Outcome.Ok(Unit)
        fun allowed() = idle() && !store.state.unverifiedRecording && additionallyAllowed()
        if (!allowed()) return@withLock failure(ErrorCode.BUSY, "통화 중·상태 미확인 또는 녹음 저장 검증이 끝나지 않아 종료를 보류합니다", true)
        val stopped = backend.stopServer(::allowed)
        if (stopped is Outcome.Err) {
            if (!allowed() && !store.state.unverifiedRecording) recoverNewCall()
            return@withLock stopped
        }
        if (!allowed()) { recoverNewCall(); return@withLock failure(ErrorCode.BUSY, "새 통화를 감지해 Shizuku 재시작을 요청했습니다", true) }
        val disabled = backend.debugging(false, ::allowed)
        if (disabled is Outcome.Err) {
            if (!allowed() && !store.state.unverifiedRecording) recoverNewCall()
            return@withLock disabled
        }
        if (!allowed()) { recoverNewCall(); return@withLock failure(ErrorCode.BUSY, "새 통화를 감지해 Shizuku 재시작을 요청했습니다", true) }
        store.state = AutomationSessionState()
        Outcome.Ok(Unit)
    }
    private suspend fun recoverNewCall() {
        backend.debugging(true) { true }
        backend.startServer()
    }
}
